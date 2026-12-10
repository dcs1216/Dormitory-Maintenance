import java.io.IOException;
import java.io.Serializable;
import java.time.LocalDateTime;

public class EmailNotification implements Serializable {
    private static final long serialVersionUID = 1L;

    private final Long notificationId;
    private String recipientEmail;
    private String subject;
    private String content;
    private String notificationType;
    private String deliveryStatus;
    private LocalDateTime sentTime;
    private String failureReason;
    private Integer retryCount = 0;
    private transient CaseStore store;

    EmailNotification(Long notificationId, CaseStore store) {
        this.notificationId = notificationId;
        this.store = store;
    }

    public Boolean prepareNotification(String recipientEmail, String subject, String content, String notificationType) {
        if (deliveryStatus != null || !SmtpRelay.validAddress(recipientEmail) || CaseStore.blank(subject)
                || CaseStore.blank(content) || CaseStore.blank(notificationType)) {
            return false;
        }
        this.recipientEmail = recipientEmail;
        this.subject = subject;
        this.content = content;
        this.notificationType = notificationType;
        deliveryStatus = "PENDING";
        return true;
    }

    public Boolean sendNotification() {
        if (deliveryStatus == null || isSent()) {
            return false;
        }
        try {
            store.mailer().send(recipientEmail, subject, content);
            deliveryStatus = "SENT";
            sentTime = store.now();
            return true;
        } catch (IOException failure) {
            recordDeliveryFailure(failure.getMessage());
            return false;
        }
    }

    public Boolean recordDeliveryFailure(String reason) {
        if (deliveryStatus == null || isSent()) {
            return false;
        }
        deliveryStatus = "FAILED";
        failureReason = CaseStore.blank(reason) ? "SMTP 寄送失敗" : reason;
        return true;
    }

    public Boolean retryNotification() {
        if (deliveryStatus == null || isSent()) {
            return false;
        }
        if (retryCount < Integer.MAX_VALUE) {
            retryCount++;
        }
        return sendNotification();
    }

    boolean isSent() {
        return "SENT".equals(deliveryStatus);
    }

    boolean isStatusNotice() {
        return "STATUS_CHANGE".equals(notificationType);
    }

    boolean isSupplementNotice() {
        return "SUPPLEMENT_SUBMITTED".equals(notificationType);
    }

    void attach(CaseStore store) {
        this.store = store;
    }
}
