package com.phonepc.host;

import java.awt.BorderLayout;
import java.awt.GridLayout;
import java.net.Inet4Address;
import java.net.NetworkInterface;
import java.net.InetSocketAddress;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

public final class Main {
    public static void main(String[] args) throws Exception {
        String bind = "0.0.0.0";
        if (args.length == 2 && args[0].equals("--bind")) bind = args[1];
        else if (args.length != 0) throw new IllegalArgumentException("Usage: java -jar phone-pc-host.jar [--bind address]");
        if (java.awt.GraphicsEnvironment.isHeadless()) throw new IllegalStateException("A desktop session is required");
        Path dir = Path.of(System.getProperty("user.home"), ".phone-pc-control");
        HostStore store = new HostStore(dir);
        RealDesktop desktop = new RealDesktop(dir);
        HostServer host = new HostServer(new InetSocketAddress(bind, 8443), store, desktop, Main::approve);
        String displayBind = bind;
        SwingUtilities.invokeLater(() -> window(host, store, desktop, displayBind));
        host.start();
    }

    private static boolean approve(String name, String remote) {
        AtomicBoolean answer = new AtomicBoolean(false);
        Runnable prompt = () -> {
            JOptionPane option = new JOptionPane("Allow " + name + " from " + remote + " to view and control this computer?",
                    JOptionPane.QUESTION_MESSAGE, JOptionPane.YES_NO_OPTION);
            var dialog = option.createDialog("Phone PC Control pairing");
            Timer timeout = new Timer(60_000, e -> dialog.dispose());
            timeout.setRepeats(false);
            timeout.start();
            try { dialog.setVisible(true); answer.set(Integer.valueOf(JOptionPane.YES_OPTION).equals(option.getValue())); }
            finally { timeout.stop(); dialog.dispose(); }
        };
        try { if (SwingUtilities.isEventDispatchThread()) prompt.run(); else SwingUtilities.invokeAndWait(prompt); }
        catch (Exception ignored) { return false; }
        return answer.get();
    }

    private static void window(HostServer host, HostStore store, RealDesktop desktop, String bind) {
        JFrame frame = new JFrame("Phone PC Control Host");
        frame.setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
        frame.setSize(620, 610);
        frame.setLayout(new BorderLayout(8, 8));
        JPanel top = new JPanel(new GridLayout(0, 1, 4, 4));
        top.add(new JLabel("HTTPS addresses: " + addresses(bind, host.port())));
        top.add(new JLabel("Certificate SHA-256 fingerprint (verify all 64 characters on phone):"));
        JTextArea fingerprint = new JTextArea(host.fingerprint());
        fingerprint.setEditable(false); fingerprint.setLineWrap(true); fingerprint.setWrapStyleWord(true);
        top.add(fingerprint);
        JLabel code = new JLabel("Pairing code: " + host.currentCode() + " (2 minutes)");
        top.add(code);
        Timer codeRefresh = new Timer(1000, e -> code.setText("Pairing code: " + host.currentCode() + " (2 minutes)"));
        codeRefresh.start();
        top.add(new JLabel("If your IP address changes, regenerate the identity and re-pair before connecting."));
        frame.add(top, BorderLayout.NORTH);

        JTextArea devices = new JTextArea(); devices.setEditable(false);
        Runnable refresh = () -> {
            StringBuilder text = new StringBuilder("Paired devices (select a line to revoke):\n");
            host.devices().forEach((hash, name) -> text.append(name).append("  [").append(hash, 0, 12).append("]\n"));
            devices.setText(text.toString());
        };
        refresh.run();
        Timer deviceRefresh = new Timer(1000, e -> refresh.run());
        deviceRefresh.start();
        frame.add(new JScrollPane(devices), BorderLayout.CENTER);

        JPanel controls = new JPanel(new GridLayout(0, 2, 6, 6));
        JButton regenerate = new JButton("New pairing code");
        regenerate.addActionListener(e -> code.setText("Pairing code: " + host.rotateCode() + " (2 minutes)"));
        controls.add(regenerate);
        JButton revoke = new JButton("Revoke paired device");
        revoke.addActionListener(e -> {
            var entries = host.devices();
            if (entries.isEmpty()) return;
            String[] labels = entries.entrySet().stream().map(x -> x.getValue() + " [" + x.getKey().substring(0, 12) + "]").toArray(String[]::new);
            Object selected = JOptionPane.showInputDialog(frame, "Choose device to revoke", "Revoke",
                    JOptionPane.QUESTION_MESSAGE, null, labels, labels[0]);
            if (selected == null) return;
            int index = java.util.Arrays.asList(labels).indexOf(selected);
            if (index < 0) return;
            try { host.revoke(new ArrayList<>(entries.keySet()).get(index)); refresh.run(); }
            catch (Exception ex) { JOptionPane.showMessageDialog(frame, "Could not revoke device: " + ex.getMessage()); }
        });
        controls.add(revoke);
        JCheckBox input = new JCheckBox("원격 입력 허용", host.inputEnabled());
        input.addActionListener(e -> {
            try { host.setInputEnabled(input.isSelected()); }
            catch (Exception ex) { input.setSelected(host.inputEnabled()); JOptionPane.showMessageDialog(frame, "설정 저장 실패: " + ex.getMessage()); }
        });
        controls.add(input);
        JCheckBox launch = new JCheckBox("프로그램 실행 허용", host.launchEnabled());
        launch.addActionListener(e -> {
            try { host.setLaunchEnabled(launch.isSelected()); }
            catch (Exception ex) { launch.setSelected(host.launchEnabled()); JOptionPane.showMessageDialog(frame, "설정 저장 실패: " + ex.getMessage()); }
        });
        controls.add(launch);
        JButton add = new JButton("Add local app or game");
        add.addActionListener(e -> {
            JFileChooser chooser = new JFileChooser();
            chooser.setFileSelectionMode(JFileChooser.FILES_AND_DIRECTORIES);
            if (chooser.showOpenDialog(frame) == JFileChooser.APPROVE_OPTION) {
                try { desktop.register(chooser.getSelectedFile().toPath()); }
                catch (Exception ex) { JOptionPane.showMessageDialog(frame, "Could not add app: " + ex.getMessage()); }
            }
        });
        controls.add(add);
        JButton remove = new JButton("Remove local app or game");
        remove.addActionListener(e -> {
            List<Desktop.Action> apps = desktop.actions().stream().filter(a -> a.id().startsWith("local-")).toList();
            if (apps.isEmpty()) return;
            String[] labels = apps.stream().map(Desktop.Action::name).toArray(String[]::new);
            Object selected = JOptionPane.showInputDialog(frame, "Choose local action to remove", "Remove",
                    JOptionPane.QUESTION_MESSAGE, null, labels, labels[0]);
            if (selected == null) return;
            int index = java.util.Arrays.asList(labels).indexOf(selected);
            if (index < 0) return;
            try { desktop.unregister(apps.get(index).id()); }
            catch (Exception ex) { JOptionPane.showMessageDialog(frame, "Could not remove app: " + ex.getMessage()); }
        });
        controls.add(remove);
        JButton displayGuide = new JButton("Extended display guide");
        displayGuide.addActionListener(e -> openGuide(frame));
        controls.add(displayGuide);
        JButton gameGuide = new JButton("Game streaming guide");
        gameGuide.addActionListener(e -> openGuide(frame));
        controls.add(gameGuide);
        JButton reset = new JButton("호스트 인증서 재발급");
        reset.addActionListener(e -> {
            int answer = JOptionPane.showConfirmDialog(frame,
                    "서버를 종료하고 호스트 인증서와 모든 기기 등록을 무효화합니다. 휴대폰에서 새 지문을 확인하고 다시 등록해야 합니다. 계속할까요?",
                    "호스트 인증서 재발급", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
            if (answer != JOptionPane.YES_OPTION) return;
            codeRefresh.stop(); deviceRefresh.stop(); host.close();
            try {
                Path backup = store.resetIdentity();
                JOptionPane.showMessageDialog(frame, "기존 인증 정보를 " + backup + "에 보관했습니다. 앱을 다시 실행하고 모든 기기를 새로 등록하세요.");
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(frame, "재발급 준비 실패: " + ex.getMessage() + "\n서버는 종료되었습니다. 앱을 다시 실행하세요.");
            }
            frame.dispose(); System.exit(0);
        });
        controls.add(reset);
        JButton stop = new JButton("Stop server and exit");
        stop.addActionListener(e -> { codeRefresh.stop(); deviceRefresh.stop(); host.close(); frame.dispose(); System.exit(0); });
        controls.add(stop);
        frame.add(controls, BorderLayout.SOUTH);
        frame.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override public void windowClosing(java.awt.event.WindowEvent e) { codeRefresh.stop(); deviceRefresh.stop(); host.close(); frame.dispose(); System.exit(0); }
        });
        frame.setLocationRelativeTo(null);
        frame.setVisible(true);
    }

    private static String addresses(String bind, int port) {
        if (!bind.equals("0.0.0.0")) return "https://" + bind + ":" + port;
        List<String> list = new ArrayList<>();
        try {
            var interfaces = NetworkInterface.getNetworkInterfaces();
            while (interfaces.hasMoreElements()) {
                var network = interfaces.nextElement();
                if (!network.isUp() || network.isLoopback()) continue;
                var addresses = network.getInetAddresses();
                while (addresses.hasMoreElements()) {
                    var address = addresses.nextElement();
                    if (address instanceof Inet4Address && !address.isLinkLocalAddress()) list.add("https://" + address.getHostAddress() + ":" + port);
                }
            }
        } catch (Exception ignored) {}
        return list.isEmpty() ? "No active LAN address" : String.join("   ", list);
    }
    private static void openGuide(JFrame frame) {
        try { java.awt.Desktop.getDesktop().browse(java.net.URI.create("https://github.com/choijunhuk/phone-pc-control/blob/main/docs/companions.md")); }
        catch (Exception ex) { JOptionPane.showMessageDialog(frame, "Could not open guide: " + ex.getMessage()); }
    }
}
