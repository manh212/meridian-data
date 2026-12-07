package vn.ghiam.cuocgoi;

import android.content.Context;
import android.os.Build;
import com.google.android.libraries.accessibility.utils.log.LogUtils;

final class DebugJournal {
    private static final RecorderLogBuffer recent = new RecorderLogBuffer(32768);
    private static volatile Context app;

    static synchronized void install(Context context) {
        if (app != null) return;
        app = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        app.getSharedPreferences("recorder", 0).edit().remove("debug_enabled").apply();
        Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            failure("uncaught", error);
            if (previous != null) previous.uncaughtException(thread, error);
        });
        event("application.start", "sdk=" + Build.VERSION.SDK_INT);
    }

    static Context context() {
        return app;
    }

    static boolean enabled() {
        return LogUtils.isEnabled();
    }

    static synchronized void event(String name, String detail) {
        String line = recent.append(enabled(), System.currentTimeMillis(), name, detail);
        if (line != null) {
            try {
                LogUtils.i("MeridianRecorder", "%s", line);
            } catch (RuntimeException ignored) {}
        }
    }

    static void failure(String where, Throwable error) {
        if (!enabled()) return;
        event("error." + where, error.getClass().getName());
        for (StackTraceElement frame : error.getStackTrace()) {
            if (frame.getClassName().startsWith("vn.ghiam")
                    || frame.getClassName().startsWith("com.catalinagroup")) {
                event("stack", frame.toString());
            }
        }
        if (error.getCause() != null && error.getCause() != error) {
            event("cause", error.getCause().getClass().getName());
        }
    }

    static String diagnostics() {
        return recent.snapshot();
    }
}
