package com.audiobook.blind;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;

import java.util.HashMap;
import java.util.Map;

/**
 * Âm thanh của bản tin, tự tổng hợp trong máy (không cần tệp nhạc, không lo bản quyền).
 * Mỗi bộ (Theme) có nhạc dạo đầu, tiếng chuyển tin và nhạc kết thúc riêng: bốn khung giờ, tám sở thích,
 * đọc liên tục và bộ mặc định.
 */
final class Sfx {
    private Sfx() {}

    static final int RATE = 44100;
    enum Kind { INTRO, CHIME, OUTRO }

    /** Nhạc cụ giả lập. */
    private static final int BELL = 0, MARIMBA = 1, SOFT = 2, SYNTH = 3, BRASS = 4;

    enum Theme {
        DEFAULT("Mặc định (chuông và đàn dây)", 0, BELL, false, 0.30, new int[]{0, 7, 12, 16, 14, 12},
                new int[][]{{-24, -17, -12, -8}, {-19, -15, -12, -7}, {-17, -13, -10, -5}, {-24, -17, -12, -8, 0}}, new int[]{16, 12}, BELL),
        MORNING("Buổi sáng tươi sáng (chim hót, chuông cao)", 2, MARIMBA, false, 0.20, new int[]{0, 4, 7, 12, 16, 19, 24, 19},
                new int[][]{{-12, -5, 0, 4}, {-7, -3, 0, 5}, {-5, -1, 2, 7}, {-12, -5, 0, 4, 12}}, new int[]{19, 24, 28}, BELL),
        NOON("Buổi trưa ấm áp (đàn gỗ)", -3, MARIMBA, true, 0.26, new int[]{0, 2, 4, 7, 9, 7, 4, 12},
                new int[][]{{-12, -5, 0, 4}, {-15, -8, -3, 0}, {-19, -12, -7, -3}, {-12, -5, 0, 4, 7}}, new int[]{9, 4}, MARIMBA),
        EVENING("Buổi chiều trầm lắng (đàn dây êm)", -5, SOFT, false, 0.42, new int[]{0, 3, 7, 10, 12, 10, 7},
                new int[][]{{-12, -9, -5, 0}, {-16, -12, -9, -4}, {-14, -10, -7, -2}, {-12, -5, 0, 3, 7}}, new int[]{12, 7, 3}, SOFT),
        NIGHT("Đêm khuya dịu nhẹ (hộp nhạc)", -7, BELL, false, 0.50, new int[]{12, 7, 4, 0, 4, 7},
                new int[][]{{-24, -17, -12, -8}, {-19, -12, -8, -5}, {-24, -17, -12, -8, 0}}, new int[]{7, 0}, SOFT),
        CONTINUOUS("Đọc liên tục (chuyển bài nhẹ)", 0, SOFT, false, 0.30, new int[]{0, 7, 12},
                new int[][]{{-12, -5, 0, 4}}, new int[]{12, 19}, MARIMBA),
        POLITICS("Thời sự và chính trị (kèn trang trọng)", 0, BRASS, true, 0.32, new int[]{0, 0, 7, 12, 7, 12, 16},
                new int[][]{{-24, -12, -5, 0, 4}, {-19, -12, -7, -3, 0}, {-17, -10, -5, -1, 2}, {-24, -12, -5, 0, 4}}, new int[]{7, 12}, BRASS),
        LIFE("Sức khỏe và đời sống (nhẹ nhàng)", 5, SOFT, false, 0.34, new int[]{0, 4, 7, 9, 7, 4, 2, 0},
                new int[][]{{-12, -8, -5, 0}, {-7, -3, 0, 4}, {-12, -8, -5, 0, 7}}, new int[]{4, 9}, BELL),
        CULTURE("Văn hóa, du lịch và giải trí (đàn gảy rộn ràng)", 3, MARIMBA, false, 0.16, new int[]{0, 4, 7, 11, 12, 11, 7, 4, 7, 12, 16},
                new int[][]{{-12, -5, 0, 4, 11}, {-7, -3, 0, 5, 9}, {-12, -5, 0, 4, 11}}, new int[]{16, 11, 7}, MARIMBA),
        SPORTS("Thể thao (trống sôi động)", 2, SYNTH, true, 0.15, new int[]{0, 0, 7, 7, 12, 12, 7, 12, 16, 19},
                new int[][]{{-12, -5, 0, 4}, {-10, -3, 2, 5}, {-12, -5, 0, 4, 7}}, new int[]{12, 19, 24}, SYNTH),
        MARKET("Kinh tế và thị trường (nhịp gõ đều)", -2, SYNTH, true, 0.22, new int[]{0, 2, 4, 7, 9, 12, 9, 12},
                new int[][]{{-12, -5, 0, 2}, {-10, -3, 0, 4}, {-12, -5, 0, 4, 7}}, new int[]{12, 14}, MARIMBA),
        LAW("Pháp luật và đời sống (trầm nghiêm)", -8, BRASS, true, 0.40, new int[]{0, 3, 7, 3, 0, -2, 0},
                new int[][]{{-12, -9, -5, 0}, {-14, -10, -7, -2}, {-12, -9, -5, 0, 3}}, new int[]{0, 7}, BELL),
        TECH("Công nghệ (tiếng điện tử)", 4, SYNTH, false, 0.12, new int[]{0, 7, 12, 19, 12, 7, 12, 19, 24},
                new int[][]{{-12, -5, 0, 7}, {-10, -3, 2, 9}, {-12, -5, 0, 7, 12}}, new int[]{24, 31}, SYNTH),
        WORLD("Tin thế giới (hợp âm rộng)", -1, BELL, true, 0.28, new int[]{0, 5, 7, 12, 14, 12, 7, 5},
                new int[][]{{-24, -12, -5, 2, 7}, {-19, -12, -7, 0, 5}, {-24, -12, -5, 0, 7}}, new int[]{12, 19}, BELL),
        WEEK("Tuần qua có gì (kèn và trống, trang trọng)", -2, BRASS, true, 0.30, new int[]{0, 7, 12, 7, 12, 16, 19, 24},
                new int[][]{{-24, -12, -5, 0, 7}, {-17, -10, -5, 2, 7}, {-19, -12, -7, 0, 4}, {-24, -12, -5, 0, 7, 12}}, new int[]{12, 16, 19}, BRASS);

        final String label;
        final int root, voice, chimeVoice;
        final boolean drums;
        final double step;
        final int[] tune, chime;
        final int[][] chords;
        Theme(String label, int shift, int voice, boolean drums, double step, int[] tune, int[][] chords, int[] chime, int chimeVoice) {
            this.label = label; this.root = 72 + shift; this.voice = voice; this.drums = drums; this.step = step;
            this.tune = tune; this.chords = chords; this.chime = chime; this.chimeVoice = chimeVoice;
        }

        static Theme of(String name) {
            if (name == null || name.isEmpty()) return DEFAULT;
            try { return valueOf(name); } catch (IllegalArgumentException e) { return DEFAULT; }
        }
    }

    private static final Map<String, short[]> CACHE = new HashMap<>();

    static short[] pcm(Kind k) { return pcm(Theme.DEFAULT, k); }

    static synchronized short[] pcm(Theme t, Kind k) {
        String key = t.name() + k.name();
        short[] s = CACHE.get(key);
        if (s != null) return s;
        if (t == Theme.DEFAULT) s = k == Kind.INTRO ? makeIntro() : k == Kind.OUTRO ? makeOutro() : makeChime();
        else s = k == Kind.INTRO ? intro(t) : k == Kind.OUTRO ? outro(t) : chime(t);
        CACHE.put(key, s);
        return s;
    }

    static double ms(Kind k) { return ms(Theme.DEFAULT, k); }
    static double ms(Theme t, Kind k) { return pcm(t, k).length * 1000.0 / RATE; }

    /** Đổi sang 24 kHz, 16 bit, một kênh (để ghép vào tệp MP3 của bản tin). */
    static byte[] pcm24(Theme t, Kind k) {
        short[] s = pcm(t, k);
        int n = (int) ((long) s.length * 24000 / RATE);
        byte[] out = new byte[n * 2];
        for (int i = 0; i < n; i++) {
            double x = (double) i * RATE / 24000;
            int a = Math.min((int) x, s.length - 1), b = Math.min(a + 1, s.length - 1);
            double f = x - a;
            int v = (int) Math.round(s[a] * (1 - f) + s[b] * f);
            out[2 * i] = (byte) v; out[2 * i + 1] = (byte) (v >> 8);
        }
        return out;
    }

    // ---------- tổng hợp ----------

    private static double hz(int midi) { return 440.0 * Math.pow(2, (midi - 69) / 12.0); }

    /** Tiếng chuông: vài họa âm tắt dần. */
    private static void bell(float[] buf, double at, int midi, double len, double gain) {
        int start = (int) (at * RATE), n = (int) (len * RATE);
        double f = hz(midi);
        double[] partial = {1, 2.0, 3.01, 4.2}, amp = {1, .45, .2, .08};
        for (int i = 0; i < n && start + i < buf.length; i++) {
            double t = i / (double) RATE;
            double attack = Math.min(1, t / 0.006);
            double s = 0;
            for (int p = 0; p < partial.length; p++) s += amp[p] * Math.exp(-t * (2.2 + p * 1.6) / len * 2) * Math.sin(2 * Math.PI * f * partial[p] * t);
            buf[start + i] += (float) (gain * attack * s);
        }
    }

    /** Đàn gỗ (marimba): tiếng gõ ngắn, ấm. */
    private static void marimba(float[] buf, double at, int midi, double len, double gain) {
        int start = (int) (at * RATE), n = (int) (Math.min(len, 1.2) * RATE);
        double f = hz(midi);
        for (int i = 0; i < n && start + i < buf.length; i++) {
            double t = i / (double) RATE;
            double s = Math.exp(-t * 5) * Math.sin(2 * Math.PI * f * t) + 0.35 * Math.exp(-t * 22) * Math.sin(2 * Math.PI * f * 3.93 * t)
                    + 0.15 * Math.exp(-t * 40) * Math.sin(2 * Math.PI * f * 9.2 * t);
            buf[start + i] += (float) (gain * Math.min(1, t / 0.003) * s);
        }
    }

    /** Tiếng êm (sáo, dây): lên xuống chậm. */
    private static void soft(float[] buf, double at, int midi, double len, double gain) {
        int start = (int) (at * RATE), n = (int) (len * RATE);
        double f = hz(midi);
        for (int i = 0; i < n && start + i < buf.length; i++) {
            double t = i / (double) RATE;
            double env = Math.min(1, t / 0.08) * Math.exp(-t * 1.6 / len);
            double s = Math.sin(2 * Math.PI * f * t + 0.2 * Math.sin(2 * Math.PI * 5.5 * t)) + 0.2 * Math.sin(2 * Math.PI * 2 * f * t);
            buf[start + i] += (float) (gain * env * s);
        }
    }

    /** Tiếng điện tử: sóng vuông mềm, tắt nhanh. */
    private static void synth(float[] buf, double at, int midi, double len, double gain) {
        int start = (int) (at * RATE), n = (int) (Math.min(len, 0.9) * RATE);
        double f = hz(midi);
        for (int i = 0; i < n && start + i < buf.length; i++) {
            double t = i / (double) RATE;
            double s = 0;
            for (int h = 1; h <= 7; h += 2) s += Math.sin(2 * Math.PI * f * h * t) / h;
            buf[start + i] += (float) (gain * 0.7 * Math.min(1, t / 0.004) * Math.exp(-t * 6) * s);
        }
    }

    /** Kèn đồng giả lập: họa âm dày, lên nhanh, ngân. */
    private static void brass(float[] buf, double at, int midi, double len, double gain) {
        int start = (int) (at * RATE), n = (int) (len * RATE);
        double f = hz(midi);
        for (int i = 0; i < n && start + i < buf.length; i++) {
            double t = i / (double) RATE;
            double env = Math.min(1, t / 0.04) * Math.min(1, (len - t) / 0.15) * (0.75 + 0.25 * Math.exp(-t * 4));
            double bright = 0.5 + 0.5 * Math.min(1, t / 0.08);
            double s = 0;
            for (int h = 1; h <= 6; h++) s += Math.pow(bright, h - 1) * Math.sin(2 * Math.PI * f * h * t + 0.1 * Math.sin(2 * Math.PI * 5 * t)) / h;
            buf[start + i] += (float) (gain * 0.6 * env * s);
        }
    }

    private static void note(int voice, float[] b, double at, int midi, double len, double gain) {
        switch (voice) {
            case MARIMBA: marimba(b, at, midi, len, gain); break;
            case SOFT: soft(b, at, midi, len, gain); break;
            case SYNTH: synth(b, at, midi, len, gain); break;
            case BRASS: brass(b, at, midi, len, gain); break;
            default: bell(b, at, midi, len, gain);
        }
    }

    /** Nền hợp âm êm (đàn dây giả lập): lên chậm, xuống chậm. */
    private static void pad(float[] buf, double at, int[] chord, double len, double gain) {
        int start = (int) (at * RATE), n = (int) (len * RATE);
        for (int i = 0; i < n && start + i < buf.length; i++) {
            double t = i / (double) RATE;
            double env = Math.min(1, t / 0.35) * Math.min(1, (len - t) / 0.5);
            double s = 0;
            for (int m : chord) {
                double f = hz(m);
                s += Math.sin(2 * Math.PI * f * t + 0.3 * Math.sin(2 * Math.PI * 5 * t)) + 0.3 * Math.sin(2 * Math.PI * 2 * f * t) + 0.12 * Math.sin(2 * Math.PI * 3 * f * t);
            }
            buf[start + i] += (float) (gain * env * s / chord.length);
        }
    }

    /** Tiếng trống trầm (timpani) mở đầu. */
    private static void drum(float[] buf, double at, double gain) {
        int start = (int) (at * RATE), n = (int) (0.6 * RATE);
        for (int i = 0; i < n && start + i < buf.length; i++) {
            double t = i / (double) RATE;
            double f = 70 + 50 * Math.exp(-t * 18);
            buf[start + i] += (float) (gain * Math.exp(-t * 6) * Math.sin(2 * Math.PI * f * t));
        }
    }

    /** Tiếng trống con (tiếng ồn ngắn), cho nhịp sôi động. */
    private static void snare(float[] buf, double at, double gain, java.util.Random r) {
        int start = (int) (at * RATE), n = (int) (0.18 * RATE);
        for (int i = 0; i < n && start + i < buf.length; i++) {
            double t = i / (double) RATE;
            buf[start + i] += (float) (gain * Math.exp(-t * 28) * ((r.nextDouble() * 2 - 1) * 0.7 + 0.3 * Math.sin(2 * Math.PI * 190 * t)));
        }
    }

    private static short[] finish(float[] buf) {
        float peak = 0;
        for (float v : buf) peak = Math.max(peak, Math.abs(v));
        float scale = peak == 0 ? 0 : 0.7f / peak;
        short[] out = new short[buf.length];
        int fade = RATE / 20;
        for (int i = 0; i < buf.length; i++) {
            float v = buf[i] * scale;
            if (i > buf.length - fade) v *= (buf.length - i) / (float) fade;
            out[i] = (short) Math.max(-32767, Math.min(32767, v * 32767));
        }
        return out;
    }

    // ---------- bộ âm thanh theo chủ đề ----------

    private static short[] intro(Theme t) {
        double melody = t.tune.length * t.step;
        double chordLen = Math.max(1.0, (melody + 1.2) / Math.max(1, t.chords.length - 1));
        double end = melody + 0.3 + chordLen * 0.2;
        float[] b = new float[(int) ((end + 2.2) * RATE)];
        java.util.Random r = new java.util.Random(t.ordinal() * 31L + 7);
        if (t.drums) {
            drum(b, 0, 0.8);
            for (double x = t.step * 2; x < melody; x += t.step * 2) {
                if (t.voice == SYNTH || t == Theme.MARKET) snare(b, x, 0.25, r);
                else if (((int) Math.round(x / t.step)) % 4 == 0) drum(b, x, 0.4);
            }
        }
        for (int i = 0; i < t.tune.length; i++) note(t.voice, b, 0.15 + i * t.step, t.root + t.tune[i], Math.max(0.5, t.step * 3), 0.55);
        for (int i = 0; i < t.chords.length - 1; i++) pad(b, i * chordLen * 0.9, shift(t.chords[i], t.root), chordLen + 0.3, 0.42);
        int[] last = shift(t.chords[t.chords.length - 1], t.root);
        pad(b, end - 0.2, last, 2.2, 0.5);
        note(t.voice, b, end, t.root + 12, 1.8, 0.45);
        note(t.voice, b, end, t.root, 1.8, 0.35);
        if (t.drums) drum(b, end, 0.7);
        return finish(b);
    }

    private static short[] chime(Theme t) {
        float[] b = new float[(int) ((0.2 * t.chime.length + 0.9) * RATE)];
        for (int i = 0; i < t.chime.length; i++) note(t.chimeVoice, b, i * 0.19, t.root + t.chime[i], 0.9, 0.7);
        return finish(b);
    }

    private static short[] outro(Theme t) {
        int[] tune = new int[t.tune.length];
        for (int i = 0; i < tune.length; i++) tune[i] = t.tune[tune.length - 1 - i];
        double step = Math.max(0.22, t.step * 1.1);
        double end = tune.length * step + 0.2;
        float[] b = new float[(int) ((end + 2.4) * RATE)];
        for (int i = 0; i < tune.length; i++) note(t.voice, b, i * step, t.root + tune[i], Math.max(0.6, step * 3), 0.5);
        pad(b, 0, shift(t.chords[Math.min(1, t.chords.length - 1)], t.root), end * 0.6 + 0.4, 0.4);
        pad(b, end * 0.55, shift(t.chords[t.chords.length - 1], t.root), end * 0.45 + 2.3, 0.5);
        note(t.voice, b, end, t.root, 2.2, 0.5);
        note(t.voice, b, end, t.root - 12, 2.2, 0.35);
        if (t.drums) drum(b, end, 0.6);
        return finish(b);
    }

    private static int[] shift(int[] chord, int root) {
        int[] out = new int[chord.length];
        for (int i = 0; i < chord.length; i++) out[i] = chord[i] + root - 12;
        return out;
    }

    // ---------- bộ mặc định (giữ nguyên âm thanh bản 2.0) ----------

    private static short[] makeIntro() {
        float[] b = new float[(int) (6.2 * RATE)];
        drum(b, 0, 0.9);
        drum(b, 0.25, 0.6);
        // giai điệu báo tin: Đô – Son – Đô cao – Mi – Rê – Đô
        int[] tune = {72, 79, 84, 88, 86, 84};
        double[] when = {0.0, 0.3, 0.6, 1.0, 1.35, 1.7};
        for (int i = 0; i < tune.length; i++) bell(b, when[i], tune[i], 1.6, 0.55);
        pad(b, 0.0, new int[]{48, 55, 60, 64}, 2.2, 0.5);
        pad(b, 2.0, new int[]{53, 57, 60, 65}, 1.6, 0.5);
        pad(b, 3.4, new int[]{55, 59, 62, 67}, 1.2, 0.5);
        pad(b, 4.4, new int[]{48, 55, 60, 64, 72}, 1.8, 0.6);
        bell(b, 2.1, 81, 1.2, 0.35);
        bell(b, 3.5, 83, 1.0, 0.35);
        bell(b, 4.4, 84, 1.8, 0.5);
        bell(b, 4.4, 76, 1.8, 0.35);
        drum(b, 4.4, 0.7);
        return finish(b);
    }

    private static short[] makeChime() {
        float[] b = new float[(int) (1.1 * RATE)];
        bell(b, 0.0, 88, 0.9, 0.7);   // ting
        bell(b, 0.22, 84, 0.9, 0.7);  // ting
        return finish(b);
    }

    private static short[] makeOutro() {
        float[] b = new float[(int) (5.0 * RATE)];
        int[] tune = {84, 81, 79, 76, 74, 72};
        for (int i = 0; i < tune.length; i++) bell(b, i * 0.28, tune[i], 1.4, 0.5);
        pad(b, 0.0, new int[]{53, 57, 60, 65}, 1.8, 0.45);
        pad(b, 1.6, new int[]{55, 59, 62, 67}, 1.3, 0.45);
        pad(b, 2.7, new int[]{48, 55, 60, 64, 72}, 2.3, 0.55);
        bell(b, 2.7, 72, 2.2, 0.5);
        bell(b, 2.7, 60, 2.2, 0.35);
        drum(b, 2.7, 0.6);
        return finish(b);
    }

    // ---------- phát ----------

    interface Stop { boolean now(); }

    /** Phát và chờ xong (dừng sớm nếu stop.now()). */
    static void play(Kind k, float volume, Stop stop) { play(Theme.DEFAULT, k, volume, stop); }

    static void play(Theme theme, Kind k, float volume, Stop stop) {
        short[] pcm = pcm(theme, k);
        AudioTrack t = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAudioFormat(new AudioFormat.Builder().setSampleRate(RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setBufferSizeInBytes(pcm.length * 2)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build();
        try {
            t.write(pcm, 0, pcm.length);
            t.setVolume(volume);
            if (stop != null && stop.now()) return;
            t.play();
            long end = System.currentTimeMillis() + (long) (pcm.length * 1000.0 / RATE) + 150;
            while (System.currentTimeMillis() < end) {
                if (stop != null && stop.now()) break;
                if (t.getPlaybackHeadPosition() >= pcm.length) break;
                try { Thread.sleep(40); } catch (InterruptedException e) { break; }
            }
        } finally {
            try { t.stop(); } catch (IllegalStateException ignored) { }
            t.release();
        }
    }
}
