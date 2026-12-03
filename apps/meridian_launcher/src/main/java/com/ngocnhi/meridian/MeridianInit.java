package com.ngocnhi.meridian;

import android.content.Context;
import android.os.Build;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Lightweight diagnostic description helper for the `meridian_launcher` `.mpk` plugin.
 * Process-level crash isolation and logging are handled by Meridian's host runtime.
 */
public final class MeridianInit {

    public static final String PREFS = "meridian_launcher";
    public static final String KEY_CRASH = "last_crash";

    private MeridianInit() {}

    public static String describe(Context ctx, Throwable e) {
        StringWriter sw = new StringWriter();
        e.printStackTrace(new PrintWriter(sw));
        String version = "?";
        try {
            version = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0).versionName;
        } catch (Exception ignored) {
        }
        return "LỖI MERIDIAN LAUNCHER\n"
                + "Thời gian: " + new SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.US).format(new Date()) + "\n"
                + "Phiên bản ứng dụng: " + version + "\n"
                + "Máy: " + Build.MANUFACTURER + " " + Build.MODEL + "\n"
                + "Android: " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")\n"
                + "----------\n"
                + sw.toString();
    }
}
