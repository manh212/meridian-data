package com.ngocnhi.tinnhan;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * ÂM BÁO (tự tạo bằng mã, không cần tệp âm thanh)
 *  - Vuốt tới tin đến: một nốt trầm ngắn.   - Vuốt tới tin mình gửi: một nốt cao ngắn.
 *  - Gửi xong: hai nốt đi lên.               - Lỗi: hai nốt trầm đi xuống.
 *  - Có tin mới khi đang mở ứng dụng: ba nốt nhẹ.
 *  - Âm báo riêng cho từng người: 6 giai điệu (RIENG + 0..5).
 * Có 4 kiểu tiếng: Chuông pha lê, Đàn gỗ, Giọt nước, Nhẹ nhàng.
 */
public class TnSound {

    public static final int IN = 1, OUT = 2, SENT = 3, ERROR = 4, NEW = 5, TICK = 6, RIENG = 10;
    public static final String[] MELODY_NAMES = {"Giai điệu 1: ba nốt đi lên", "Giai điệu 2: ba nốt đi xuống",
            "Giai điệu 3: hai nốt nhảy xa", "Giai điệu 4: bốn nốt nhanh", "Giai điệu 5: một nốt ngân dài",
            "Giai điệu 6: lên rồi xuống"};
    public static final String[] STYLE_NAMES = {"Chuông pha lê", "Đàn gỗ", "Giọt nước", "Nhẹ nhàng"};

    private static final int RATE = 44100;
    private static final Map<String, short[]> cache = new HashMap<>();
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static final ExecutorService pool = Executors.newSingleThreadExecutor();
    private static final Object trackLock = new Object();
    private static AudioTrack activeCue;
    private static Runnable activeRelease;

    // Tần số các nốt (Hz)
    private static final double C5 = 523.25, E5 = 659.25, G5 = 783.99, A5 = 880.0, C6 = 1046.5, D6 = 1174.66,
            E6 = 1318.51, G6 = 1567.98, A6 = 1760.0, C7 = 2093.0;

    /** Giai điệu của từng việc: {tần số, lúc bắt đầu (ms), độ dài (ms)}. */
    private static double[][] melody(int kind) {
        switch (kind) {
            case IN: return new double[][]{{E5, 0, 140}};
            case OUT: return new double[][]{{A6, 0, 120}};
            case SENT: return new double[][]{{C6, 0, 200}, {G6, 80, 300}};
            case ERROR: return new double[][]{{E5, 0, 300}, {C5, 140, 420}};
            case NEW: return new double[][]{{G5, 0, 260}, {C6, 90, 260}, {E6, 180, 360}};
            case TICK: return new double[][]{{D6, 0, 90}};
            case RIENG: return new double[][]{{C6, 0, 300}, {E6, 120, 300}, {G6, 240, 500}};
            case RIENG + 1: return new double[][]{{G6, 0, 300}, {E6, 120, 300}, {C6, 240, 500}};
            case RIENG + 2: return new double[][]{{C5, 0, 300}, {C7, 160, 600}};
            case RIENG + 3: return new double[][]{{E6, 0, 150}, {G6, 70, 150}, {E6, 140, 150}, {G6, 210, 400}};
            case RIENG + 4: return new double[][]{{A5, 0, 1200}};
            case RIENG + 5: return new double[][]{{C6, 0, 250}, {G6, 110, 250}, {D6, 220, 450}};
        }
        return new double[][]{{A5, 0, 200}};
    }

    /** Một nốt theo kiểu tiếng: cộng các bội âm, mỗi bội âm tắt dần với tốc độ riêng. */
    private static double voice(int style, double f, double t) {
        switch (style) {
            case 0: // Chuông pha lê: bội âm không đều như chuông thật, ngân dài
                return 0.60 * Math.sin(2 * Math.PI * f * t) * Math.exp(-t * 7)
                        + 0.25 * Math.sin(2 * Math.PI * f * 2.76 * t) * Math.exp(-t * 14)
                        + 0.12 * Math.sin(2 * Math.PI * f * 5.40 * t) * Math.exp(-t * 24)
                        + 0.05 * Math.sin(2 * Math.PI * f * 8.93 * t) * Math.exp(-t * 40);
            case 1: // Đàn gỗ (marimba): gốc ấm, bội âm thứ 4 tắt rất nhanh tạo tiếng gõ
                return 0.75 * Math.sin(2 * Math.PI * f * t) * Math.exp(-t * 11)
                        + 0.30 * Math.sin(2 * Math.PI * f * 4.0 * t) * Math.exp(-t * 45)
                        + 0.10 * Math.sin(2 * Math.PI * f * 9.2 * t) * Math.exp(-t * 90);
            case 2: { // Giọt nước: cao độ trượt lên nhanh, tròn và trong
                double bend = f * (1 + 0.5 * (1 - Math.exp(-t * 60)));
                double phase = 2 * Math.PI * (f * t + (bend - f) * t * 0.5);
                return 0.8 * Math.sin(phase) * Math.exp(-t * 16);
            }
            default: // Nhẹ nhàng: gần như sin thuần, mềm
                return (0.85 * Math.sin(2 * Math.PI * f * t) + 0.10 * Math.sin(2 * Math.PI * f * 2 * t)) * Math.exp(-t * 9);
        }
    }

    private static short[] render(int kind, int style) {
        double[][] m = melody(kind);
        double end = 0;
        for (double[] n : m) end = Math.max(end, n[1] + n[2]);
        int len = (int) (RATE * (end + 40) / 1000.0);
        double[] buf = new double[len];
        for (double[] n : m) {
            int start = (int) (RATE * n[1] / 1000.0), dur = (int) (RATE * n[2] / 1000.0);
            int attack = (int) (RATE * 0.004);
            for (int i = 0; i < dur && start + i < len; i++) {
                double t = i / (double) RATE;
                double env = i < attack ? i / (double) attack : 1.0;
                double tail = i > dur - RATE * 0.03 ? (dur - i) / (RATE * 0.03) : 1.0; // tắt mượt ở cuối nốt
                buf[start + i] += voice(style, n[0], t) * env * tail;
            }
        }
        // Tiếng vang nhẹ cho mềm tai
        int d1 = (int) (RATE * 0.045), d2 = (int) (RATE * 0.083);
        for (int i = len - 1; i >= 0; i--) {
            if (i >= d1) buf[i] += 0.22 * buf[i - d1];
            if (i >= d2) buf[i] += 0.12 * buf[i - d2];
        }
        double peak = 1e-9;
        for (double v : buf) peak = Math.max(peak, Math.abs(v));
        short[] out = new short[len];
        double gain = 0.55 * 32767 / peak;
        for (int i = 0; i < len; i++) out[i] = (short) Math.max(-32767, Math.min(32767, buf[i] * gain));
        return out;
    }

    public static void play(Context c, int kind) {
        if (c == null) return;
        try {
            AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
            if (am != null && am.getRingerMode() != AudioManager.RINGER_MODE_NORMAL) return;
        } catch (Throwable ignored) {
        }
        int style = c.getSharedPreferences(Tn.PREFS, Context.MODE_PRIVATE).getInt("sound_style", 0);
        play(kind, style);
    }

    private static void safeRelease(AudioTrack t) {
        if (t == null) return;
        try { t.stop(); } catch (Exception ignored) {}
        try { t.release(); } catch (Exception ignored) {}
    }

    public static void play(final int kind, final int style) {
        pool.execute(new Runnable() {
            public void run() {
                try {
                    String key = kind + "_" + style;
                    short[] pcm;
                    synchronized (cache) {
                        pcm = cache.get(key);
                        if (pcm == null) {
                            pcm = render(kind, style);
                            cache.put(key, pcm);
                        }
                    }
                    final AudioTrack t;
                    if (Build.VERSION.SDK_INT >= 23) {
                        t = new AudioTrack.Builder()
                                .setAudioAttributes(new AudioAttributes.Builder()
                                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                                .setAudioFormat(new AudioFormat.Builder().setSampleRate(RATE)
                                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                                .setBufferSizeInBytes(pcm.length * 2)
                                .setTransferMode(AudioTrack.MODE_STATIC).build();
                    } else {
                        t = new AudioTrack(AudioManager.STREAM_NOTIFICATION, RATE, AudioFormat.CHANNEL_OUT_MONO,
                                AudioFormat.ENCODING_PCM_16BIT, pcm.length * 2, AudioTrack.MODE_STATIC);
                    }
                    if (t.getState() != AudioTrack.STATE_INITIALIZED) {
                        safeRelease(t);
                        return;
                    }
                    t.write(pcm, 0, pcm.length);
                    long ms = pcm.length * 1000L / RATE + 200;
                    Runnable releaseTask = new Runnable() {
                        public void run() {
                            synchronized (trackLock) {
                                if (activeCue == t) {
                                    activeCue = null;
                                    activeRelease = null;
                                }
                            }
                            safeRelease(t);
                        }
                    };
                    synchronized (trackLock) {
                        if (activeRelease != null) main.removeCallbacks(activeRelease);
                        safeRelease(activeCue);
                        activeCue = t;
                        activeRelease = releaseTask;
                    }
                    t.play();
                    main.postDelayed(releaseTask, ms);
                } catch (Exception ignored) {
                }
            }
        });
    }
}
