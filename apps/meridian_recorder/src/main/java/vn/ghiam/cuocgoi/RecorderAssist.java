package vn.ghiam.cuocgoi;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.hardware.biometrics.BiometricPrompt;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CaptureResult;
import android.hardware.camera2.TotalCaptureResult;
import android.hardware.camera2.params.Face;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.CancellationSignal;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import com.google.android.accessibility.talkback.appstore.RecorderHostBridge;
import java.io.File;
import java.io.RandomAccessFile;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Accessibility-first smart helpers for Meridian Recorder:
 * - Pre-record light & microphone blockage check
 * - Camera framing & blocked-lens guidance via Camera2 face/exposure metadata
 * - Haptic countdown pulses
 * - Transcript segment search
 * - Skip-silence scanner for WAV files
 * - Biometric unlock via BiometricPrompt (API 28+)
 */
final class RecorderAssist {
    private static volatile long lastFramingSpeechAt;
    private static volatile int lastLightLux = -1;

    private RecorderAssist() {}

    /** Emits an escalating short vibration pulse during countdown (no audible beep). */
    static void vibrateCountdown(Context context, int remaining) {
        Vibrator vibrator = (Vibrator) context.getSystemService(Context.VIBRATOR_SERVICE);
        if (vibrator == null || !vibrator.hasVibrator()) {
            return;
        }
        long ms = remaining <= 1 ? 95L : (remaining <= 3 ? 60L : 32L);
        int amp = remaining <= 1 ? 230 : (remaining <= 3 ? 170 : 110);
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                vibrator.vibrate(VibrationEffect.createOneShot(ms, amp));
            } else {
                vibrator.vibrate(ms);
            }
        } catch (Exception ignored) {
        }
    }

    /** Checks ambient light (for camera) and short mic input peak to warn about blocked mic/dark room. */
    static void checkPreRecordEnvironment(Context context, boolean withCamera) {
        SharedPreferences prefs = context.getSharedPreferences("recorder", 0);
        if (!prefs.getBoolean("pre_record_check", true)) {
            return;
        }
        if (withCamera && !prefs.getBoolean("video_torch", false)) {
            SensorManager sm = (SensorManager) context.getSystemService(Context.SENSOR_SERVICE);
            Sensor light = sm == null ? null : sm.getDefaultSensor(Sensor.TYPE_LIGHT);
            if (light != null) {
                sm.registerListener(new SensorEventListener() {
                    @Override
                    public void onSensorChanged(SensorEvent event) {
                        sm.unregisterListener(this);
                        float lux = event.values[0];
                        lastLightLux = Math.round(lux);
                        if (lux < 12f) {
                            RecorderHostBridge.speak("Môi trường khá tối, bạn có thể bật đèn flash trong cài đặt video.", false);
                        }
                    }

                    @Override
                    public void onAccuracyChanged(Sensor sensor, int accuracy) {}
                }, light, SensorManager.SENSOR_DELAY_FASTEST);
            }
        }
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        new Thread(() -> {
            AudioRecord rec = null;
            try {
                int minBuf = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
                if (minBuf <= 0) {
                    return;
                }
                rec = new AudioRecord(MediaRecorder.AudioSource.MIC, 16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(minBuf, 3200));
                if (rec.getState() != AudioRecord.STATE_INITIALIZED) {
                    return;
                }
                rec.startRecording();
                short[] buf = new short[1600];
                int read = rec.read(buf, 0, buf.length);
                int peak = 0;
                for (int i = 0; i < read; i++) {
                    int a = Math.abs(buf[i]);
                    if (a > peak) peak = a;
                }
                if (read > 0 && peak < 25) {
                    RecorderHostBridge.speak("Tín hiệu micro rất yếu, hãy kiểm tra xem tay có che micro không.", false);
                }
            } catch (Exception ignored) {
            } finally {
                if (rec != null) {
                    try { rec.stop(); } catch (Exception ignored) {}
                    try { rec.release(); } catch (Exception ignored) {}
                }
            }
        }, "recorder-precheck").start();
    }

    /** Evaluates Camera2 TotalCaptureResult for framing, distance, darkness, or blocked lens. */
    static void inspectCameraCapture(Context context, TotalCaptureResult result, CameraCharacteristics chars, boolean front) {
        if (context == null || result == null || chars == null) {
            return;
        }
        SharedPreferences prefs = context.getSharedPreferences("recorder", 0);
        if (!prefs.getBoolean("camera_framing_assist", true)) {
            return;
        }
        long now = SystemClock.elapsedRealtime();
        if (now - lastFramingSpeechAt < 4000L) {
            return;
        }
        String hint = null;
        Long exposureNs = result.get(CaptureResult.SENSOR_EXPOSURE_TIME);
        Integer iso = result.get(CaptureResult.SENSOR_SENSITIVITY);
        if (exposureNs != null && iso != null && exposureNs > 75_000_000L && iso >= 1600) {
            hint = "Khung hình rất tối hoặc ống kính đang bị che.";
        }
        Face[] faces = result.get(CaptureResult.STATISTICS_FACES);
        android.graphics.Rect active = chars.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
        if (faces != null && faces.length > 0 && active != null && active.width() > 0) {
            android.graphics.Rect bounds = faces[0].getBounds();
            float cx = bounds.exactCenterX() / active.width();
            float wRatio = bounds.width() / (float) active.width();
            if (wRatio > 0.65f) {
                hint = "Chủ thể quá gần camera.";
            } else if (cx < 0.28f) {
                hint = front ? "Lệch sang phải khung hình." : "Lệch sang trái khung hình.";
            } else if (cx > 0.72f) {
                hint = front ? "Lệch sang trái khung hình." : "Lệch sang phải khung hình.";
            }
        }
        if (hint != null) {
            lastFramingSpeechAt = now;
            vibrateCountdown(context, 3);
            RecorderHostBridge.speak(hint, false);
        }
    }

    /** Searches recording metadata (title, note, transcript, and transcript_segments) and returns first matching timestamp (ms), or -1 if no segment. */
    static long findMatchTimestampMs(JSONObject item, String needleLower, boolean searchTranscript) {
        if (item == null || needleLower == null || needleLower.isEmpty()) {
            return -1L;
        }
        if (!searchTranscript) {
            return -1L;
        }
        JSONArray segs = item.optJSONArray("transcript_segments");
        if (segs != null) {
            for (int i = 0; i < segs.length(); i++) {
                JSONObject seg = segs.optJSONObject(i);
                if (seg != null && seg.optString("text", "").toLowerCase(Locale.ROOT).contains(needleLower)) {
                    return Math.max(0L, seg.optLong("t", 0L));
                }
            }
        }
        return -1L;
    }

    static boolean matchesSearch(JSONObject item, String needleLower, boolean searchTranscript) {
        if (needleLower == null || needleLower.isEmpty()) {
            return true;
        }
        String base = (item.optString("title") + " " + item.optString("note")).toLowerCase(Locale.ROOT);
        if (base.contains(needleLower)) {
            return true;
        }
        if (!searchTranscript) {
            return false;
        }
        if (item.optString("transcript", "").toLowerCase(Locale.ROOT).contains(needleLower)) {
            return true;
        }
        return findMatchTimestampMs(item, needleLower, true) >= 0L;
    }

    /** Scans a 16-bit PCM WAV file forward from fromMs to find the next non-silent speech onset (ms). */
    static long findNextVoiceMs(File mediaFile, long fromMs, long totalDurationMs) {
        if (mediaFile == null || !mediaFile.isFile() || !mediaFile.getName().toLowerCase(Locale.ROOT).endsWith(".wav")) {
            return Math.min(totalDurationMs, fromMs + 15_000L);
        }
        try (RandomAccessFile raf = new RandomAccessFile(mediaFile, "r")) {
            if (raf.length() <= 44L) {
                return Math.min(totalDurationMs, fromMs + 10_000L);
            }
            byte[] hdr = new byte[44];
            raf.readFully(hdr);
            int channels = (hdr[22] & 0xff) | ((hdr[23] & 0xff) << 8);
            int sampleRate = (hdr[24] & 0xff) | ((hdr[25] & 0xff) << 8) | ((hdr[26] & 0xff) << 16) | ((hdr[27] & 0xff) << 24);
            int bytesPerSec = Math.max(1600, sampleRate * Math.max(1, channels) * 2);
            long startByte = 44L + ((fromMs + 500L) * bytesPerSec / 1000L);
            startByte -= startByte % 2L;
            if (startByte >= raf.length()) {
                return totalDurationMs;
            }
            raf.seek(startByte);
            byte[] chunk = new byte[Math.max(640, bytesPerSec / 10)]; // 100ms window
            long offsetMs = fromMs + 500L;
            boolean sawSilence = false;
            while (raf.getFilePointer() + chunk.length <= raf.length()) {
                raf.readFully(chunk);
                long sum = 0L;
                int samples = chunk.length / 2;
                for (int i = 0; i < chunk.length; i += 2) {
                    short s = (short) ((chunk[i] & 0xff) | (chunk[i + 1] << 8));
                    sum += Math.abs(s);
                }
                double avg = sum / (double) Math.max(1, samples);
                if (avg < 320.0) {
                    sawSilence = true;
                } else if (sawSilence || offsetMs > fromMs + 1500L) {
                    return Math.min(totalDurationMs, offsetMs);
                }
                offsetMs += 100L;
            }
        } catch (Exception ignored) {
        }
        return Math.min(totalDurationMs, fromMs + 15_000L);
    }

    /** Shows BiometricPrompt (API 28+) when enabled, running onSuccess on authentication. */
    static boolean showBiometricPrompt(Activity activity, String title, Runnable onSuccess) {
        if (activity == null || onSuccess == null || Build.VERSION.SDK_INT < 28) {
            return false;
        }
        SharedPreferences prefs = activity.getSharedPreferences("recorder", 0);
        if (!prefs.getBoolean("biometric_unlock_enabled", true)) {
            return false;
        }
        try {
            BiometricPrompt prompt = new BiometricPrompt.Builder(activity)
                    .setTitle(title)
                    .setSubtitle("Chạm cảm biến vân tay hoặc xác thực sinh trắc học")
                    .setNegativeButton("Dùng PIN", activity.getMainExecutor(), (dialog, which) -> {})
                    .build();
            prompt.authenticate(new CancellationSignal(), activity.getMainExecutor(),
                    new BiometricPrompt.AuthenticationCallback() {
                        @Override
                        public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result) {
                            activity.runOnUiThread(onSuccess);
                        }
                    });
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }
}
