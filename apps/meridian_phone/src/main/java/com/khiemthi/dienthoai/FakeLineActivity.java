package com.khiemthi.dienthoai;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.os.Build;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.util.Locale;

/**
 * Thêm hoặc chỉnh sửa câu nói cho Trợ lý cuộc gọi giả.
 * Sử dụng trực tiếp giọng riêng Kokoro-Vietnamese của Trợ lý Meridian, không chọn bộ đọc TTS.
 */
public class FakeLineActivity extends Activity {
    static final String EXTRA_MODE = "mode", EXTRA_LINE = "line";
    static final int MODE_TTS = 0;

    private PhoneAppearance ui;
    private LinearLayout list;
    private String focusAfter;

    private FakeCalls.Line line;
    private TextToSpeech fallbackTts;
    private boolean fallbackReady;
    private boolean synthesizing;
    private MediaPlayer player;

    private int dp(int v) { return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics())); }

    @SuppressWarnings("deprecation")
    private Runnable stopReaderWatch;

    @Override protected void onCreate(Bundle savedInstanceState) {
        PhoneAppearance.applyDayNightTheme(this);
        super.onCreate(savedInstanceState);
        if (!ReaderAccess.allow(this)) { finish(); return; }
        stopReaderWatch = ReaderAccess.watch(this, () -> {
            stopPlayer();
            if (fallbackTts != null) fallbackTts.stop();
        });
        ui = new PhoneAppearance(this);
        ui.applyWindowBars(this, false);
        int id = getIntent().getIntExtra(EXTRA_LINE, 0);
        FakeCalls.Line saved = id == 0 ? null : FakeCalls.line(this, id);
        if (saved != null) line = saved;
        else {
            line = new FakeCalls.Line();
            line.kind = FakeCalls.TTS;
            line.rate = 1f;
            line.pitch = 1f;
            line.volume = 1f;
        }

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(ui.background);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets b = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                v.setPadding(b.left, b.top, b.right, b.bottom);
            } else v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(), insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            return insets;
        });

        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(12), dp(10), dp(12), dp(8));
        Button back = new Button(this);
        back.setText("Trở về");
        back.setContentDescription("Trở về");
        ui.styleSoftButton(back);
        back.setOnClickListener(v -> finish());
        TextView heading = new TextView(this);
        heading.setText(saved != null ? "Sửa câu thoại Trợ lý" : "Câu thoại mới bằng giọng Trợ lý");
        ui.styleHeading(heading);
        heading.setPadding(dp(12), 0, dp(4), 0);
        bar.addView(back, new LinearLayout.LayoutParams(-2, dp(48)));
        bar.addView(heading, new LinearLayout.LayoutParams(0, -2, 1f));
        root.addView(bar);

        ScrollView scroll = new ScrollView(this);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(16), dp(4), dp(16), dp(28));
        scroll.addView(list);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        setContentView(root);
        root.requestApplyInsets();
        setTitle(heading.getText());

        if (!PhoneHost.isAssistantVoiceAvailable(this)) startFallbackTts();
        render();
    }

    private void startFallbackTts() {
        fallbackTts = new TextToSpeech(this, status -> runOnUiThread(() -> {
            fallbackReady = status == TextToSpeech.SUCCESS;
            if (fallbackReady && fallbackTts != null) {
                try { fallbackTts.setLanguage(new Locale("vi", "VN")); } catch (Exception ignored) {}
            }
        }));
    }

    private Button link(String label, Runnable action) {
        Button b = new Button(this);
        b.setText(label);
        ui.styleCardButton(b);
        b.setTag(label.split(":")[0]);
        b.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, dp(4), 0, dp(4));
        list.addView(b, lp);
        return b;
    }

    private void note(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        ui.styleNote(t);
        list.addView(t);
    }

    private void say(String t) { PhoneHost.speak(this, list, t, true); }

    private void render() {
        list.removeAllViews();
        note(PhoneHost.isAssistantVoiceAvailable(this)
                ? "Tự động tạo âm thanh bằng giọng riêng của Trợ lý Meridian."
                : "Chưa tải gói giọng Trợ lý Meridian; tạm dự phòng giọng đọc mặc định của máy.");
        Button text = link("Câu nói: " + (line.text.isEmpty() ? "chưa nhập, bấm để nhập" : line.text), () -> {
            EditText e = new EditText(this);
            e.setText(line.text);
            e.setHint("Ví dụ: Alo, anh đang ở đâu thế?");
            e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
            e.setMinLines(2);
            new AlertDialog.Builder(this).setTitle("Câu nói").setView(e)
                    .setPositiveButton("Xong", (d, w) -> { line.text = e.getText().toString().trim(); focusAfter = "Câu nói"; render(); })
                    .setNegativeButton("Hủy", null).show();
        });
        text.setTag("Câu nói");
        valueChoice("Tốc độ", Prefs.RATES, line.rate, v -> line.rate = v);
        valueChoice("Âm lượng", Prefs.VOLUMES, line.volume, v -> line.volume = v);
        link("Nghe thử", this::preview);
        link(synthesizing ? "Đang tạo âm thanh…" : "Lưu câu này", this::saveTts);
        if (focusAfter != null) {
            View v = list.findViewWithTag(focusAfter);
            focusAfter = null;
            if (v != null) v.post(() -> v.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null));
        }
    }

    private interface FloatSetter { void set(float v); }

    private void valueChoice(String label, float[] values, float current, FloatSetter setter) {
        String[] names = new String[values.length];
        int sel = 0;
        for (int i = 0; i < values.length; i++) { names[i] = Prefs.percent(values[i]); if (Math.abs(values[i] - current) < 0.01f) sel = i; }
        final int s = sel;
        link(label + ": " + Prefs.percent(current), () -> new AlertDialog.Builder(this).setTitle(label).setSingleChoiceItems(names, s, (d, w) -> {
            d.dismiss(); setter.set(values[w]); focusAfter = label; render(); preview();
        }).setNegativeButton("Hủy", null).show());
    }

    private void preview() {
        if (!ReaderAccess.allow(this)) return;
        if (line.text.isEmpty()) { say("Hãy nhập câu nói trước"); return; }
        stopPlayer();
        if (PhoneHost.isAssistantVoiceAvailable(this)) {
            File tmp = new File(getCacheDir(), "fake_line_preview.wav");
            new Thread(() -> {
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
                boolean ok = PhoneHost.synthesizeAssistantVoiceToWav(this, line.text, tmp, line.rate);
                runOnUiThread(() -> {
                    if (isFinishing()) return;
                    if (!ReaderAccess.enabled(this)) return;
                    if (ok && tmp.length() > 44) playFile(tmp);
                    else say("Không tạo được âm thanh nghe thử");
                });
            }).start();
            return;
        }
        if (fallbackTts != null && fallbackReady) {
            fallbackTts.setSpeechRate(line.rate);
            Bundle b = new Bundle();
            b.putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, line.volume);
            fallbackTts.speak(line.text, TextToSpeech.QUEUE_FLUSH, b, "preview");
        } else {
            say("Giọng đọc chưa sẵn sàng");
        }
    }

    private void playFile(File f) {
        stopPlayer();
        try {
            player = new MediaPlayer();
            player.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
            player.setDataSource(f.getAbsolutePath());
            player.setVolume(line.volume, line.volume);
            player.setOnCompletionListener(mp -> stopPlayer());
            player.prepare();
            player.start();
        } catch (Exception e) {
            stopPlayer();
            say("Không phát được âm thanh nghe thử");
        }
    }

    private void stopPlayer() {
        if (player != null) {
            try { player.stop(); } catch (Exception ignored) {}
            try { player.release(); } catch (Exception ignored) {}
            player = null;
        }
    }

    private void saveTts() {
        if (!ReaderAccess.allow(this)) return;
        if (synthesizing) return;
        if (line.text.isEmpty()) { say("Hãy nhập câu nói trước"); return; }
        stopPlayer();
        File out = new File(FakeCalls.lineDir(this), "giong_tro_ly_" + System.currentTimeMillis() + ".wav");
        String old = line.file;
        synthesizing = true;
        render();
        if (PhoneHost.isAssistantVoiceAvailable(this)) {
            new Thread(() -> {
                boolean ok = PhoneHost.synthesizeAssistantVoiceToWav(this, line.text, out, line.rate);
                runOnUiThread(() -> finishSave(ok && out.length() > 44, out, old));
            }).start();
            return;
        }
        if (fallbackTts == null || !fallbackReady) {
            synthesizing = false;
            render();
            say("Giọng đọc chưa sẵn sàng");
            return;
        }
        fallbackTts.setSpeechRate(line.rate);
        fallbackTts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            @Override public void onStart(String id) {}
            @Override public void onDone(String id) { runOnUiThread(() -> finishSave(out.length() > 44, out, old)); }
            @Override @SuppressWarnings("deprecation") public void onError(String id) { runOnUiThread(() -> finishSave(false, out, old)); }
            @Override public void onError(String id, int code) { runOnUiThread(() -> finishSave(false, out, old)); }
        });
        int r = fallbackTts.synthesizeToFile(line.text, new Bundle(), out, "fake_line");
        if (r != TextToSpeech.SUCCESS) finishSave(false, out, old);
    }

    private void finishSave(boolean ok, File out, String old) {
        synthesizing = false;
        if (!ReaderAccess.enabled(this)) {
            if (!out.getAbsolutePath().equals(line.file)) out.delete();
            return;
        }
        if (!ok) {
            //noinspection ResultOfMethodCallIgnored
            out.delete();
            render();
            say("Không tạo được âm thanh cho câu này");
            return;
        }
        line.kind = FakeCalls.TTS;
        line.engine = "";
        line.voice = "";
        line.file = out.getAbsolutePath();
        line.ms = FakeCalls.durationMs(line.file);
        FakeCalls.putLine(this, line);
        if (old != null && !old.isEmpty() && !old.equals(line.file)) //noinspection ResultOfMethodCallIgnored
            new File(old).delete();
        setResult(RESULT_OK, new Intent().putExtra(EXTRA_LINE, line.id));
        say("Đã lưu câu thoại bằng giọng Trợ lý");
        finish();
    }

    @Override protected void onDestroy() {
        if (stopReaderWatch != null) stopReaderWatch.run();
        stopPlayer();
        if (fallbackTts != null) { try { fallbackTts.stop(); fallbackTts.shutdown(); } catch (Exception ignored) {} fallbackTts = null; }
        super.onDestroy();
    }
}
