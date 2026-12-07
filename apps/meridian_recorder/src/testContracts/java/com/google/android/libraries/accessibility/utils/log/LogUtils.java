package com.google.android.libraries.accessibility.utils.log;

import java.util.ArrayList;
import java.util.List;

public final class LogUtils {
    private static boolean enabled;
    public static final List<String> entries = new ArrayList<>();

    public static boolean isEnabled() { return enabled; }
    public static void setEnabled(boolean value) { enabled = value; }
    public static void i(String tag, String format, Object... args) {
        if (enabled) entries.add(tag + " " + String.format(format, args));
    }
}
