import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

public class Resident extends User {
    Resident(Long userId, String name, String email, String passwordHash, CaseStore store) {
        super(userId, name, email, passwordHash, store);
    }

    // UC-01 / UC-03
    public RepairCase submitRepairRequest(String location, Boolean isPublic, String repairItem,
                                          String description, List<byte[]> photos) {
        if (CaseStore.blank(location) || isPublic == null || CaseStore.blank(repairItem)
                || CaseStore.blank(description)) {
            throw new IllegalArgumentException("請填寫所有必填欄位。");
        }
        if (!isPublic.equals(store.locations().publicAt(location))) {
            throw new IllegalArgumentException("報修位置或位置類型不正確。");
        }
        synchronized (store) {
            return new RepairCase(store.nextCaseId(), this, location.strip(), isPublic,
                    repairItem.strip(), description.strip(), photos, store.now());
        }
    }

    // UC-04
    public Map<String, Object> viewRepairProgress(RepairCase repairCase) {
        synchronized (store) {
            if (!repairCase.validateAccessPermission(this)) {
                return Map.of();
            }
            return repairCase.reportedBy(this) ? repairCase.getReportDetails() : repairCase.publicSummary();
        }
    }

    // UC-06
    public Boolean submitSupplementaryInformation(RepairCase repairCase, String information) {
        synchronized (store) {
            if (!repairCase.reportedBy(this) || repairCase.getStatus() != RepairStatus.AWAITING_SUPPLEMENT) {
                return false;
            }
            LocalDateTime now = store.now();
            if (repairCase.handleSupplementaryTimeout(now)
                    || !repairCase.getSupplementaryInformation().recordSubmission(information, now)) {
                return false;
            }
            repairCase.notifySupplementarySubmitted();
            return true;
        }
    }

    // UC-07
    public Boolean cancelRepairCase(RepairCase repairCase, String reason) {
        synchronized (store) {
            if (!repairCase.reportedBy(this) || repairCase.handleSupplementaryTimeout(store.now())) {
                return false;
            }
            return repairCase.updateStatus(RepairStatus.CANCELLED, operator(),
                    CaseStore.blank(reason) ? "住民取消" : reason.strip());
        }
    }
}
