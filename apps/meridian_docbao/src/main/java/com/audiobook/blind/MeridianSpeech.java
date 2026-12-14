package com.audiobook.blind;

import android.app.Activity;
import android.content.Intent;
import android.speech.RecognizerIntent;

import com.google.android.accessibility.talkback.appstore.PluginHostBridge;

import java.util.function.Consumer;

/**
 * Cầu nối nhận dạng giọng nói ưu tiên bộ nhận dạng của Meridian (SODA / Trợ lý),
 * tự động dự phòng bằng RecognizerIntent nếu host chưa hỗ trợ.
 */
public final class MeridianSpeech {
    private MeridianSpeech() {}

    public static void listen(Activity activity, String prompt, int fallbackRequestCode, Consumer<String> onResult) {
        if (activity == null || onResult == null) return;
        if (prompt != null && !prompt.isEmpty()) {
            try { PluginHostBridge.speak(activity, prompt, true); } catch (Throwable ignored) { }
        }
        try {
            boolean started = PluginHostBridge.listenForSpeech(text -> {
                String v = text == null ? "" : text.trim();
                activity.runOnUiThread(() -> onResult.accept(v));
            });
            if (started) return;
        } catch (Throwable ignored) { }

        if (fallbackRequestCode > 0) {
            try {
                Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "vi-VN")
                        .putExtra(RecognizerIntent.EXTRA_PROMPT, prompt == null ? "Hãy nói…" : prompt);
                activity.startActivityForResult(i, fallbackRequestCode);
                return;
            } catch (Throwable ignored) { }
        }
        try { PluginHostBridge.speak(activity, "Chưa bật được bộ nhận dạng giọng nói của Meridian.", true); } catch (Throwable ignored) { }
    }
}
