package com.phonepc.host;

import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.cert.X509Certificate;
import java.util.List;
import java.util.Map;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

public final class HostSelfTest {
    private static final class FakeDesktop implements Desktop {
        int releases, inputs, launches;
        @Override public List<Display> displays() { return List.of(new Display(0, "Fake", 1280, 720)); }
        @Override public byte[] frame(int display, int width) { return new byte[] {(byte)0xff, (byte)0xd8, (byte)0xff, (byte)0xd9}; }
        @Override public void input(String type, Map<String, String> values) { inputs++; }
        @Override public void release() { releases++; }
        @Override public void launch(String id) { launches++; }
        @Override public List<Action> actions() { return List.of(new Action("terminal", "Terminal", "app")); }
    }
    private static HttpClient client(String fingerprint) throws Exception {
        X509TrustManager pin = new X509TrustManager() {
            @Override public void checkClientTrusted(X509Certificate[] certs, String auth) {}
            @Override public void checkServerTrusted(X509Certificate[] certs, String auth) throws java.security.cert.CertificateException {
                try {
                    String actual = java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(certs[0].getEncoded())).toUpperCase();
                    if (!actual.equals(fingerprint)) throw new java.security.cert.CertificateException("Fingerprint mismatch");
                } catch (java.security.cert.CertificateException e) { throw e; }
                catch (Exception e) { throw new java.security.cert.CertificateException(e); }
            }
            @Override public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
        };
        SSLContext ssl = SSLContext.getInstance("TLS");
        ssl.init(null, new TrustManager[]{pin}, new java.security.SecureRandom());
        return HttpClient.newBuilder().sslContext(ssl).version(HttpClient.Version.HTTP_1_1)
                .followRedirects(HttpClient.Redirect.NEVER).build();
    }
    private static HttpResponse<String> send(HttpClient client, String root, String method, String path, String body, String token) throws Exception {
        var b = HttpRequest.newBuilder(URI.create(root + path)).timeout(java.time.Duration.ofSeconds(path.equals("/v1/pair") ? 70 : 8));
        if (token != null) b.header("Authorization", "Bearer " + token);
        if (method.equals("POST")) b.header("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8").POST(HttpRequest.BodyPublishers.ofString(body));
        else b.GET();
        try { return client.send(b.build(), HttpResponse.BodyHandlers.ofString()); }
        catch (HttpTimeoutException e) { throw new AssertionError("Timed out on " + method + " " + path, e); }
    }
    private static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
    private static void status(HttpResponse<?> response, int expected) { check(response.statusCode() == expected, "Expected " + expected + ", got " + response.statusCode() + ": " + response.body()); }
    public static void main(String[] args) throws Exception {
        Path temp = Files.createTempDirectory("phone-pc-host-test-");
        FakeDesktop desktop = new FakeDesktop();
        java.util.concurrent.atomic.AtomicLong approvalDelay = new java.util.concurrent.atomic.AtomicLong();
        try {
            HostStore store = new HostStore(temp);
            store.certificate().checkValidity(new java.util.Date(System.currentTimeMillis() - 60_000));
            HostServer host = new HostServer(new InetSocketAddress("127.0.0.1", 0), store, desktop, (name, remote) -> {
                try { Thread.sleep(approvalDelay.get()); return true; }
                catch (InterruptedException e) { Thread.currentThread().interrupt(); return false; }
            });
            try (host) {
                host.start();
                String root = "https://127.0.0.1:" + host.port();
                HttpClient client = client(host.fingerprint());
                status(send(client, root, "GET", "/v1/info", "", null), 401);
                status(send(client, root, "POST", "/v1/input", "type=text&text=" + "a".repeat(17_000), null), 401);
                status(send(client, root, "GET", "/v1/pair", "", null), 405);
                status(send(client, root, "POST", "/v1/pair", "code=wrong&name=Phone", null), 403);
                String code = host.currentCode();
                var paired = send(client, root, "POST", "/v1/pair", "code=" + code + "&name=Phone", null);
                status(paired, 200);
                check(paired.headers().firstValue("cache-control").orElse("").equals("no-store"), "No-store missing");
                String token = paired.body().split("\"token\":\"")[1].split("\"")[0];
                status(send(client, root, "POST", "/v1/pair", "code=" + code + "&name=Other", null), 403);
                status(send(client, root, "GET", "/v1/info", "", token), 200);
                status(send(client, root, "GET", "/v1/frame?display=0&width=320", "", token), 200);
                status(send(client, root, "GET", "/v1/frame?display=0&width=9999", "", token), 400);
                status(send(client, root, "POST", "/v1/input", "type=move&display=0&x=NaN&y=0.5", token), 400);
                status(send(client, root, "POST", "/v1/input", "type=key&key=ESC", token), 200);
                status(send(client, root, "POST", "/v1/input", "type=key&key=BACKSPACE", token), 200);
                status(send(client, root, "POST", "/v1/input", "type=button&button=left&down=true", token), 200);
                status(send(client, root, "POST", "/v1/input", "type=button&button=right&down=true", token), 200);
                status(send(client, root, "POST", "/v1/input", "type=button&button=right&down=false", token), 200);
                int beforeExpiry = desktop.releases;
                Thread.sleep(3_000);
                status(send(client, root, "POST", "/v1/input", "type=move&display=0&x=0.5&y=0.5", token), 200);
                Thread.sleep(3_000);
                check(desktop.releases == beforeExpiry, "Active drag expired before idle timeout");
                Thread.sleep(2_300);
                check(desktop.releases > beforeExpiry, "Held left button must expire after right button is released");
                status(send(client, root, "GET", "/v1/info", "", token), 200);
                status(send(client, root, "POST", "/v1/launch", "id=../../bin/sh", token), 400);
                status(send(client, root, "POST", "/v1/launch", "id=terminal", token), 200);
                check(desktop.launches == 1, "Launch count");
                host.setLaunchEnabled(false);
                status(send(client, root, "POST", "/v1/launch", "id=terminal", token), 403);
                check(send(client, root, "GET", "/v1/info", "", token).body().contains("\"launch\":false"), "Launch capability must reflect host switch");
                host.setLaunchEnabled(true);
                status(send(client, root, "POST", "/v1/input", "type=release&extra=1", token), 400);
                status(send(client, root, "POST", "/v1/input", "type=text&text=" + "a".repeat(17_000), token), 413);
                host.setInputEnabled(false);
                status(send(client, root, "GET", "/v1/frame?display=0&width=320", "", token), 200);
                status(send(client, root, "GET", "/v1/info", "", token), 200);
                status(send(client, root, "POST", "/v1/input", "type=release", token), 403);
                check(desktop.releases > 0, "Disable must release input");
                host.setInputEnabled(true);
                approvalDelay.set(31_000);
                String nextCode = host.rotateCode();
                var slowPair = send(client, root, "POST", "/v1/pair", "code=" + nextCode + "&name=Other", null);
                status(slowPair, 200);
                String second = slowPair.body().split("\"token\":\"")[1].split("\"")[0];
                approvalDelay.set(0);
                status(send(client, root, "GET", "/v1/info", "", token), 200);
                status(send(client, root, "GET", "/v1/info", "", second), 409);
                status(send(client, root, "POST", "/v1/disconnect", "", token), 200);
                status(send(client, root, "GET", "/v1/info", "", second), 200);
                status(send(client, root, "GET", "/v1/info", "", token), 409);
                host.revoke(HostStore.hash(second));
                status(send(client, root, "GET", "/v1/info", "", second), 401);
                status(send(client, root, "GET", "/v1/info", "", token), 200);
                status(send(client, root, "POST", "/v1/disconnect", "", token), 200);
                check(desktop.inputs >= 5, "Valid inputs reached fake desktop");
            }
            HostStore restarted = new HostStore(temp);
            check(restarted.fingerprint().equals(store.fingerprint()), "Identity changed on restart");
            check(restarted.devices().size() == 1, "Revocation did not persist");
            restarted.setPermission("launch", false);
            check(!new HostStore(temp).permission("launch"), "Authority switch did not persist");
            Path backup = restarted.resetIdentity();
            check(Files.exists(backup.resolve("host.p12")) && Files.exists(backup.resolve("identity.secret")) &&
                    Files.exists(backup.resolve("devices.properties")), "Identity backup incomplete");
            HostStore reset = new HostStore(temp);
            check(!reset.fingerprint().equals(store.fingerprint()), "Reset reused previous identity");
            check(reset.devices().isEmpty(), "Reset kept paired credentials");
            check(!reset.permission("launch"), "Reset lost authority setting");
            System.out.println("HostSelfTest PASS: loopback TLS, delayed approval, auth, lease, validation, input release, revoke, persisted switches, identity reset");
        } finally {
            try (var files = Files.walk(temp)) { files.sorted(java.util.Comparator.reverseOrder()).forEach(p -> { try { Files.deleteIfExists(p); } catch (Exception ignored) {} }); }
        }
    }
}
