import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

final class RepairLocations {
    private final Map<String, Boolean> publicByLocation;

    RepairLocations(String settings) {
        Map<String, Boolean> locations = new LinkedHashMap<>();
        for (String row : settings.lines().filter(value -> !value.isBlank()).toList()) {
            String[] fields = row.split("\\|", 2);
            if (fields.length != 2 || fields[1].isBlank()) {
                throw new IllegalArgumentException("DM_LOCATIONS 每行需填 room|寢室名稱 或 common|公共空間名稱。");
            }
            boolean isPublic = switch (fields[0].strip()) {
                case "room" -> false;
                case "common" -> true;
                default -> throw new IllegalArgumentException("DM_LOCATIONS 位置類型須為 room 或 common。");
            };
            if (locations.putIfAbsent(fields[1].strip(), isPublic) != null) {
                throw new IllegalArgumentException("DM_LOCATIONS 的位置名稱必須唯一，請使用完整名稱。");
            }
        }
        if (locations.isEmpty()) {
            throw new IllegalArgumentException("請在 DM_LOCATIONS 設定宿舍的位置與類型。");
        }
        publicByLocation = Collections.unmodifiableMap(locations);
    }

    Boolean publicAt(String location) {
        return location == null ? null : publicByLocation.get(location.strip());
    }

    Map<String, Boolean> entries() {
        return publicByLocation;
    }
}
