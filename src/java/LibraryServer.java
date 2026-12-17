/**
 * LibraryServer.java
 *
 * Main entry point. Starts a tiny HTTP server using only the built-in
 * `com.sun.net.httpserver.HttpServer` class (no Spring Boot, no external
 * libraries).
 *
 * Routes:
 *   GET  /                       -> public/index.html
 *   GET  /style.css              -> public/style.css
 *   GET  /app.js                 -> public/app.js
 *   POST /api/register           -> create a student account
 *   POST /api/login              -> log in (returns a session token)
 *   POST /api/logout             -> end the current session
 *   GET  /api/books              -> list / search / filter books
 *   GET  /api/categories         -> list distinct categories
 *   GET  /api/profile            -> current student profile
 *   GET  /api/borrowed           -> current active borrowings
 *   GET  /api/reservations       -> all reservations for the student
 *   GET  /api/history            -> full transaction history
 *   GET  /api/receipts           -> all receipts for the student
 *   GET  /api/receipt?id=...     -> single receipt (must belong to caller)
 *   GET  /api/penalties          -> all penalties for the student
 *   POST /api/borrow              -> borrow a book
 *   POST /api/return             -> submit a return request for librarian inspection
 *   POST /api/staff/confirm-return -> confirm inspected return and record penalties
 *   POST /api/staff/login         -> log in as staff
 *   POST /api/staff/logout        -> end the staff session
 *   GET  /api/staff/overview      -> retrieve staff operational data
 *   POST /api/staff/confirm-lost  -> confirm an overdue book as lost
 *   POST /api/staff/settle-penalty -> confirm a penalty settlement
 *   POST /api/extend             -> extend a borrowing once
 *   POST /api/reserve            -> reserve an available copy or join the waitlist
 *   POST /api/cancel-reservation -> cancel an active reservation
 *   POST /api/borrow-reserved    -> convert an active reservation into a borrowing
 *
 * Requests use form fields and responses use JSON. Persistent records use UTF-8 CSV.
 *
 * NOTE on authentication: the simple in-memory token returned by /api/login
 * is NOT a secure authentication system.  Any client that knows a Student
 * ID can log in.  See the README for the full list of limitations and why
 * this is acceptable for a college demonstration.
 *
 * Run:
 *   javac -d out src\java\*.java
 *   java -cp out LibraryServer
 * Then open http://localhost:2350 in a browser.
 */
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ConcurrentHashMap;
import java.util.UUID;
import java.util.function.BiConsumer;

public class LibraryServer {

    private static final int PORT = 2350;
    private static final String PUBLIC_DIR = "src/web";

    private static final FileStorage storage = new FileStorage();
    private static LibraryService service;
    private static final Map<String, String> staffSessions = new ConcurrentHashMap<>();

    public static void main(String[] args) throws Exception {
        try {
            service = new LibraryService(storage);
        } catch (java.io.UncheckedIOException ex) {
            System.err.println(ex.getMessage());
            return;
        }
        HttpServer server = HttpServer.create(new InetSocketAddress(PORT), 0);

        // API endpoints
        server.createContext("/api/register",           wrap(LibraryServer::handleRegister));
        server.createContext("/api/login",              wrap(LibraryServer::handleLogin));
        server.createContext("/api/staff/login",        wrap(LibraryServer::handleStaffLogin));
        server.createContext("/api/staff/logout",       wrap(LibraryServer::handleStaffLogout));
        server.createContext("/api/staff/overview",     wrap(LibraryServer::handleStaffOverview));
        server.createContext("/api/staff/confirm-lost", wrap(LibraryServer::handleStaffConfirmLost));
        server.createContext("/api/staff/confirm-return", wrap(LibraryServer::handleStaffConfirmReturn));
        server.createContext("/api/staff/settle-penalty", wrap(LibraryServer::handleStaffSettlePenalty));
        server.createContext("/api/logout",            wrap(LibraryServer::handleLogout));
        server.createContext("/api/books",             wrap(LibraryServer::handleBooks));
        server.createContext("/api/categories",       wrap(LibraryServer::handleCategories));
        server.createContext("/api/profile",           wrap(LibraryServer::handleProfile));
        server.createContext("/api/borrowed",          wrap(LibraryServer::handleBorrowed));
        server.createContext("/api/reservations",      wrap(LibraryServer::handleReservations));
        server.createContext("/api/history",           wrap(LibraryServer::handleHistory));
        server.createContext("/api/receipts",          wrap(LibraryServer::handleReceipts));
        server.createContext("/api/receipt",           wrap(LibraryServer::handleReceipt));
        server.createContext("/api/penalties",         wrap(LibraryServer::handlePenalties));
        server.createContext("/api/borrow",            wrap(LibraryServer::handleBorrow));
        server.createContext("/api/return",            wrap(LibraryServer::handleReturn));
        server.createContext("/api/extend",            wrap(LibraryServer::handleExtend));
        server.createContext("/api/reserve",           wrap(LibraryServer::handleReserve));
        server.createContext("/api/cancel-reservation",wrap(LibraryServer::handleCancelReservation));
        server.createContext("/api/borrow-reserved",   wrap(LibraryServer::handleBorrowReserved));

        // Static files
        server.createContext("/", new StaticHandler());

        server.setExecutor(Executors.newFixedThreadPool(8));
        server.start();

        System.out.println("===========================================================");
        System.out.println("  Online Library System");
        System.out.println("  Server running at http://localhost:" + PORT);
        System.out.println("  Press Ctrl+C in this window to stop the server.");
        System.out.println("===========================================================");
    }

    // ---------------------------------------------------------------------
    //  Small handler wrapper - frees each handler from try/catch boilerplate
    // ---------------------------------------------------------------------
    private static HttpHandler wrap(ApiHandler h) {
        return ex -> {
            try {
                if ("OPTIONS".equalsIgnoreCase(ex.getRequestMethod())) {
                    addCorsHeaders(ex);
                    ex.sendResponseHeaders(204, -1);
                    return;
                }
                h.handle(ex);
            } catch (Exception e) {
                sendJson(ex, 500, jsonError("Internal server error: " + e.getMessage()));
            } finally {
                ex.close();
            }
        };
    }

    @FunctionalInterface
    private interface ApiHandler {
        void handle(HttpExchange ex) throws IOException;
    }

    // =====================================================================
    //  API handlers
    // =====================================================================

    // ---- registration ----------------------------------------------------
    private static void handleRegister(HttpExchange ex) throws IOException {
        if (!"POST".equalsIgnoreCase(ex.getRequestMethod())) {
            sendJson(ex, 405, jsonError("Use POST."));
            return;
        }
        Map<String, String> body = parseFormBody(readBody(ex));
        boolean agreed = "true".equalsIgnoreCase(body.get("agreeTerms"))
                || "on".equalsIgnoreCase(body.get("agreeTerms"))
                || "1".equals(body.get("agreeTerms"));
        Map<String, Object> res = service.registerStudent(
                body.get("studentId"), body.get("fullName"),
                body.get("phone"), agreed);
        sendJson(ex, res.containsKey("success") && (boolean) res.get("success") ? 200 : 400,
                JsonUtil.toJson(res));
    }

    // ---- login -----------------------------------------------------------
    private static void handleLogin(HttpExchange ex) throws IOException {
        if (!"POST".equalsIgnoreCase(ex.getRequestMethod())) {
            sendJson(ex, 405, jsonError("Use POST."));
            return;
        }
        Map<String, String> body = parseFormBody(readBody(ex));
        Map<String, Object> res = service.loginStudent(body.get("studentId"));
        sendJson(ex, res.containsKey("success") && (boolean) res.get("success") ? 200 : 400,
                JsonUtil.toJson(res));
    }

    private static void handleStaffLogin(HttpExchange ex) throws IOException {
        if (!"POST".equalsIgnoreCase(ex.getRequestMethod())) {
            sendJson(ex, 405, jsonError("Use POST."));
            return;
        }
        String configuredUser = System.getenv("OLS_STAFF_USERNAME");
        String configuredPassword = System.getenv("OLS_STAFF_PASSWORD");
        if (configuredUser == null || configuredUser.isBlank()
                || configuredPassword == null || configuredPassword.isBlank()) {
            sendJson(ex, 503, jsonError("Librarian sign-in is not configured on this server."));
            return;
        }
        Map<String, String> body = parseFormBody(readBody(ex));
        if (!constantTimeEquals(configuredUser, body.get("username"))
                || !constantTimeEquals(configuredPassword, body.get("password"))) {
            sendJson(ex, 401, jsonError("Invalid librarian username or password."));
            return;
        }
        String token = UUID.randomUUID().toString();
        staffSessions.put(token, configuredUser);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", true);
        result.put("token", token);
        result.put("staffName", configuredUser);
        sendJson(ex, 200, JsonUtil.toJson(result));
    }

    private static void handleStaffLogout(HttpExchange ex) throws IOException {
        if (!"POST".equalsIgnoreCase(ex.getRequestMethod())) {
            sendJson(ex, 405, jsonError("Use POST."));
            return;
        }
        String token = tokenFrom(ex);
        if (token != null) staffSessions.remove(token);
        sendJson(ex, 200, "{\"success\":true}");
    }

    private static void handleStaffOverview(HttpExchange ex) throws IOException {
        if (!"GET".equalsIgnoreCase(ex.getRequestMethod())) {
            sendJson(ex, 405, jsonError("Use GET."));
            return;
        }
        String token = tokenFrom(ex);
        if (token == null || !staffSessions.containsKey(token)) {
            sendJson(ex, 401, jsonError("Librarian sign-in is required to view this page."));
            return;
        }
        sendJson(ex, 200, JsonUtil.toJson(service.getStaffOverview()));
    }

    private static void handleStaffConfirmLost(HttpExchange ex) throws IOException {
        if (!"POST".equalsIgnoreCase(ex.getRequestMethod())) { sendJson(ex, 405, jsonError("Use POST.")); return; }
        if (!requireStaff(ex)) return;
        Map<String, String> body = parseFormBody(readBody(ex));
        Map<String, Object> res = service.confirmLost(body.get("recordId"), staffSessions.get(tokenFrom(ex)));
        sendJson(ex, Boolean.TRUE.equals(res.get("success")) ? 200 : 400, JsonUtil.toJson(res));
    }

    private static void handleStaffConfirmReturn(HttpExchange ex) throws IOException {
        if (!"POST".equalsIgnoreCase(ex.getRequestMethod())) { sendJson(ex, 405, jsonError("Use POST.")); return; }
        if (!requireStaff(ex)) return;
        Map<String, String> body = parseFormBody(readBody(ex));
        String recordId = body.getOrDefault("recordId", "");
        if (recordId.isBlank()) { sendJson(ex, 400, jsonError("Missing recordId.")); return; }
        Map<String, Object> res = service.confirmReturn(recordId, body.getOrDefault("damageCategory", "none"),
                body.get("otherPenalty"), body.get("reason"), staffSessions.get(tokenFrom(ex)));
        sendJson(ex, Boolean.TRUE.equals(res.get("success")) ? 200 : 400, JsonUtil.toJson(res));
    }

    private static void handleStaffSettlePenalty(HttpExchange ex) throws IOException {
        if (!"POST".equalsIgnoreCase(ex.getRequestMethod())) { sendJson(ex, 405, jsonError("Use POST.")); return; }
        if (!requireStaff(ex)) return;
        Map<String, String> body = parseFormBody(readBody(ex));
        Map<String, Object> res = service.confirmPenaltySettlement(body.get("type"), body.get("relatedId"), staffSessions.get(tokenFrom(ex)));
        sendJson(ex, Boolean.TRUE.equals(res.get("success")) ? 200 : 400, JsonUtil.toJson(res));
    }

    private static boolean requireStaff(HttpExchange ex) throws IOException {
        String token = tokenFrom(ex);
        if (token != null && staffSessions.containsKey(token)) return true;
        sendJson(ex, 401, jsonError("Librarian sign-in is required."));
        return false;
    }

    private static boolean constantTimeEquals(String expected, String actual) {
        if (expected == null || actual == null) return false;
        return java.security.MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8), actual.getBytes(StandardCharsets.UTF_8));
    }

    // ---- logout ----------------------------------------------------------
    private static void handleLogout(HttpExchange ex) throws IOException {
        if (!"POST".equalsIgnoreCase(ex.getRequestMethod())) {
            sendJson(ex, 405, jsonError("Use POST."));
            return;
        }
        String token = tokenFrom(ex);
        service.destroySession(token);
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("success", true);
        res.put("message", "Signed out.");
        sendJson(ex, 200, JsonUtil.toJson(res));
    }

    // ---- books -----------------------------------------------------------
    private static void handleBooks(HttpExchange ex) throws IOException {
        if (!"GET".equalsIgnoreCase(ex.getRequestMethod())) {
            sendJson(ex, 405, jsonError("Use GET."));
            return;
        }
        Map<String, String> q = parseQuery(ex.getRequestURI().getRawQuery());
        var books = service.listBooks(q.get("search"), q.get("category"));
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("success", true);
        res.put("count", books.size());
        res.put("books", books);
        sendJson(ex, 200, JsonUtil.toJson(res));
    }

    private static void handleCategories(HttpExchange ex) throws IOException {
        if (!"GET".equalsIgnoreCase(ex.getRequestMethod())) {
            sendJson(ex, 405, jsonError("Use GET."));
            return;
        }
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("success", true);
        res.put("categories", service.listCategories());
        sendJson(ex, 200, JsonUtil.toJson(res));
    }

    // ---- profile / student-scoped reads ---------------------------------
    private static void handleProfile(HttpExchange ex) throws IOException {
        String sid = requireStudent(ex);
        if (sid == null) return;
        sendJson(ex, 200, JsonUtil.toJson(service.getProfile(sid)));
    }

    private static void handleBorrowed(HttpExchange ex) throws IOException {
        String sid = requireStudent(ex);
        if (sid == null) return;
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("success", true);
        res.put("borrowed", service.getBorrowedBooks(sid));
        sendJson(ex, 200, JsonUtil.toJson(res));
    }

    private static void handleReservations(HttpExchange ex) throws IOException {
        String sid = requireStudent(ex);
        if (sid == null) return;
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("success", true);
        res.put("reservations", service.getReservations(sid));
        sendJson(ex, 200, JsonUtil.toJson(res));
    }

    private static void handleHistory(HttpExchange ex) throws IOException {
        String sid = requireStudent(ex);
        if (sid == null) return;
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("success", true);
        res.put("history", service.getTransactionHistory(sid));
        sendJson(ex, 200, JsonUtil.toJson(res));
    }

    private static void handleReceipts(HttpExchange ex) throws IOException {
        String sid = requireStudent(ex);
        if (sid == null) return;
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("success", true);
        res.put("receipts", service.getReceipts(sid));
        sendJson(ex, 200, JsonUtil.toJson(res));
    }

    private static void handleReceipt(HttpExchange ex) throws IOException {
        String sid = requireStudent(ex);
        if (sid == null) return;
        Map<String, String> q = parseQuery(ex.getRequestURI().getRawQuery());
        String receiptNo = q.get("id");
        if (receiptNo == null || receiptNo.isEmpty()) {
            sendJson(ex, 400, jsonError("Missing receipt id."));
            return;
        }
        Map<String, Object> res = service.getReceipt(sid, receiptNo);
        sendJson(ex, res.containsKey("success") && (boolean) res.get("success") ? 200 : 404,
                JsonUtil.toJson(res));
    }

    private static void handlePenalties(HttpExchange ex) throws IOException {
        String sid = requireStudent(ex);
        if (sid == null) return;
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("success", true);
        res.put("penalties", service.getPenalties(sid));
        sendJson(ex, 200, JsonUtil.toJson(res));
    }

    // ---- mutations ------------------------------------------------------
    private static void handleBorrow(HttpExchange ex) throws IOException {
        String sid = requireStudent(ex);
        if (sid == null) return;
        Map<String, String> body = parseFormBody(readBody(ex));
        String bookId = body.get("bookId");
        if (bookId == null || bookId.isEmpty()) {
            sendJson(ex, 400, jsonError("Missing bookId."));
            return;
        }
        Map<String, Object> res = service.borrowBook(sid, bookId);
        sendJson(ex, res.containsKey("success") && (boolean) res.get("success") ? 200 : 400,
                JsonUtil.toJson(res));
    }

    private static void handleReturn(HttpExchange ex) throws IOException {
        String sid = requireStudent(ex);
        if (sid == null) return;
        Map<String, String> body = parseFormBody(readBody(ex));
        String recordId = body.get("recordId");
        if (recordId == null || recordId.isEmpty()) {
            sendJson(ex, 400, jsonError("Missing recordId."));
            return;
        }
        Map<String, Object> res = service.requestReturn(sid, recordId);
        sendJson(ex, res.containsKey("success") && (boolean) res.get("success") ? 200 : 400,
                JsonUtil.toJson(res));
    }

    private static void handleExtend(HttpExchange ex) throws IOException {
        String sid = requireStudent(ex);
        if (sid == null) return;
        Map<String, String> body = parseFormBody(readBody(ex));
        String recordId = body.get("recordId");
        if (recordId == null || recordId.isEmpty()) {
            sendJson(ex, 400, jsonError("Missing recordId."));
            return;
        }
        Map<String, Object> res = service.extendBorrowing(sid, recordId);
        sendJson(ex, res.containsKey("success") && (boolean) res.get("success") ? 200 : 400,
                JsonUtil.toJson(res));
    }

    private static void handleReserve(HttpExchange ex) throws IOException {
        String sid = requireStudent(ex);
        if (sid == null) return;
        Map<String, String> body = parseFormBody(readBody(ex));
        String bookId = body.get("bookId");
        if (bookId == null || bookId.isEmpty()) {
            sendJson(ex, 400, jsonError("Missing bookId."));
            return;
        }
        Map<String, Object> res = service.createReservation(sid, bookId);
        sendJson(ex, res.containsKey("success") && (boolean) res.get("success") ? 200 : 400,
                JsonUtil.toJson(res));
    }

    private static void handleCancelReservation(HttpExchange ex) throws IOException {
        String sid = requireStudent(ex);
        if (sid == null) return;
        Map<String, String> body = parseFormBody(readBody(ex));
        String reservationId = body.get("reservationId");
        if (reservationId == null || reservationId.isEmpty()) {
            sendJson(ex, 400, jsonError("Missing reservationId."));
            return;
        }
        Map<String, Object> res = service.cancelReservation(sid, reservationId);
        sendJson(ex, res.containsKey("success") && (boolean) res.get("success") ? 200 : 400,
                JsonUtil.toJson(res));
    }

    private static void handleBorrowReserved(HttpExchange ex) throws IOException {
        String sid = requireStudent(ex);
        if (sid == null) return;
        Map<String, String> body = parseFormBody(readBody(ex));
        String reservationId = body.get("reservationId");
        if (reservationId == null || reservationId.isEmpty()) {
            sendJson(ex, 400, jsonError("Missing reservationId."));
            return;
        }
        Map<String, Object> res = service.borrowReservedBook(sid, reservationId);
        sendJson(ex, res.containsKey("success") && (boolean) res.get("success") ? 200 : 400,
                JsonUtil.toJson(res));
    }

    // =====================================================================
    //  Helpers
    // =====================================================================

    /** Returns the authenticated student id, or sends a 401 and returns null. */
    private static String requireStudent(HttpExchange ex) throws IOException {
        String token = tokenFrom(ex);
        String sid = service.studentIdForToken(token);
        if (sid == null) {
            sendJson(ex, 401, jsonError("You must be logged in to perform this action."));
            return null;
        }
        return sid;
    }

    private static String tokenFrom(HttpExchange ex) {
        // 1. Authorization: Bearer <token>
        String auth = ex.getRequestHeaders().getFirst("Authorization");
        if (auth != null && auth.startsWith("Bearer ")) {
            return auth.substring(7).trim();
        }
        // 2. X-Session-Token header
        String t = ex.getRequestHeaders().getFirst("X-Session-Token");
        if (t != null && !t.isEmpty()) return t.trim();
        // 3. ?token=... query parameter (handy for GET requests)
        Map<String, String> q = parseQuery(ex.getRequestURI().getRawQuery());
        if (q.get("token") != null && !q.get("token").isEmpty()) return q.get("token");
        return null;
    }

    private static String readBody(HttpExchange ex) throws IOException {
        try (InputStream is = ex.getRequestBody();
             ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = is.read(buf)) != -1) baos.write(buf, 0, n);
            return new String(baos.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    /** Parses ampersand-separated, URL-encoded key=value pairs from a request body. */
    private static Map<String, String> parseFormBody(String body) {
        Map<String, String> map = new HashMap<>();
        if (body == null || body.isEmpty()) return map;
        // This is form parsing only; JSON request bodies are not decoded here.
        for (String pair : body.split("&")) {
            int eq = pair.indexOf('=');
            if (eq < 0) continue;
            String k = urlDecode(pair.substring(0, eq));
            String v = urlDecode(pair.substring(eq + 1));
            map.put(k, v);
        }
        return map;
    }

    private static Map<String, String> parseQuery(String query) {
        Map<String, String> map = new HashMap<>();
        if (query == null || query.isEmpty()) return map;
        for (String pair : query.split("&")) {
            int eq = pair.indexOf('=');
            if (eq < 0) {
                map.put(urlDecode(pair), "");
            } else {
                map.put(urlDecode(pair.substring(0, eq)),
                        urlDecode(pair.substring(eq + 1)));
            }
        }
        return map;
    }

    private static String urlDecode(String s) {
        if (s == null) return "";
        try {
            return java.net.URLDecoder.decode(s, StandardCharsets.UTF_8);
        } catch (Exception e) {
            return s;
        }
    }

    private static void sendJson(HttpExchange ex, int status, String body) throws IOException {
        byte[] data = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().add("Content-Type", "application/json; charset=UTF-8");
        addCorsHeaders(ex);
        ex.sendResponseHeaders(status, data.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(data);
        }
    }

    private static void addCorsHeaders(HttpExchange ex) {
        ex.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
        ex.getResponseHeaders().set("Access-Control-Allow-Headers",
                "Content-Type, Authorization, X-Session-Token");
        ex.getResponseHeaders().set("Access-Control-Allow-Methods", "GET, POST, OPTIONS");
    }

    private static String jsonError(String msg) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("success", false);
        m.put("message", msg);
        return JsonUtil.toJson(m);
    }

    // =====================================================================
    //  Static file handler
    // =====================================================================
    static class StaticHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange ex) throws IOException {
            String path = ex.getRequestURI().getPath();
            if (path.equals("/") || path.isEmpty()) path = "/index.html";

            // Never allow path traversal
            if (path.contains("..") || path.contains("\\")) {
                sendJson(ex, 400, jsonError("Bad request."));
                return;
            }

            // Handle CORS preflight quickly
            if ("OPTIONS".equalsIgnoreCase(ex.getRequestMethod())) {
                ex.getResponseHeaders().add("Access-Control-Allow-Origin", "*");
                ex.getResponseHeaders().add("Access-Control-Allow-Headers", "Content-Type, Authorization, X-Session-Token");
                ex.getResponseHeaders().add("Access-Control-Allow-Methods", "GET, POST, OPTIONS");
                ex.sendResponseHeaders(204, -1);
                return;
            }

            Path publicRoot = findPublicRoot();
            String relativePath = path.startsWith("/") ? path.substring(1) : path;
            Path file = publicRoot.resolve(relativePath).normalize();
            if (!file.startsWith(publicRoot)) {
                sendJson(ex, 400, jsonError("Bad request."));
                return;
            }
            if (!Files.exists(file) || Files.isDirectory(file)) {
                byte[] notFound = "404 Not Found".getBytes(StandardCharsets.UTF_8);
                ex.getResponseHeaders().add("Content-Type", "text/plain; charset=UTF-8");
                ex.sendResponseHeaders(404, notFound.length);
                try (OutputStream os = ex.getResponseBody()) { os.write(notFound); }
                return;
            }
            byte[] data = Files.readAllBytes(file);
            String mime = guessMime(path);
            ex.getResponseHeaders().add("Content-Type", mime);
            ex.sendResponseHeaders(200, data.length);
            try (OutputStream os = ex.getResponseBody()) {
                os.write(data);
            }
        }

        private Path findPublicRoot() throws IOException {
            Path workingDirectory = Paths.get("").toAbsolutePath().normalize();
            for (Path directory = workingDirectory; directory != null; directory = directory.getParent()) {
                Path direct = directory.resolve(PUBLIC_DIR).normalize();
                if (Files.isRegularFile(direct.resolve("index.html"))) {
                    return direct;
                }

                // IDEs often launch a project from its parent workspace folder.
                try (DirectoryStream<Path> children = Files.newDirectoryStream(directory)) {
                    for (Path child : children) {
                        if (!Files.isDirectory(child)) continue;
                        Path nested = child.resolve(PUBLIC_DIR).normalize();
                        if (Files.isRegularFile(nested.resolve("index.html"))) {
                            return nested;
                        }
                    }
                } catch (java.nio.file.AccessDeniedException ignored) {
                    // Keep checking parent folders when a system folder is restricted.
                }
            }
            throw new IOException("Cannot find src/web/index.html. Run the server from the project folder.");
        }

        private String guessMime(String path) {
            String lower = path.toLowerCase();
            if (lower.endsWith(".html") || lower.endsWith(".htm")) return "text/html; charset=UTF-8";
            if (lower.endsWith(".css"))  return "text/css; charset=UTF-8";
            if (lower.endsWith(".js"))   return "application/javascript; charset=UTF-8";
            if (lower.endsWith(".png"))  return "image/png";
            if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) return "image/jpeg";
            if (lower.endsWith(".svg"))  return "image/svg+xml";
            if (lower.endsWith(".ico"))  return "image/x-icon";
            return "application/octet-stream";
        }
    }

    // =====================================================================
    //  Minimal JSON encoder (no external library)
    // =====================================================================
    static class JsonUtil {
        static String toJson(Object o) {
            StringBuilder sb = new StringBuilder();
            write(sb, o);
            return sb.toString();
        }

        // HTTP payloads carry ordinary Java collections and scalar values.
        private static final List<ValueWriter<?>> WRITERS = List.of(
                new ValueWriter<>(String.class, (sb, value) -> sb.append(quote(value))),
                new ValueWriter<>(Boolean.class, StringBuilder::append),
                new ValueWriter<>(Number.class, StringBuilder::append),
                new ValueWriter<>(Map.class, JsonUtil::writeObject),
                new ValueWriter<>(Iterable.class, JsonUtil::writeArray),
                new ValueWriter<>(Object.class, (sb, value) -> sb.append(quote(value.toString()))));

        private static void write(StringBuilder sb, Object value) {
            if (value == null) {
                sb.append("null");
                return;
            }
            for (ValueWriter<?> writer : WRITERS) {
                if (writer.writeIfSupported(sb, value)) return;
            }
        }

        private static final class ValueWriter<T> {
            private final Class<T> valueType;
            private final BiConsumer<StringBuilder, T> encode;

            ValueWriter(Class<T> valueType, BiConsumer<StringBuilder, T> encode) {
                this.valueType = valueType;
                this.encode = encode;
            }

            boolean writeIfSupported(StringBuilder sb, Object value) {
                if (!valueType.isInstance(value)) return false;
                encode.accept(sb, valueType.cast(value));
                return true;
            }
        }

        private static void writeObject(StringBuilder sb, Map<?, ?> values) {
            sb.append('{');
            String separator = "";
            for (Map.Entry<?, ?> entry : values.entrySet()) {
                sb.append(separator).append(quote((String) entry.getKey())).append(':');
                write(sb, entry.getValue());
                separator = ",";
            }
            sb.append('}');
        }

        private static void writeArray(StringBuilder sb, Iterable<?> values) {
            sb.append('[');
            String separator = "";
            for (Object value : values) {
                sb.append(separator);
                write(sb, value);
                separator = ",";
            }
            sb.append(']');
        }

        private static String quote(String s) {
            if (s == null) return "null";
            StringBuilder sb = new StringBuilder(s.length() + 2);
            sb.append('"');
            for (int i = 0; i < s.length(); i++) {
                char c = s.charAt(i);
                switch (c) {
                    case '"':  sb.append("\\\""); break;
                    case '\\': sb.append("\\\\"); break;
                    case '\b': sb.append("\\b"); break;
                    case '\f': sb.append("\\f"); break;
                    case '\n': sb.append("\\n"); break;
                    case '\r': sb.append("\\r"); break;
                    case '\t': sb.append("\\t"); break;
                    default:
                        if (c < 0x20) {
                            sb.append(String.format("\\u%04x", (int) c));
                        } else {
                            sb.append(c);
                        }
                }
            }
            sb.append('"');
            return sb.toString();
        }
    }
}
