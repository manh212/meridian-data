package com.khiemthi.dienthoai;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;

/** Two strong jolts within a second count as one shake; then it rests for two seconds. */
final class ShakeDetector implements SensorEventListener {
    static final float[] THRESHOLDS_G = {1.8f, 2.4f, 3.0f};   // nhẹ, vừa, mạnh

    private final float threshold;
    private final Runnable onShake;
    private long firstPeak = -1, lastPeak = -1, restUntil = 0;
    private SensorManager sensors;

    ShakeDetector(int strength, Runnable onShake) {
        this.threshold = THRESHOLDS_G[Math.max(0, Math.min(2, strength))];
        this.onShake = onShake;
    }

    /** Pure logic, time in milliseconds, acceleration in m/s². Returns true when a shake is recognised. */
    boolean sample(long time, float x, float y, float z) {
        double g = Math.sqrt(x * x + y * y + z * z) / SensorManager.GRAVITY_EARTH;
        if (time < restUntil || g < threshold) return false;
        if (lastPeak >= 0 && time - lastPeak < 120) return false;          // same jolt
        if (firstPeak < 0 || time - firstPeak > 1000) { firstPeak = time; lastPeak = time; return false; }
        firstPeak = -1; lastPeak = -1; restUntil = time + 2000;
        return true;
    }

    void start(Context c) {
        sensors = (SensorManager) c.getSystemService(Context.SENSOR_SERVICE);
        Sensor accel = sensors == null ? null : sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        if (accel != null) sensors.registerListener(this, accel, SensorManager.SENSOR_DELAY_GAME);
    }

    void stop() { if (sensors != null) sensors.unregisterListener(this); sensors = null; }

    @Override public void onSensorChanged(SensorEvent e) {
        if (sample(e.timestamp / 1_000_000L, e.values[0], e.values[1], e.values[2])) onShake.run();
    }

    @Override public void onAccuracyChanged(Sensor sensor, int accuracy) {}
}
