package com.khiemthi.dienthoai;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** The screen of a fake call: the same layout, buttons and keys as the real call screen. */
public class FakeCallActivity extends Activity implements FakeCallService.Listener {
    static boolean resumed;
    static long pausedAt;

    private PhoneAppearance ui;
    private final Handler main = new Handler(Looper.getMainLooper());
    private TextView title, origin, sim, status, digits;
    private LinearLayout dialPad, ringingPanel, callPanel;
    private Button answerButton, keypadButton, speakerButton, micButton, holdButton, audioButton;
    private PowerManager.WakeLock proximity;
    private boolean padShown, focused, endedShown;
    private int lastState = -1;
    private ToneGenerator tones;

    private final Runnable tick = new Runnable() {
        @Override public void run() { updateStatus(); main.postDelayed(this, 1000); }
    };

    private int dp(int v) { return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics())); }

    @SuppressWarnings("deprecation")
    @Override protected void onCreate(Bundle savedInstanceState) {
        PhoneAppearance.applyDayNightTheme(this);
        super.onCreate(savedInstanceState);
        ui = new PhoneAppearance(this);
        ui.applyWindowBars(this, true);
        if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true); }
        else getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(ui.callBg);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets b = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                v.setPadding(b.left, b.top, b.right, b.bottom);
            } else {
                v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(), insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            }
            return insets;
        });

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.VERTICAL);
        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setGravity(Gravity.CENTER);
        info.setPadding(dp(16), dp(12), dp(16), dp(8));
        title = text(30, true, Color.WHITE);
        origin = text(20, false, Color.WHITE);
        sim = text(20, false, Color.parseColor("#A5D6A7"));
        status = text(20, false, Color.WHITE);
        info.addView(title); info.addView(origin); info.addView(sim); info.addView(status);
        top.addView(info, new LinearLayout.LayoutParams(-1, 0, 1f));
        dialPad = buildDialPad();
        dialPad.setVisibility(View.GONE);
        top.addView(dialPad, new LinearLayout.LayoutParams(-1, 0, 3f));
        root.addView(top, new LinearLayout.LayoutParams(-1, 0, 1f));

        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.VERTICAL);
        ringingPanel = new LinearLayout(this);
        ringingPanel.setPadding(dp(8), dp(4), dp(8), dp(8));
        answerButton = big("Trả lời", "#1B7A54", v -> FakeCallService.command(this, FakeCallService.ACTION_ANSWER));
        answerButton.setFocusable(true);
        ringingPanel.addView(answerButton, cell());
        ringingPanel.addView(big("Từ chối", "#C62828", v -> FakeCallService.command(this, FakeCallService.ACTION_REJECT)), cell());
        bottom.addView(ringingPanel, new LinearLayout.LayoutParams(-1, -1));

        callPanel = new LinearLayout(this);
        callPanel.setOrientation(LinearLayout.VERTICAL);
        callPanel.setPadding(dp(8), dp(4), dp(8), dp(8));
        keypadButton = big("Bàn phím", "#1D2E27", v -> { padShown = !padShown; dialPad.setVisibility(padShown ? View.VISIBLE : View.GONE); render(); say(padShown ? "Đã hiện bàn phím" : "Đã ẩn bàn phím"); });
        speakerButton = big("Loa ngoài", "#1D2E27", v -> FakeCallService.command(this, FakeCallService.ACTION_SPEAKER));
        micButton = big("Micrô", "#1D2E27", v -> FakeCallService.command(this, FakeCallService.ACTION_MUTE));
        holdButton = big("Giữ máy", "#1D2E27", v -> FakeCallService.command(this, FakeCallService.ACTION_HOLD));
        audioButton = big("Âm thanh", "#1D2E27", v -> {
            if (PhoneHost.cycleAudioOutput(this)) say("Đã chuyển đầu ra âm thanh");
            else FakeCallService.command(this, FakeCallService.ACTION_SPEAKER);
        });
        audioButton.setContentDescription("Chuyển đầu ra âm thanh, loa trong, loa ngoài hoặc tai nghe");
        Button end = big("Kết thúc", "#C62828", v -> FakeCallService.command(this, FakeCallService.ACTION_END));
        callPanel.addView(row(keypadButton, speakerButton, micButton), new LinearLayout.LayoutParams(-1, 0, 1f));
        callPanel.addView(row(holdButton, audioButton, end), new LinearLayout.LayoutParams(-1, 0, 1f));
        bottom.addView(callPanel, new LinearLayout.LayoutParams(-1, -1));
        root.addView(bottom, new LinearLayout.LayoutParams(-1, 0, 1f));

        setContentView(root);
        root.requestApplyInsets();
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        if (pm != null && pm.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)) {
            proximity = pm.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "dienthoai:fakeproximity");
        }
    }

    private TextView text(int size, boolean bold, int color) {
        TextView t = new TextView(this);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setGravity(Gravity.CENTER);
        if (bold) t.setTypeface(null, Typeface.BOLD);
        return t;
    }

    private Button big(String label, String color, View.OnClickListener click) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(20);
        ui.styleCallButton(b, Color.parseColor(color), Color.WHITE);
        b.setOnClickListener(click);
        return b;
    }

    private LinearLayout.LayoutParams cell() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 1f);
        lp.setMargins(dp(6), dp(6), dp(6), dp(6));
        return lp;
    }

    private LinearLayout row(View... views) {
        LinearLayout r = new LinearLayout(this);
        for (View v : views) r.addView(v, cell());
        return r;
    }

    private void say(String t) { PhoneHost.speak(this, title, t, true); }

    private LinearLayout buildDialPad() {
        LinearLayout pad = new LinearLayout(this);
        pad.setOrientation(LinearLayout.VERTICAL);
        digits = text(24, false, Color.WHITE);
        digits.setContentDescription("Các phím đã bấm");
        pad.addView(digits, new LinearLayout.LayoutParams(-1, -2));
        String[] keys = {"1", "2", "3", "4", "5", "6", "7", "8", "9", "*", "0", "#"};
        for (int r = 0; r < 4; r++) {
            LinearLayout row = new LinearLayout(this);
            for (int c = 0; c < 3; c++) {
                final String k = keys[r * 3 + c];
                Button b = big(k, "#263238", null);
                b.setContentDescription(KeyEcho.word(k.charAt(0)));
                KeyTouch.attach(b, () -> {
                    KeyEffects.play(b, k.charAt(0), false);
                    tone(k.charAt(0));
                });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 1f);
                lp.setMargins(dp(2), dp(2), dp(2), dp(2));
                row.addView(b, lp);
            }
            pad.addView(row, new LinearLayout.LayoutParams(-1, 0, 1f));
        }
        return pad;
    }

    private void tone(char c) {
        try {
            if (tones == null) tones = new ToneGenerator(AudioManager.STREAM_VOICE_CALL, 70);
            int t = c == '*' ? ToneGenerator.TONE_DTMF_S : c == '#' ? ToneGenerator.TONE_DTMF_P : ToneGenerator.TONE_DTMF_0 + (c - '0');
            tones.startTone(t, 150);
        } catch (Exception ignored) {}
        digits.append(String.valueOf(c));
        String s = KeyEcho.text(Prefs.integer(this, Prefs.KEY_ECHO), c, digits.getText().toString());
        if (!s.isEmpty()) digits.announceForAccessibility(s);
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        FakeCallService.addListener(this);
        render();
        main.post(tick);
    }

    @Override protected void onPause() {
        resumed = false;
        pausedAt = SystemClock.elapsedRealtime();
        FakeCallService.removeListener(this);
        main.removeCallbacks(tick);
        releaseProximity();
        super.onPause();
    }

    @Override protected void onDestroy() {
        if (tones != null) tones.release();
        super.onDestroy();
    }

    @Override public void onFakeChanged() { main.post(this::render); }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && FakeCallService.state == FakeCallService.RINGING) focusAnswer();
    }

    private void focusAnswer() {
        Runnable go = () -> {
            if (!answerButton.isShown()) return;
            answerButton.requestFocus();
            answerButton.performAccessibilityAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null);
        };
        answerButton.postDelayed(go, 300);
        answerButton.postDelayed(go, 1200);
    }

    private void render() {
        FakeCalls.Call c = FakeCallService.call;
        int state = FakeCallService.state;
        if (c == null || state == 0 || state == FakeCallService.ENDED) { showEnded(); return; }
        boolean ringing = state == FakeCallService.RINGING;
        title.setText(c.who());
        title.setContentDescription(c.name.isEmpty() && !c.number.isEmpty() ? "Số " + PhoneNumbers.spoken(c.number) : c.who());
        StringBuilder o = new StringBuilder();
        if (!c.name.isEmpty() && !c.number.isEmpty()) o.append(PhoneNumbers.pretty(c.number));
        if (!c.network().isEmpty()) o.append(o.length() > 0 ? " · " : "").append("Nhà mạng: ").append(c.network());
        origin.setText(o);
        origin.setVisibility(o.length() > 0 && !padShown ? View.VISIBLE : View.GONE);
        String simName = FakeCallService.simName(this);
        sim.setText(simName.isEmpty() ? "" : (ringing ? "Gọi đến " : "Qua ") + simName);
        sim.setVisibility(simName.isEmpty() || padShown ? View.GONE : View.VISIBLE);
        ringingPanel.setVisibility(ringing ? View.VISIBLE : View.GONE);
        callPanel.setVisibility(ringing ? View.GONE : View.VISIBLE);
        if (ringing && !focused) { focused = true; focusAnswer(); }
        setTitle((ringing ? "Cuộc gọi đến: " : "Cuộc gọi: ") + c.who());
        keypadButton.setText(padShown ? "Ẩn bàn phím" : "Bàn phím");
        boolean speaker = FakeCallService.speaker, muted = FakeCallService.muted, held = FakeCallService.held;
        speakerButton.setText(speaker ? "Loa ngoài\nĐang bật" : "Loa ngoài\nĐang tắt");
        speakerButton.setContentDescription(speaker ? "Loa ngoài, đang bật" : "Loa ngoài, đang tắt");
        micButton.setText(muted ? "Micrô\nĐang tắt" : "Micrô\nĐang bật");
        micButton.setContentDescription(muted ? "Micrô đang tắt, người kia không nghe bạn. Bấm để bật" : "Micrô đang bật. Bấm để tắt");
        holdButton.setText(held ? "Tiếp tục\nĐang giữ" : "Giữ máy");
        holdButton.setContentDescription(held ? "Cuộc gọi đang giữ máy. Bấm để tiếp tục" : "Giữ máy");
        holdButton.setBackgroundColor(Color.parseColor(held ? "#E65100" : "#37474F"));
        updateStatus();
        if (state != lastState) {
            if (lastState == FakeCallService.RINGING && state == FakeCallService.ACTIVE) say("Đã kết nối");
            lastState = state;
        }
        if (!ringing && !speaker && !padShown && Prefs.bool(this, Prefs.PROXIMITY)) acquireProximity(); else releaseProximity();
    }

    private void updateStatus() {
        if (FakeCallService.state == FakeCallService.RINGING) { status.setText("Cuộc gọi đến"); status.setContentDescription("Cuộc gọi đến"); return; }
        if (FakeCallService.state != FakeCallService.ACTIVE) return;
        long sec = (System.currentTimeMillis() - FakeCallService.answeredAt) / 1000;
        String t = String.format(java.util.Locale.US, "%02d:%02d", sec / 60, sec % 60);
        if (FakeCallService.held) {
            status.setText("Đang giữ máy · " + t);
            status.setContentDescription("Đang giữ máy, đã gọi " + PhoneNumbers.duration(sec));
        } else {
            status.setText(t);
            status.setContentDescription("Đã gọi " + PhoneNumbers.duration(sec));
        }
    }

    private void showEnded() {
        if (endedShown) return;
        endedShown = true;
        releaseProximity();
        ringingPanel.setVisibility(View.GONE);
        callPanel.setVisibility(View.GONE);
        dialPad.setVisibility(View.GONE);
        status.setText("Cuộc gọi đã kết thúc");
        say("Cuộc gọi đã kết thúc");
        main.postDelayed(this::finish, 1500);
    }

    private void acquireProximity() { if (proximity != null && !proximity.isHeld()) proximity.acquire(60 * 60 * 1000L); }

    private void releaseProximity() { if (proximity != null && proximity.isHeld()) proximity.release(); }


}
