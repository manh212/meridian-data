package com.audiobook.blind;

final class ReadingMotion {
    static final int OFF = 0, SCREEN_OFF = 1, ALWAYS = 2;
    private static final float[] THRESHOLD = {9f, 13f, 18f};
    private long lastSample = -1, firstPeak = -1, blockedUntil;
    private float gx, gy, gz, px, py, pz;

    static boolean enabled(int mode, boolean interactive, boolean playing, boolean inCall) {
        return playing && !inCall && (mode == ALWAYS || (mode == SCREEN_OFF && !interactive));
    }

    void reset() {
        lastSample = firstPeak = -1;
    }

    boolean sample(long ms, float x, float y, float z, int sensitivity) {
        if (ms < blockedUntil || ms <= lastSample) return false;
        if (lastSample < 0 || ms - lastSample > 500) {
            gx = x;
            gy = y;
            gz = z;
            firstPeak = -1;
            lastSample = ms;
            return false;
        }
        float delta = ms - lastSample;
        float weight = delta / (500f + delta);
        lastSample = ms;
        gx += weight * (x - gx);
        gy += weight * (y - gy);
        gz += weight * (z - gz);
        float dx = x - gx, dy = y - gy, dz = z - gz;
        float threshold = THRESHOLD[Math.max(0, Math.min(2, sensitivity))];
        float power = dx * dx + dy * dy + dz * dz;
        if (power < threshold * threshold) return false;
        if (firstPeak < 0 || ms - firstPeak > 380) {
            firstPeak = ms;
            px = dx;
            py = dy;
            pz = dz;
            return false;
        }
        if (ms - firstPeak < 55) return false;
        double dot = dx * px + dy * py + dz * pz;
        if (dot > -0.6 * Math.sqrt(power * (px * px + py * py + pz * pz))) return false;
        blockedUntil = ms + 2000;
        reset();
        return true;
    }
}
