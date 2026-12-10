import java.io.Serializable;
import java.time.LocalDateTime;

public class SupplementaryInformation implements Serializable {
    private static final long serialVersionUID = 1L;

    private final Long supplementId;
    private String requiredInformation;
    private LocalDateTime requestTime;
    private LocalDateTime deadline;
    private String submittedInformation;
    private LocalDateTime submissionTime;
    private final Long requestingManagerId;

    // The owning resident is the reporter of the composing RepairCase.
    SupplementaryInformation(Long supplementId, DormitoryManager manager) {
        this.supplementId = supplementId;
        this.requestingManagerId = manager.userId;
    }

    public Boolean recordRequirements(String requiredInformation, LocalDateTime requestTime,
                                      LocalDateTime deadline) {
        if (this.requestTime != null || CaseStore.blank(requiredInformation)
                || requestTime == null || !requestTime.plusDays(7).equals(deadline)) {
            return false;
        }
        this.requiredInformation = requiredInformation.strip();
        this.requestTime = requestTime;
        this.deadline = deadline;
        return true;
    }

    public Boolean recordSubmission(String information, LocalDateTime submissionTime) {
        if (requestTime == null || hasSubmission() || CaseStore.blank(information) || submissionTime == null
                || submissionTime.isBefore(requestTime) || isOverdue(submissionTime)) {
            return false;
        }
        this.submittedInformation = information.strip();
        this.submissionTime = submissionTime;
        return true;
    }

    public LocalDateTime getDeadline() {
        return deadline;
    }

    public Boolean isOverdue(LocalDateTime now) {
        return deadline != null && !hasSubmission() && !now.isBefore(deadline);
    }

    boolean hasSubmission() {
        return submissionTime != null;
    }

    boolean belongsTo(RepairCase repairCase) {
        return supplementId.equals(repairCase.getCaseId());
    }

    String requiredInformation() {
        return requiredInformation;
    }

    LocalDateTime requestTime() {
        return requestTime;
    }

    String submittedInformation() {
        return submittedInformation;
    }

    LocalDateTime submissionTime() {
        return submissionTime;
    }

    Long requestingManagerId() {
        return requestingManagerId;
    }
}
