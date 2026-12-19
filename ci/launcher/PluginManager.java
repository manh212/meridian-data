package com.google.android.accessibility.talkback.appstore;

import android.content.Context;
import java.io.File;
import java.util.Collections;
import java.util.Map;

public final class PluginManager {
    public static Map<String, String> launcherApps(Context context) {
        return Collections.emptyMap();
    }

    public static boolean isInstalled(Context context, String id) {
        return false;
    }

    public static File activePluginDir(Context context, String id) {
        return null;
    }
}
