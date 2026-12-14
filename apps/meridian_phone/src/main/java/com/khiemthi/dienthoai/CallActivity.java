package com.khiemthi.dienthoai;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.ContactsContract;
import android.telecom.Call;
import android.telecom.PhoneAccountHandle;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Arrays;
import java.util.List;

/**
 * Full-screen call screen, two halves.
 * Ringing — top: who is calling, their network, the SIM it rings on, a warning for unknown numbers;
 *           bottom: Từ chối / Trả lời, plus Từ chối & nhắn tin nhanh qua Meridian SMS.
 * Call Waiting — 3 tách biệt: Giữ máy này & nghe, Cúp máy này & nghe, Từ chối người mới.
 * In a call — top: name or number with its network, the SIM in use, time; the keypad opens here, above the buttons;
 *             bottom, two rows: Bàn phím, Loa ngoài, Micrô / Thêm số (gọi nhóm), Ghi âm, Kết thúc.
 */
public class CallActivity extends Activity implements CallManager.Listener {
    private static final int REQ_PICK = 20;
    private static final List<String> QUICK_REJECT_MESSAGES = Arrays.asList(
            "Tôi đang bận, sẽ gọi lại sau.",
            "Đang đi đường, nhắn tin giúp tôi.",
            "Đang họp, lát nữa tôi gọi lại.",
            "Không tiện nghe máy lúc này.",
            "Đọc nội dung tin nhắn bằng giọng nói"
    );

    private PhoneAppearance ui;
    private final Handler main = new Handler(Looper.getMainLooper());
    private TextView title, origin, sim, status, warning, digits;
    private LinearLayout infoBox, dialPad, ringingPanel, waitingPanel, callPanel, simPanel;
    private Button answerButton, rejectSmsButton, waitingHoldAnswerButton;
    private Call focusedFor;   // the ringing/waiting call whose default button was focused
    private Button keypadButton, speakerButton, micButton, addButton, recordButton;
    private PowerManager.WakeLock proximity;
    private Call simPanelFor;
    private int lastState = -1;
    private boolean ended, padShown;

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

        // ---------- top half ----------
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.VERTICAL);
        infoBox = new LinearLayout(this);
        infoBox.setOrientation(LinearLayout.VERTICAL);
        infoBox.setGravity(Gravity.CENTER);
        infoBox.setPadding(dp(16), dp(12), dp(16), dp(8));
        title = text(30, true, Color.WHITE);
        origin = text(20, false, Color.WHITE);
        sim = text(20, false, Color.parseColor("#A5D6A7"));
        status = text(20, false, Color.WHITE);
        warning = text(18, true, Color.parseColor("#FFCC80"));
        infoBox.addView(title); infoBox.addView(origin); infoBox.addView(sim); infoBox.addView(status); infoBox.addView(warning);
        top.addView(infoBox, new LinearLayout.LayoutParams(-1, 0, 1f));
        dialPad = buildDialPad();
        dialPad.setVisibility(View.GONE);
        top.addView(dialPad, new LinearLayout.LayoutParams(-1, 0, 3f));
        root.addView(top, new LinearLayout.LayoutParams(-1, 0, 1f));

        // ---------- bottom half ----------
        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.VERTICAL);

        // Ringing panel: row 1 = Trả lời | Từ chối (Trả lời trước cho thao tác vuốt trình đọc màn hình), row 2 = Từ chối & nhắn tin
        ringingPanel = new LinearLayout(this);
        ringingPanel.setOrientation(LinearLayout.VERTICAL);
        ringingPanel.setPadding(dp(8), dp(4), dp(8), dp(8));
        LinearLayout mainRingRow = new LinearLayout(this);
        answerButton = big("Trả lời", "#1B7A54", v -> CallManager.answer(CallManager.ringing()));
        answerButton.setFocusable(true);
        mainRingRow.addView(answerButton, cell());
        mainRingRow.addView(big("Từ chối", "#C62828", v -> CallManager.reject(CallManager.ringing())), cell());
        ringingPanel.addView(mainRingRow, new LinearLayout.LayoutParams(-1, 0, 2f));
        rejectSmsButton = big("Từ chối và nhắn tin", "#D86312", v -> openRejectWithSms());
        rejectSmsButton.setContentDescription("Từ chối cuộc gọi và gửi tin nhắn nhanh");
        LinearLayout.LayoutParams smsLp = new LinearLayout.LayoutParams(-1, 0, 1f);
        smsLp.setMargins(dp(6), dp(6), dp(6), dp(6));
        ringingPanel.addView(rejectSmsButton, smsLp);
        bottom.addView(ringingPanel, new LinearLayout.LayoutParams(-1, -1));

        // Call waiting panel: 3 distinct buttons
        waitingPanel = new LinearLayout(this);
        waitingPanel.setOrientation(LinearLayout.VERTICAL);
        waitingPanel.setVisibility(View.GONE);
        waitingHoldAnswerButton = big("Giữ máy này & nghe", "#2E7D32", v -> {
            CallManager.holdAndAnswerWaiting();
            say("Đang giữ cuộc gọi hiện tại và nghe cuộc gọi mới");
        });
        waitingHoldAnswerButton.setFocusable(true);
        Button waitingEndAnswer = big("Cúp máy này & nghe", "#1565C0", v -> {
            CallManager.endCurrentAndAnswerWaiting();
            say("Đang kết thúc cuộc gọi hiện tại và nghe cuộc gọi mới");
        });
        Button waitingReject = big("Từ chối người mới", "#C62828", v -> {
            CallManager.rejectWaiting();
            say("Đã từ chối cuộc gọi chờ");
        });
        for (Button wb : new Button[]{waitingHoldAnswerButton, waitingEndAnswer, waitingReject}) {
            LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(-1, 0, 1f);
            wlp.setMargins(dp(3), dp(3), dp(3), dp(3));
            waitingPanel.addView(wb, wlp);
        }
        bottom.addView(waitingPanel, new LinearLayout.LayoutParams(-1, -1));

        callPanel = new LinearLayout(this);
        callPanel.setOrientation(LinearLayout.VERTICAL);
        callPanel.setPadding(dp(8), dp(4), dp(8), dp(8));
        keypadButton = big("Bàn phím", "#1D2E27", v -> showDialPad(!padShown));
        speakerButton = big("Loa ngoài", "#1D2E27", v -> { CallManager.setSpeaker(!CallManager.speakerOn()); main.postDelayed(this::render, 300); });
        micButton = big("Micrô", "#1D2E27", v -> { CallManager.setMuted(!CallManager.muted()); main.postDelayed(this::render, 300); });
        addButton = big("Thêm số", "#1D2E27", v -> onAddPressed());
        recordButton = big("Ghi âm", "#1D2E27", v -> toggleRecording());
        Button end = big("Kết thúc", "#C62828", v -> CallManager.end(CallManager.primary()));
        callPanel.addView(row(keypadButton, speakerButton, micButton), new LinearLayout.LayoutParams(-1, 0, 1f));
        callPanel.addView(row(addButton, recordButton, end), new LinearLayout.LayoutParams(-1, 0, 1f));
        bottom.addView(callPanel, new LinearLayout.LayoutParams(-1, -1));

        simPanel = new LinearLayout(this);
        simPanel.setOrientation(LinearLayout.VERTICAL);
        bottom.addView(simPanel, new LinearLayout.LayoutParams(-1, -1));
        root.addView(bottom, new LinearLayout.LayoutParams(-1, 0, 1f));

        setContentView(root);
        root.requestApplyInsets();
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        if (pm != null && pm.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)) {
            proximity = pm.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "dienthoai:proximity");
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

    void say(String text) { PhoneHost.speak(this, title, text, true); }

    // ---------- từ chối kèm nhắn tin nhanh ----------

    private void openRejectWithSms() {
        final Call ringing = CallManager.ringing();
        if (ringing == null) return;
        final String number = CallManager.number(ringing);
        final String who = CallManager.title(this, ringing);
        if (number.isEmpty()) {
            CallManager.reject(ringing);
            say("Đã từ chối cuộc gọi số ẩn, không thể gửi tin nhắn");
            return;
        }
        CallManager.silence();
        java.util.function.Consumer<Integer> onPick = idx -> {
            if (idx == null || idx < 0 || idx >= QUICK_REJECT_MESSAGES.size()) return;
            if (idx == QUICK_REJECT_MESSAGES.size() - 1) {
                if (!ReaderAccess.allow(this)) return;
                say("Hãy đọc nội dung tin nhắn muốn gửi");
                boolean listening = PhoneHost.listenForSpeech(this, spoken -> {
                    String msg = spoken == null ? "" : spoken.trim();
                    if (msg.isEmpty()) {
                        say("Chưa nghe rõ nội dung tin nhắn");
                        return;
                    }
                    rejectAndSend(ringing, number, who, msg);
                });
                if (!listening) say("Không bật được nhận dạng giọng nói");
            } else {
                rejectAndSend(ringing, number, who, QUICK_REJECT_MESSAGES.get(idx));
            }
        };
        if (!PhoneHost.showOverlayChooser(this, "Từ chối và nhắn tin cho " + who, QUICK_REJECT_MESSAGES, onPick)) {
            new AlertDialog.Builder(this)
                    .setTitle("Từ chối và nhắn tin cho " + who)
                    .setItems(QUICK_REJECT_MESSAGES.toArray(new String[0]), (d, w) -> onPick.accept(w))
                    .setNegativeButton("Hủy", null)
                    .show();
        }
    }

    private void rejectAndSend(Call ringing, String number, String who, String body) {
        CallManager.reject(ringing);
        boolean ok = PhoneHost.sendQuickSms(getApplicationContext(), number, body);
        PhoneHost.speakDirect(getApplicationContext(),
                ok ? "Đã từ chối cuộc gọi và gửi tin nhắn tới " + who : "Đã từ chối cuộc gọi nhưng không gửi được tin nhắn",
                true);
    }

    // ---------- keypad (shown in the top half, the buttons stay visible) ----------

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
                    KeyEffects.play(b, k.charAt(0), false);   // the call itself plays the key tone
                    pressTone(k.charAt(0));
                });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 1f);
                lp.setMargins(dp(2), dp(2), dp(2), dp(2));
                row.addView(b, lp);
            }
            pad.addView(row, new LinearLayout.LayoutParams(-1, 0, 1f));
        }
        return pad;
    }

    private void pressTone(char c) {
        Call call = CallManager.primary();
        if (call == null) return;
        call.playDtmfTone(c);
        main.postDelayed(call::stopDtmfTone, 180);
        digits.append(String.valueOf(c));
        String say = KeyEcho.text(Prefs.integer(this, Prefs.KEY_ECHO), c, digits.getText().toString());
        if (!say.isEmpty()) digits.announceForAccessibility(say);
    }

    private void showDialPad(boolean show) {
        padShown = show;
        dialPad.setVisibility(show ? View.VISIBLE : View.GONE);
        render();
        say(show ? "Đã hiện bàn phím" : "Đã ẩn bàn phím");
    }

    // ---------- thêm số, gọi nhóm ----------

    private void onAddPressed() {
        if (CallManager.held() != null && CallManager.active() != null) {
            if (CallManager.canMerge()) { CallManager.merge(); say("Đang gộp thành cuộc gọi nhóm"); }
            else { CallManager.swap(); say("Đã đổi cuộc gọi"); }
            return;
        }
        new AlertDialog.Builder(this).setTitle("Thêm số vào cuộc gọi")
                .setItems(new String[]{"Chọn từ danh bạ", "Nhập hoặc dán số"}, (d, w) -> {
                    if (w == 0) {
                        try { startActivityForResult(new Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI), REQ_PICK); }
                        catch (Exception e) { say("Không mở được danh bạ"); }
                    } else typeNumber();
                }).setNegativeButton("Hủy", null).show();
    }

    private void typeNumber() {
        EditText field = new EditText(this);
        field.setInputType(InputType.TYPE_CLASS_PHONE);
        field.setHint("Số điện thoại");
        AlertDialog d = new AlertDialog.Builder(this).setTitle("Số cần thêm vào cuộc gọi").setView(field)
                .setNeutralButton("Dán", null)
                .setPositiveButton("Gọi", (x, w) -> addNumber(field.getText().toString()))
                .setNegativeButton("Hủy", null).create();
        d.setOnShowListener(x -> d.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
            String n = PhoneNumbers.clean(PhoneHost.getClipboard(this));
            if (n.isEmpty()) say("Bộ nhớ tạm không có số điện thoại");
            else { field.setText(n); say("Đã dán " + PhoneNumbers.spoken(n)); }
        }));
        d.show();
    }

    private void addNumber(String raw) {
        String n = PhoneNumbers.clean(raw);
        if (n.isEmpty()) { say("Chưa có số"); return; }
        try {
            CallManager.addCall(this, n);
            say("Đang gọi thêm " + PhoneNumbers.spoken(n) + ". Khi người này nghe máy, bấm Gộp cuộc gọi");
        } catch (Exception e) {
            say("Không gọi thêm được");
        }
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_PICK || resultCode != RESULT_OK || data == null || data.getData() == null) return;
        try (Cursor c = getContentResolver().query(data.getData(), new String[]{ContactsContract.CommonDataKinds.Phone.NUMBER}, null, null, null)) {
            if (c != null && c.moveToFirst()) addNumber(c.getString(0));
        } catch (Exception e) {
            say("Không đọc được liên hệ đã chọn");
        }
    }

    // ---------- ghi âm ----------

    private void toggleRecording() {
        String feedback = MeridianRecorderBridge.toggleCallRecording(this, CallManager.primary());
        render();
        main.postDelayed(this::render, 350);
        say(feedback);
    }

    // ---------- lifecycle ----------

    @Override protected void onResume() {
        super.onResume();
        CallManager.screenResumed = true;
        CallManager.addListener(this);
        render();
        main.post(tick);
    }

    @Override protected void onPause() {
        CallManager.screenResumed = false;
        CallManager.screenPausedAt = SystemClock.elapsedRealtime();
        CallManager.removeListener(this);
        main.removeCallbacks(tick);
        releaseProximity();
        super.onPause();
    }

    private void focusButton(View target) {
        if (target == null) return;
        Runnable go = () -> {
            if (target.getVisibility() != View.VISIBLE || !target.isShown()) return;
            target.requestFocus();
            target.performAccessibilityAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null);
        };
        target.postDelayed(go, 200);
        target.postDelayed(go, 500);
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (!hasFocus) return;
        if (CallManager.waiting() != null) focusButton(waitingHoldAnswerButton);
        else if (CallManager.ringing() != null) focusButton(answerButton);
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        render();
    }

    @Override public void onCallsChanged() { render(); }

    private void render() {
        Call call = CallManager.primary();
        if (call == null) { showEnded(); return; }
        ended = false;
        int state = CallManager.state(call);
        Call waitingCall = CallManager.waiting();
        boolean isWaiting = waitingCall != null && waitingCall == call;
        boolean ringing = state == Call.STATE_RINGING && !isWaiting;
        boolean choosing = state == Call.STATE_SELECT_PHONE_ACCOUNT;
        boolean group = CallManager.isGroup(call);
        String number = CallManager.number(call), name = CallManager.name(this, call), who = CallManager.title(this, call);
        String network = group ? "" : CallManager.network(call);
        String simName = CallManager.simName(this, call);

        title.setText(isWaiting ? "Cuộc gọi chờ: " + who : who);
        title.setContentDescription(isWaiting
                ? "Cuộc gọi chờ từ " + (!group && name.isEmpty() && !number.isEmpty() ? "số " + PhoneNumbers.spoken(number) : who)
                : (!group && name.isEmpty() && !number.isEmpty() ? "Số " + PhoneNumbers.spoken(number) : who));
        StringBuilder o = new StringBuilder();
        if (!group && !name.isEmpty() && !number.isEmpty()) o.append(PhoneNumbers.pretty(number));
        if (!network.isEmpty()) o.append(o.length() > 0 ? " · " : "").append("Nhà mạng: ").append(network);
        origin.setText(o.toString());
        origin.setVisibility(o.length() > 0 && !padShown ? View.VISIBLE : View.GONE);
        sim.setText(simName.isEmpty() ? "" : ((ringing || isWaiting) ? "Gọi đến " : "Qua ") + simName);
        sim.setVisibility(simName.isEmpty() || padShown ? View.GONE : View.VISIBLE);

        String warn = "";
        if (isWaiting) {
            Call cur = CallManager.currentInCall();
            if (cur != null) warn = "Đang nói chuyện với: " + CallManager.title(this, cur);
        } else if (!group && !number.isEmpty() && name.isEmpty()) {
            warn = PhoneNumbers.clean(number).startsWith("+") && !PhoneNumbers.clean(number).startsWith("+84")
                    ? "Cuộc gọi quốc tế, cẩn thận lừa đảo" : ringing ? "Số lạ, không có trong danh bạ" : "";
        } else if (number.isEmpty() && !group) warn = "Số bị ẩn";
        Call other = CallManager.held();
        if (!ringing && !isWaiting && other != null && other != call) warn = "Đang giữ máy: " + CallManager.title(this, other);
        warning.setText(warn);
        warning.setVisibility(warn.isEmpty() ? View.GONE : View.VISIBLE);

        ringingPanel.setVisibility(ringing ? View.VISIBLE : View.GONE);
        waitingPanel.setVisibility(isWaiting ? View.VISIBLE : View.GONE);
        if (ringing) {
            rejectSmsButton.setVisibility(!number.isEmpty() && !CallManager.isFake(call) ? View.VISIBLE : View.GONE);
            if (focusedFor != call) { focusedFor = call; focusButton(answerButton); }
        } else if (isWaiting) {
            if (focusedFor != call) { focusedFor = call; focusButton(waitingHoldAnswerButton); }
        } else {
            focusedFor = null;
        }
        callPanel.setVisibility(ringing || isWaiting || choosing ? View.GONE : View.VISIBLE);
        simPanel.setVisibility(choosing ? View.VISIBLE : View.GONE);
        if ((ringing || isWaiting) && padShown) { padShown = false; dialPad.setVisibility(View.GONE); }
        if (choosing && simPanelFor != call) buildSimPanel(call);
        if (!choosing) simPanelFor = null;
        setTitle((isWaiting ? "Cuộc gọi chờ: " : ringing ? "Cuộc gọi đến: " : choosing ? "Chọn SIM để gọi: " : "Cuộc gọi: ") + who);

        boolean speaker = CallManager.speakerOn(), muted = CallManager.muted();
        keypadButton.setText(padShown ? "Ẩn bàn phím" : "Bàn phím");
        ui.styleCallButton(keypadButton, padShown ? ui.callSurfaceActive : ui.callSurface, Color.WHITE);
        speakerButton.setText(speaker ? "Loa ngoài\nĐang bật" : "Loa ngoài\nĐang tắt");
        speakerButton.setContentDescription(speaker ? "Loa ngoài, đang bật" : "Loa ngoài, đang tắt");
        ui.styleCallButton(speakerButton, speaker ? ui.callSurfaceActive : ui.callSurface, Color.WHITE);
        micButton.setText(muted ? "Micrô\nĐang tắt" : "Micrô\nĐang bật");
        micButton.setContentDescription(muted ? "Micrô đang tắt, người kia không nghe bạn. Bấm để bật" : "Micrô đang bật. Bấm để tắt");
        ui.styleCallButton(micButton, muted ? ui.callWarn : ui.callSurface, Color.WHITE);
        boolean canAdd = state != Call.STATE_DIALING && state != Call.STATE_CONNECTING && state != Call.STATE_NEW;
        addButton.setVisibility(canAdd ? View.VISIBLE : View.GONE);
        boolean two = CallManager.held() != null && CallManager.active() != null;
        addButton.setText(two ? (CallManager.canMerge() ? "Gộp cuộc gọi" : "Đổi cuộc gọi") : "Thêm số");
        addButton.setContentDescription(two ? (CallManager.canMerge() ? "Gộp hai cuộc gọi thành cuộc gọi nhóm" : "Đổi sang người đang giữ máy") : "Thêm số vào cuộc gọi, gọi nhóm");
        ui.styleCallButton(addButton, two ? ui.callSurfaceActive : ui.callSurface, Color.WHITE);

        updateStatus();

        if (state != lastState) {
            String say = null;
            if (lastState != -1) {
                if (state == Call.STATE_ACTIVE) say = group ? "Đã vào cuộc gọi nhóm" : "Đã kết nối";
                else if (state == Call.STATE_HOLDING) say = "Đang giữ máy";
                else if (state == Call.STATE_DIALING) say = "Đang đổ chuông";
            }
            if (say != null) say(say);
            lastState = state;
        }
        boolean wantProximity = !ringing && !isWaiting && !choosing && !speaker && !padShown && Prefs.bool(this, Prefs.PROXIMITY);
        if (wantProximity) acquireProximity(); else releaseProximity();
    }

    private void buildSimPanel(Call call) {
        simPanelFor = call;
        simPanel.removeAllViews();
        List<PhoneAccountHandle> handles = CallManager.accountChoices(this, call);
        List<SimCards.Sim> sims = SimCards.list(this);
        for (int i = 0; i < handles.size(); i++) {
            PhoneAccountHandle h = handles.get(i);
            SimCards.Sim s = SimCards.forHandle(this, h);
            String label = s != null ? "Gọi " + s.name(sims.size() >= 2) : "Gọi SIM " + (i + 1);
            simPanel.addView(big(label, "#2E7D32", v -> CallManager.chooseAccount(call, h)), new LinearLayout.LayoutParams(-1, 0, 1f));
        }
        simPanel.addView(big("Hủy cuộc gọi", "#C62828", v -> CallManager.end(call)), new LinearLayout.LayoutParams(-1, 0, 1f));
        say("Chọn SIM để gọi");
    }

    private boolean lastSession;
    private boolean recordingButtonReady;

    private void updateStatus() {
        boolean session = MeridianRecorderBridge.hasSession();
        if (recordButton != null && (!recordingButtonReady || lastSession != session)) {
            recordingButtonReady = true;
            lastSession = session;
            recordButton.setText(session ? "Dừng ghi âm" : "Ghi âm");
            recordButton.setContentDescription(session ? "Dừng ghi âm cuộc gọi" : "Bắt đầu ghi âm cuộc gọi");
            ui.styleCallButton(recordButton, session ? ui.callDanger : ui.callSurface, Color.WHITE);
        }
        Call call = CallManager.primary();
        if (call == null) return;
        String s;
        switch (CallManager.state(call)) {
            case Call.STATE_RINGING:
                s = CallManager.waiting() != null ? "Cuộc gọi chờ đến" : "Cuộc gọi đến";
                break;
            case Call.STATE_SELECT_PHONE_ACCOUNT: s = "Chọn SIM để gọi"; break;
            case Call.STATE_DIALING: s = "Đang đổ chuông…"; break;
            case Call.STATE_CONNECTING: case Call.STATE_NEW: s = "Đang kết nối…"; break;
            case Call.STATE_HOLDING: s = "Đang giữ máy"; break;
            case Call.STATE_DISCONNECTING: case Call.STATE_DISCONNECTED: s = "Đang kết thúc…"; break;
            default:
                long at = CallManager.connectedAt(call);
                long sec = at == 0 ? 0 : (System.currentTimeMillis() - at) / 1000;
                StringBuilder t = new StringBuilder(String.format(java.util.Locale.US, "%02d:%02d", sec / 60, sec % 60));
                StringBuilder spoken = new StringBuilder("Đã gọi " + PhoneNumbers.duration(sec));
                Long endsAt = CallManager.endsAt.get(call);
                if (endsAt != null) {
                    long left = Math.max(0, (endsAt - System.currentTimeMillis()) / 1000);
                    t.append(String.format(java.util.Locale.US, " · tự tắt sau %02d:%02d", left / 60, left % 60));
                    spoken.append(", tự kết thúc sau ").append(PhoneNumbers.duration(left));
                }
                if (MeridianRecorderBridge.isRecording()) {
                    t.append(" · Đang ghi âm");
                    spoken.append(", đang ghi âm");
                }
                status.setText(t);
                status.setContentDescription(spoken);
                return;
        }
        status.setText(s);
        status.setContentDescription(s);
    }

    private void showEnded() {
        if (ended) return;
        ended = true;
        releaseProximity();
        ringingPanel.setVisibility(View.GONE);
        waitingPanel.setVisibility(View.GONE);
        callPanel.setVisibility(View.GONE);
        simPanel.setVisibility(View.GONE);
        dialPad.setVisibility(View.GONE);
        padShown = false;
        warning.setVisibility(View.GONE);
        status.setText("Cuộc gọi đã kết thúc");
        status.setContentDescription("Cuộc gọi đã kết thúc");
        say("Cuộc gọi đã kết thúc");
        main.postDelayed(() -> { if (CallManager.primary() == null) finish(); }, 1500);
    }

    private void acquireProximity() { if (proximity != null && !proximity.isHeld()) proximity.acquire(60 * 60 * 1000L); }

    private void releaseProximity() { if (proximity != null && proximity.isHeld()) proximity.release(); }
}
