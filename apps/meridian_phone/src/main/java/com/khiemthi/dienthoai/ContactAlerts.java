package com.khiemthi.dienthoai;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.VibrationEffect;
import android.os.Vibrator;

/**
 * Nhạc chuông riêng và kiểu rung riêng cho từng số điện thoại / liên hệ.
 */
final class ContactAlerts {
    private ContactAlerts() {}

    static final String[] VIBRATION_NAMES = {
            "Mặc định của máy",
            "Nhịp đôi ngắn",
            "Nhịp dài mạnh",
            "Nhịp ba lần nhanh",
            "Nhịp SOS đặc biệt",
            "Nhịp nhẹ đều"
    };

    static final long[][] VIBRATION_PATTERNS = {
            null,
            {0, 200, 120, 200, 700},
            {0, 650, 350},
            {0, 140, 100, 140, 100, 140, 650},
            {0, 150, 100, 150, 100, 150, 220, 400, 150, 400, 150, 400, 220, 150, 100, 150, 100, 150, 800},
            {0, 250, 500}
    };

    private static Ringtone activeRingtone;
    private static Vibrator activeVibrator;

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("contact_alerts", Context.MODE_PRIVATE);
    }

    static String getRingtoneUri(Context c, String number) {
        if (c == null || number == null) return "";
        String key = PhoneNumbers.key(number);
        if (key.isEmpty()) return "";
        String v = prefs(c).getString("ring_" + key, "");
        return v == null ? "" : v.trim();
    }

    static String getRingtoneTitle(Context c, String number) {
        if (c == null || number == null) return "Mặc định";
        String key = PhoneNumbers.key(number);
        if (key.isEmpty()) return "Mặc định";
        String uriStr = getRingtoneUri(c, number);
        if (uriStr.isEmpty()) return "Mặc định";
        String cached = prefs(c).getString("ring_title_" + key, "");
        if (cached != null && !cached.trim().isEmpty()) return cached.trim();
        try {
            Ringtone r = RingtoneManager.getRingtone(c, Uri.parse(uriStr));
            if (r != null) {
                String t = r.getTitle(c);
                if (t != null && !t.trim().isEmpty()) return t.trim();
            }
        } catch (Throwable ignored) {}
        return "Nhạc chuông riêng";
    }

    static void setRingtone(Context c, String number, Uri uri) {
        if (c == null || number == null) return;
        String key = PhoneNumbers.key(number);
        if (key.isEmpty()) return;
        SharedPreferences.Editor ed = prefs(c).edit();
        if (uri == null) {
            ed.remove("ring_" + key).remove("ring_title_" + key);
        } else {
            String title = "Nhạc chuông riêng";
            try {
                Ringtone r = RingtoneManager.getRingtone(c, uri);
                if (r != null) {
                    String t = r.getTitle(c);
                    if (t != null && !t.trim().isEmpty()) title = t.trim();
                }
            } catch (Throwable ignored) {}
            ed.putString("ring_" + key, uri.toString()).putString("ring_title_" + key, title);
        }
        ed.apply();
    }

    static int getVibrationPreset(Context c, String number) {
        if (c == null || number == null) return 0;
        String key = PhoneNumbers.key(number);
        if (key.isEmpty()) return 0;
        int idx = prefs(c).getInt("vib_" + key, 0);
        return (idx >= 0 && idx < VIBRATION_NAMES.length) ? idx : 0;
    }

    static void setVibrationPreset(Context c, String number, int preset) {
        if (c == null || number == null) return;
        String key = PhoneNumbers.key(number);
        if (key.isEmpty()) return;
        int safe = (preset >= 0 && preset < VIBRATION_NAMES.length) ? preset : 0;
        if (safe == 0) prefs(c).edit().remove("vib_" + key).apply();
        else prefs(c).edit().putInt("vib_" + key, safe).apply();
    }

    static void clear(Context c, String number) {
        if (c == null || number == null) return;
        String key = PhoneNumbers.key(number);
        if (key.isEmpty()) return;
        prefs(c).edit()
                .remove("ring_" + key)
                .remove("ring_title_" + key)
                .remove("vib_" + key)
                .apply();
    }

    static boolean hasCustom(Context c, String number) {
        return !getRingtoneUri(c, number).isEmpty() || getVibrationPreset(c, number) > 0;
    }

    static String summary(Context c, String number) {
        String ring = getRingtoneTitle(c, number);
        String vib = VIBRATION_NAMES[getVibrationPreset(c, number)];
        return "Chuông: " + ring + " · Rung: " + vib;
    }

    @SuppressWarnings("deprecation")
    static void previewVibration(Context c, int preset) {
        if (c == null || preset <= 0 || preset >= VIBRATION_PATTERNS.length) return;
        long[] pattern = VIBRATION_PATTERNS[preset];
        if (pattern == null) return;
        try {
            Vibrator v = (Vibrator) c.getSystemService(Context.VIBRATOR_SERVICE);
            if (v == null || !v.hasVibrator()) return;
            v.cancel();
            if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createWaveform(pattern, -1));
            else v.vibrate(pattern, -1);
        } catch (Throwable ignored) {}
    }

    @SuppressWarnings("deprecation")
    static synchronized void startIncoming(Context c, String number, boolean maySound) {
        stopIncoming();
        if (c == null || number == null || number.isEmpty()) return;
        String uriStr = getRingtoneUri(c, number);
        if (maySound && !uriStr.isEmpty()) {
            try {
                Ringtone r = RingtoneManager.getRingtone(c.getApplicationContext(), Uri.parse(uriStr));
                if (r != null) {
                    if (Build.VERSION.SDK_INT >= 21) {
                        r.setAudioAttributes(new AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                .build());
                    }
                    if (Build.VERSION.SDK_INT >= 28) r.setLooping(true);
                    r.play();
                    activeRingtone = r;
                }
            } catch (Throwable ignored) {}
        }
        int vibIdx = getVibrationPreset(c, number);
        if (vibIdx > 0 && vibIdx < VIBRATION_PATTERNS.length && VIBRATION_PATTERNS[vibIdx] != null) {
            try {
                Vibrator v = (Vibrator) c.getApplicationContext().getSystemService(Context.VIBRATOR_SERVICE);
                if (v != null && v.hasVibrator()) {
                    if (Build.VERSION.SDK_INT >= 26) {
                        v.vibrate(VibrationEffect.createWaveform(VIBRATION_PATTERNS[vibIdx], 0));
                    } else {
                        v.vibrate(VIBRATION_PATTERNS[vibIdx], 0);
                    }
                    activeVibrator = v;
                }
            } catch (Throwable ignored) {}
        }
    }

    static synchronized void stopIncoming() {
        if (activeRingtone != null) {
            try { activeRingtone.stop(); } catch (Throwable ignored) {}
            activeRingtone = null;
        }
        if (activeVibrator != null) {
            try { activeVibrator.cancel(); } catch (Throwable ignored) {}
            activeVibrator = null;
        }
    }
}
