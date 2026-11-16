package com.phonepc.host;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.CountDownLatch;
import javax.imageio.ImageIO;

/** Loopback-only test fixture: never captures or controls the user's actual desktop. */
public final class FixtureServer {
    public static void main(String[] args) throws Exception {
        if (args.length != 1) throw new IllegalArgumentException("test output directory required");
        Path dir = Path.of(args[0]);
        Files.createDirectories(dir);
        HostStore store = new HostStore(dir.resolve("identity"));
        Desktop fake = new Desktop() {
            public List<Display> displays() { return List.of(new Display(0, "Integration display", 1280, 720)); }
            public byte[] frame(int display, int width) throws Exception {
                BufferedImage image = new BufferedImage(1280, 720, BufferedImage.TYPE_INT_RGB);
                var g = image.createGraphics();
                g.setColor(new Color(16, 24, 32)); g.fillRect(0, 0, 1280, 720);
                g.setColor(new Color(165, 228, 206)); g.fillRect(80, 80, 400, 200);
                g.setColor(Color.WHITE); g.setFont(g.getFont().deriveFont(36f));
                g.drawString("Phone PC Control - integration fixture", 80, 360); g.dispose();
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                ImageIO.write(image, "jpg", bytes); return bytes.toByteArray();
            }
            public void input(String type, Map<String, String> values) throws Exception {
                Files.writeString(dir.resolve("input-received"), type + "\n" + values.toString());
            }
            public void release() { try { Files.writeString(dir.resolve("released"), "true"); } catch (Exception e) { throw new IllegalStateException(e); } }
            public List<Action> actions() { return List.of(new Action("fixture", "통합 테스트 실행", "app")); }
            public void launch(String id) throws Exception { Files.writeString(dir.resolve("launch-received"), id); }
        };
        HostServer server = new HostServer(new InetSocketAddress("127.0.0.1", 18443), store, fake, (name, remote) -> true);
        server.start();
        Properties info = new Properties();
        info.setProperty("address", "https://127.0.0.1:18443");
        info.setProperty("fingerprint", server.fingerprint());
        info.setProperty("code", server.currentCode());
        try (var out = Files.newOutputStream(dir.resolve("pairing.properties"))) { info.store(out, "ephemeral emulator fixture only"); }
        Runtime.getRuntime().addShutdownHook(new Thread(server::close));
        System.out.println("Loopback integration fixture ready on 18443 (fake desktop)");
        new CountDownLatch(1).await();
    }
}
