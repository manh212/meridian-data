package vn.ghiam.cuocgoi;

import android.content.Context;
import android.content.SharedPreferences;
import com.google.android.accessibility.talkback.appstore.RecorderHostBridge;

/**
 * Replaces standalone {@code RecorderApp.onCreate()} when running inside Meridian's host
 * process. Safe to invoke from any plugin entry point.
 */
final class RecorderInit {
    private static volatile boolean initialized;

    private RecorderInit() {}

    static void ensureInitialized(Context context) {
        if (context == null || initialized) {
            return;
        }
        synchronized (RecorderInit.class) {
            if (initialized) {
                return;
            }
            Context app = context.getApplicationContext() != null
                    ? context.getApplicationContext()
                    : context;
            SharedPreferences p = app.getSharedPreferences("recorder", 0);
            if (!p.getBoolean("layout14", false)) {
                p.edit()
                        .putString("video_encoder", "video/avc")
                        .putString("video_ratio", "auto")
                        .putInt("video_audio_rate", 44100)
                        .putInt("video_source", 1)
                        .putBoolean("video_noise", false)
                        .putBoolean("video_agc", false)
                        .putBoolean("layout14", true)
                        .apply();
            }
            if (!p.getBoolean("layout15", false)) {
                if (!p.contains("call_limiter")) {
                    p.edit().putBoolean("call_limiter", true).apply();
                }
                p.edit().putBoolean("layout15", true).apply();
            }
            DebugJournal.install(app);
            QuietMode.recover(app);
            ScreenLight.recover(app);
            FileVault.recover(app);
            DailySchedule.reconcile(app, false);
            DailySchedule.schedule(app);
            LauncherShortcuts.update(app);
            RecorderHostBridge.registerController(new MeridianCallMonitor());
            initialized = true;
        }
    }
}
