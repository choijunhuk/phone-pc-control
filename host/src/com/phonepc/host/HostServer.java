package com.phonepc.host;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.charset.CodingErrorAction;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.Executors;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;

final class HostServer implements AutoCloseable {
    interface Approval { boolean approve(String name, String remote); }
    private static final int MAX_BODY = 16 * 1024;
    private final HostStore store;
    private final Desktop desktop;
    private final Approval approval;
    private final HttpsServer server;
    private final ThreadPoolExecutor requests;
    private final ScheduledExecutorService expiry = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "input-expiry"); t.setDaemon(true); return t;
    });
    private final SecureRandom random = new SecureRandom();
    private final List<Long> pairAttempts = new ArrayList<>();
    private volatile boolean inputEnabled = true, launchEnabled = true;
    private String code;
    private long codeExpires;
    private String controller;
    private long leaseExpires;
    private long heldExpires;
    private final Set<String> heldButtons = new java.util.HashSet<>();

    HostServer(InetSocketAddress address, HostStore store, Desktop desktop, Approval approval) throws Exception {
        this.store = store; this.desktop = desktop; this.approval = approval;
        inputEnabled = store.permission("input");
        launchEnabled = store.permission("launch");
        System.setProperty("sun.net.httpserver.maxReqTime", "15");
        System.setProperty("sun.net.httpserver.maxRspTime", "75");
        System.setProperty("sun.net.httpserver.idleInterval", "5");
        server = HttpsServer.create(address, 16);
        server.setHttpsConfigurator(new HttpsConfigurator(store.ssl()));
        server.createContext("/", this::handle);
        requests = new ThreadPoolExecutor(4, 8, 30, TimeUnit.SECONDS, new ArrayBlockingQueue<>(32),
                r -> { Thread t = new Thread(r, "https-request"); t.setDaemon(true); return t; }, new ThreadPoolExecutor.AbortPolicy());
        server.setExecutor(requests);
        rotateCode();
        expiry.scheduleAtFixedRate(this::expire, 250, 250, TimeUnit.MILLISECONDS);
    }
    void start() { server.start(); }
    int port() { return server.getAddress().getPort(); }
    synchronized String rotateCode() {
        code = String.format("%08d", random.nextInt(100_000_000));
        codeExpires = System.currentTimeMillis() + 120_000;
        return code;
    }
    synchronized String currentCode() {
        if (code == null) return "Used — regenerate";
        return System.currentTimeMillis() < codeExpires ? code : "Expired — regenerate";
    }
    String fingerprint() { return store.fingerprint(); }
    Map<String, String> devices() { return store.devices(); }
    synchronized void revoke(String hash) throws Exception {
        store.revoke(hash);
        if (hash.equals(controller)) releaseController();
    }
    synchronized void setInputEnabled(boolean enabled) throws Exception {
        store.setPermission("input", enabled);
        inputEnabled = enabled;
        if (!enabled) { desktop.release(); heldButtons.clear(); heldExpires = 0; }
    }
    synchronized void setLaunchEnabled(boolean enabled) throws Exception {
        store.setPermission("launch", enabled);
        launchEnabled = enabled;
    }
    boolean inputEnabled() { return inputEnabled; }
    boolean launchEnabled() { return launchEnabled; }
    private synchronized void expire() {
        long now = System.currentTimeMillis();
        if (controller != null && now >= leaseExpires) releaseController();
        else if (heldExpires != 0 && now >= heldExpires) { desktop.release(); heldButtons.clear(); heldExpires = 0; }
    }
    private void releaseController() { desktop.release(); controller = null; heldButtons.clear(); heldExpires = 0; leaseExpires = 0; }
    @Override public void close() { server.stop(0); requests.shutdownNow(); expiry.shutdownNow(); synchronized (this) { releaseController(); } }

    private void handle(HttpExchange exchange) {
        try {
            exchange.getResponseHeaders().set("Cache-Control", "no-store");
            String path = exchange.getRequestURI().getRawPath();
            String method = exchange.getRequestMethod();
            String expected = switch (path) {
                case "/v1/info", "/v1/frame" -> "GET";
                case "/v1/pair", "/v1/input", "/v1/launch", "/v1/disconnect" -> "POST";
                default -> throw new HttpError(404, "Unknown endpoint");
            };
            if (!method.equals(expected)) throw new HttpError(405, "Method not allowed");
            String rawQuery = exchange.getRequestURI().getRawQuery();
            if (rawQuery != null && !path.equals("/v1/frame")) throw new HttpError(400, "Unexpected query");
            if (rawQuery != null && rawQuery.length() > 256) throw new HttpError(414, "Query too long");
            if (path.equals("/v1/pair")) { pair(exchange, form(exchange)); return; }
            String bearer = exchange.getRequestHeaders().getFirst("Authorization");
            if (exchange.getRequestHeaders().getOrDefault("Authorization", List.of()).size() != 1 ||
                    bearer == null || !bearer.startsWith("Bearer ") || !store.valid(bearer.substring(7)))
                throw new HttpError(401, "Pair this device first");
            String identity = HostStore.hash(bearer.substring(7));
            Map<String, String> form = method.equals("POST") ? form(exchange) : Map.of();
            switch (path) {
                case "/v1/info" -> { lease(identity, true); info(exchange); }
                case "/v1/frame" -> { lease(identity, false); frame(exchange, rawQuery); }
                case "/v1/input" -> { lease(identity, false); input(exchange, form, identity, bearer.substring(7)); }
                case "/v1/launch" -> { lease(identity, false); launch(exchange, form, identity, bearer.substring(7)); }
                case "/v1/disconnect" -> {
                    only(form, Set.of());
                    synchronized (this) { if (identity.equals(controller)) releaseController(); }
                    json(exchange, 200, Map.of("ok", true));
                }
            }
        } catch (HttpError e) { error(exchange, e.status, e.getMessage()); }
        catch (IllegalArgumentException e) { error(exchange, 400, e.getMessage()); }
        catch (Exception e) { error(exchange, 500, "Host operation failed"); }
        finally { exchange.close(); }
    }

    private void pair(HttpExchange exchange, Map<String, String> form) throws Exception {
        only(form, Set.of("code", "name"));
        String requestCode = required(form, "code");
        String name = required(form, "name").trim();
        if (name.isEmpty() || name.length() > 80 || name.chars().anyMatch(c -> c < 32)) throw new HttpError(400, "Invalid device name");
        synchronized (this) {
            long now = System.currentTimeMillis();
            pairAttempts.removeIf(t -> t < now - 60_000);
            if (pairAttempts.size() >= 5) throw new HttpError(429, "Pairing rate limit; try again in one minute");
            pairAttempts.add(now);
            if (code == null || now >= codeExpires || !java.security.MessageDigest.isEqual(
                    requestCode.getBytes(StandardCharsets.UTF_8), code.getBytes(StandardCharsets.UTF_8)))
                throw new HttpError(403, "Invalid or expired pairing code");
            code = null; // One successful code entry consumes it, including a denied request.
        }
        if (!approval.approve(name, exchange.getRemoteAddress().getAddress().getHostAddress()))
            throw new HttpError(403, "Pairing declined on host");
        String token = store.add(name);
        json(exchange, 200, Map.of("token", token, "hostName", hostName()));
    }

    private synchronized void lease(String identity, boolean acquire) {
        expire();
        if (controller == null && acquire) controller = identity;
        if (!identity.equals(controller)) throw new HttpError(409, "Another device controls this host");
        leaseExpires = System.currentTimeMillis() + 5_000;
    }

    private void info(HttpExchange exchange) throws Exception {
        List<Map<String, Object>> displays = new ArrayList<>();
        for (Desktop.Display d : desktop.displays()) displays.add(Map.of("id", d.id(), "name", d.name(), "width", d.width(), "height", d.height()));
        List<Map<String, Object>> actions = new ArrayList<>();
        if (launchEnabled) for (Desktop.Action a : desktop.actions()) actions.add(Map.of("id", a.id(), "name", a.name(), "kind", a.kind()));
        json(exchange, 200, Map.of("protocol", 1, "hostName", hostName(), "platform", System.getProperty("os.name"),
                "displays", displays, "actions", actions,
                "capabilities", Map.of("screen", true, "input", inputEnabled, "launch", launchEnabled,
                        "audio", false, "gamepad", false, "extendedDisplay", false, "terminal", false)));
    }

    private void frame(HttpExchange exchange, String query) throws Exception {
        Map<String, String> values = decode(query == null ? "" : query);
        only(values, Set.of("display", "width"));
        int display = integer(values, "display", 0, 32);
        int width = integer(values, "width", 320, 1920);
        if (desktop.displays().stream().noneMatch(d -> d.id() == display)) throw new HttpError(400, "Unknown display");
        byte[] jpeg = desktop.frame(display, width);
        exchange.getResponseHeaders().set("Content-Type", "image/jpeg");
        exchange.sendResponseHeaders(200, jpeg.length);
        try (var out = exchange.getResponseBody()) { out.write(jpeg); }
    }

    private void input(HttpExchange exchange, Map<String, String> v, String identity, String token) throws Exception {
        if (!inputEnabled) throw new HttpError(403, "Host input disabled");
        String type = required(v, "type");
        Set<String> allowed = switch (type) {
            case "move" -> Set.of("type", "x", "y", "display");
            case "relative" -> Set.of("type", "dx", "dy", "display");
            case "click" -> Set.of("type", "button");
            case "button" -> Set.of("type", "button", "down");
            case "scroll" -> Set.of("type", "amount");
            case "key" -> Set.of("type", "key", "modifiers");
            case "text" -> Set.of("type", "text");
            case "release" -> Set.of("type");
            default -> throw new HttpError(400, "Unknown input type");
        };
        only(v, allowed);
        switch (type) {
            case "move" -> { display(v); normalized(v, "x"); normalized(v, "y"); }
            case "relative" -> { display(v); integer(v, "dx", -1920, 1920); integer(v, "dy", -1920, 1920); }
            case "click", "button" -> {
                if (!Set.of("left", "right").contains(required(v, "button"))) throw new HttpError(400, "Invalid button");
                if (type.equals("button") && !Set.of("true", "false").contains(required(v, "down"))) throw new HttpError(400, "Invalid button state");
            }
            case "scroll" -> integer(v, "amount", -20, 20);
            case "key" -> {
                String key = required(v, "key");
                if (!key.matches("[A-Z]|[0-9]|F([1-9]|1[0-2])|ENTER|ESC|TAB|BACKSPACE|UP|DOWN|LEFT|RIGHT|HOME|END|DELETE"))
                    throw new HttpError(400, "Invalid key");
                String modifiers = v.getOrDefault("modifiers", "");
                if (!modifiers.isEmpty()) {
                    Set<String> seen = new java.util.HashSet<>();
                    for (String m : modifiers.split(",", -1)) if (!Set.of("CTRL", "ALT", "SHIFT", "META").contains(m) || !seen.add(m))
                        throw new HttpError(400, "Invalid modifiers");
                }
            }
            case "text" -> {
                String text = required(v, "text");
                if (text.length() > 4000 || text.indexOf('\0') >= 0) throw new HttpError(400, "Invalid text length");
            }
        }
        synchronized (this) {
            if (!identity.equals(controller) || !store.valid(token)) throw new HttpError(401, "Controller disconnected or revoked");
            if (!inputEnabled) throw new HttpError(403, "Host input disabled");
            desktop.input(type, v);
            if (type.equals("button")) {
                boolean wasEmpty = heldButtons.isEmpty();
                if (v.get("down").equals("true")) heldButtons.add(v.get("button")); else heldButtons.remove(v.get("button"));
                if (wasEmpty && !heldButtons.isEmpty()) heldExpires = System.currentTimeMillis() + 5_000;
                if (heldButtons.isEmpty()) heldExpires = 0;
            }
            if (type.equals("release")) { heldButtons.clear(); heldExpires = 0; }
            if ((type.equals("move") || type.equals("relative")) && !heldButtons.isEmpty())
                heldExpires = System.currentTimeMillis() + 5_000;
        }
        json(exchange, 200, Map.of("ok", true));
    }

    private void launch(HttpExchange exchange, Map<String, String> form, String identity, String token) throws Exception {
        if (!launchEnabled) throw new HttpError(403, "Host launch disabled");
        only(form, Set.of("id"));
        String id = required(form, "id");
        if (desktop.actions().stream().noneMatch(a -> a.id().equals(id))) throw new HttpError(400, "Unknown action");
        synchronized (this) {
            if (!identity.equals(controller) || !store.valid(token)) throw new HttpError(401, "Controller disconnected or revoked");
            if (!launchEnabled) throw new HttpError(403, "Host launch disabled");
            desktop.launch(id);
        }
        json(exchange, 200, Map.of("ok", true));
    }

    private int display(Map<String, String> v) {
        int id = integer(v, "display", 0, 32);
        if (desktop.displays().stream().noneMatch(d -> d.id() == id)) throw new HttpError(400, "Unknown display");
        return id;
    }
    private static double normalized(Map<String, String> v, String key) {
        try { double d = Double.parseDouble(required(v, key)); if (Double.isFinite(d) && d >= 0 && d <= 1) return d; }
        catch (NumberFormatException ignored) {}
        throw new HttpError(400, "Invalid " + key);
    }
    private static int integer(Map<String, String> v, String key, int min, int max) {
        try { int n = Integer.parseInt(required(v, key)); if (n >= min && n <= max) return n; }
        catch (NumberFormatException ignored) {}
        throw new HttpError(400, "Invalid " + key);
    }
    private static String required(Map<String, String> m, String key) {
        String v = m.get(key);
        if (v == null) throw new HttpError(400, "Missing " + key);
        return v;
    }
    private static void only(Map<String, String> m, Set<String> allowed) {
        for (String key : m.keySet()) if (!allowed.contains(key)) throw new HttpError(400, "Unexpected field");
    }
    private static Map<String, String> form(HttpExchange exchange) throws Exception {
        List<String> types = exchange.getRequestHeaders().getOrDefault("Content-Type", List.of());
        if (types.size() != 1 || !types.get(0).matches("(?i)application/x-www-form-urlencoded(?:;\\s*charset=UTF-8)?"))
            throw new HttpError(415, "Use UTF-8 form data");
        byte[] bytes = exchange.getRequestBody().readNBytes(MAX_BODY + 1);
        if (bytes.length > MAX_BODY) throw new HttpError(413, "Body too large");
        String raw;
        try { raw = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString(); }
        catch (CharacterCodingException e) { throw new HttpError(400, "Invalid UTF-8"); }
        return decode(raw);
    }
    private static Map<String, String> decode(String raw) {
        Map<String, String> out = new LinkedHashMap<>();
        if (raw.isEmpty()) return out;
        for (String part : raw.split("&", -1)) {
            int pos = part.indexOf('=');
            if (pos < 1) throw new HttpError(400, "Invalid form field");
            String key = decodeValue(part.substring(0, pos));
            String value = decodeValue(part.substring(pos + 1));
            if (key.isEmpty() || out.putIfAbsent(key, value) != null) throw new HttpError(400, "Duplicate or empty field");
        }
        return out;
    }
    private static String decodeValue(String raw) {
        try {
            String bytes = URLDecoder.decode(raw, StandardCharsets.ISO_8859_1);
            return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes.getBytes(StandardCharsets.ISO_8859_1))).toString();
        } catch (Exception e) { throw new HttpError(400, "Invalid form encoding"); }
    }
    private static String hostName() { return System.getProperty("user.name") + "'s computer"; }
    private static void json(HttpExchange e, int status, Map<String, ?> data) throws Exception {
        byte[] bytes = Json.object(data).getBytes(StandardCharsets.UTF_8);
        e.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
        e.sendResponseHeaders(status, bytes.length);
        try (var out = e.getResponseBody()) { out.write(bytes); }
    }
    private static void error(HttpExchange e, int status, String message) {
        // A rejected request may leave an unread body; never reuse that HTTPS connection.
        e.getResponseHeaders().set("Connection", "close");
        try { json(e, status, Map.of("error", message)); } catch (Exception ignored) {}
    }
    private static final class HttpError extends RuntimeException {
        private static final long serialVersionUID = 1L;
        final int status;
        HttpError(int status, String message) { super(message); this.status = status; }
    }
}
