package com.phonepc.host;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.net.NetworkInterface;
import java.net.InetAddress;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;

final class HostStore {
    private static final SecureRandom RANDOM = new SecureRandom();
    private final Path dir;
    private final Path devicesFile;
    private final Path settingsFile;
    private final Properties devices = new Properties();
    private final Properties settings = new Properties();
    private SSLContext ssl;
    private String fingerprint;
    private X509Certificate certificate;

    HostStore(Path dir) throws Exception {
        this.dir = dir;
        Files.createDirectories(dir);
        privateFile(dir, true);
        devicesFile = dir.resolve("devices.properties");
        settingsFile = dir.resolve("settings.properties");
        if (Files.exists(devicesFile)) {
            privateFile(devicesFile, false);
            try (InputStream in = Files.newInputStream(devicesFile)) { devices.load(in); }
        }
        if (Files.exists(settingsFile)) {
            privateFile(settingsFile, false);
            try (InputStream in = Files.newInputStream(settingsFile)) { settings.load(in); }
        }
        loadIdentity();
    }

    private void loadIdentity() throws Exception {
        Path key = dir.resolve("host.p12");
        Path secret = dir.resolve("identity.secret");
        if (Files.exists(key) != Files.exists(secret)) throw new IllegalStateException("Incomplete host identity");
        if (!Files.exists(key)) {
            String pass = Base64.getUrlEncoder().withoutPadding().encodeToString(random(32));
            try {
                Files.writeString(secret, pass);
                privateFile(secret, false);
                Path keytool = Path.of(System.getProperty("java.home"), "bin", System.getProperty("os.name").toLowerCase().contains("win") ? "keytool.exe" : "keytool");
                ProcessBuilder builder = new ProcessBuilder(keytool.toString(), "-genkeypair", "-alias", "phonepc",
                        "-keyalg", "RSA", "-keysize", "3072", "-validity", "3650", "-startdate", "-1d", "-storetype", "PKCS12",
                        "-keystore", key.toString(), "-storepass:env", "PHONEPC_IDENTITY_PASSWORD", "-keypass:env", "PHONEPC_IDENTITY_PASSWORD",
                        "-dname", "CN=Phone PC Control Host", "-ext", san()).redirectErrorStream(true);
                builder.environment().put("PHONEPC_IDENTITY_PASSWORD", pass);
                Process p = builder.start();
                String output = new String(p.getInputStream().readAllBytes());
                if (p.waitFor() != 0) throw new IllegalStateException("keytool failed: " + output);
                privateFile(key, false);
            } catch (Exception e) {
                Files.deleteIfExists(key);
                Files.deleteIfExists(secret);
                throw e;
            }
        }
        privateFile(secret, false);
        privateFile(key, false);
        char[] pass = Files.readString(secret).trim().toCharArray();
        KeyStore ks = KeyStore.getInstance("PKCS12");
        try (InputStream in = Files.newInputStream(key)) { ks.load(in, pass); }
        X509Certificate cert = (X509Certificate) ks.getCertificate("phonepc");
        if (cert == null) throw new IllegalStateException("Missing host certificate");
        certificate = cert;
        fingerprint = hex(MessageDigest.getInstance("SHA-256").digest(cert.getEncoded())).toUpperCase();
        KeyManagerFactory km = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        km.init(ks, pass);
        ssl = SSLContext.getInstance("TLS");
        ssl.init(km.getKeyManagers(), null, RANDOM);
        java.util.Arrays.fill(pass, '\0');
    }

    SSLContext ssl() { return ssl; }
    X509Certificate certificate() { return certificate; }
    String fingerprint() { return fingerprint; }
    synchronized String add(String name) throws Exception {
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(random(32));
        String id = hash(token);
        devices.setProperty(id, name);
        try { save(); } catch (Exception e) { devices.remove(id); throw e; }
        return token;
    }
    synchronized boolean valid(String token) {
        if (token == null || token.length() < 40 || token.length() > 100) return false;
        return devices.containsKey(hash(token));
    }
    synchronized Map<String, String> devices() {
        Map<String, String> result = new LinkedHashMap<>();
        devices.stringPropertyNames().stream().sorted().forEach(k -> result.put(k, devices.getProperty(k)));
        return result;
    }
    synchronized void revoke(String hash) throws Exception {
        Object previous = devices.remove(hash);
        try { save(); } catch (Exception e) { if (previous != null) devices.put(hash, previous); throw e; }
    }
    synchronized boolean permission(String name) {
        String value = settings.getProperty(name, "true");
        if (!value.equals("true") && !value.equals("false")) throw new IllegalStateException("Invalid host setting");
        return Boolean.parseBoolean(value);
    }
    synchronized void setPermission(String name, boolean value) throws Exception {
        if (!name.equals("input") && !name.equals("launch")) throw new IllegalArgumentException("Unknown setting");
        String previous = (String) settings.setProperty(name, Boolean.toString(value));
        try { saveProperties(settings, settingsFile, "Host authority switches"); }
        catch (Exception e) { if (previous == null) settings.remove(name); else settings.setProperty(name, previous); throw e; }
    }
    synchronized Path resetIdentity() throws Exception {
        Path backup = dir.resolve("identity-backup-" + System.currentTimeMillis() + "-" + java.util.UUID.randomUUID());
        Files.createDirectory(backup);
        privateFile(backup, true);
        java.util.List<Path> moved = new java.util.ArrayList<>();
        try {
            for (String name : java.util.List.of("host.p12", "identity.secret", "devices.properties")) {
                Path source = dir.resolve(name);
                if (Files.exists(source)) {
                    Files.move(source, backup.resolve(name));
                    moved.add(source);
                }
            }
            devices.clear();
            return backup;
        } catch (Exception e) {
            for (int i = moved.size() - 1; i >= 0; i--) {
                Path source = moved.get(i);
                Files.move(backup.resolve(source.getFileName()), source);
            }
            Files.deleteIfExists(backup);
            throw e;
        }
    }
    private void save() throws Exception {
        saveProperties(devices, devicesFile, "Paired device names keyed by SHA-256 token hashes");
    }
    private void saveProperties(Properties source, Path destination, String comment) throws Exception {
        Path tmp = Files.createTempFile(dir, "devices", ".tmp");
        try {
            privateFile(tmp, false);
            try (OutputStream out = Files.newOutputStream(tmp)) { source.store(out, comment); }
            try { Files.move(tmp, destination, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); }
            catch (AtomicMoveNotSupportedException e) { Files.move(tmp, destination, StandardCopyOption.REPLACE_EXISTING); }
            privateFile(destination, false);
        } finally { Files.deleteIfExists(tmp); }
    }
    static String hash(String s) {
        try { return hex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(java.nio.charset.StandardCharsets.UTF_8))); }
        catch (Exception e) { throw new IllegalStateException(e); }
    }
    private static String hex(byte[] b) { return java.util.HexFormat.of().formatHex(b); }
    private static byte[] random(int length) { byte[] b = new byte[length]; RANDOM.nextBytes(b); return b; }
    private static String san() throws Exception {
        StringBuilder b = new StringBuilder("SAN=dns:localhost,ip:127.0.0.1,ip:::1");
        var interfaces = NetworkInterface.getNetworkInterfaces();
        while (interfaces.hasMoreElements()) {
            var network = interfaces.nextElement();
            if (!network.isUp() || network.isLoopback()) continue;
            var addresses = network.getInetAddresses();
            while (addresses.hasMoreElements()) {
                InetAddress address = addresses.nextElement();
                if (address.isLinkLocalAddress() || address.isLoopbackAddress()) continue;
                String ip = address.getHostAddress().split("%", 2)[0];
                b.append(",ip:").append(ip);
            }
        }
        return b.toString();
    }
    private static void privateFile(Path p, boolean directory) throws Exception {
        AclFileAttributeView acl = Files.getFileAttributeView(p, AclFileAttributeView.class);
        if (acl != null) {
            AclEntry ownerOnly = AclEntry.newBuilder().setType(AclEntryType.ALLOW).setPrincipal(acl.getOwner())
                    .setPermissions(java.util.EnumSet.allOf(AclEntryPermission.class)).build();
            acl.setAcl(java.util.List.of(ownerOnly));
            return;
        }
        try {
            Files.setPosixFilePermissions(p, directory ?
                    Set.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE, PosixFilePermission.OWNER_EXECUTE) :
                    Set.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE));
        } catch (UnsupportedOperationException e) {
            throw new IllegalStateException("Cannot restrict identity file permissions", e);
        }
    }
}
