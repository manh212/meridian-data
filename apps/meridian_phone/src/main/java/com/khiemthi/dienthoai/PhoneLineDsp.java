package com.khiemthi.dienthoai;

import java.util.Random;

/**
 * "Âm thanh đường truyền": makes a clean voice sound like it came through a phone network, so the fake caller
 * sounds like the far end of a real call. Narrow band like the network's voice codec, levels evened out like the
 * network does, the light grain of the codec and, for a weak signal, faint noise and short drop-outs.
 * Pure Java, so it is checked without a phone.
 */
final class PhoneLineDsp {
    private PhoneLineDsp() {}

    static final int NATURAL = 0, HD = 1, NORMAL = 2, WEAK = 3;
    static final String[] NAMES = {"Tự nhiên (không xử lý)", "Cuộc gọi HD (VoLTE)", "Cuộc gọi thường", "Sóng yếu"};
    static final String[] DESCRIPTIONS = {
            "Giọng giữ nguyên như bản gốc.",
            "Như cuộc gọi 4G rõ nét: giọng trong nhưng gọn tiếng, như hầu hết cuộc gọi hiện nay.",
            "Như cuộc gọi 2G, 3G hoặc gọi máy bàn: giọng mỏng, hơi rè.",
            "Như khi người gọi ở chỗ sóng kém: có tiếng xì nhẹ và thỉnh thoảng hơi ngắt quãng."};

    static final class Pcm {
        final short[] data; final int rate;
        Pcm(short[] data, int rate) { this.data = data; this.rate = rate; }
        long ms() { return rate <= 0 ? 0 : data.length * 1000L / rate; }
    }

    static Pcm process(short[] in, int rate, int mode, long seed) {
        if (mode == NATURAL || in.length == 0 || rate <= 0) return new Pcm(in, rate);
        boolean wide = mode == HD;
        int target = Math.min(rate, wide ? 16000 : 8000);
        double low = wide ? 80 : 300, high = wide ? 7000 : 3400;
        high = Math.min(high, target * 0.45);

        double[] x = new double[in.length];
        for (int i = 0; i < in.length; i++) x[i] = in[i] / 32768.0;

        // anti-alias, then down to the network's rate
        lowpass(x, rate, Math.min(high, rate * 0.45));
        lowpass(x, rate, Math.min(high, rate * 0.45));
        double[] y = resample(x, rate, target);
        highpass(y, target, low);
        highpass(y, target, low);
        if (!wide) peak(y, target, 1800, 3.0);   // the thin, forward "telephone" colour

        compress(y, target);

        Random r = new Random(seed);
        if (mode != HD) for (int i = 0; i < y.length; i++) y[i] = mulaw(y[i]);
        double noise = mode == HD ? 0.0004 : mode == NORMAL ? 0.0015 : 0.006;
        for (int i = 0; i < y.length; i++) y[i] += r.nextGaussian() * noise;
        if (mode == WEAK) dropouts(y, target, r);

        short[] out = new short[y.length];
        for (int i = 0; i < y.length; i++) out[i] = (short) Math.max(-32768, Math.min(32767, Math.round(y[i] * 32767)));
        return new Pcm(out, target);
    }

    // ---------- filters (RBJ biquads) ----------

    private static void biquad(double[] x, double b0, double b1, double b2, double a0, double a1, double a2) {
        b0 /= a0; b1 /= a0; b2 /= a0; a1 /= a0; a2 /= a0;
        double x1 = 0, x2 = 0, y1 = 0, y2 = 0;
        for (int i = 0; i < x.length; i++) {
            double v = b0 * x[i] + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2;
            x2 = x1; x1 = x[i]; y2 = y1; y1 = v;
            x[i] = v;
        }
    }

    static void lowpass(double[] x, int rate, double f) {
        double w = 2 * Math.PI * f / rate, c = Math.cos(w), a = Math.sin(w) / (2 * 0.7071);
        biquad(x, (1 - c) / 2, 1 - c, (1 - c) / 2, 1 + a, -2 * c, 1 - a);
    }

    static void highpass(double[] x, int rate, double f) {
        double w = 2 * Math.PI * f / rate, c = Math.cos(w), a = Math.sin(w) / (2 * 0.7071);
        biquad(x, (1 + c) / 2, -(1 + c), (1 + c) / 2, 1 + a, -2 * c, 1 - a);
    }

    private static void peak(double[] x, int rate, double f, double gainDb) {
        double A = Math.pow(10, gainDb / 40), w = 2 * Math.PI * f / rate, c = Math.cos(w), a = Math.sin(w) / (2 * 1.0);
        biquad(x, 1 + a * A, -2 * c, 1 - a * A, 1 + a / A, -2 * c, 1 - a / A);
    }

    static double[] resample(double[] x, int from, int to) {
        if (from == to) return x;
        int n = (int) ((long) x.length * to / from);
        double[] y = new double[n];
        double step = (double) from / to;
        for (int i = 0; i < n; i++) {
            double p = i * step;
            int k = (int) p;
            double f = p - k;
            double a = x[Math.min(k, x.length - 1)], b = x[Math.min(k + 1, x.length - 1)];
            y[i] = a + (b - a) * f;
        }
        return y;
    }

    /** Evens out loud and soft words like the network's automatic level control, then sets the level. */
    private static void compress(double[] x, int rate) {
        double env = 0, attack = Math.exp(-1.0 / (0.005 * rate)), release = Math.exp(-1.0 / (0.12 * rate));
        double threshold = 0.12, ratio = 3.0;
        for (int i = 0; i < x.length; i++) {
            double a = Math.abs(x[i]);
            env = a > env ? attack * env + (1 - attack) * a : release * env + (1 - release) * a;
            if (env > threshold) x[i] *= Math.pow(env / threshold, 1 / ratio - 1);
        }
        double peak = 0;
        for (double v : x) peak = Math.max(peak, Math.abs(v));
        if (peak > 0) { double g = 0.7 / peak; for (int i = 0; i < x.length; i++) x[i] *= g; }
    }

    /** G.711 µ-law there and back: the grain of a classic phone line. */
    static double mulaw(double v) {
        double mu = 255, s = Math.signum(v), a = Math.min(1, Math.abs(v));
        double e = s * Math.log(1 + mu * a) / Math.log(1 + mu);
        e = Math.round(e * 127) / 127.0;                       // 8 bits
        return Math.signum(e) * (Math.pow(1 + mu, Math.abs(e)) - 1) / mu;
    }

    private static void dropouts(double[] x, int rate, Random r) {
        int i = (int) (rate * (1.5 + r.nextDouble() * 2));
        while (i < x.length) {
            int len = (int) (rate * (0.04 + r.nextDouble() * 0.08)), ramp = rate / 200;
            for (int k = 0; k < len && i + k < x.length; k++) {
                double g = k < ramp ? 1 - (double) k / ramp : k > len - ramp ? (double) (k - (len - ramp)) / ramp : 0;
                x[i + k] *= Math.max(0.05, g);
            }
            i += len + (int) (rate * (2.5 + r.nextDouble() * 3));
        }
    }

    /** Signal level of a band, for the tests. */
    static double rms(short[] x) {
        double s = 0;
        for (short v : x) s += (double) v * v;
        return x.length == 0 ? 0 : Math.sqrt(s / x.length);
    }
}
