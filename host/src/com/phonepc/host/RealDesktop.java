package com.phonepc.host;

import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.awt.MouseInfo;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.Toolkit;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.StringSelection;
import java.awt.datatransfer.Transferable;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import javax.imageio.ImageIO;

final class RealDesktop implements Desktop {
    private final Robot robot;
    private final Path actionsFile;
    private final Map<String, Path> custom = new LinkedHashMap<>();
    private int heldButtons;
    private final boolean mac = System.getProperty("os.name").toLowerCase().contains("mac");
    private final boolean windows = System.getProperty("os.name").toLowerCase().contains("win");

    RealDesktop(Path dir) throws Exception {
        robot = new Robot();
        robot.setAutoDelay(4);
        actionsFile = dir.resolve("actions.properties");
        if (Files.exists(actionsFile)) {
            Properties p = new Properties();
            try (var in = Files.newInputStream(actionsFile)) { p.load(in); }
            for (String id : p.stringPropertyNames()) {
                Path path = Path.of(p.getProperty(id));
                if (Files.isRegularFile(path)) custom.put(id, path);
            }
        }
    }

    @Override public List<Display> displays() {
        GraphicsDevice[] devices = GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices();
        List<Display> out = new ArrayList<>();
        for (int i = 0; i < devices.length; i++) {
            Rectangle b = devices[i].getDefaultConfiguration().getBounds();
            out.add(new Display(i, "Display " + (i + 1), b.width, b.height));
        }
        return out;
    }

    private Rectangle bounds(int id) {
        GraphicsDevice[] devices = GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices();
        if (id < 0 || id >= devices.length) throw new IllegalArgumentException("Unknown display");
        return devices[id].getDefaultConfiguration().getBounds();
    }

    @Override public synchronized byte[] frame(int display, int width) throws Exception {
        Rectangle b = bounds(display);
        GraphicsDevice device = GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices()[display];
        BufferedImage source = new Robot(device).createScreenCapture(b);
        int targetWidth = Math.min(width, source.getWidth());
        int targetHeight = Math.max(1, (int)Math.round((double) source.getHeight() * targetWidth / source.getWidth()));
        BufferedImage output = new BufferedImage(targetWidth, targetHeight, BufferedImage.TYPE_INT_RGB);
        var g = output.createGraphics();
        try { g.drawImage(source, 0, 0, targetWidth, targetHeight, null); }
        finally { g.dispose(); }
        ByteArrayOutputStream stream = new ByteArrayOutputStream();
        if (!ImageIO.write(output, "jpg", stream)) throw new IllegalStateException("JPEG encoder unavailable");
        return stream.toByteArray();
    }

    @Override public synchronized void input(String type, Map<String, String> v) throws Exception {
        switch (type) {
            case "move" -> {
                Rectangle b = bounds(Integer.parseInt(v.get("display")));
                int x = b.x + (int)Math.round(Double.parseDouble(v.get("x")) * (b.width - 1));
                int y = b.y + (int)Math.round(Double.parseDouble(v.get("y")) * (b.height - 1));
                robot.mouseMove(x, y);
            }
            case "relative" -> {
                Rectangle b = bounds(Integer.parseInt(v.get("display")));
                var p = MouseInfo.getPointerInfo().getLocation();
                int x = Math.max(b.x, Math.min(b.x + b.width - 1, p.x + Integer.parseInt(v.get("dx"))));
                int y = Math.max(b.y, Math.min(b.y + b.height - 1, p.y + Integer.parseInt(v.get("dy"))));
                robot.mouseMove(x, y);
            }
            case "click" -> {
                int mask = button(v.get("button"));
                robot.mousePress(mask); robot.mouseRelease(mask);
            }
            case "button" -> {
                int mask = button(v.get("button"));
                if (Boolean.parseBoolean(v.get("down"))) {
                    if ((heldButtons & mask) == 0) { robot.mousePress(mask); heldButtons |= mask; }
                } else if ((heldButtons & mask) != 0) { robot.mouseRelease(mask); heldButtons &= ~mask; }
            }
            case "scroll" -> robot.mouseWheel(Integer.parseInt(v.get("amount")));
            case "key" -> key(v.get("key"), v.getOrDefault("modifiers", ""));
            case "text" -> paste(v.get("text"));
            case "release" -> release();
            default -> throw new IllegalArgumentException("Unknown input type");
        }
    }

    private int button(String value) { return value.equals("left") ? InputEvent.BUTTON1_DOWN_MASK : InputEvent.BUTTON3_DOWN_MASK; }

    private void key(String value, String modifiers) {
        int code;
        try { code = KeyEvent.class.getField("VK_" + switch (value) {
            case "ESC" -> "ESCAPE";
            case "BACKSPACE" -> "BACK_SPACE";
            default -> value;
        }).getInt(null); }
        catch (Exception e) { throw new IllegalArgumentException("Unknown key"); }
        List<Integer> held = new ArrayList<>();
        try {
            if (!modifiers.isEmpty()) for (String m : modifiers.split(",")) {
                int modifier = switch (m) {
                    case "CTRL" -> KeyEvent.VK_CONTROL;
                    case "ALT" -> KeyEvent.VK_ALT;
                    case "SHIFT" -> KeyEvent.VK_SHIFT;
                    case "META" -> KeyEvent.VK_META;
                    default -> throw new IllegalArgumentException("Unknown modifier");
                };
                held.add(modifier); robot.keyPress(modifier);
            }
            try { robot.keyPress(code); }
            finally { robot.keyRelease(code); }
        } finally { for (int i = held.size() - 1; i >= 0; i--) robot.keyRelease(held.get(i)); }
    }

    private void paste(String text) throws Exception {
        var clipboard = Toolkit.getDefaultToolkit().getSystemClipboard();
        Transferable before = clipboard.getContents(null);
        if (before != null && !before.isDataFlavorSupported(DataFlavor.stringFlavor))
            throw new IllegalArgumentException("Clipboard contains non-text data; copy it elsewhere before pasting");
        String old = before == null ? null : (String) before.getTransferData(DataFlavor.stringFlavor);
        clipboard.setContents(new StringSelection(text), null);
        int modifier = mac ? KeyEvent.VK_META : KeyEvent.VK_CONTROL;
        try {
            robot.keyPress(modifier);
            try { robot.keyPress(KeyEvent.VK_V); }
            finally { robot.keyRelease(KeyEvent.VK_V); }
            Thread.sleep(120);
        } finally {
            try { robot.keyRelease(modifier); }
            finally {
                Transferable current = clipboard.getContents(null);
                if (current != null && current.isDataFlavorSupported(DataFlavor.stringFlavor) &&
                        text.equals(current.getTransferData(DataFlavor.stringFlavor)))
                    // shortcut: an empty clipboard restores as empty text; upgrade with native lossless clipboard snapshots.
                    clipboard.setContents(new StringSelection(old == null ? "" : old), null);
            }
        }
    }

    @Override public synchronized void release() {
        if (heldButtons != 0) { robot.mouseRelease(heldButtons); heldButtons = 0; }
    }

    @Override public synchronized List<Action> actions() {
        List<Action> list = new ArrayList<>();
        if (mac || windows) {
            list.add(new Action("terminal", "Terminal", "app"));
            list.add(new Action("claude", "Claude Code", "app"));
        }
        custom.forEach((id, path) -> list.add(new Action(id, path.getFileName().toString(), "app")));
        return list;
    }

    synchronized void register(Path file) throws Exception {
        Path path = file.toAbsolutePath().normalize();
        if (!(Files.isRegularFile(path) || mac && path.toString().endsWith(".app") && Files.isDirectory(path)))
            throw new IllegalArgumentException("Choose an executable file or Mac .app bundle");
        String id = "local-" + java.util.UUID.randomUUID();
        custom.put(id, path);
        saveActions();
    }

    synchronized void unregister(String id) throws Exception {
        if (custom.remove(id) == null) throw new IllegalArgumentException("Unknown local app");
        saveActions();
    }

    private void saveActions() throws Exception {
        Properties p = new Properties();
        custom.forEach((key, value) -> p.setProperty(key, value.toString()));
        try (var out = Files.newOutputStream(actionsFile)) { p.store(out, "Locally selected launch actions"); }
        try { Files.setPosixFilePermissions(actionsFile, java.util.Set.of(java.nio.file.attribute.PosixFilePermission.OWNER_READ,
                java.nio.file.attribute.PosixFilePermission.OWNER_WRITE)); } catch (UnsupportedOperationException ignored) {}
    }

    @Override public synchronized void launch(String id) throws Exception {
        List<String> command;
        if (id.equals("terminal") && mac) command = List.of("open", "-a", "Terminal");
        else if (id.equals("terminal") && windows) command = List.of("cmd.exe", "/c", "start", "", "cmd.exe");
        else if (id.equals("claude") && mac) command = List.of("osascript", "-e", "tell application \"Terminal\" to do script \"claude\"");
        else if (id.equals("claude") && windows) command = List.of("cmd.exe", "/c", "start", "", "cmd.exe", "/k", "claude");
        else if (custom.containsKey(id) && mac && Files.isDirectory(custom.get(id))) command = List.of("open", "-a", custom.get(id).toString());
        else if (custom.containsKey(id)) command = List.of(custom.get(id).toString());
        else throw new IllegalArgumentException("Unknown action");
        new ProcessBuilder(command).start();
    }
}
