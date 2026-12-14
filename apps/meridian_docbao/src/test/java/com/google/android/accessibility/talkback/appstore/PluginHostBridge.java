package com.google.android.accessibility.talkback.appstore;

import android.content.Context;
import java.util.Collections;
import java.util.List;

/** Test substitute for the compile-only host ABI. Never packaged in the app. */
public final class PluginHostBridge {
    public static boolean installed;
    public static List<String> getInstalledPluginIds(Context c) {
        return installed ? Collections.singletonList("meridian_launcher") : Collections.emptyList();
    }
}
