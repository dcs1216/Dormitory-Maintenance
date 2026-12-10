import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

public class StatusChangeRecord implements Serializable {
    private static final long serialVersionUID = 1L;

    private final Long recordId;
    private RepairStatus oldStatus;
    private RepairStatus newStatus;
    private String operator;
    private LocalDateTime changeTime;
    private String changeReason;

    StatusChangeRecord(Long recordId) {
        this.recordId = recordId;
    }

    public Boolean recordStatusChange(RepairStatus oldStatus, RepairStatus newStatus,
                                      String operator, LocalDateTime changeTime, String reason) {
        if (this.newStatus != null || newStatus == null || oldStatus == newStatus
                || (oldStatus == null) != (newStatus == RepairStatus.SUBMITTED)
                || CaseStore.blank(operator) || changeTime == null) {
            return false;
        }
        this.oldStatus = oldStatus;
        this.newStatus = newStatus;
        this.operator = operator;
        this.changeTime = changeTime;
        this.changeReason = reason;
        return true;
    }

    public Map<String, Object> getChangeInformation() {
        Map<String, Object> information = new LinkedHashMap<>();
        information.put("recordId", recordId);
        information.put("oldStatus", oldStatus);
        information.put("newStatus", newStatus);
        information.put("operator", operator);
        information.put("changeTime", changeTime);
        information.put("changeReason", changeReason);
        return Collections.unmodifiableMap(information);
    }

    public String getChangeReason() {
        return changeReason;
    }
}
