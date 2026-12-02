package com.ngocnhi.meridian;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Lightweight crash-report helper for the `meridian_launcher` `.mpk` plugin.
 * Process-level crash isolation is handled by Meridian's `:meridian_launcher` host activity.
 */
public final class MeridianInit {

    public static final String PREFS = "meridian_launcher";
    public static final String KEY_CRASH = "last_crash";
    public static final String LOG_FILE = "Meridian_nhat_ky_loi.txt";

    private MeridianInit() {}

    public static void installCrashHandler(Context ctx) {
        // No-op in plugin mode: MeridianLauncherActivity owns the process crash guard.
    }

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

    public static void saveCrash(Context ctx, Throwable e) {
        String text = describe(ctx, e);
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY_CRASH, text)
                .putBoolean(KEY_CRASH + "_notified", false)
                .putBoolean(KEY_CRASH + "_svc_told", false)
                .apply();
        writeDownloadFile(ctx, text);
    }

    public static void writeDownloadFile(Context ctx, String text) {
        if (Build.VERSION.SDK_INT < 29) return;
        try {
            ContentResolver cr = ctx.getContentResolver();
            Uri col = android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI;
            try {
                cr.delete(col, android.provider.MediaStore.MediaColumns.DISPLAY_NAME + "=?", new String[]{LOG_FILE});
            } catch (Throwable ignored) {
            }
            ContentValues v = new ContentValues();
            v.put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, LOG_FILE);
            v.put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "text/plain");
            v.put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, "Download/");
            Uri u = cr.insert(col, v);
            if (u == null) return;
            OutputStream os = cr.openOutputStream(u);
            if (os == null) return;
            os.write(text.getBytes("UTF-8"));
            os.close();
        } catch (Throwable ignored) {
        }
    }
}
