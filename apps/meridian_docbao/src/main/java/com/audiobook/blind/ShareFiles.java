package com.audiobook.blind;

import android.content.Context;
import android.net.Uri;

import com.google.android.accessibility.talkback.appstore.PluginHostBridge;

import java.io.File;

/** Cho ứng dụng khác đọc tệp MP3/văn bản vừa xuất qua FileProvider của Meridian host. */
public final class ShareFiles {
    private ShareFiles() {}

    static Uri uri(Context c, File f) {
        return PluginHostBridge.getUriForFile(c, f);
    }
}
