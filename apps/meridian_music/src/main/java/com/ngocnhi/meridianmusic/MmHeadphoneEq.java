package com.ngocnhi.meridianmusic;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Bộ lọc Headphone EQ tham số 10 băng chuẩn AutoEQ (.txt) — port trực tiếp từ HeadphoneEqParser.kt
 * và headphone_eq.h (RBJ Audio EQ Cookbook: Peaking / LowShelf / HighShelf + Preamp).
 */
public final class MmHeadphoneEq {
    public static final int TYPE_PEAKING = 0;
    public static final int TYPE_LOW_SHELF = 1;
    public static final int TYPE_HIGH_SHELF = 2;

    public static final int PRESET_OFF = 0;
    public static final int PRESET_STUDIO_NEUTRAL = 1;
    public static final int PRESET_HARMAN_BALANCED = 2;
    public static final int PRESET_BASS_BOOST = 3;
    public static final int PRESET_VOICE_AUDIOBOOK = 4;
    public static final int PRESET_TREBLE_CLEAR = 5;
    public static final int PRESET_POP = 6;
    public static final int PRESET_CLASSICAL = 7;
    public static final int PRESET_CUSTOM_AUTOEQ = 8;

    public static final String[] PRESET_NAMES = {
            "Tắt",
            "Trung tính Studio",
            "Harman cân bằng",
            "Tăng trầm (Bass Boost)",
            "Giọng nói / Sách nói",
            "Sáng rõ (Treble)",
            "Pop / Nhạc nhẹ",
            "Cổ điển (Classical)",
            "Tệp AutoEQ tùy chỉnh (.txt)"
    };

    public static final int MAX_BANDS = 10;

    private static final Pattern PREAMP_RE =
            Pattern.compile("^\\s*Preamp:\\s*([+-]?\\d+(?:\\.\\d+)?)\\s*dB", Pattern.CASE_INSENSITIVE);
    private static final Pattern FILTER_RE =
            Pattern.compile("^\\s*Filter\\s+\\d+:\\s*ON\\s+(PK|LSC|LS|HSC|HS)\\s+Fc\\s+(\\d+(?:\\.\\d+)?)\\s*Hz\\s+Gain\\s+([+-]?\\d+(?:\\.\\d+)?)\\s*dB(?:\\s+Q\\s+(\\d+(?:\\.\\d+)?))?",
                    Pattern.CASE_INSENSITIVE);

    public static final class Band {
        public final int type;
        public final float freqHz;
        public final float gainDb;
        public final float q;

        public Band(int type, float freqHz, float gainDb, float q) {
            this.type = type;
            this.freqHz = freqHz;
            this.gainDb = gainDb;
            this.q = q;
        }
    }

    public static final class Profile {
        public final float preampDb;
        public final List<Band> bands;

        public Profile(float preampDb, List<Band> bands) {
            this.preampDb = preampDb;
            this.bands = bands != null ? bands : new ArrayList<Band>();
        }

        public boolean isActive() {
            return !bands.isEmpty() || Math.abs(preampDb) > 0.001f;
        }

        public int[] typesArray() {
            int[] a = new int[bands.size()];
            for (int i = 0; i < bands.size(); i++) a[i] = bands.get(i).type;
            return a;
        }

        public float[] freqsArray() {
            float[] a = new float[bands.size()];
            for (int i = 0; i < bands.size(); i++) a[i] = bands.get(i).freqHz;
            return a;
        }

        public float[] gainsArray() {
            float[] a = new float[bands.size()];
            for (int i = 0; i < bands.size(); i++) a[i] = bands.get(i).gainDb;
            return a;
        }

        public float[] qsArray() {
            float[] a = new float[bands.size()];
            for (int i = 0; i < bands.size(); i++) a[i] = bands.get(i).q;
            return a;
        }
    }

    public static Profile parse(String text) {
        if (text == null || text.isEmpty()) return new Profile(0f, null);
        float preampDb = 0f;
        List<Band> bands = new ArrayList<>();
        String[] lines = text.split("\\r?\\n");
        for (String line : lines) {
            Matcher pm = PREAMP_RE.matcher(line);
            if (pm.find()) {
                try {
                    preampDb = clamp(Float.parseFloat(pm.group(1)), -18f, 12f);
                } catch (Exception ignored) {}
                continue;
            }
            if (bands.size() >= MAX_BANDS) continue;
            Matcher fm = FILTER_RE.matcher(line);
            if (fm.find()) {
                try {
                    String kind = fm.group(1).toUpperCase(Locale.US);
                    int type = ("LSC".equals(kind) || "LS".equals(kind)) ? TYPE_LOW_SHELF
                            : ("HSC".equals(kind) || "HS".equals(kind)) ? TYPE_HIGH_SHELF
                            : TYPE_PEAKING;
                    float freq = clamp(Float.parseFloat(fm.group(2)), 20f, 20000f);
                    float gain = clamp(Float.parseFloat(fm.group(3)), -18f, 18f);
                    float q = fm.group(4) != null ? clamp(Float.parseFloat(fm.group(4)), 0.1f, 18f) : 0.707f;
                    bands.add(new Band(type, freq, gain, q));
                } catch (Exception ignored) {}
            }
        }
        return new Profile(preampDb, bands);
    }

    public static Profile resolve(int preset, String customPath) {
        if (preset == PRESET_STUDIO_NEUTRAL) {
            List<Band> b = new ArrayList<>();
            b.add(new Band(TYPE_LOW_SHELF, 90f, 1.0f, 0.71f));
            b.add(new Band(TYPE_PEAKING, 3200f, -1.5f, 1.8f));
            b.add(new Band(TYPE_PEAKING, 7500f, -2.0f, 2.5f));
            b.add(new Band(TYPE_HIGH_SHELF, 11000f, 1.0f, 0.71f));
            return new Profile(-1.5f, b);
        }
        if (preset == PRESET_HARMAN_BALANCED) {
            List<Band> b = new ArrayList<>();
            b.add(new Band(TYPE_LOW_SHELF, 105f, 3.0f, 0.71f));
            b.add(new Band(TYPE_PEAKING, 220f, -1.2f, 1.2f));
            b.add(new Band(TYPE_PEAKING, 2800f, 1.5f, 1.4f));
            b.add(new Band(TYPE_PEAKING, 6500f, -1.8f, 2.2f));
            b.add(new Band(TYPE_HIGH_SHELF, 10000f, -0.8f, 0.71f));
            return new Profile(-3.0f, b);
        }
        if (preset == PRESET_BASS_BOOST) {
            List<Band> b = new ArrayList<>();
            b.add(new Band(TYPE_LOW_SHELF, 85f, 5.5f, 0.71f));
            b.add(new Band(TYPE_PEAKING, 160f, 2.0f, 1.1f));
            b.add(new Band(TYPE_PEAKING, 350f, -1.5f, 1.2f));
            return new Profile(-4.5f, b);
        }
        if (preset == PRESET_VOICE_AUDIOBOOK) {
            List<Band> b = new ArrayList<>();
            b.add(new Band(TYPE_LOW_SHELF, 110f, -4.0f, 0.71f));
            b.add(new Band(TYPE_PEAKING, 1800f, 2.5f, 1.2f));
            b.add(new Band(TYPE_PEAKING, 3500f, 3.0f, 1.4f));
            b.add(new Band(TYPE_HIGH_SHELF, 9000f, -2.0f, 0.71f));
            return new Profile(-2.0f, b);
        }
        if (preset == PRESET_TREBLE_CLEAR) {
            List<Band> b = new ArrayList<>();
            b.add(new Band(TYPE_PEAKING, 3000f, 2.0f, 1.2f));
            b.add(new Band(TYPE_PEAKING, 6500f, 3.0f, 1.4f));
            b.add(new Band(TYPE_HIGH_SHELF, 10000f, 3.5f, 0.71f));
            return new Profile(-3.0f, b);
        }
        if (preset == PRESET_POP) {
            List<Band> b = new ArrayList<>();
            b.add(new Band(TYPE_LOW_SHELF, 95f, 3.0f, 0.71f));
            b.add(new Band(TYPE_PEAKING, 500f, -1.2f, 1.1f));
            b.add(new Band(TYPE_PEAKING, 2500f, 2.0f, 1.3f));
            b.add(new Band(TYPE_HIGH_SHELF, 8500f, 2.5f, 0.71f));
            return new Profile(-2.5f, b);
        }
        if (preset == PRESET_CLASSICAL) {
            List<Band> b = new ArrayList<>();
            b.add(new Band(TYPE_LOW_SHELF, 80f, 2.0f, 0.71f));
            b.add(new Band(TYPE_PEAKING, 400f, -0.8f, 1.0f));
            b.add(new Band(TYPE_PEAKING, 3200f, 1.2f, 1.2f));
            b.add(new Band(TYPE_HIGH_SHELF, 9500f, 2.2f, 0.71f));
            return new Profile(-2.0f, b);
        }
        if (preset == PRESET_CUSTOM_AUTOEQ && customPath != null && !customPath.trim().isEmpty()) {
            File f = new File(customPath.trim());
            if (f.isFile() && f.length() > 0 && f.length() <= 262144L) {
                try {
                    BufferedReader br = new BufferedReader(new InputStreamReader(new FileInputStream(f), "UTF-8"));
                    StringBuilder sb = new StringBuilder();
                    String ln;
                    while ((ln = br.readLine()) != null) sb.append(ln).append('\n');
                    br.close();
                    return parse(sb.toString());
                } catch (Exception ignored) {}
            }
        }
        return new Profile(0f, null);
    }

    /** Bộ lọc Biquad RBJ stereo dùng trực tiếp khi chạy Java DSP (đồng nhất toán học với headphone_eq.h). */
    public static final class BiquadStereo {
        private float b0 = 1f, b1 = 0f, b2 = 0f, a1 = 0f, a2 = 0f;
        private float z1L = 0f, z2L = 0f, z1R = 0f, z2R = 0f;

        public BiquadStereo() {}
        public BiquadStereo(Band b, int sr) { configure(b.type, sr, b.freqHz, b.gainDb, b.q); }

        public void reset() {
            z1L = z2L = z1R = z2R = 0f;
        }

        public void configure(int type, float sampleRate, float freqHz, float gainDb, float q) {
            float sr = Math.max(8000f, sampleRate);
            float fc = Math.max(20f, Math.min(sr * 0.45f, freqHz));
            float safeQ = clamp(q, 0.1f, 18f);
            float safeGain = clamp(gainDb, -18f, 18f);
            double A = Math.pow(10.0, safeGain / 40.0);
            double w0 = 2.0 * Math.PI * fc / sr;
            double cosW0 = Math.cos(w0);
            double sinW0 = Math.sin(w0);
            double alpha = sinW0 / (2.0 * safeQ);
            double nb0, nb1, nb2, na0, na1, na2;
            if (type == TYPE_LOW_SHELF) {
                double sA = 2.0 * Math.sqrt(A) * alpha;
                nb0 = A * ((A + 1.0) - (A - 1.0) * cosW0 + sA);
                nb1 = 2.0 * A * ((A - 1.0) - (A + 1.0) * cosW0);
                nb2 = A * ((A + 1.0) - (A - 1.0) * cosW0 - sA);
                na0 = (A + 1.0) + (A - 1.0) * cosW0 + sA;
                na1 = -2.0 * ((A - 1.0) + (A + 1.0) * cosW0);
                na2 = (A + 1.0) + (A - 1.0) * cosW0 - sA;
            } else if (type == TYPE_HIGH_SHELF) {
                double sA = 2.0 * Math.sqrt(A) * alpha;
                nb0 = A * ((A + 1.0) + (A - 1.0) * cosW0 + sA);
                nb1 = -2.0 * A * ((A - 1.0) + (A + 1.0) * cosW0);
                nb2 = A * ((A + 1.0) + (A - 1.0) * cosW0 - sA);
                na0 = (A + 1.0) - (A - 1.0) * cosW0 + sA;
                na1 = 2.0 * ((A - 1.0) - (A + 1.0) * cosW0);
                na2 = (A + 1.0) - (A - 1.0) * cosW0 - sA;
            } else {
                nb0 = 1.0 + alpha * A;
                nb1 = -2.0 * cosW0;
                nb2 = 1.0 - alpha * A;
                na0 = 1.0 + alpha / A;
                na1 = -2.0 * cosW0;
                na2 = 1.0 - alpha / A;
            }
            if (Math.abs(na0) < 1e-12) return;
            b0 = (float) (nb0 / na0);
            b1 = (float) (nb1 / na0);
            b2 = (float) (nb2 / na0);
            a1 = (float) (na1 / na0);
            a2 = (float) (na2 / na0);
        }

        public float processL(float x) {
            float y = b0 * x + z1L;
            z1L = b1 * x - a1 * y + z2L;
            z2L = b2 * x - a2 * y;
            return y;
        }

        public float processR(float x) {
            float y = b0 * x + z1R;
            z1R = b1 * x - a1 * y + z2R;
            z2R = b2 * x - a2 * y;
            return y;
        }
    }

    public static final class Processor {
        private final BiquadStereo[] filters = new BiquadStereo[MAX_BANDS];
        private int count = 0;
        private float preampLin = 1f;
        private boolean active = false;

        public Processor() {
            for (int i = 0; i < MAX_BANDS; i++) filters[i] = new BiquadStereo();
        }

        public void configure(Profile profile, float sampleRate) {
            if (profile == null || !profile.isActive()) {
                active = false;
                count = 0;
                preampLin = 1f;
                return;
            }
            preampLin = (float) Math.pow(10.0, profile.preampDb / 20.0);
            count = Math.min(MAX_BANDS, profile.bands.size());
            for (int i = 0; i < count; i++) {
                Band b = profile.bands.get(i);
                filters[i].configure(b.type, sampleRate, b.freqHz, b.gainDb, b.q);
            }
            active = true;
        }

        public void reset() {
            for (int i = 0; i < MAX_BANDS; i++) filters[i].reset();
        }

        public boolean isActive() { return active; }

        public void processInterleaved(float[] buf, int frames) {
            if (!active) return;
            for (int i = 0; i < frames; i++) {
                int idx = i * 2;
                float l = buf[idx] * preampLin;
                float r = buf[idx + 1] * preampLin;
                for (int b = 0; b < count; b++) {
                    l = filters[b].processL(l);
                    r = filters[b].processR(r);
                }
                buf[idx] = l;
                buf[idx + 1] = r;
            }
        }
    }

    private static float clamp(float v, float lo, float hi) {
        return Float.isNaN(v) || Float.isInfinite(v) ? lo : Math.max(lo, Math.min(hi, v));
    }
}
