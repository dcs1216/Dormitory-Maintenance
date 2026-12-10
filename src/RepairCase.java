import java.io.IOException;
import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public class RepairCase implements Serializable {
    private static final long serialVersionUID = 1L;
    private static final String SUPPLEMENT_TIMEOUT = "逾 7 天未補件";

    private final Long caseId;
    private final String location;
    private Boolean isPublic;
    private final String repairItem;
    private final String description;
    private final List<byte[]> photos;
    private final LocalDateTime submissionTime;
    private RepairStatus status;
    private LocalDateTime statusUpdateTime;
    private Long duplicateCaseId;
    private transient Long pendingDuplicateCaseId;

    // Association ends and composed objects from the class diagram.
    private final Long reporterId;
    private Long managerId;
    private final List<StatusChangeRecord> statusChangeHistory = new ArrayList<>();
    private final List<EmailNotification> notifications = new ArrayList<>();
    private SupplementaryInformation supplementaryInformation;
    private transient CaseStore store;

    public RepairCase(Long caseId, Resident reporter, String location, Boolean isPublic,
                      String repairItem, String description, List<byte[]> photos, LocalDateTime submissionTime) {
        if (caseId == null || caseId <= 0 || CaseStore.blank(location) || isPublic == null
                || CaseStore.blank(repairItem) || CaseStore.blank(description)) {
            throw new IllegalArgumentException("報修資料不完整。");
        }
        if (reporter == null || !reporter.store.contains(reporter)
                || !isPublic.equals(reporter.store.locations().publicAt(location))) {
            throw new IllegalArgumentException("通報人或報修位置類型不正確。");
        }
        this.caseId = caseId;
        this.reporterId = reporter.userId;
        this.location = location.strip();
        this.isPublic = isPublic;
        this.repairItem = repairItem;
        this.description = description;
        this.photos = photos == null ? List.of() : photos.stream().map(byte[]::clone).toList();
        this.submissionTime = Objects.requireNonNull(submissionTime);
        this.store = reporter.store;

        synchronized (store) {
            store.ensureAvailable();
            this.status = RepairStatus.SUBMITTED;
            this.statusUpdateTime = submissionTime;
            StatusChangeRecord record = new StatusChangeRecord(1L);
            record.recordStatusChange(null, RepairStatus.SUBMITTED, "SYSTEM", submissionTime, null);
            statusChangeHistory.add(record);
            store.add(this);
            sendCaseNotification(store.defaultManager().email, "新報修案件 #" + caseId,
                    "案件編號 " + caseId + "\n送出時間 " + submissionTime, "NEW_CASE");
        }
    }

    public Long getCaseId() {
        return caseId;
    }

    public Map<String, Object> getReportDetails() {
        Map<String, Object> details = new LinkedHashMap<>(publicSummary());
        details.putAll(getSubmissionInformation());
        details.put("isPublic", isPublic);
        details.put("description", description);
        details.put("photos", photos.stream().map(byte[]::clone).toList());
        details.put("statusUpdateTime", statusUpdateTime);
        details.put("duplicateCaseId", duplicateCaseId);
        details.put("processingNotes", statusChangeHistory.get(statusChangeHistory.size() - 1).getChangeReason());
        details.put("statusChangeHistory", getStatusChangeHistory().stream()
                .map(StatusChangeRecord::getChangeInformation).toList());
        return Collections.unmodifiableMap(details);
    }

    public Map<String, Object> getSubmissionInformation() {
        return Map.of("caseId", caseId, "submissionTime", submissionTime,
                "reporter", store.user(reporterId).getPersonalInformation());
    }

    public RepairStatus getStatus() {
        return status;
    }

    public Boolean validateAccessPermission(User user) {
        return store.contains(user) && (user instanceof DormitoryManager || (user instanceof Resident resident
                && (isPublic || reportedBy(resident))));
    }

    public List<StatusChangeRecord> getStatusChangeHistory() {
        return List.copyOf(statusChangeHistory);
    }

    public SupplementaryInformation getSupplementaryInformation() {
        return supplementaryInformation;
    }

    private Boolean validateStatusTransition(RepairStatus newStatus) {
        if (newStatus == null || newStatus == status) {
            return false;
        }
        return switch (status) {
            case SUBMITTED -> newStatus == RepairStatus.PROCESSING || newStatus == RepairStatus.REJECTED
                    || newStatus == RepairStatus.CANCELLED
                    || (newStatus == RepairStatus.AWAITING_SUPPLEMENT && supplementaryInformation != null);
            case AWAITING_SUPPLEMENT -> newStatus == RepairStatus.CANCELLED
                    || (supplementaryInformation.hasSubmission()
                        && (newStatus == RepairStatus.PROCESSING || newStatus == RepairStatus.REJECTED));
            case PROCESSING, REJECTED, CANCELLED -> false;
        };
    }

    // UC-11. The initial SUBMITTED entry is recorded by the constructor.
    public Boolean updateStatus(RepairStatus newStatus, String operator, String reason) {
        synchronized (store) {
            store.ensureAvailable();
            User actingUser = newStatus == RepairStatus.CANCELLED ? store.user(reporterId) : store.user(managerId);
            if (!validateStatusTransition(newStatus) || actingUser == null || !actingUser.operator().equals(operator)
                    || (newStatus == RepairStatus.REJECTED && CaseStore.blank(reason))) {
                return false;
            }
            LocalDateTime changeTime = newStatus == RepairStatus.AWAITING_SUPPLEMENT
                    ? supplementaryInformation.requestTime() : store.now();
            return recordAndNotifyStatus(newStatus, operator, reason, changeTime);
        }
    }

    public Boolean handleSupplementaryTimeout(LocalDateTime now) {
        synchronized (store) {
            store.ensureAvailable();
            if (status != RepairStatus.AWAITING_SUPPLEMENT || !supplementaryInformation.isOverdue(now)) {
                return false;
            }
            return recordAndNotifyStatus(RepairStatus.REJECTED, "SYSTEM", SUPPLEMENT_TIMEOUT, now);
        }
    }

    private Boolean recordAndNotifyStatus(RepairStatus newStatus, String operator, String reason, LocalDateTime now) {
        RepairStatus oldStatus = status;
        status = newStatus;
        statusUpdateTime = now;
        duplicateCaseId = newStatus == RepairStatus.REJECTED ? pendingDuplicateCaseId : null;
        pendingDuplicateCaseId = null;
        StatusChangeRecord record = new StatusChangeRecord((long) statusChangeHistory.size() + 1);
        record.recordStatusChange(oldStatus, newStatus, operator, now, reason);
        statusChangeHistory.add(record);

        String statusText = newStatus == RepairStatus.PROCESSING ? "PROCESSING（已受理）" : newStatus.name();
        String message = "案件編號 " + caseId + "\n狀態 " + statusText + "\n更新時間 " + now;
        if (status == RepairStatus.AWAITING_SUPPLEMENT) {
            message += "\n需補充的資料 " + supplementaryInformation.requiredInformation()
                    + "\n補件期限 " + supplementaryInformation.getDeadline();
        } else if (!CaseStore.blank(reason)) {
            message += status == RepairStatus.REJECTED ? "\n" + reason : "\n原因 " + reason;
        }
        if (duplicateCaseId != null) {
            message += "\n既有案件編號 " + duplicateCaseId;
        }
        sendCaseNotification(store.user(reporterId).email, "報修案件 #" + caseId + " 狀態更新",
                message, "STATUS_CHANGE");
        return true;
    }

    public Boolean addSupplementaryInformation(SupplementaryInformation supplement) {
        synchronized (store) {
            if (status != RepairStatus.SUBMITTED || supplementaryInformation != null
                    || supplement == null || !supplement.belongsTo(this) || supplement.getDeadline() == null) {
                return false;
            }
            supplementaryInformation = supplement;
            return true;
        }
    }

    // UC-12. Commit the case and prepared notification together before attempting delivery.
    private Boolean sendCaseNotification(String recipientEmail, String subject, String content, String notificationType) {
        EmailNotification notification = new EmailNotification((long) notifications.size() + 1, store);
        if (!notification.prepareNotification(recipientEmail, subject, content, notificationType)) {
            throw new IllegalStateException("無法建立案件通知。");
        }
        notifications.add(notification);
        store.save();
        boolean sent = notification.sendNotification();
        store.save();
        return sent;
    }

    public Boolean markAsDuplicate(Long existingCaseId) {
        synchronized (store) {
            if (status != RepairStatus.SUBMITTED || existingCaseId == null || caseId.equals(existingCaseId)
                    || store.find(existingCaseId) == null) {
                return false;
            }
            pendingDuplicateCaseId = existingCaseId;
            return true;
        }
    }

    public Long getDuplicateCaseId() {
        return duplicateCaseId;
    }

    public Boolean notifySupplementarySubmitted() {
        synchronized (store) {
            if (status != RepairStatus.AWAITING_SUPPLEMENT || !supplementaryInformation.hasSubmission()
                    || notifications.stream().anyMatch(EmailNotification::isSupplementNotice)) {
                return false;
            }
            String managerEmail = store.user(supplementaryInformation.requestingManagerId()).email;
            return sendCaseNotification(managerEmail, "報修案件 #" + caseId + " 已提交補件",
                    "案件編號 " + caseId + " 的補件已送出，請查閱。", "SUPPLEMENT_SUBMITTED");
        }
    }

    Map<String, Object> publicSummary() {
        return Map.of("caseId", caseId, "location", location, "repairItem", repairItem, "status", status);
    }

    boolean reportedBy(Resident resident) {
        return store.contains(resident) && reporterId.equals(resident.userId);
    }

    boolean canHandle(DormitoryManager manager) {
        return validateAccessPermission(manager) && (managerId == null || managerId.equals(manager.userId));
    }

    void setHandler(DormitoryManager manager) {
        managerId = manager.userId;
    }

    boolean statusNotificationSent() {
        return notifications.stream().filter(EmailNotification::isStatusNotice)
                .reduce((earlier, later) -> later).map(EmailNotification::isSent).orElse(false);
    }

    byte[] photo(int number) {
        return number >= 0 && number < photos.size() ? photos.get(number).clone() : null;
    }

    void attach(CaseStore store) {
        this.store = store;
        notifications.forEach(notification -> notification.attach(store));
    }

    boolean validateStoredAssociations() throws IOException {
        if (!(store.user(reporterId) instanceof Resident)
                || (managerId != null && !(store.user(managerId) instanceof DormitoryManager))
                || (supplementaryInformation != null
                    && !(store.user(supplementaryInformation.requestingManagerId()) instanceof DormitoryManager))) {
            throw new IOException("請保留既有案件關聯的住民與管理員帳號 ID。");
        }
        Boolean publicLocation = store.locations().publicAt(location);
        if (publicLocation == null) {
            throw new IOException("請在 DM_LOCATIONS 補上既有案件的位置與類型：" + location);
        }
        boolean changed = !publicLocation.equals(isPublic);
        isPublic = publicLocation;
        return changed;
    }

    void retryNotifications() {
        for (EmailNotification notification : notifications) {
            if (!notification.isSent()) {
                notification.retryNotification();
                store.save();
            }
        }
    }
}
