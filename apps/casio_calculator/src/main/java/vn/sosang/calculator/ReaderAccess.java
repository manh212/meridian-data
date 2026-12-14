package vn.sosang.calculator;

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
        Toast.makeText(context, MESSAGE, Toast.LENGTH_SHORT).show();
        return false;
    }

    /** Only observe while the owner exists. Re-read on each start as well. */
    static Runnable watch(Context context, Runnable onDisabled) {
        android.content.ContentResolver resolver = context.getContentResolver();
        java.util.concurrent.atomic.AtomicBoolean closed = new java.util.concurrent.atomic.AtomicBoolean();
        android.database.ContentObserver observer = new android.database.ContentObserver(
                new android.os.Handler(android.os.Looper.getMainLooper())) {
            @Override public void onChange(boolean selfChange) {
                if (!closed.get() && !enabled(context)) onDisabled.run();
            }
        };
        try {
            resolver.registerContentObserver(android.provider.Settings.Secure.getUriFor(
                    android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES), false, observer);
        } catch (RuntimeException ignored) { /* The action checks remain authoritative. */ }
        return () -> {
            if (!closed.compareAndSet(false, true)) return;
            try { resolver.unregisterContentObserver(observer); } catch (RuntimeException ignored) { }
        };
    }
}
