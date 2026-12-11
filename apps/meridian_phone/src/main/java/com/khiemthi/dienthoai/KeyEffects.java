package com.khiemthi.dienthoai;

import android.content.Context;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.Build;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.View;

/** Âm thanh và rung khi bấm phím trên bàn phím (ưu tiên cầu nối rung của Meridian, bỏ nháy sáng thị giác). */
final class KeyEffects {
    private KeyEffects() {}

    private static ToneGenerator tones;

    static void play(View key, char c, boolean sound) {
        Context ctx = key.getContext();
        if (sound) {
            int mode = Prefs.integer(ctx, Prefs.KEY_SOUND);
            if (mode == 1) tone(c);
            else if (mode == 2) {
                AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
                if (am != null) am.playSoundEffect(AudioManager.FX_KEY_CLICK, 1f);
            }
        }
        int strength = Prefs.integer(ctx, Prefs.KEY_VIBRATE);
        if (strength > 0) {
            int ms = new int[]{0, 15, 35, 70}[Math.min(3, strength)];
            int amp = new int[]{0, 80, 160, 255}[Math.min(3, strength)];
            if (!PhoneHost.vibrate(ctx, ms, amp)) {
                vibrateFallback(ctx, ms, amp);
            }
        }
    }

    private static void tone(char c) {
        int t;
        switch (c) {
            case '*': t = ToneGenerator.TONE_DTMF_S; break;
            case '#': t = ToneGenerator.TONE_DTMF_P; break;
            case '+': t = ToneGenerator.TONE_DTMF_0; break;
            default:
                if (c < '0' || c > '9') return;
                t = ToneGenerator.TONE_DTMF_0 + (c - '0');
        }
        try {
            if (tones == null) tones = new ToneGenerator(AudioManager.STREAM_DTMF, 60);
            tones.startTone(t, 80);
        } catch (Exception ignored) {}
    }

    @SuppressWarnings("deprecation")
    private static void vibrateFallback(Context c, int ms, int amp) {
        try {
            Vibrator v = (Vibrator) c.getSystemService(Context.VIBRATOR_SERVICE);
            if (v == null || !v.hasVibrator()) return;
            if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createOneShot(ms, amp));
            else v.vibrate(ms);
        } catch (Exception ignored) {}
    }
}
