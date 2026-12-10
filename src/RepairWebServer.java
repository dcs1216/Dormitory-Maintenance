import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.net.URLConnection;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;

final class RepairWebServer {
    private static final int REQUEST_LIMIT = 16 * 1024 * 1024;
    private static final long MAX_PHOTO_PIXELS = 50_000_000;
    private static final Duration SESSION_DURATION = Duration.ofHours(8);
    private final CaseStore store;
    private final HttpServer server;
    private final Map<String, Session> sessions = new HashMap<>();

    RepairWebServer(CaseStore store, int port) throws IOException {
        this.store = store;
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);
        server.createContext("/", this::handle);
        server.setExecutor(Executors.newFixedThreadPool(6));
    }

    void start() {
        server.start();
        System.out.println("http://127.0.0.1:" + server.getAddress().getPort() + "/");
    }

    private void handle(HttpExchange exchange) throws IOException {
        try {
            exchange.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
            exchange.getResponseHeaders().set("Content-Security-Policy",
                    "default-src 'none'; style-src 'self'; script-src 'self'; connect-src 'self'; "
                    + "form-action 'self'; base-uri 'none'; frame-ancestors 'none'");
            exchange.getResponseHeaders().set("Cache-Control", "no-store");
            route(exchange);
        } catch (HttpError error) {
            html(exchange, error.status, RepairWebViews.message(error.getMessage()));
        } catch (IllegalArgumentException error) {
            html(exchange, 400, RepairWebViews.message("輸入格式不正確。"));
        } catch (UncheckedIOException error) {
            System.err.println(error.getMessage() + " " + error.getCause());
            html(exchange, 503, RepairWebViews.message("案件資料目前無法儲存或讀取。"));
        } finally {
            exchange.close();
        }
    }

    private void route(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        String method = exchange.getRequestMethod();
        if (!method.equals("GET") && !method.equals("POST")) {
            throw new HttpError(405, "此操作不支援該請求方式。");
        }

        if (method.equals("GET") && path.equals("/form.js")) {
            send(exchange, 200, "text/javascript; charset=utf-8", RepairWebViews.FORM_SCRIPT);
            return;
        }
        if (method.equals("GET") && path.equals("/style.css")) {
            send(exchange, 200, "text/css; charset=utf-8", RepairWebViews.STYLES);
            return;
        }
        if (path.equals("/login")) {
            if (method.equals("GET")) {
                html(exchange, 200, RepairWebViews.login(""));
            } else {
                login(exchange, readForm(exchange));
            }
            return;
        }

        Session session = sessionFor(exchange);
        if (session == null) {
            redirect(exchange, 303, "/login");
            return;
        }
        Map<String, List<String>> data = method.equals("POST") ? readForm(exchange)
                : parse(exchange.getRequestURI().getRawQuery());
        if (method.equals("POST") && !session.csrfToken().equals(value(data, "csrf"))) {
            throw new HttpError(403, "請重新開啟表單後再送出。");
        }
        if (path.equals("/logout")) {
            if (!method.equals("POST")) {
                exchange.getResponseHeaders().set("Allow", "POST");
                throw new HttpError(405, "請使用頁面上的登出按鈕。");
            }
            logout(exchange, session);
            return;
        }

        synchronized (store) {
            store.ensureAvailable();
            if (method.equals("POST")) {
                switch (path) {
                    case "/new" -> submitNew(exchange, session.user(), data);
                    case "/case" -> changeCase(exchange, session, data);
                    default -> throw new HttpError(404, "找不到頁面。");
                }
                return;
            }
            switch (path) {
                case "/", "/accepted" -> showCaseList(exchange, session, path.equals("/accepted"));
                case "/new" -> {
                    requireResident(session.user());
                    html(exchange, 200, RepairWebViews.newCase(session.csrfToken(), store.locations()));
                }
                case "/case" -> showCase(exchange, session, visibleCase(session.user(), data),
                        "accepted".equals(value(data, "from")));
                case "/photo" -> downloadPhoto(exchange, session.user(), visibleCase(session.user(), data), data);
                default -> throw new HttpError(404, "找不到頁面。");
            }
        }
    }

    private void showCaseList(HttpExchange exchange, Session session, boolean acceptedOnly) throws IOException {
        User user = session.user();
        if (acceptedOnly && !(user instanceof DormitoryManager)) {
            throw new HttpError(403, "此帳號無法查看管理員的已受理案件清單。");
        }
        List<RepairCase> cases = store.visibleTo(user);
        if (acceptedOnly) {
            cases = cases.stream().filter(repairCase -> repairCase.getStatus() == RepairStatus.PROCESSING).toList();
        }
        html(exchange, 200, RepairWebViews.caseList(user, cases, session.csrfToken(), acceptedOnly));
    }

    // UC-02
    private void login(HttpExchange exchange, Map<String, List<String>> form) throws IOException {
        User user = store.authenticate(value(form, "email"), value(form, "password"));
        if (user == null) {
            html(exchange, 401, RepairWebViews.login("Email 或密碼不正確。"));
            return;
        }
        String sessionId = UUID.randomUUID().toString();
        synchronized (sessions) {
            Instant now = Instant.now();
            sessions.values().removeIf(session -> !session.expiresAt().isAfter(now));
            sessions.remove(sessionId(exchange));
            sessions.put(sessionId, new Session(user, UUID.randomUUID().toString(), now.plus(SESSION_DURATION)));
        }
        exchange.getResponseHeaders().set("Set-Cookie", "dm_session=" + sessionId
                + "; Path=/; HttpOnly; SameSite=Strict; Max-Age=" + SESSION_DURATION.toSeconds());
        redirect(exchange, 303, "/");
    }

    private void logout(HttpExchange exchange, Session session) throws IOException {
        synchronized (sessions) {
            sessions.remove(sessionId(exchange), session);
        }
        exchange.getResponseHeaders().set("Set-Cookie", "dm_session=; Path=/; HttpOnly; SameSite=Strict; Max-Age=0");
        redirect(exchange, 303, "/login");
    }

    private Session sessionFor(HttpExchange exchange) {
        synchronized (sessions) {
            Session session = sessions.get(sessionId(exchange));
            return session != null && session.expiresAt().isAfter(Instant.now()) ? session : null;
        }
    }

    private static String sessionId(HttpExchange exchange) {
        for (String header : exchange.getRequestHeaders().getOrDefault("Cookie", List.of())) {
            for (String cookie : header.split(";")) {
                if (cookie.strip().startsWith("dm_session=")) {
                    return cookie.strip().substring("dm_session=".length());
                }
            }
        }
        return "";
    }

    private void submitNew(HttpExchange exchange, User user, Map<String, List<String>> form) throws IOException {
        Resident resident = requireResident(user);
        List<String> missing = new ArrayList<>();
        for (String field : List.of("repairItem", "description")) {
            if (CaseStore.blank(value(form, field))) {
                missing.add(field);
            }
        }
        String location = value(form, "location");
        Boolean isPublic = store.locations().publicAt(location);
        if (isPublic == null) {
            missing.add("location");
        }
        if (!missing.isEmpty()) {
            send(exchange, 422, "text/plain; charset=utf-8", String.join("\n", missing));
            return;
        }
        List<byte[]> photos = new ArrayList<>();
        for (String encoded : form.getOrDefault("photos", List.of())) {
            byte[] photo = Base64.getDecoder().decode(encoded);
            if (!isReadablePhoto(photo)) {
                throw new HttpError(415, "照片無法讀取。請選擇有效的影像檔（如 JPEG 或 PNG）。");
            }
            photos.add(photo);
        }
        RepairCase repairCase = resident.submitRepairRequest(location, isPublic,
                value(form, "repairItem"), value(form, "description"), photos);
        redirect(exchange, 201, "/case?id=" + repairCase.getCaseId());
    }

    private static boolean isReadablePhoto(byte[] photo) {
        try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(photo))) {
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) {
                return false;
            }

            var reader = readers.next();
            try {
                reader.setInput(input, true, true);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width <= 0 || height <= 0 || (long) width * height > MAX_PHOTO_PIXELS) {
                    return false;
                }

                // Decode a smaller raster for validation and retain the original attachment.
                int sample = 1 + (Math.max(width, height) - 1) / 2048;
                var parameters = reader.getDefaultReadParam();
                parameters.setSourceSubsampling(sample, sample, 0, 0);
                return reader.read(0, parameters) != null;
            } finally {
                reader.dispose();
            }
        } catch (IOException | RuntimeException invalidPhoto) {
            return false;
        }
    }

    private void showCase(HttpExchange exchange, Session session, RepairCase repairCase,
                          boolean fromAccepted) throws IOException {
        User user = session.user();
        if (user instanceof Resident resident) {
            Map<String, Object> details = resident.viewRepairProgress(repairCase);
            html(exchange, 200, RepairWebViews.caseDetail(repairCase, details, repairCase.reportedBy(resident),
                    false, false, session.csrfToken(), false));
            return;
        }
        DormitoryManager manager = (DormitoryManager) user;
        html(exchange, 200, RepairWebViews.caseDetail(repairCase, manager.reviewRepairRequest(repairCase), true,
                true, repairCase.canHandle(manager), session.csrfToken(),
                fromAccepted && repairCase.getStatus() == RepairStatus.PROCESSING));
    }

    private void changeCase(HttpExchange exchange, Session session, Map<String, List<String>> form) throws IOException {
        User user = session.user();
        RepairCase repairCase = visibleCase(user, form);
        String action = value(form, "action");
        String reason = value(form, "reason").strip();
        boolean result;
        if (user instanceof Resident resident) {
            if (!repairCase.reportedBy(resident)) {
                throw new HttpError(403, "只有案件通報人可以補件或取消。");
            }
            result = switch (action) {
                case "supplement" -> resident.submitSupplementaryInformation(repairCase, value(form, "information"));
                case "cancel" -> resident.cancelRepairCase(repairCase, reason);
                default -> throw new HttpError(403, "此帳號無法執行該操作。");
            };
        } else {
            DormitoryManager manager = (DormitoryManager) user;
            if (!repairCase.getStatus().name().equals(value(form, "reviewedStatus"))) {
                html(exchange, 409, RepairWebViews.staleReview(repairCase.getCaseId(), session.csrfToken()));
                return;
            }
            result = switch (action) {
                case "request" -> manager.requestSupplementaryInformation(repairCase, value(form, "requiredInformation"));
                case "accept" -> manager.reviewCaseDecision(repairCase, true, reason, null);
                case "reject" -> manager.reviewCaseDecision(repairCase, false, reason, null, value(form, "referral"));
                case "duplicate" -> manager.reviewCaseDecision(repairCase, false, reason,
                        positiveId(value(form, "existingCaseId")));
                default -> throw new HttpError(403, "此帳號無法執行該操作。");
            };
        }
        if (!result) {
            html(exchange, 409, RepairWebViews.caseError(repairCase.getCaseId(), session.csrfToken()));
            return;
        }
        redirect(exchange, 303, "/case?id=" + repairCase.getCaseId());
    }

    private static void downloadPhoto(HttpExchange exchange, User user, RepairCase repairCase,
                                      Map<String, List<String>> query) throws IOException {
        if (!(user instanceof DormitoryManager)
                && !(user instanceof Resident resident && repairCase.reportedBy(resident))) {
            throw new HttpError(404, "找不到照片。");
        }
        long number = positiveId(value(query, "index"));
        if (number > Integer.MAX_VALUE) {
            throw new HttpError(404, "找不到照片。");
        }
        int index = (int) number - 1;
        byte[] photo = repairCase.photo(index);
        if (photo == null) {
            throw new HttpError(404, "找不到照片。");
        }
        String type = URLConnection.guessContentTypeFromStream(new ByteArrayInputStream(photo));
        String extension = type != null && type.matches("image/(png|jpeg|gif|bmp|tiff|webp)")
                ? type.substring("image/".length()) : "bin";
        exchange.getResponseHeaders().set("Content-Type", "application/octet-stream");
        exchange.getResponseHeaders().set("Content-Disposition", "attachment; filename=photo-" + number + "." + extension);
        exchange.sendResponseHeaders(200, photo.length);
        exchange.getResponseBody().write(photo);
    }

    private RepairCase visibleCase(User user, Map<String, List<String>> query) {
        RepairCase repairCase = store.find(positiveId(value(query, "id")));
        if (repairCase == null || !repairCase.validateAccessPermission(user)) {
            throw new HttpError(404, "找不到案件。");
        }
        return repairCase;
    }

    private static Resident requireResident(User user) {
        if (user instanceof Resident resident) {
            return resident;
        }
        throw new HttpError(403, "此帳號無法新增報修。");
    }

    private static long positiveId(String raw) {
        long value = Long.parseLong(raw);
        if (value <= 0) {
            throw new IllegalArgumentException();
        }
        return value;
    }

    private static Map<String, List<String>> readForm(HttpExchange exchange) throws IOException {
        String contentType = exchange.getRequestHeaders().getFirst("Content-Type");
        if (contentType == null || !contentType.split(";", 2)[0].strip().equals("application/x-www-form-urlencoded")) {
            throw new HttpError(415, "請使用系統表單送出資料。");
        }
        byte[] bytes = exchange.getRequestBody().readNBytes(REQUEST_LIMIT + 1);
        if (bytes.length > REQUEST_LIMIT) {
            throw new HttpError(413, "表單超出 16 MiB，請縮小照片後再送出。");
        }
        return parse(new String(bytes, StandardCharsets.UTF_8));
    }

    private static Map<String, List<String>> parse(String raw) {
        Map<String, List<String>> values = new HashMap<>();
        if (raw == null || raw.isEmpty()) {
            return values;
        }
        for (String pair : raw.split("&")) {
            String[] parts = pair.split("=", 2);
            String name = URLDecoder.decode(parts[0], StandardCharsets.UTF_8);
            String value = parts.length == 1 ? "" : URLDecoder.decode(parts[1], StandardCharsets.UTF_8);
            values.computeIfAbsent(name, ignored -> new ArrayList<>()).add(value);
        }
        return values;
    }

    private static String value(Map<String, List<String>> form, String key) {
        return form.getOrDefault(key, List.of("")).get(0);
    }

    private static void redirect(HttpExchange exchange, int status, String location) throws IOException {
        exchange.getResponseHeaders().set("Location", location);
        exchange.sendResponseHeaders(status, -1);
    }

    private static void html(HttpExchange exchange, int status, String body) throws IOException {
        send(exchange, status, "text/html; charset=utf-8", body);
    }

    private static void send(HttpExchange exchange, int status, String contentType, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", contentType);
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
    }

    private record Session(User user, String csrfToken, Instant expiresAt) {}

    private static final class HttpError extends RuntimeException {
        private static final long serialVersionUID = 1L;
        final int status;

        HttpError(int status, String message) {
            super(message);
            this.status = status;
        }
    }
}
