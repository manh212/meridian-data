package com.ngocnhi.meridian;

final class LauncherThemeSounds {
    private static java.lang.reflect.Method method;
    private static boolean resolved;

    private LauncherThemeSounds() {}

    static boolean play(String event) {
        try {
            if (!resolved) {
                method = Class.forName("com.google.android.accessibility.talkback.appstore.PluginHostBridge")
                        .getMethod("playSound", String.class);
                resolved = true;
            }
            return method != null && Boolean.TRUE.equals(method.invoke(null, event));
        } catch (ReflectiveOperationException | LinkageError error) {
            resolved = true;
            return false;
        }
    }
}
