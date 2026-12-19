package com.google.android.accessibility.talkback.appstore;

import android.content.Context;
import android.net.Uri;
import java.io.File;

public final class PluginHostBridge {
    public static Uri getUriForFile(Context context, File file) {
        throw new AssertionError("The intent test must supply the URI through its shadow");
    }
}
