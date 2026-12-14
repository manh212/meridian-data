package com.khiemthi.dienthoai;

import android.content.ComponentName;
import android.content.Context;
import android.provider.Settings;
import android.widget.Toast;

/** The host checks this user's own enabled service, including pause, across processes. */
final class ReaderAccess {
    static final String MESSAGE = "Trình đọc màn hình Meridian đang tắt.";
    private ReaderAccess() {}

    static boolean enabled(Context context) {
        try {
            // Older hosts lack this ABI. Fall back to the same per-user component check.
            Class<?> gate = Class.forName("com.google.android.accessibility.talkback.appstore.MeridianReaderGate");
            return context != null && Boolean.TRUE.equals(gate.getMethod("isEnabled", Context.class).invoke(null, context));
        } catch (ClassNotFoundException | NoSuchMethodException legacy) {
            return enabledOnOlderHost(context);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            return false;
        }
    }

    private static boolean enabledOnOlderHost(Context context) {
        if (context == null) return false;
        try {
            String list = Settings.Secure.getString(context.getContentResolver(),
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (list == null || list.isEmpty()) return false;
            ComponentName own = new ComponentName(context.getPackageName(),
                    "com.google.android.marvin.talkback.TalkBackService");
            for (String entry : list.split(":")) {
                if (own.equals(ComponentName.unflattenFromString(entry))) return true;
            }
        } catch (RuntimeException unavailable) {
            return false;
        }
        return false;
    }

    static boolean allow(Context context) {
        if (enabled(context)) return true;
        if (context != null) {
            Context app = context.getApplicationContext();
            new android.os.Handler(android.os.Looper.getMainLooper()).post(() ->
                    Toast.makeText(app != null ? app : context, MESSAGE, Toast.LENGTH_SHORT).show());
        }
        return false;
    }

    // Observe only while the optional feature is active. Never cache or change the setting.
    static Runnable watch(Context context, Runnable disabled) {
        android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
        android.content.ContentResolver resolver = context.getContentResolver();
        class Watch extends android.database.ContentObserver implements Runnable {
            private final java.util.concurrent.atomic.AtomicBoolean closed = new java.util.concurrent.atomic.AtomicBoolean();
            Watch() { super(main); }
            @Override public void run() {
                if (closed.compareAndSet(false, true)) {
                    try { resolver.unregisterContentObserver(this); } catch (RuntimeException ignored) {}
                }
            }
            @Override public void onChange(boolean self) {
                if (closed.get() || enabled(context)) return;
                run();
                disabled.run();
            }
        }
        Watch observer = new Watch();
        try {
            resolver.registerContentObserver(Settings.Secure.getUriFor(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES), false, observer);
        } catch (RuntimeException unavailable) {
            main.post(() -> { if (!observer.closed.get()) { observer.run(); disabled.run(); } });
            return observer;
        }
        main.post(() -> observer.onChange(false));
        return observer;
    }
}
