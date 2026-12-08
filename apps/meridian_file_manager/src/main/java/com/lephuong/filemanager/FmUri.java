package com.lephuong.filemanager;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;

import java.io.File;
import java.lang.reflect.Method;

/**
 * Cấp địa chỉ content:// thông qua androidx.core.content.FileProvider có sẵn của Meridian
 * (${applicationId}.providers.FileProvider), thay thế cho ContentProvider cũ tự viết.
 */
public final class FmUri {

    public static final String PLUGIN_ID = "meridian_file_manager";
    private static final String PLUGIN_ACTIVITY = "com.google.android.accessibility.talkback.appstore.PluginAppActivity";
    private static final String EXTRA_PLUGIN_ID = "meridian_plugin_id";

    private FmUri() {}

    public static String authority(Context c) {
        return c.getPackageName() + ".providers.FileProvider";
    }

    public static Uri uriFor(Context c, File f) {
        try {
            Class<?> fp = Class.forName("androidx.core.content.FileProvider");
            Method m = fp.getMethod("getUriForFile", Context.class, String.class, File.class);
            return (Uri) m.invoke(null, c, authority(c), f);
        } catch (Throwable e) {
            FmLog.log(c, "FileProvider.getUriForFile", FmLog.stack(e), false);
            return Uri.fromFile(f);
        }
    }

    /** Intent mở tệp bằng ứng dụng khác. */
    public static Intent viewIntent(Context c, File f, String mime) {
        Intent i = new Intent(Intent.ACTION_VIEW);
        i.setDataAndType(uriFor(c, f), mime != null ? mime : Fm.mime(f.getName()));
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        return i;
    }

    /** Intent mở Quản lý tệp thông qua PluginAppActivity của Meridian. */
    public static Intent launcherIntent(Context c, String path, String action) {
        Intent i = new Intent();
        i.setClassName(c.getPackageName(), PLUGIN_ACTIVITY);
        i.putExtra(EXTRA_PLUGIN_ID, PLUGIN_ID);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        if (path != null) i.putExtra("path", path);
        if (action != null) i.putExtra("action", action);
        return i;
    }
}
