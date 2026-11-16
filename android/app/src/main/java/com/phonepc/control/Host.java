package com.phonepc.control;

import java.net.URI;
import java.security.MessageDigest;
import java.util.Locale;

final class Host {
    final String address, fingerprint, name, token;

    Host(String address, String fingerprint, String name, String token) {
        this.address = address;
        this.fingerprint = fingerprint;
        this.name = name;
        this.token = token;
    }

    static String address(String input) {
        String value = input.trim();
        if (!value.startsWith("https://")) value = "https://" + value;
        try {
            URI uri = new URI(value);
            if (!"https".equals(uri.getScheme()) || uri.getHost() == null || uri.getHost().isEmpty()
                    || uri.getRawUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null
                    || (uri.getRawPath() != null && !uri.getRawPath().isEmpty() && !"/".equals(uri.getRawPath()))
                    || uri.getPort() > 65535 || uri.getPort() == 0 || uri.getPort() < -1) throw new IllegalArgumentException();
            String host = uri.getHost();
            return "https://" + (host.contains(":") && !host.startsWith("[") ? "[" + host + "]" : host)
                    + ":" + (uri.getPort() == -1 ? 8443 : uri.getPort());
        } catch (Exception e) {
            throw new IllegalArgumentException("HTTPS 주소를 확인하세요. 예: https://192.168.0.10:8443");
        }
    }

    static String fingerprint(String input) {
        String value = input.replace(":", "").replace(" ", "").toUpperCase(Locale.ROOT);
        if (!value.matches("[0-9A-F]{64}")) throw new IllegalArgumentException("인증서 지문은 SHA-256 64자리여야 합니다.");
        return value;
    }

    static boolean matches(byte[] certificate, String expected) throws Exception {
        byte[] actual = MessageDigest.getInstance("SHA-256").digest(certificate);
        byte[] pin = new byte[32];
        for (int i = 0; i < 32; i++) pin[i] = (byte) Integer.parseInt(expected.substring(i * 2, i * 2 + 2), 16);
        return MessageDigest.isEqual(actual, pin);
    }
}
