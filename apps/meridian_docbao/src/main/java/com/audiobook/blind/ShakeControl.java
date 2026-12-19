package com.audiobook.blind;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.media.AudioManager;
import android.os.Handler;
import android.os.PowerManager;
import android.os.SystemClock;

final class ShakeControl implements SensorEventListener {
    private final SensorManager sensors;
    private final PowerManager power;
    private final AudioManager audio;
    private final Handler main;
    private final Runnable next;
    private final ReadingMotion motion = new ReadingMotion();
    private int mode, sensitivity;
    private boolean registered;
    private long since;

    ShakeControl(Context context, Handler main, Runnable next) {
        sensors = context.getSystemService(SensorManager.class);
        power = context.getSystemService(PowerManager.class);
        audio = context.getSystemService(AudioManager.class);
        this.main = main;
        this.next = next;
    }

    static boolean supported(Context context) {
        SensorManager sensors = context.getSystemService(SensorManager.class);
        return sensors != null && sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null;
    }

    void update(int mode, int sensitivity) {
        if (this.mode != mode || this.sensitivity != sensitivity) motion.reset();
        this.mode = mode;
        this.sensitivity = sensitivity;
        if (mode == ReadingMotion.OFF) {
            if (registered) sensors.unregisterListener(this);
            registered = false;
        } else if (!registered && sensors != null && power != null) {
            Sensor sensor = sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
            since = SystemClock.elapsedRealtimeNanos();
            if (sensor != null) {
                try {
                    registered = sensors.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME, main);
                } catch (SecurityException unavailable) {
                    registered = false;
                }
            }
        }
    }

    @Override public void onSensorChanged(SensorEvent event) {
        if (!registered || event.timestamp < since || SystemClock.elapsedRealtimeNanos() - event.timestamp > 500000000L) return;
        if (mode == ReadingMotion.SCREEN_OFF && power.isInteractive()) {
            motion.reset();
            return;
        }
        if (!motion.sample(event.timestamp / 1000000L, event.values[0], event.values[1], event.values[2], sensitivity)) return;
        if (ReadingMotion.enabled(mode, power.isInteractive(), true, audio != null && audio.getMode() != AudioManager.MODE_NORMAL))
            next.run();
    }

    @Override public void onAccuracyChanged(Sensor sensor, int accuracy) {}
}
