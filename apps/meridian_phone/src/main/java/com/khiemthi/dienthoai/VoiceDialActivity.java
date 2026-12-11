package com.khiemthi.dienthoai;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.ContactsContract;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * Gọi bằng giọng nói. A beep, then the person reads the number; touching the screen anywhere means "xong".
 *  - ACTION_FILL (held number field on the keypad): the number goes back into the field.
 *  - ACTION_CALL (shortcut on the app icon, menu): the number is called at once, asking for the SIM only when
 *    there are two SIMs and Cài đặt cuộc gọi says "Luôn hỏi".
 * If no digits were heard, the words are looked up as a contact name ("mẹ", "anh Hùng").
 */
public class VoiceDialActivity extends Activity implements RecognitionListener {
    static final String ACTION_CALL = "com.khiemthi.dienthoai.VOICE_CALL", ACTION_FILL = "com.khiemthi.dienthoai.VOICE_FILL";
    static final String EXTRA_NUMBER = "number";
    private static final int REQ_MIC = 1;

    private PhoneAppearance ui;
    private final Handler main = new Handler(Looper.getMainLooper());
    private SpeechRecognizer recognizer;
    private TextView status, heardView;
    private LinearLayout choices;
    private View touchArea;
    private final StringBuilder heard = new StringBuilder();
    private String partial = "";
    private boolean listening, finishing, finished, usingHostSpeech;
    private long listenStartedAt;
    private boolean fill;

    private int dp(int v) { return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics())); }

    @SuppressWarnings("deprecation")
    @Override protected void onCreate(Bundle savedInstanceState) {
        PhoneAppearance.applyDayNightTheme(this);
        super.onCreate(savedInstanceState);
        ui = new PhoneAppearance(this);
        ui.applyWindowBars(this, true);
        fill = ACTION_FILL.equals(getIntent().getAction());
        setTitle(fill ? "Nhập số bằng giọng nói" : "Gọi bằng giọng nói");

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(ui.callBg);
        root.setGravity(Gravity.CENTER);
        root.setPadding(dp(20), dp(20), dp(20), dp(20));
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets b = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                v.setPadding(b.left + dp(20), b.top + dp(20), b.right + dp(20), b.bottom + dp(20));
            }
            return insets;
        });
        status = new TextView(this);
        status.setTextColor(Color.WHITE);
        status.setTextSize(26);
        status.setTypeface(null, Typeface.BOLD);
        status.setGravity(Gravity.CENTER);
        heardView = new TextView(this);
        heardView.setTextColor(Color.parseColor("#C8E6C9"));
        heardView.setTextSize(30);
        heardView.setGravity(Gravity.CENTER);
        heardView.setPadding(0, dp(24), 0, dp(24));
        choices = new LinearLayout(this);
        choices.setOrientation(LinearLayout.VERTICAL);
        root.addView(status, new LinearLayout.LayoutParams(-1, -2));
        root.addView(heardView, new LinearLayout.LayoutParams(-1, -2));
        root.addView(choices, new LinearLayout.LayoutParams(-1, -2));
        touchArea = root;
        setContentView(root);
        root.requestApplyInsets();

        // one touch anywhere = "đọc xong"; with TalkBack a single touch arrives as a hover, so both are caught
        root.setOnTouchListener((v, e) -> { if (e.getAction() == MotionEvent.ACTION_DOWN) doneSpeaking(); return listening || finishing; });
        root.setOnHoverListener((v, e) -> { if (e.getAction() == MotionEvent.ACTION_HOVER_ENTER) doneSpeaking(); return listening; });
        root.setOnClickListener(v -> doneSpeaking());

        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            fail("Chưa cấp quyền micrô cho Meridian để gọi bằng giọng nói.");
        } else begin();
    }

    private void begin() {
        heard.setLength(0);
        partial = "";
        finishing = false;
        finished = false;
        usingHostSpeech = false;
        choices.removeAllViews();
        heardView.setText("");
        status.setText("Sau tiếng bíp, hãy đọc số điện thoại hoặc tên liên hệ.\nĐọc xong, chạm một ngón vào màn hình.");
        PhoneHost.speak(this, status, "Sau tiếng bíp, đọc số hoặc tên liên hệ.", true);
        main.postDelayed(() -> {
            if (isFinishing() || finished) return;
            beep(ToneGenerator.TONE_PROP_BEEP);
            main.postDelayed(this::listen, 250);
        }, 2200);
    }

    private void listen() {
        if (isFinishing() || finishing || finished) return;
        if (PhoneHost.listenForSpeech(result -> main.post(() -> {
            if (isFinishing() || finished) return;
            usingHostSpeech = false;
            listening = false;
            if (result != null && !result.trim().isEmpty()) {
                heard.append(result.trim());
                heardView.setText(result.trim());
            }
            conclude();
        }))) {
            usingHostSpeech = true;
            listening = true;
            listenStartedAt = System.currentTimeMillis();
            return;
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            fail("Máy chưa có công cụ nhận dạng giọng nói.");
            return;
        }
        if (recognizer == null) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(this);
            recognizer.setRecognitionListener(this);
        }
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "vi-VN")
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "vi-VN")
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 4000)
                .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 4000)
                .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, getPackageName());
        try {
            recognizer.startListening(i);
            listening = true;
            listenStartedAt = System.currentTimeMillis();
        } catch (Exception e) {
            fail("Không mở được nhận dạng giọng nói.");
        }
    }

    /** The touch that means "đọc xong". */
    private void doneSpeaking() {
        if (!listening || finishing || finished) return;
        if (System.currentTimeMillis() - listenStartedAt < 700) return;   // the touch that opened the screen
        finishing = true;
        status.setText("Đang xử lý…");
        if (usingHostSpeech) { PhoneHost.cancelSpeechListening(); usingHostSpeech = false; }
        else if (recognizer != null) { try { recognizer.stopListening(); } catch (Exception ignored) {} }
        main.postDelayed(this::conclude, 2500);   // in case the recogniser never answers
    }

    // ---------- RecognitionListener ----------

    @Override public void onReadyForSpeech(Bundle params) {}
    @Override public void onBeginningOfSpeech() {}
    @Override public void onRmsChanged(float rmsdB) {}
    @Override public void onBufferReceived(byte[] buffer) {}
    @Override public void onEndOfSpeech() {}
    @Override public void onEvent(int eventType, Bundle params) {}

    @Override public void onPartialResults(Bundle b) {
        ArrayList<String> r = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        if (r != null && !r.isEmpty() && r.get(0) != null) {
            partial = r.get(0);
            showHeard();
        }
    }

    @Override public void onResults(Bundle b) {
        ArrayList<String> r = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        String best = r == null || r.isEmpty() || r.get(0) == null ? partial : r.get(0);
        if (!best.isEmpty()) heard.append(heard.length() > 0 ? " " : "").append(best);
        partial = "";
        listening = false;
        showHeard();
        if (finishing) conclude();
        else main.postDelayed(this::listen, 100);   // a pause in the middle of the number: keep listening
    }

    @Override public void onError(int error) {
        listening = false;
        if (finishing) { conclude(); return; }
        if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) { fail("Cần cho phép dùng micrô."); return; }
        if (error == SpeechRecognizer.ERROR_NETWORK || error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT || error == SpeechRecognizer.ERROR_SERVER) {
            fail("Nhận dạng giọng nói cần kết nối mạng, hoặc tải gói tiếng Việt ngoại tuyến trong cài đặt Google.");
            return;
        }
        // no speech yet, or the recogniser was busy: listen again
        if (!partial.isEmpty()) { heard.append(heard.length() > 0 ? " " : "").append(partial); partial = ""; }
        if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) { try { recognizer.cancel(); } catch (Exception ignored) {} }
        main.postDelayed(this::listen, error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY ? 500 : 100);
    }

    private void showHeard() {
        String all = (heard + " " + partial).trim();
        String digits = VoiceNumbers.digits(all);
        heardView.setText(digits.isEmpty() ? all : PhoneNumbers.pretty(digits));
    }

    // ---------- result ----------

    private void conclude() {
        if (finished) return;
        finished = true;
        listening = false;
        main.removeCallbacksAndMessages(null);
        if (recognizer != null) try { recognizer.cancel(); } catch (Exception ignored) {}
        beep(ToneGenerator.TONE_PROP_ACK);
        String all = (heard + " " + partial).trim();
        String number = VoiceNumbers.parse(all);
        String name = "";
        if (number.isEmpty() && !all.isEmpty()) {
            String[] found = findContact(all);
            if (found != null) { name = found[0]; number = found[1]; }
        }
        if (number.isEmpty()) {
            status.setText(all.isEmpty() ? "Không nghe thấy gì." : "Không nhận ra số trong: " + all);
            PhoneHost.speak(this, status, status.getText() + " Chọn Thử lại hoặc Đóng.", true);
            addChoice("Thử lại", v -> begin());
            addChoice("Đóng", v -> finish());
            return;
        }
        if (fill) {
            setResult(RESULT_OK, new Intent().putExtra(EXTRA_NUMBER, number));
            finish();
            return;
        }
        callNow(number, name);
    }

    private void callNow(String number, String name) {
        String who = name.isEmpty() ? PhoneNumbers.spoken(number) : name;
        heardView.setText(name.isEmpty() ? PhoneNumbers.pretty(number) : name + "\n" + PhoneNumbers.pretty(number));
        if (BlockList.isBlocked(this, number)) {
            status.setText("Số này đang bị chặn.");
            PhoneHost.speak(this, status, "Số " + who + " đang bị chặn, không gọi được.", true);
            addChoice("Đóng", v -> finish());
            return;
        }
        List<SimCards.Sim> sims = SimCards.list(this);
        SimCards.Sim sim = SimCards.fixed(this, sims);
        if (sims.size() >= 2 && sim == null) {
            status.setText("Gọi " + (name.isEmpty() ? PhoneNumbers.pretty(number) : name) + " bằng SIM nào?");
            for (SimCards.Sim s : sims) addChoice(s.label(true), v -> place(number, s, who));
            addChoice("Hủy", v -> finish());
            View first = choices.getChildAt(0);
            first.postDelayed(() -> first.performAccessibilityAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null), 400);
            PhoneHost.speak(this, status, "Gọi " + who + " bằng SIM nào?", true);
            return;
        }
        place(number, sim, who);
    }

    private void place(String number, SimCards.Sim sim, String who) {
        if (checkSelfPermission(Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED) {
            fail("Cần cho phép gọi điện. Mở ứng dụng Điện thoại để cấp quyền.");
            return;
        }
        PhoneHost.speak(this, status, "Đang gọi " + who, true);
        getSharedPreferences("phone", MODE_PRIVATE).edit().putString("last_dialed", number).apply();
        try { SimCards.call(this, number, sim); } catch (Exception e) { fail("Không gọi được: " + e.getMessage()); return; }
        finish();
    }

    /** [name, number] of the contact whose name best matches the words, or null. */
    private String[] findContact(String words) {
        if (checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return null;
        String q = words.replaceAll("(?i)^(gọi|goi|cho|gọi cho)\\s+", "").trim();
        if (q.isEmpty()) return null;
        Uri uri = Uri.withAppendedPath(ContactsContract.CommonDataKinds.Phone.CONTENT_FILTER_URI, Uri.encode(q));
        try (Cursor c = getContentResolver().query(uri, new String[]{ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER}, null, null, null)) {
            if (c != null && c.moveToFirst()) return new String[]{c.getString(0), PhoneNumbers.clean(c.getString(1))};
        } catch (Exception ignored) {}
        return null;
    }

    private void addChoice(String label, View.OnClickListener click) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(20);
        b.setMinHeight(dp(64));
        ui.styleCallButton(b, ui.callSurface, Color.WHITE);
        b.setOnClickListener(click);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, dp(6), 0, dp(6));
        choices.addView(b, lp);
    }

    private void fail(String text) {
        finished = true;
        listening = false;
        status.setText(text);
        PhoneHost.speak(this, status, text, true);
        choices.removeAllViews();
        addChoice("Đóng", v -> finish());
    }

    private void beep(int tone) {
        try {
            ToneGenerator t = new ToneGenerator(AudioManager.STREAM_MUSIC, 90);
            t.startTone(tone, 180);
            main.postDelayed(t::release, 400);
        } catch (Exception ignored) {}
    }

    @Override protected void onDestroy() {
        main.removeCallbacksAndMessages(null);
        if (usingHostSpeech) { PhoneHost.cancelSpeechListening(); usingHostSpeech = false; }
        if (recognizer != null) { try { recognizer.destroy(); } catch (Exception ignored) {} }
        super.onDestroy();
    }
}
