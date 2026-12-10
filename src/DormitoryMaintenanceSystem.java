import java.nio.file.Path;
import java.time.Clock;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

public final class DormitoryMaintenanceSystem {
    public static void main(String[] args) throws Exception {
        int httpPort = Integer.parseInt(System.getenv().getOrDefault("DM_PORT", "8080"));
        int smtpPort = Integer.parseInt(System.getenv().getOrDefault("DM_SMTP_PORT", "1025"));
        String smtpFrom = System.getenv().getOrDefault("DM_SMTP_FROM", "repair@example.test");
        Path cases = Path.of(System.getenv().getOrDefault("DM_CASES", "data/repair-cases.bin"));
        CaseStore store = new CaseStore(cases, Clock.systemDefaultZone(), new SmtpRelay(smtpPort, smtpFrom),
                System.getenv().getOrDefault("DM_USERS", ""), System.getenv().getOrDefault("DM_LOCATIONS", ""));

        RepairWebServer server = new RepairWebServer(store, httpPort);
        var scheduler = Executors.newSingleThreadScheduledExecutor();
        scheduler.scheduleWithFixedDelay(() -> {
            try {
                store.runScheduledWork();
            } catch (RuntimeException failure) {
                System.err.println("無法執行案件定期處理：" + failure.getMessage());
            }
        }, 0, 30, TimeUnit.SECONDS);
        server.start();
    }
}
