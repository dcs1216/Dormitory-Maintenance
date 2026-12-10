import java.time.LocalDateTime;
import java.util.Map;

public class DormitoryManager extends User {
    DormitoryManager(Long userId, String name, String email, String passwordHash, CaseStore store) {
        super(userId, name, email, passwordHash, store);
    }

    // UC-04 / UC-05
    public Map<String, Object> reviewRepairRequest(RepairCase repairCase) {
        synchronized (store) {
            return repairCase.validateAccessPermission(this) ? repairCase.getReportDetails() : Map.of();
        }
    }

    public Boolean requestSupplementaryInformation(RepairCase repairCase, String requiredInformation) {
        synchronized (store) {
            if (!repairCase.canHandle(this) || repairCase.getStatus() != RepairStatus.SUBMITTED
                    || CaseStore.blank(requiredInformation)) {
                return false;
            }
            LocalDateTime now = store.now();
            SupplementaryInformation supplement = new SupplementaryInformation(repairCase.getCaseId(), this);
            if (!supplement.recordRequirements(requiredInformation, now, now.plusDays(7))
                    || !repairCase.addSupplementaryInformation(supplement)) {
                return false;
            }
            repairCase.setHandler(this);
            return repairCase.updateStatus(RepairStatus.AWAITING_SUPPLEMENT, operator(), requiredInformation.strip());
        }
    }

    public Boolean reviewCaseDecision(RepairCase repairCase, Boolean accepted, String reason, Long existingCaseId) {
        return reviewCaseDecision(repairCase, accepted, reason, existingCaseId, "");
    }

    Boolean reviewCaseDecision(RepairCase repairCase, Boolean accepted, String reason, Long existingCaseId,
                               String referral) {
        synchronized (store) {
            if (!repairCase.canHandle(this) || accepted == null || (!accepted && CaseStore.blank(reason))) {
                return false;
            }
            if (repairCase.handleSupplementaryTimeout(store.now())) {
                return false;
            }
            RepairStatus current = repairCase.getStatus();
            if (current != RepairStatus.SUBMITTED
                    && (current != RepairStatus.AWAITING_SUPPLEMENT
                        || !repairCase.getSupplementaryInformation().hasSubmission())) {
                return false;
            }
            if (existingCaseId != null && (accepted || !repairCase.markAsDuplicate(existingCaseId))) {
                return false;
            }
            if (!accepted) {
                String category;
                if (existingCaseId != null) {
                    category = "重複通報";
                } else if (current == RepairStatus.SUBMITTED) {
                    category = "非修繕範圍";
                } else {
                    category = "補件不合格";
                }
                reason = "不予受理：" + category + "\n原因：" + reason.strip();
                if (!CaseStore.blank(referral) && existingCaseId == null && current == RepairStatus.SUBMITTED) {
                    reason += "\n聯絡單位或處理方式：" + referral.strip();
                }
            }
            repairCase.setHandler(this);
            return repairCase.updateStatus(accepted ? RepairStatus.PROCESSING : RepairStatus.REJECTED, operator(), reason);
        }
    }
}
