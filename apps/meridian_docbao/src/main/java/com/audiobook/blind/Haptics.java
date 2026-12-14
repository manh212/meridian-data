package com.audiobook.blind;

import android.content.Context;

import com.google.android.accessibility.talkback.appstore.PluginHostBridge;

/**
 * Phản hồi rung xúc giác ngắn phân biệt trạng thái (tải xong toàn văn, chuyển bài mới, đổi giọng dịch).
 */
final class Haptics {
    private Haptics() {}

    static void loaded(Context c) {
        pulse(c, 35, 115);
    }

    static void nextStory(Context c) {
        pulse(c, 55, 155);
    }

    static void bilingualSwitch(Context c) {
        pulse(c, 22, 85);
    }

    private static void pulse(Context c, long durationMs, int amplitude) {
        if (c == null) return;
        try {
            PluginHostBridge.vibrateOneShot(c.getApplicationContext(), durationMs, amplitude);
        } catch (Throwable ignored) { }
    }
}
