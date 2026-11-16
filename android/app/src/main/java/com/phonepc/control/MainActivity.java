package com.phonepc.control;

import static com.phonepc.control.Api.form;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.ArrayAdapter;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.json.JSONArray;
import org.json.JSONObject;

public final class MainActivity extends Activity {
    private static final int BG = 0xff101820, SURFACE = 0xff1d2a34, TEXT = 0xfff4f3ed, MINT = 0xffa5e4ce, MUTED = 0xffb0c0c8;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final AtomicInteger generation = new AtomicInteger();
    private final AtomicInteger frameLoop = new AtomicInteger();
    private final ThreadPoolExecutor commands = new ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS, new ArrayBlockingQueue<>(16));
    private final ThreadPoolExecutor frames = new ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS, new ArrayBlockingQueue<>(1));
    private SecureHosts storage;
    private final List<Host> hosts = new ArrayList<>();
    private Host active;
    private Api api;
    private JSONObject info;
    private int display, frameWidth = 1280, frameInterval = 250;
    private boolean direct = false, dragging = false, hideLaunch = false, hideGame = false, visible = true, protectScreen = true;
    private LinearLayout root, content;
    private TextView status;
    private RemoteImage remoteImage;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        storage = new SecureHosts(this);
        hideLaunch = getPreferences(0).getBoolean("hideLaunch", false);
        hideGame = getPreferences(0).getBoolean("hideGame", false);
        protectScreen = getPreferences(0).getBoolean("protectScreen", true);
        frameWidth = getPreferences(0).getInt("frameWidth", 1280);
        frameInterval = getPreferences(0).getInt("frameInterval", 250);
        try { hosts.addAll(storage.load()); } catch (Exception e) { error("저장된 PC 정보를 읽지 못했습니다. 앱 데이터를 확인하세요."); }
        home();
    }

    @Override protected void onResume() { super.onResume(); visible = true; if (active != null && api == null) home(); }
    @Override protected void onPause() { visible = false; disconnect(false); super.onPause(); }
    @Override protected void onDestroy() { generation.incrementAndGet(); commands.shutdownNow(); frames.shutdownNow(); super.onDestroy(); }

    private int dp(float n) { return (int) (getResources().getDisplayMetrics().density * n + .5f); }
    private TextView text(String value, int sp, int color) {
        TextView v = new TextView(this);
        v.setText(value); v.setTextSize(sp); v.setTextColor(color); v.setGravity(Gravity.CENTER_VERTICAL);
        return v;
    }
    private void pad(View v, int all) { v.setPadding(dp(all), dp(all), dp(all), dp(all)); }
    private void gap(LinearLayout into, int height) { View v = new View(this); into.addView(v, new LinearLayout.LayoutParams(1, dp(height))); }
    private LinearLayout column() { LinearLayout l = new LinearLayout(this); l.setOrientation(LinearLayout.VERTICAL); return l; }
    private void base(String title, String subtitle, boolean scroll) {
        root = column(); root.setBackgroundColor(BG); root.setPadding(dp(20), dp(16), dp(20), dp(12));
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            int left, top, right, bottom;
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets safe = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime());
                left = safe.left; top = safe.top; right = safe.right; bottom = safe.bottom;
            } else {
                left = insets.getSystemWindowInsetLeft(); top = insets.getSystemWindowInsetTop();
                right = insets.getSystemWindowInsetRight(); bottom = insets.getSystemWindowInsetBottom();
            }
            view.setPadding(dp(20) + left, dp(16) + top, dp(20) + right, dp(12) + bottom);
            return insets;
        });
        setContentView(root);
        TextView heading = text(title, 24, TEXT); heading.setTypeface(null, Typeface.BOLD); root.addView(heading);
        if (subtitle != null) { TextView supporting = text(subtitle, 14, MUTED); root.addView(supporting); }
        gap(root, 16);
        if (scroll) { ScrollView sc = new ScrollView(this); content = column(); sc.setFillViewport(true); sc.addView(content); root.addView(sc, new LinearLayout.LayoutParams(-1, 0, 1)); }
        else { content = column(); root.addView(content, new LinearLayout.LayoutParams(-1, 0, 1)); }
    }
    private Button button(String label, Runnable action) {
        Button b = new Button(this); b.setText(label); b.setTextColor(BG); b.setAllCaps(false); b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(MINT));
        b.setMinHeight(dp(48)); b.setOnClickListener(v -> action.run()); return b;
    }
    private void addButton(LinearLayout parent, String label, Runnable action) { parent.addView(button(label, action), new LinearLayout.LayoutParams(-1, dp(52))); gap(parent, 8); }
    private EditText field(LinearLayout parent, String hint, String value, int type) {
        EditText edit = new EditText(this); edit.setSingleLine(true); edit.setTextColor(TEXT); edit.setHintTextColor(MUTED); edit.setTextSize(16); edit.setHint(hint); edit.setInputType(type); edit.setText(value); edit.setContentDescription(hint);
        parent.addView(edit, new LinearLayout.LayoutParams(-1, dp(56))); gap(parent, 8); return edit;
    }
    private void note(LinearLayout parent, String value) { TextView t = text(value, 14, MUTED); pad(t, 8); parent.addView(t); }
    private void error(String message) { ui.post(() -> { if (!isFinishing()) new AlertDialog.Builder(this).setTitle("연결을 확인하세요").setMessage(message).setPositiveButton("확인", null).show(); }); }
    private String message(Exception e) { String m = e.getMessage(); return m == null || m.trim().isEmpty() ? "PC와 연결할 수 없습니다. 같은 Wi-Fi와 PC 앱 실행 상태를 확인하세요." : m; }
    private void status(String value) { if (status != null) status.setText(value); }

    private void home() {
        generation.incrementAndGet(); frameLoop.incrementAndGet();
        getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        active = null; api = null; info = null; remoteImage = null;
        base("내 컴퓨터", "같은 Wi-Fi의 PC에 안전하게 연결합니다", true);
        if (hosts.isEmpty()) note(content, "연결된 PC가 없습니다. PC에서 호스트 앱을 실행하고 연결 코드를 확인하세요.");
        for (Host host : new ArrayList<>(hosts)) {
            LinearLayout card = column(); card.setBackgroundColor(SURFACE); pad(card, 12);
            TextView name = text(host.name, 18, TEXT); card.addView(name);
            card.addView(text(host.address, 14, MUTED));
            addButton(card, "연결", () -> connect(host));
            addButton(card, "이 PC 잊기", () -> new AlertDialog.Builder(this).setTitle("PC를 잊을까요?").setMessage("이 휴대폰에 저장된 연결 토큰을 삭제합니다. PC에서도 기기를 취소할 수 있습니다.")
                    .setNegativeButton("취소", null).setPositiveButton("삭제", (d,w) -> { hosts.remove(host); try { storage.save(hosts); home(); } catch (Exception e) { error(message(e)); } }).show());
            content.addView(card); gap(content, 12);
        }
        addButton(content, "컴퓨터 추가", this::pairForm);
        if (!hideGame) addButton(content, "게임 스트리밍 · Moonlight", this::gameStreaming);
        addButton(content, "설정", this::settings);
    }

    private void pairForm() {
        getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        base("컴퓨터 추가", "PC 화면에서 주소·인증서 지문·일회용 코드를 확인하세요", true);
        note(content, "PC가 연결 요청을 보여주면 PC에서 직접 승인해야 합니다. QR 연결은 추후 지원합니다.");
        EditText address = field(content, "PC HTTPS 주소 (예: 192.168.0.10:8443)", "", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        EditText fingerprint = field(content, "SHA-256 인증서 지문 64자리", "", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        EditText code = field(content, "PC 일회용 코드", "", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        EditText name = field(content, "휴대폰 이름 (PC 승인 화면에 표시)", android.os.Build.MODEL, InputType.TYPE_CLASS_TEXT);
        status = text("", 14, MINT); content.addView(status);
        addButton(content, "PC에 연결 요청", () -> {
            final Host pending;
            try {
                String n = name.getText().toString().trim(), c = code.getText().toString().trim();
                if (n.isEmpty() || n.length() > 80 || c.isEmpty() || c.length() > 100) throw new IllegalArgumentException("휴대폰 이름과 PC 코드를 확인하세요.");
                pending = new Host(Host.address(address.getText().toString()), Host.fingerprint(fingerprint.getText().toString()), n, null);
            } catch (Exception e) { error(message(e)); return; }
            int epoch = generation.incrementAndGet();
            status("PC 승인 대기 중… 최대 70초");
            frames.execute(() -> {
                try {
                    JSONObject paired = new Api(pending).pair(code.getText().toString().trim(), pending.name);
                    String token = paired.getString("token");
                    if (token.trim().isEmpty() || token.length() > 512) throw new IllegalStateException("PC 토큰 응답이 올바르지 않습니다.");
                    String hostName = paired.optString("hostName", pending.address);
                    Host saved = new Host(pending.address, pending.fingerprint, hostName, token);
                    if (generation.get() != epoch || !visible) return;
                    ui.post(() -> {
                        if (generation.get() != epoch || !visible) return;
                        List<Host> next = new ArrayList<>(hosts);
                        next.removeIf(h -> h.address.equals(saved.address)); next.add(saved);
                        try { storage.save(next); hosts.clear(); hosts.addAll(next); connect(saved); } catch (Exception e) { error(message(e)); }
                    });
                } catch (Exception e) { showError(epoch, e); }
            });
        });
        addButton(content, "뒤로", this::home);
    }

    private void connect(Host host) {
        disconnect(false);
        active = host; api = new Api(host); display = 0;
        int epoch = generation.incrementAndGet();
        base(host.name, "PC 정보 확인 중…", false);
        status = text("연결 중…", 14, MINT); content.addView(status);
        addButton(content, "취소하고 PC 목록으로", () -> { disconnect(true); home(); });
        frames.execute(() -> {
            try {
                JSONObject received = api.info();
                if (received.optInt("protocol") != 1) throw new IllegalStateException("PC 프로토콜 버전이 맞지 않습니다.");
                if (generation.get() != epoch || !visible) return;
                ui.post(() -> { if (generation.get() == epoch && visible) { info = received; connected(epoch); } });
            } catch (Exception e) { showError(epoch, e); }
        });
    }

    private void showError(int epoch, Exception e) {
        if (generation.get() != epoch || !visible) return;
        ui.post(() -> { if (generation.get() == epoch && visible) { status("연결 오류"); error(message(e) + "\n주소·인증서 지문·PC 승인 상태를 확인한 뒤 다시 연결하세요."); } });
    }

    private void connected(int epoch) {
        if (protectScreen) getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        else getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        int loop = frameLoop.incrementAndGet();
        String hostName = info.optString("hostName", active.name);
        base(hostName, "원격 화면 · 같은 Wi-Fi", false);
        LinearLayout toolbar = new LinearLayout(this); toolbar.setGravity(Gravity.CENTER_VERTICAL); content.addView(toolbar);
        JSONArray displays = info.optJSONArray("displays");
        if (displays != null && displays.length() > 0) {
            Spinner picker = new Spinner(this); List<String> labels = new ArrayList<>();
            for (int i = 0; i < displays.length(); i++) labels.add(displays.optJSONObject(i).optString("name", "화면 " + (i + 1)));
            ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, labels); adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item); picker.setAdapter(adapter);
            for (int i = 0; i < displays.length(); i++) if (displays.optJSONObject(i).optInt("id", i) == display) { picker.setSelection(i); break; }
            picker.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
                @Override public void onNothingSelected(android.widget.AdapterView<?> parent) { }
                @Override public void onItemSelected(android.widget.AdapterView<?> parent, View view, int position, long id) { display = displays.optJSONObject(position).optInt("id", position); }
            });
            toolbar.addView(picker, new LinearLayout.LayoutParams(0, dp(48), 1));
        }
        Button mode = button("터치패드", () -> { direct = !direct; connected(epoch); });
        mode.setText(direct ? "직접 터치" : "터치패드"); toolbar.addView(mode, new LinearLayout.LayoutParams(dp(112), dp(48)));
        remoteImage = new RemoteImage(); remoteImage.setBackgroundColor(Color.BLACK); content.addView(remoteImage, new LinearLayout.LayoutParams(-1, 0, 1));
        status = text("화면 불러오는 중…", 14, MUTED); content.addView(status);
        LinearLayout bottom = new LinearLayout(this); content.addView(bottom);
        rowButton(bottom, "키보드", this::keyboard);
        rowButton(bottom, "도구", this::tools);
        rowButton(bottom, "연결 해제", () -> { disconnect(true); home(); });
        JSONObject cap = info.optJSONObject("capabilities");
        if (cap != null && !cap.optBoolean("input", true)) status("PC에서 입력 권한이 꺼져 있습니다.");
        poll(epoch, loop);
    }

    private void rowButton(LinearLayout row, String title, Runnable action) { Button b = button(title, action); b.setTextSize(12); row.addView(b, new LinearLayout.LayoutParams(0, dp(50), 1)); }

    private void tools() {
        List<String> labels = new ArrayList<>(); List<Runnable> actions = new ArrayList<>();
        labels.add("왼쪽 클릭"); actions.add(() -> sendInput(form("type","click","button","left")));
        labels.add("오른쪽 클릭"); actions.add(() -> sendInput(form("type","click","button","right")));
        labels.add(dragging ? "드래그 종료" : "드래그 시작"); actions.add(() -> { dragging = !dragging; sendInput(form("type","button","button","left","down", Boolean.toString(dragging))); });
        labels.add("위로 스크롤"); actions.add(() -> sendInput(form("type","scroll","amount","-3")));
        labels.add("아래로 스크롤"); actions.add(() -> sendInput(form("type","scroll","amount","3")));
        labels.add("화면 목록 새로고침"); actions.add(this::refreshInfo);
        if (!hideLaunch) { labels.add("PC 앱 실행"); actions.add(this::actions); }
        if (!hideGame) { labels.add("게임 스트리밍 · Moonlight"); actions.add(this::gameStreaming); }
        labels.add("설정"); actions.add(this::settings);
        new AlertDialog.Builder(this).setTitle("원격 조작 도구").setItems(labels.toArray(new String[0]), (d,i) -> actions.get(i).run())
                .setNegativeButton("닫기", null).show();
    }

    private void poll(int epoch, int loop) {
        if (generation.get() != epoch || frameLoop.get() != loop || !visible || api == null || remoteImage == null) return;
        try {
            frames.execute(() -> {
                try {
                    if (generation.get() != epoch || frameLoop.get() != loop || !visible) return;
                    Bitmap bitmap = api.frame(display, frameWidth);
                    if (generation.get() != epoch || frameLoop.get() != loop || !visible) { bitmap.recycle(); return; }
                    ui.post(() -> { if (generation.get() == epoch && frameLoop.get() == loop && visible && remoteImage != null) { remoteImage.setImageBitmap(bitmap); status("연결됨 · " + bitmap.getWidth() + "×" + bitmap.getHeight()); } else bitmap.recycle(); });
                    ui.postDelayed(() -> poll(epoch, loop), frameInterval);
                } catch (Exception e) { showError(epoch, e); }
            });
        } catch (java.util.concurrent.RejectedExecutionException ignored) { }
    }

    private void sendInput(Map<String,String> values) {
        Api current = api; int epoch = generation.get();
        if (current == null || !visible) return;
        try { commands.execute(() -> { if (generation.get() != epoch || !visible) return; try { current.input(values); } catch (Exception e) { showError(epoch, e); } }); }
        catch (java.util.concurrent.RejectedExecutionException ignored) { status("입력이 밀려 잠시 기다리는 중…"); }
    }

    private final class RemoteImage extends ImageView {
        private float lastX, lastY, downX, downY, remainderX, remainderY, lastScrollY, scrollRemainder;
        private long downAt, lastMove; private boolean multiTouch;
        RemoteImage() { super(MainActivity.this); setScaleType(ScaleType.FIT_CENTER); setContentDescription("PC 원격 화면. 터치패드 모드에서 이동하고 탭하여 클릭합니다."); setClickable(true); }
        @Override public boolean performClick() { super.performClick(); sendInput(form("type","click","button","left")); return true; }
        @Override public boolean onTouchEvent(MotionEvent event) {
            if (getDrawable() == null || info == null) return false;
            float x = event.getX(), y = event.getY();
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) { lastX = downX = x; lastY = downY = y; downAt = System.currentTimeMillis(); multiTouch = false; return true; }
            if (action == MotionEvent.ACTION_POINTER_DOWN && event.getPointerCount() == 2) { multiTouch = true; lastScrollY = (event.getY(0) + event.getY(1)) / 2; scrollRemainder = 0; return true; }
            if (action == MotionEvent.ACTION_POINTER_UP) { multiTouch = true; return true; }
            if (action == MotionEvent.ACTION_MOVE) {
                if (event.getPointerCount() >= 2) {
                    float centerY = (event.getY(0) + event.getY(1)) / 2;
                    scrollRemainder += (lastScrollY - centerY) / dp(24);
                    int steps = Math.max(-20, Math.min(20, (int) scrollRemainder));
                    if (steps != 0) { sendInput(form("type","scroll","amount",String.valueOf(steps))); scrollRemainder -= steps; }
                    lastScrollY = centerY; return true;
                }
                if (multiTouch) return true;
                if (System.currentTimeMillis() - lastMove < 45) return true;
                lastMove = System.currentTimeMillis();
                if (direct) {
                    float[] point = map(x, y); if (point != null) sendInput(form("type","move","display",String.valueOf(display),"x",String.valueOf(point[0]),"y",String.valueOf(point[1])));
                } else {
                    JSONObject d = selectedDisplay();
                    if (d != null) {
                        remainderX += (x - lastX) * d.optInt("width", 1280) / Math.max(1, getWidth());
                        remainderY += (y - lastY) * d.optInt("height", 720) / Math.max(1, getHeight());
                        int dx = TouchMath.delta(remainderX);
                        int dy = TouchMath.delta(remainderY);
                        remainderX -= dx; remainderY -= dy;
                        if (dx != 0 || dy != 0) sendInput(form("type","relative","display",String.valueOf(display),"dx",String.valueOf(dx),"dy",String.valueOf(dy)));
                    }
                }
                lastX = x; lastY = y; return true;
            }
            if (action == MotionEvent.ACTION_UP) {
                if (multiTouch) return true;
                if (Math.hypot(x-downX, y-downY) < dp(12) && System.currentTimeMillis() - downAt < 500) {
                    if (direct) { float[] point = map(x, y); if (point == null) return true; sendInput(form("type","move","display",String.valueOf(display),"x",String.valueOf(point[0]),"y",String.valueOf(point[1]))); }
                    performClick();
                }
                return true;
            }
            return action == MotionEvent.ACTION_CANCEL;
        }
        private float[] map(float x, float y) {
            return TouchMath.normalized(x, y, getWidth(), getHeight(), getDrawable().getIntrinsicWidth(), getDrawable().getIntrinsicHeight());
        }
    }
    private JSONObject selectedDisplay() {
        JSONArray ds = info == null ? null : info.optJSONArray("displays");
        if (ds == null) return null;
        for (int i=0; i<ds.length(); i++) if (ds.optJSONObject(i).optInt("id", i) == display) return ds.optJSONObject(i);
        return null;
    }

    private void keyboard() {
        if (api == null) return;
        EditText input = new EditText(this); input.setTextColor(TEXT); input.setHint("보낼 텍스트 (최대 4000자)"); input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        LinearLayout layout = column(); pad(layout, 16); layout.addView(input);
        note(layout, "확정한 한글/문자를 PC 클립보드에 잠시 넣어 붙여넣습니다. 기존 클립보드 복원은 PC 환경에 따라 제한될 수 있습니다.");
        new AlertDialog.Builder(this).setTitle("PC 키보드").setView(layout).setPositiveButton("텍스트 보내기", (d,w) -> {
            String value = input.getText().toString(); if (value.length() > 4000) error("텍스트는 4000자 이하로 입력하세요."); else if (!value.isEmpty()) sendInput(form("type","text","text",value));
        }).setNeutralButton("특수 키", (d,w) -> specialKeys()).setNegativeButton("취소", null).show();
    }
    private void specialKeys() {
        String[] keys = {"ENTER","ESC","TAB","BACKSPACE","UP","DOWN","LEFT","RIGHT","HOME","END","DELETE","CTRL+C","CTRL+V","CTRL+Z","META+C","META+V"};
        new AlertDialog.Builder(this).setTitle("특수 키").setItems(keys, (d,which) -> {
            String[] parts = keys[which].split("\\+");
            sendInput(parts.length == 1 ? form("type","key","key",parts[0]) : form("type","key","key",parts[1],"modifiers",parts[0]));
        }).setNegativeButton("닫기",null).show();
    }

    private void actions() {
        if (api == null || info == null) return;
        if (hideLaunch) { error("앱 실행 버튼이 설정에서 숨겨져 있습니다. 설정에서 다시 표시하세요."); return; }
        JSONObject cap = info.optJSONObject("capabilities");
        if (cap != null && !cap.optBoolean("launch", false)) { error("PC에서 앱 실행 권한이 꺼져 있습니다. PC 설정을 확인하세요."); return; }
        JSONArray list = info.optJSONArray("actions");
        if (list == null || list.length() == 0) { error("PC에 등록된 실행 항목이 없습니다. PC 설정에서 앱을 등록하세요."); return; }
        String[] names = new String[list.length()];
        for (int i=0; i<list.length(); i++) names[i] = list.optJSONObject(i).optString("name", "항목 " + (i+1));
        new AlertDialog.Builder(this).setTitle("PC에서 실행").setItems(names, (d,which) -> {
            String id = list.optJSONObject(which).optString("id"); Api current = api; int epoch = generation.get();
            try { commands.execute(() -> { if (epoch != generation.get() || !visible) return; try { current.launch(id); if (epoch == generation.get()) ui.post(() -> status(names[which] + " 실행 요청 완료")); } catch (Exception e) { showError(epoch,e); } }); }
            catch (java.util.concurrent.RejectedExecutionException ignored) { status("입력이 밀려 잠시 기다리는 중…"); }
        }).setNegativeButton("취소",null).show();
    }

    private void refreshInfo() {
        Api current = api; int epoch = generation.get();
        if (current == null) return;
        frameLoop.incrementAndGet();
        status("PC 화면 목록 새로고침 중…");
        try { frames.execute(() -> {
            try {
                JSONObject latest = current.info();
                if (latest.optInt("protocol") != 1) throw new IllegalStateException("PC 프로토콜 버전이 맞지 않습니다.");
                ui.post(() -> { if (epoch == generation.get() && visible) { info = latest; JSONArray ds = latest.optJSONArray("displays");
                    boolean found = false; if (ds != null) for (int i=0; i<ds.length(); i++) if (ds.optJSONObject(i).optInt("id", i) == display) found = true;
                    if (!found && ds != null && ds.length() > 0) display = ds.optJSONObject(0).optInt("id", 0);
                    connected(epoch); } });
            } catch (Exception e) { showError(epoch, e); }
        }); } catch (java.util.concurrent.RejectedExecutionException ignored) { status("화면 요청이 진행 중입니다. 다시 시도하세요."); }
    }

    private void gameStreaming() {
        new AlertDialog.Builder(this).setTitle("Moonlight 게임 스트리밍")
                .setMessage("고화질 게임 화면·오디오·컨트롤러는 별도 Moonlight 앱과 PC의 Sunshine 호스트를 사용합니다. 이 앱의 PC 페어링과 별개로 Moonlight에서 다시 연결해야 합니다. Mac 게임패드 지원은 제한될 수 있습니다.")
                .setNegativeButton("취소", null).setPositiveButton("계속", (d,w) -> {
                    Intent launch = getPackageManager().getLaunchIntentForPackage("com.limelight");
                    if (launch != null) startActivity(launch);
                    else startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=com.limelight")));
                }).show();
    }

    private void settings() {
        getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        boolean connected = api != null && info != null;
        frameLoop.incrementAndGet(); remoteImage = null;
        base("설정", "내 휴대폰의 화면·입력 환경", true);
        CheckBox hide = new CheckBox(this); hide.setText("앱 실행 버튼 숨기기"); hide.setTextColor(TEXT); hide.setChecked(hideLaunch); hide.setOnCheckedChangeListener((b,checked) -> { hideLaunch = checked; getPreferences(0).edit().putBoolean("hideLaunch",checked).apply(); }); content.addView(hide);
        note(content, "표시만 바꿉니다. PC의 실행 권한은 PC 호스트 설정에서 관리합니다.");
        CheckBox game = new CheckBox(this); game.setText("Moonlight 바로가기 숨기기"); game.setTextColor(TEXT); game.setChecked(hideGame); game.setOnCheckedChangeListener((b,checked) -> { hideGame = checked; getPreferences(0).edit().putBoolean("hideGame",checked).apply(); }); content.addView(game);
        CheckBox privacy = new CheckBox(this); privacy.setText("원격 화면 캡처 차단"); privacy.setTextColor(TEXT); privacy.setChecked(protectScreen); privacy.setOnCheckedChangeListener((b,checked) -> { protectScreen = checked; getPreferences(0).edit().putBoolean("protectScreen",checked).apply(); }); content.addView(privacy);
        note(content, "기본은 캡처 차단입니다. 끄면 휴대폰 스크린샷·화면 공유에 PC 화면이 포함될 수 있습니다.");
        addButton(content, "화면 화질: " + frameWidth + "px", () -> new AlertDialog.Builder(this).setTitle("화면 폭").setItems(new String[]{"640px", "1280px", "1920px"}, (d,i) -> {
            frameWidth = new int[]{640,1280,1920}[i]; getPreferences(0).edit().putInt("frameWidth",frameWidth).apply(); settings(); }).show());
        addButton(content, "화면 갱신: " + (1000 / frameInterval) + " fps", () -> new AlertDialog.Builder(this).setTitle("화면 갱신 속도").setItems(new String[]{"2 fps", "4 fps", "8 fps"}, (d,i) -> {
            frameInterval = new int[]{500,250,125}[i]; getPreferences(0).edit().putInt("frameInterval",frameInterval).apply(); settings(); }).show());
        JSONObject cap = info == null ? null : info.optJSONObject("capabilities");
        note(content, "지원 상태: 화면 " + support(cap,"screen") + " · 입력 " + support(cap,"input") + " · 앱 실행 " + support(cap,"launch"));
        note(content, "앱 자체는 오디오 전달 · 게임패드 · 가상 화면 생성 · 별도 터미널을 지원하지 않습니다. PC에 이미 추가된 가상 모니터는 화면 목록 새로고침 후 볼 수 있습니다. Claude Code는 PC에 등록된 터미널 실행 항목을 통해 원격 화면에서 사용할 수 있습니다.");
        addButton(content, connected ? "원격 화면으로" : "뒤로", () -> { if (connected) connected(generation.get()); else home(); });
    }
    private String support(JSONObject cap, String key) { return cap == null ? "연결 후 확인" : cap.optBoolean(key, false) ? "가능" : "PC에서 비활성"; }

    private void disconnect(boolean user) {
        generation.incrementAndGet(); frameLoop.incrementAndGet();
        Api previous = api; api = null; info = null; remoteImage = null; dragging = false;
        commands.getQueue().clear(); frames.getQueue().clear();
        if (previous != null) {
            try { commands.execute(() -> { try { previous.input(form("type","release")); } catch (Exception ignored) { } try { previous.disconnect(); } catch (Exception ignored) { } }); }
            catch (java.util.concurrent.RejectedExecutionException ignored) { }
        }
        if (user) status("연결 해제됨");
    }
}
