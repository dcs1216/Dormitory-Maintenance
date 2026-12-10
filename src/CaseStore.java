import java.io.IOException;
import java.io.ObjectInputFilter;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;

final class CaseStore {
    private static final SecureRandom RANDOM = new SecureRandom();
    private final Clock clock;
    private final SmtpRelay mailer;
    private final Path path;
    private final RepairLocations locations;
    private final Map<Long, RepairCase> cases = new LinkedHashMap<>();
    private final Map<Long, User> users = new LinkedHashMap<>();
    private final Map<String, User> usersByEmail = new LinkedHashMap<>();
    private final DormitoryManager defaultManager;
    private UncheckedIOException storageFailure;
    private long nextCaseId = 1L;

    CaseStore(Path path, Clock clock, SmtpRelay mailer, String accountSettings, String locationSettings) throws IOException {
        this.path = path.toAbsolutePath();
        this.clock = clock;
        this.mailer = mailer;
        this.locations = new RepairLocations(locationSettings);
        loadUsers(accountSettings);
        if (users.values().stream().noneMatch(Resident.class::isInstance)) {
            throw new IllegalArgumentException("DM_USERS 至少需要一個住民帳號。");
        }
        defaultManager = users.values().stream().filter(DormitoryManager.class::isInstance)
                .map(DormitoryManager.class::cast).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("DM_USERS 至少需要一個管理員帳號。"));
        loadCases();
    }

    private void loadUsers(String accountSettings) {
        for (String line : accountSettings.lines().filter(value -> !value.isBlank()).toList()) {
            String[] fields = line.split("\\|", 5);
            if (fields.length != 5 || blank(fields[2]) || !SmtpRelay.validAddress(fields[3]) || blank(fields[4])) {
                throw new IllegalArgumentException("DM_USERS 每行須填寫 ID|角色|姓名|Email|密碼。");
            }
            long id = Long.parseLong(fields[0]);
            String accountEmail = fields[3].toLowerCase(Locale.ROOT);
            if (id <= 0 || users.containsKey(id) || usersByEmail.containsKey(accountEmail)) {
                throw new IllegalArgumentException("DM_USERS 的正整數 ID 與 Email 必須唯一。");
            }
            byte[] salt = new byte[16];
            RANDOM.nextBytes(salt);
            String hash = Base64.getEncoder().encodeToString(salt) + ":"
                    + Base64.getEncoder().encodeToString(hash(fields[4], salt));
            User user = switch (fields[1]) {
                case "resident" -> new Resident(id, fields[2], accountEmail, hash, this);
                case "manager" -> new DormitoryManager(id, fields[2], accountEmail, hash, this);
                default -> throw new IllegalArgumentException("DM_USERS 的角色須為 resident 或 manager。");
            };
            users.put(id, user);
            usersByEmail.put(accountEmail, user);
        }
    }

    User authenticate(String email, String password) {
        User user = usersByEmail.get(email.strip().toLowerCase(Locale.ROOT));
        if (user == null || password.length() > 1024) {
            return null;
        }
        String[] hashParts = user.passwordHash.split(":", 2);
        Base64.Decoder base64 = Base64.getDecoder();
        return MessageDigest.isEqual(base64.decode(hashParts[1]), hash(password, base64.decode(hashParts[0])))
                ? user : null;
    }

    private static byte[] hash(String password, byte[] salt) {
        PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, 210_000, 256);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } catch (GeneralSecurityException failure) {
            throw new IllegalStateException(failure);
        } finally {
            spec.clearPassword();
        }
    }

    private void loadCases() throws IOException {
        if (Files.notExists(path)) {
            return;
        }
        boolean savedVisibilityChanged = false;
        try (ObjectInputStream in = new ObjectInputStream(Files.newInputStream(path))) {
            in.setObjectInputFilter(ObjectInputFilter.Config.createFilter(
                    "maxdepth=32;maxarray=16777216;RepairCase;EmailNotification;StatusChangeRecord;"
                    + "SupplementaryInformation;RepairStatus;java.base/*;!*"));
            if (!(in.readObject() instanceof List<?> savedCases)) {
                throw new IOException("案件檔案格式無效。");
            }
            for (Object value : savedCases) {
                if (!(value instanceof RepairCase repairCase)) {
                    throw new IOException("案件檔案格式無效。");
                }
                repairCase.attach(this);
                add(repairCase);
                savedVisibilityChanged |= repairCase.validateStoredAssociations();
            }
        } catch (ClassNotFoundException failure) {
            throw new IOException("無法讀取案件檔案。", failure);
        }
        if (savedVisibilityChanged) {
            save();
        }
    }

    void save() {
        ensureAvailable();
        try {
            Files.createDirectories(path.getParent());
            Path pending = Files.createTempFile(path.getParent(), "cases-", ".tmp");
            try {
                try (ObjectOutputStream out = new ObjectOutputStream(Files.newOutputStream(pending))) {
                    out.writeObject(new ArrayList<>(cases.values()));
                }
                Files.move(pending, path, ATOMIC_MOVE, REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(pending);
            }
        } catch (IOException failure) {
            storageFailure = new UncheckedIOException("無法儲存案件。", failure);
            throw storageFailure;
        }
    }

    void ensureAvailable() {
        if (storageFailure != null) {
            throw storageFailure;
        }
    }

    void add(RepairCase repairCase) {
        if (cases.putIfAbsent(repairCase.getCaseId(), repairCase) != null) {
            throw new IllegalArgumentException("案件編號重複。");
        }
        nextCaseId = Math.max(nextCaseId, Math.addExact(repairCase.getCaseId(), 1));
    }

    long nextCaseId() {
        return nextCaseId;
    }

    RepairCase find(Long id) {
        return cases.get(id);
    }

    List<RepairCase> visibleTo(User user) {
        return cases.values().stream().filter(repairCase -> repairCase.validateAccessPermission(user)).toList();
    }

    synchronized void runScheduledWork() {
        ensureAvailable();
        for (RepairCase repairCase : cases.values()) {
            repairCase.retryNotifications();
            repairCase.handleSupplementaryTimeout(now());
        }
    }

    boolean contains(User user) {
        return user != null && users.get(user.userId) == user;
    }

    User user(Long id) {
        return users.get(id);
    }

    DormitoryManager defaultManager() {
        return defaultManager;
    }

    LocalDateTime now() {
        return LocalDateTime.now(clock).withNano(0);
    }

    SmtpRelay mailer() {
        return mailer;
    }

    RepairLocations locations() {
        return locations;
    }

    static boolean blank(String value) {
        return value == null || value.isBlank();
    }
}
