package com.phonepc.control;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.Map;
import java.util.LinkedHashMap;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;
import org.json.JSONObject;

final class Api {
    static Map<String, String> form(String... fields) {
        Map<String, String> values = new LinkedHashMap<>();
        for (int i = 0; i < fields.length; i += 2) values.put(fields[i], fields[i + 1]);
        return values;
    }
    private final Host host;
    Api(Host host) { this.host = host; }

    private HttpsURLConnection open(String path, String method, int timeout) throws Exception {
        X509TrustManager pinned = new X509TrustManager() {
            @Override public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
            @Override public void checkClientTrusted(X509Certificate[] chain, String authType) throws CertificateException { throw new CertificateException("클라이언트 인증서가 필요하지 않습니다."); }
            @Override public void checkServerTrusted(X509Certificate[] chain, String authType) throws CertificateException {
                if (chain == null || chain.length == 0) throw new CertificateException("PC 인증서가 없습니다.");
                try {
                    chain[0].checkValidity();
                    if (!Host.matches(chain[0].getEncoded(), host.fingerprint)) throw new CertificateException("PC 인증서 지문이 다릅니다. PC 화면의 값을 다시 확인하세요.");
                } catch (CertificateException e) { throw e; }
                catch (Exception e) { throw new CertificateException("PC 인증서를 확인할 수 없습니다.", e); }
            }
        };
        SSLContext ssl = SSLContext.getInstance("TLS");
        ssl.init(null, new TrustManager[]{pinned}, null);
        HttpsURLConnection connection = (HttpsURLConnection) new java.net.URL(host.address + path).openConnection();
        connection.setInstanceFollowRedirects(false);
        connection.setSSLSocketFactory(ssl.getSocketFactory());
        // Keep the platform hostname verifier: the certificate SAN must match the entered address.
        connection.setRequestMethod(method);
        connection.setConnectTimeout(10000);
        connection.setReadTimeout(timeout);
        connection.setUseCaches(false);
        connection.setRequestProperty("Accept", "application/json, image/jpeg");
        if (host.token != null) connection.setRequestProperty("Authorization", "Bearer " + host.token);
        return connection;
    }

    private byte[] read(InputStream stream, int limit) throws Exception {
        if (stream == null) return new byte[0];
        try (InputStream input = stream; ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int size;
            while ((size = input.read(buffer)) != -1) {
                if (output.size() + size > limit) throw new IllegalStateException("PC 응답이 너무 큽니다.");
                output.write(buffer, 0, size);
            }
            return output.toByteArray();
        }
    }

    private byte[] request(String method, String path, Map<String, String> values, int timeout, int maxResponse) throws Exception {
        HttpsURLConnection connection = open(path, method, timeout);
        try {
            if (values != null) {
                StringBuilder body = new StringBuilder();
                for (Map.Entry<String, String> entry : values.entrySet()) {
                    if (body.length() > 0) body.append('&');
                    body.append(URLEncoder.encode(entry.getKey(), "UTF-8")).append('=').append(URLEncoder.encode(entry.getValue(), "UTF-8"));
                }
                byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);
                if (bytes.length > 16 * 1024) throw new IllegalArgumentException("전송할 텍스트가 너무 깁니다.");
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8");
                connection.setFixedLengthStreamingMode(bytes.length);
                try (OutputStream output = connection.getOutputStream()) { output.write(bytes); }
            }
            int status = connection.getResponseCode();
            byte[] response = read(status >= 400 ? connection.getErrorStream() : connection.getInputStream(), status >= 400 ? 16384 : maxResponse);
            if (status >= 400) {
                String detail = new JSONObject(new String(response, StandardCharsets.UTF_8)).optString("error", "PC 요청 실패");
                throw new IllegalStateException("PC 응답 " + status + ": " + detail);
            }
            return response;
        } finally { connection.disconnect(); }
    }

    JSONObject pair(String code, String name) throws Exception {
        return new JSONObject(new String(request("POST", "/v1/pair", form("code", code, "name", name), 70000, 16384), StandardCharsets.UTF_8));
    }
    JSONObject info() throws Exception { return new JSONObject(new String(request("GET", "/v1/info", null, 10000, 65536), StandardCharsets.UTF_8)); }
    Bitmap frame(int display, int width) throws Exception {
        byte[] bytes = request("GET", "/v1/frame?display=" + display + "&width=" + width, null, 10000, 8 * 1024 * 1024);
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
        if (options.outWidth < 1 || options.outHeight < 1 || (long) options.outWidth * options.outHeight > 8_000_000)
            throw new IllegalStateException("PC 화면 크기가 지원 범위를 벗어났습니다.");
        Bitmap result = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
        if (result == null) throw new IllegalStateException("PC 화면 JPEG를 읽지 못했습니다.");
        return result;
    }
    void input(Map<String, String> values) throws Exception { request("POST", "/v1/input", values, 10000, 16384); }
    void launch(String id) throws Exception { request("POST", "/v1/launch", form("id", id), 10000, 16384); }
    void disconnect() throws Exception { request("POST", "/v1/disconnect", form(), 3000, 16384); }
}
