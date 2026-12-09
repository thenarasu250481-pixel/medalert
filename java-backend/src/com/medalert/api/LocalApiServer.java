package com.medalert.api;

import com.medalert.model.Medicine;
import com.medalert.model.Reminder;
import com.medalert.rmi.MedAlertService;
import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;

/**
 * Localhost-only HTTP API Bridge & Fallback Static Server.
 * Bridges browser requests to the Java RMI MedAlertService on 127.0.0.1.
 */
public class LocalApiServer {
    private final int httpPort;
    private final int rmiPort;
    private final String authToken;
    private final Path frontendDir;
    private HttpServer server;

    public LocalApiServer(int httpPort, int rmiPort, Path frontendDir) {
        this.httpPort = httpPort;
        this.rmiPort = rmiPort;
        this.frontendDir = frontendDir;
        this.authToken = System.getenv().getOrDefault("MEDALERT_API_TOKEN",
                UUID.randomUUID().toString().replace("-", "").substring(0, 16));
    }

    public String getAuthToken() {
        return authToken;
    }

    public void start() throws IOException {
        InetSocketAddress addr = new InetSocketAddress(InetAddress.getLoopbackAddress(), httpPort);
        server = HttpServer.create(addr, 0);
        server.setExecutor(Executors.newFixedThreadPool(4));

        server.createContext("/api/status", ex -> handleApi(ex, this::handleStatus));
        server.createContext("/api/token", ex -> handleApi(ex, this::handleToken));
        server.createContext("/api/medicines", ex -> handleApi(ex, this::handleMedicines));
        server.createContext("/api/reminders", ex -> handleApi(ex, this::handleReminders));
        server.createContext("/api/reminders/confirm", ex -> handleApi(ex, this::handleConfirmReminder));
        server.createContext("/api/hardware/ports", ex -> handleApi(ex, this::handlePorts));
        server.createContext("/api/hardware/connect", ex -> handleApi(ex, this::handleHwConnect));
        server.createContext("/api/hardware/disconnect", ex -> handleApi(ex, this::handleHwDisconnect));
        server.createContext("/api/hardware/command", ex -> handleApi(ex, this::handleHwCommand));
        server.createContext("/api/ai/insights", ex -> handleApi(ex, this::handleAiInsights));
        server.createContext("/api/ai/train", ex -> handleApi(ex, this::handleAiTrain));
        server.createContext("/api/history", ex -> handleApi(ex, this::handleHistory));
        server.createContext("/", this::handleStatic);

        server.start();
    }

    public void stop() {
        if (server != null) server.stop(0);
    }

    private MedAlertService lookupRmi() throws Exception {
        Registry reg = LocateRegistry.getRegistry("127.0.0.1", rmiPort);
        return (MedAlertService) reg.lookup("MedAlertService");
    }

    @FunctionalInterface
    interface ApiHandler {
        void handle(HttpExchange ex) throws Exception;
    }

    private void handleApi(HttpExchange ex, ApiHandler handler) throws IOException {
        String origin = ex.getRequestHeaders().getFirst("Origin");
        if (!isAllowedOrigin(origin)) {
            sendJson(ex, 403, "{\"error\":\"Forbidden origin\"}");
            return;
        }
        Headers resp = ex.getResponseHeaders();
        if (origin != null) {
            resp.set("Access-Control-Allow-Origin", origin);
        } else {
            resp.set("Access-Control-Allow-Origin", "http://127.0.0.1:" + httpPort);
        }
        resp.set("Access-Control-Allow-Methods", "GET, POST, DELETE, OPTIONS");
        resp.set("Access-Control-Allow-Headers", "Content-Type, X-MedAlert-Token");
        resp.set("Vary", "Origin");

        if ("OPTIONS".equalsIgnoreCase(ex.getRequestMethod())) {
            ex.sendResponseHeaders(204, -1);
            return;
        }

        // Require auth token on mutating endpoints
        String path = ex.getRequestURI().getPath();
        if (!"GET".equalsIgnoreCase(ex.getRequestMethod()) && !"/api/token".equals(path)) {
            String supplied = ex.getRequestHeaders().getFirst("X-MedAlert-Token");
            if (supplied == null || !supplied.equals(authToken)) {
                sendJson(ex, 401, "{\"error\":\"Missing or invalid X-MedAlert-Token\"}");
                return;
            }
        }

        try {
            handler.handle(ex);
        } catch (Exception e) {
            sendJson(ex, 500, "{\"error\":" + jsonStr(e.getMessage()) + "}");
        }
    }

    private boolean isAllowedOrigin(String origin) {
        if (origin == null || origin.isBlank()) return true; // Local non-browser or same-origin
        return origin.startsWith("http://localhost:")
                || origin.startsWith("http://127.0.0.1:")
                || origin.endsWith(".github.io");
    }

    private void handleToken(HttpExchange ex) throws IOException {
        sendJson(ex, 200, "{\"token\":" + jsonStr(authToken) + ",\"rmiPort\":" + rmiPort + "}");
    }

    private void handleStatus(HttpExchange ex) throws Exception {
        Map<String, Object> status = lookupRmi().getSystemStatus();
        sendJson(ex, 200, toJson(status));
    }

    private void handleMedicines(HttpExchange ex) throws Exception {
        MedAlertService svc = lookupRmi();
        String method = ex.getRequestMethod();
        if ("GET".equalsIgnoreCase(method)) {
            List<Medicine> meds = svc.getMedicines();
            StringBuilder sb = new StringBuilder("[");
            for (int i = 0; i < meds.size(); i++) {
                if (i > 0) sb.append(",");
                Medicine m = meds.get(i);
                sb.append("{\"medicineId\":").append(m.getMedicineId())
                  .append(",\"patientId\":").append(m.getPatientId())
                  .append(",\"medicineName\":").append(jsonStr(m.getMedicineName()))
                  .append(",\"dosage\":").append(jsonStr(m.getDosage()))
                  .append(",\"scheduleTime\":").append(jsonStr(m.getScheduleTime().toString()))
                  .append(",\"frequency\":").append(jsonStr(m.getFrequency()))
                  .append(",\"instructions\":").append(jsonStr(m.getInstructions()))
                  .append("}");
            }
            sb.append("]");
            sendJson(ex, 200, sb.toString());
        } else if ("POST".equalsIgnoreCase(method)) {
            String body = readBody(ex);
            String name = extractJsonField(body, "medicineName");
            String dosage = extractJsonField(body, "dosage");
            String timeStr = extractJsonField(body, "scheduleTime");
            String freq = extractJsonField(body, "frequency");
            String inst = extractJsonField(body, "instructions");
            Medicine m = new Medicine(0, 1,
                    name != null ? name : "Medicine",
                    dosage != null ? dosage : "1 tablet",
                    LocalTime.parse(timeStr != null && !timeStr.isBlank() ? timeStr : "09:00"),
                    freq != null && !freq.isBlank() ? freq : "DAILY",
                    inst != null ? inst : "", true);
            Medicine saved = svc.addMedicine(m);
            sendJson(ex, 201, "{\"medicineId\":" + saved.getMedicineId() + ",\"status\":\"CREATED\"}");
        } else if ("DELETE".equalsIgnoreCase(method)) {
            String query = ex.getRequestURI().getQuery();
            int id = Integer.parseInt(extractQueryParam(query, "id", "0"));
            boolean ok = svc.deleteMedicine(id);
            sendJson(ex, ok ? 200 : 404, "{\"deleted\":" + ok + "}");
        } else {
            sendJson(ex, 405, "{\"error\":\"Method not allowed\"}");
        }
    }

    private void handleReminders(HttpExchange ex) throws Exception {
        MedAlertService svc = lookupRmi();
        if ("GET".equalsIgnoreCase(ex.getRequestMethod())) {
            List<Reminder> list = svc.getUpcomingReminders();
            StringBuilder sb = new StringBuilder("[");
            for (int i = 0; i < list.size(); i++) {
                if (i > 0) sb.append(",");
                Reminder r = list.get(i);
                sb.append("{\"reminderId\":").append(r.getReminderId())
                  .append(",\"medicineId\":").append(r.getMedicineId())
                  .append(",\"medicineName\":").append(jsonStr(r.getMedicineName()))
                  .append(",\"scheduledAt\":").append(jsonStr(r.getScheduledAt().toString()))
                  .append(",\"status\":").append(jsonStr(r.getStatus().name()))
                  .append(",\"aiRecommended\":").append(r.isAiRecommended())
                  .append(",\"hardwareAck\":").append(jsonStr(r.getHardwareAck()))
                  .append("}");
            }
            sb.append("]");
            sendJson(ex, 200, sb.toString());
        } else if ("POST".equalsIgnoreCase(ex.getRequestMethod())) {
            String body = readBody(ex);
            int medId = Integer.parseInt(extractJsonField(body, "medicineId"));
            String iso = extractJsonField(body, "scheduledAt");
            boolean aiRec = "true".equalsIgnoreCase(extractJsonField(body, "aiRecommended"));
            Reminder r = svc.scheduleReminder(medId, iso, aiRec);
            sendJson(ex, 201, "{\"reminderId\":" + r.getReminderId() + "}");
        } else {
            sendJson(ex, 405, "{\"error\":\"Method not allowed\"}");
        }
    }

    private void handleConfirmReminder(HttpExchange ex) throws Exception {
        String body = readBody(ex);
        long id = Long.parseLong(extractJsonField(body, "reminderId"));
        boolean ok = lookupRmi().confirmMedicineTaken(id);
        sendJson(ex, 200, "{\"confirmed\":" + ok + "}");
    }

    private void handlePorts(HttpExchange ex) throws Exception {
        List<String> ports = lookupRmi().listAvailableComPorts();
        sendJson(ex, 200, toJson(Map.of("ports", ports)));
    }

    private void handleHwConnect(HttpExchange ex) throws Exception {
        String body = readBody(ex);
        String port = extractJsonField(body, "port");
        String res = lookupRmi().connectHardware(port != null ? port : "AUTO");
        sendJson(ex, 200, "{\"result\":" + jsonStr(res) + "}");
    }

    private void handleHwDisconnect(HttpExchange ex) throws Exception {
        String res = lookupRmi().disconnectHardware();
        sendJson(ex, 200, "{\"result\":" + jsonStr(res) + "}");
    }

    private void handleHwCommand(HttpExchange ex) throws Exception {
        String body = readBody(ex);
        String cmd = extractJsonField(body, "command");
        String ack = lookupRmi().sendHardwareCommand(cmd);
        sendJson(ex, 200, "{\"command\":" + jsonStr(cmd) + ",\"ack\":" + jsonStr(ack) + "}");
    }

    private void handleAiInsights(HttpExchange ex) throws Exception {
        int medId = Integer.parseInt(extractQueryParam(ex.getRequestURI().getQuery(), "medicineId", "1"));
        Map<String, Object> insights = lookupRmi().getAiInsights(medId);
        sendJson(ex, 200, toJson(insights));
    }

    private void handleAiTrain(HttpExchange ex) throws Exception {
        String body = readBody(ex);
        boolean synth = !"false".equalsIgnoreCase(extractJsonField(body, "allowSynthetic"));
        Map<String, Object> res = lookupRmi().retrainAiModel(synth);
        sendJson(ex, 200, toJson(res));
    }

    private void handleHistory(HttpExchange ex) throws Exception {
        List<Map<String, Object>> history = lookupRmi().getMedicineHistory();
        sendJson(ex, 200, toJson(Map.of("history", history)));
    }

    private void handleStatic(HttpExchange ex) throws IOException {
        String reqPath = ex.getRequestURI().getPath();
        if ("/".equals(reqPath) || reqPath.isBlank()) reqPath = "/index.html";
        Path target = frontendDir.resolve(reqPath.substring(1)).normalize();
        if (!target.startsWith(frontendDir) || !Files.exists(target) || Files.isDirectory(target)) {
            byte[] msg = "404 Not Found".getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(404, msg.length);
            try (OutputStream os = ex.getResponseBody()) { os.write(msg); }
            return;
        }
        String ct = reqPath.endsWith(".html") ? "text/html; charset=utf-8"
                  : reqPath.endsWith(".css") ? "text/css; charset=utf-8"
                  : reqPath.endsWith(".js") ? "application/javascript; charset=utf-8"
                  : reqPath.endsWith(".svg") ? "image/svg+xml"
                  : reqPath.endsWith(".png") ? "image/png"
                  : "application/octet-stream";
        byte[] bytes = Files.readAllBytes(target);
        ex.getResponseHeaders().set("Content-Type", ct);
        ex.sendResponseHeaders(200, bytes.length);
        try (OutputStream os = ex.getResponseBody()) { os.write(bytes); }
    }

    private static String readBody(HttpExchange ex) throws IOException {
        try (InputStream is = ex.getRequestBody()) {
            return new String(is.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static void sendJson(HttpExchange ex, int status, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = ex.getResponseBody()) { os.write(bytes); }
    }

    private static String extractQueryParam(String query, String key, String def) {
        if (query == null) return def;
        for (String pair : query.split("&")) {
            String[] kv = pair.split("=", 2);
            if (kv.length == 2 && kv[0].equals(key)) return kv[1];
        }
        return def;
    }

    private static String extractJsonField(String json, String field) {
        if (json == null) return null;
        String pattern = "\"" + field + "\"";
        int idx = json.indexOf(pattern);
        if (idx < 0) return null;
        int colon = json.indexOf(':', idx + pattern.length());
        if (colon < 0) return null;
        int start = colon + 1;
        while (start < json.length() && Character.isWhitespace(json.charAt(start))) start++;
        if (start >= json.length()) return null;
        if (json.charAt(start) == '"') {
            int end = json.indexOf('"', start + 1);
            return end > start ? json.substring(start + 1, end) : null;
        }
        int end = start;
        while (end < json.length() && json.charAt(end) != ',' && json.charAt(end) != '}') end++;
        return json.substring(start, end).trim();
    }

    private static String jsonStr(String s) {
        if (s == null) return "null";
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "") + "\"";
    }

    @SuppressWarnings("unchecked")
    private static String toJson(Object obj) {
        if (obj == null) return "null";
        if (obj instanceof Boolean || obj instanceof Number) return obj.toString();
        if (obj instanceof String s) return jsonStr(s);
        if (obj instanceof List<?> list) {
            StringBuilder sb = new StringBuilder("[");
            for (int i = 0; i < list.size(); i++) {
                if (i > 0) sb.append(",");
                sb.append(toJson(list.get(i)));
            }
            return sb.append("]").toString();
        }
        if (obj instanceof Map<?, ?> map) {
            StringBuilder sb = new StringBuilder("{");
            boolean first = true;
            for (Map.Entry<?, ?> e : map.entrySet()) {
                if (!first) sb.append(",");
                first = false;
                sb.append(jsonStr(String.valueOf(e.getKey()))).append(":").append(toJson(e.getValue()));
            }
            return sb.append("}").toString();
        }
        return jsonStr(String.valueOf(obj));
    }
}
