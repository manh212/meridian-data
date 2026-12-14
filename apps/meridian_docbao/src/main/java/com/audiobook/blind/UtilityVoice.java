package com.audiobook.blind;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.speech.RecognizerIntent;
import android.widget.TextView;
import com.google.android.accessibility.talkback.appstore.PluginHostBridge;
import java.util.List;
import java.util.function.Consumer;

/** Started only by the microphone button. Ignore late responses after leaving a utility. */
public final class UtilityVoice {
    private final DocBaoScreen screen;
    private final TextView status;
    private final String prompt;
    private final int request;
    private final Consumer<String> submit;
    private boolean waitingPermission, listening, waitingResult;
    private int generation;

    public UtilityVoice(DocBaoScreen screen, TextView status, int request, String prompt, Consumer<String> submit) {
        this.screen = screen;
        this.status = status;
        this.request = request;
        this.prompt = prompt;
        this.submit = submit;
    }

    public void start() {
        if (waitingPermission || waitingResult || listening) return;
        if (screen.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            waitingPermission = true;
            try { screen.requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, request); }
            catch (RuntimeException denied) {
                waitingPermission = false;
                status.setText("Chưa có quyền micro. Bạn vẫn có thể tìm bằng văn bản.");
            }
            return;
        }
        final int attempt = ++generation;
        listening = true;
        status.setAccessibilityLiveRegion(android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE);
        status.setText("Đang nghe… " + prompt);
        try {
            if (PluginHostBridge.listenForSpeech(text -> screen.runOnUiThread(() -> {
                if (listening && attempt == generation) {
                    listening = false;
                    result(text);
                }
            }))) return;
        } catch (LinkageError | RuntimeException ignored) { }
        if (!listening) return;
        listening = false;
        waitingResult = true;
        try {
            Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "vi-VN")
                    .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                    .putExtra(RecognizerIntent.EXTRA_PROMPT, prompt);
            screen.startActivityForResult(intent, request);
        } catch (RuntimeException unavailable) {
            waitingResult = false;
            status.setText("Chưa mở được nhận dạng giọng nói. Hãy nhập từ khóa trong Tìm kiếm.");
        }
    }

    public void permission(int code, int[] grants) {
        if (code != request || !waitingPermission) return;
        waitingPermission = false;
        if (grants != null && grants.length > 0 && grants[0] == PackageManager.PERMISSION_GRANTED
                && screen.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) start();
        else status.setText("Chưa có quyền micro. Bạn vẫn có thể tìm bằng văn bản.");
    }

    public void activityResult(int code, int result, Intent intent) {
        if (code != request || !waitingResult) return;
        waitingResult = false;
        List<String> heard = result == DocBaoScreen.RESULT_OK && intent != null
                ? intent.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS) : null;
        result(heard == null || heard.isEmpty() ? null : heard.get(0));
    }

    private void result(String text) {
        if (text == null || text.trim().isEmpty()) status.setText("Chưa nghe rõ. Mở Tìm kiếm để thử lại.");
        else submit.accept(text.trim());
    }

    public void cancelPending() {
        waitingPermission = false;
        waitingResult = false;
        pause();
    }

    public void pause() {
        generation++;
        if (listening) {
            listening = false;
            try { PluginHostBridge.cancelSpeechListening(); }
            catch (LinkageError | RuntimeException ignored) { }
        }
    }
}
