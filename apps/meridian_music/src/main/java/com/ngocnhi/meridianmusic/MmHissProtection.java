package com.ngocnhi.meridianmusic;

/**
 * Bảo vệ tiếng xì nền (Spatial Hiss Protection) port từ MediaTool.
 * Chỉ tác động lên nhánh âm thanh không gian 3D (wet), giữ nguyên hoàn toàn nhánh gốc (dry).
 */
public final class MmHissProtection {
    public static final int MODE_OFF = 0;
    public static final int MODE_AUTO = 1;
    public static final int MODE_STRONG = 2;

    public static final String[] MODE_NAMES = {
            "Tắt (giữ nguyên nhánh 3D)",
            "Tự động (giữ độ sáng)",
            "Mạnh (nguồn nhiều tiếng xì)"
    };

    private int sampleRate = 48000;
    private int mode = MODE_AUTO;

    // Ước lượng năng lượng dải cao (> 7 kHz) so với toàn dải để đánh giá rủi ro tiếng xì
    private double hpPole = 0.0;
    private double hpFeed = 1.0;
    private double lowL = 0.0, lowR = 0.0;
    private double envBroad = 1e-6;
    private double envHigh = 1e-6;
    private float smoothedRisk = 0f;

    // Bộ lọc High-Shelf RBJ (áp dụng lên nhánh 3D)
    private double b0 = 1, b1 = 0, b2 = 0, a1 = 0, a2 = 0;
    private double z1L = 0, z2L = 0, z1R = 0, z2R = 0;
    private float lastShelfDb = 0f;

    public void configure(int sr, int protectionMode) {
        this.sampleRate = Math.max(8000, sr);
        this.mode = Math.max(MODE_OFF, Math.min(MODE_STRONG, protectionMode));
        this.hpPole = Math.exp(-2.0 * Math.PI * 7000.0 / this.sampleRate);
        this.hpFeed = 1.0 - this.hpPole;
        updateHighShelf(computeTargetShelfDb(smoothedRisk));
    }

    public void reset() {
        lowL = lowR = 0.0;
        envBroad = 1e-6;
        envHigh = 1e-6;
        smoothedRisk = 0f;
        z1L = z2L = z1R = z2R = 0.0;
        lastShelfDb = 0f;
        updateHighShelf(0f);
    }

    /**
     * Xử lý tại chỗ một khối interleaved stereo float của nhánh 3D (wet).
     */
    public void processWetInPlace(float[] wetInterleaved, int frames) {
        if (mode == MODE_OFF || wetInterleaved == null || frames <= 0) return;

        // 1. Đo rủi ro tiếng xì trên block hiện tại
        double broadSq = 0.0;
        double highSq = 0.0;
        for (int i = 0; i < frames; i++) {
            double l = wetInterleaved[i * 2];
            double r = wetInterleaved[i * 2 + 1];
            lowL = hpFeed * l + hpPole * lowL;
            lowR = hpFeed * r + hpPole * lowR;
            double hL = l - lowL;
            double hR = r - lowR;
            broadSq += l * l + r * r;
            highSq += hL * hL + hR * hR;
        }
        double denom = 2.0 * frames;
        double rmsBroad = Math.sqrt(broadSq / denom + 1e-16);
        double rmsHigh = Math.sqrt(highSq / denom + 1e-16);
        envBroad = 0.92 * envBroad + 0.08 * rmsBroad;
        envHigh = 0.92 * envHigh + 0.08 * rmsHigh;

        float broadDb = (float) (20.0 * Math.log10(envBroad + 1e-8));
        float highDb = (float) (20.0 * Math.log10(envHigh + 1e-8));
        float ratioDb = highDb - broadDb;

        // Công thức đánh giá rủi ro tiếng xì tương đồng SpatialHissProtector bản gốc
        float floorScore = smoothStep(-80f, -48f, highDb);
        float ratioScore = smoothStep(-30f, -8f, ratioDb);
        float quietBoost = 1f - smoothStep(-45f, -18f, broadDb);
        float instantRisk = clamp01(floorScore * ratioScore * (0.55f + 0.45f * quietBoost));
        smoothedRisk = 0.88f * smoothedRisk + 0.12f * instantRisk;

        float targetDb = computeTargetShelfDb(smoothedRisk);
        if (Math.abs(targetDb - lastShelfDb) > 0.15f) {
            updateHighShelf(targetDb);
        }

        // 2. Áp dụng High-Shelf lên nhánh wet 3D
        if (Math.abs(lastShelfDb) < 0.05f) return;
        for (int i = 0; i < frames; i++) {
            double xL = wetInterleaved[i * 2];
            double yL = b0 * xL + z1L;
            z1L = b1 * xL - a1 * yL + z2L;
            z2L = b2 * xL - a2 * yL;
            wetInterleaved[i * 2] = (float) yL;

            double xR = wetInterleaved[i * 2 + 1];
            double yR = b0 * xR + z1R;
            z1R = b1 * xR - a1 * yR + z2R;
            z2R = b2 * xR - a2 * yR;
            wetInterleaved[i * 2 + 1] = (float) yR;
        }
    }

    private float computeTargetShelfDb(float risk) {
        if (mode == MODE_OFF) return 0f;
        if (mode == MODE_STRONG) {
            return -(3.5f + 4.5f * risk); // -3.5 dB đến -8.0 dB
        }
        // MODE_AUTO: giữ độ sáng tự nhiên khi sạch, chỉ dịu bớt khi phát hiện xì
        return -(0.8f + 3.7f * risk); // -0.8 dB đến -4.5 dB
    }

    private void updateHighShelf(float gainDb) {
        lastShelfDb = gainDb;
        if (Math.abs(gainDb) < 0.05f) {
            b0 = 1; b1 = 0; b2 = 0; a1 = 0; a2 = 0;
            return;
        }
        double fc = (mode == MODE_STRONG) ? 6800.0 : 8200.0;
        double A = Math.pow(10.0, gainDb / 40.0);
        double w0 = 2.0 * Math.PI * fc / sampleRate;
        double cosW0 = Math.cos(w0);
        double sinW0 = Math.sin(w0);
        double alpha = sinW0 / 2.0 * Math.sqrt((A + 1.0 / A) * (1.0 / 0.707 - 1.0) + 2.0);
        double twoSqrtAAlpha = 2.0 * Math.sqrt(A) * alpha;

        double rb0 = A * ((A + 1.0) + (A - 1.0) * cosW0 + twoSqrtAAlpha);
        double rb1 = -2.0 * A * ((A - 1.0) + (A + 1.0) * cosW0);
        double rb2 = A * ((A + 1.0) + (A - 1.0) * cosW0 - twoSqrtAAlpha);
        double ra0 = (A + 1.0) - (A - 1.0) * cosW0 + twoSqrtAAlpha;
        double ra1 = 2.0 * ((A - 1.0) - (A + 1.0) * cosW0);
        double ra2 = (A + 1.0) - (A - 1.0) * cosW0 - twoSqrtAAlpha;

        b0 = rb0 / ra0;
        b1 = rb1 / ra0;
        b2 = rb2 / ra0;
        a1 = ra1 / ra0;
        a2 = ra2 / ra0;
    }

    private static float smoothStep(float edge0, float edge1, float x) {
        float t = clamp01((x - edge0) / (edge1 - edge0));
        return t * t * (3f - 2f * t);
    }

    private static float clamp01(float v) {
        return v < 0f ? 0f : (v > 1f ? 1f : v);
    }
}
