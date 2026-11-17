package com.phonepc.host;

import java.awt.Color;
import java.nio.file.Files;
import javax.imageio.ImageIO;
import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;

/** Tests actual local screen capture without saving pixels or sending any keyboard/mouse input. */
public final class NativeCaptureSmoke {
    public static void main(String[] args) throws Exception {
        var temp = Files.createTempDirectory("phonepc-native-capture-");
        JFrame[] window = new JFrame[1];
        try {
            SwingUtilities.invokeAndWait(() -> {
                JFrame frame = new JFrame("Phone PC capture verification");
                JPanel panel = new JPanel(); panel.setBackground(new Color(183, 71, 37));
                frame.setContentPane(panel); frame.setBounds(80, 80, 420, 320);
                frame.setAlwaysOnTop(true); frame.setVisible(true); window[0] = frame;
            });
            Thread.sleep(1500);
            RealDesktop desktop = new RealDesktop(temp);
            byte[] jpeg = desktop.frame(0, 1280);
            var image = ImageIO.read(new java.io.ByteArrayInputStream(jpeg));
            int expectedPixels = 0;
            for (int y=0; y<image.getHeight(); y++) for (int x=0; x<image.getWidth(); x++) {
                Color c = new Color(image.getRGB(x,y));
                if (Math.abs(c.getRed()-183)<8 && Math.abs(c.getGreen()-71)<8 && Math.abs(c.getBlue()-37)<8) expectedPixels++;
            }
            if (expectedPixels < 500) throw new AssertionError("Capture did not contain test window; check Screen Recording permission");
            System.out.println("PASS: native local AWT capture includes the rendered test window; no pixels saved, no input injected");
        } finally {
            SwingUtilities.invokeAndWait(() -> { if(window[0]!=null) window[0].dispose(); });
            try (var files=Files.walk(temp)) { files.sorted(java.util.Comparator.reverseOrder()).forEach(p -> {try{Files.deleteIfExists(p);}catch(Exception ignored){}}); }
        }
    }
}
