package com.lephuong.filemanager;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Ghi lại nhật ký sự cố nội bộ (thay cho ContentProvider của bản ứng dụng độc lập).
 * Không cài đặt UncaughtExceptionHandler toàn cục để không ghi đè crash guard của PluginAppActivity.
 */
public final class FmLog {

    private FmLog() {}

    public static String stack(Throwable e) {
        StringWriter sw = new StringWriter();
        e.printStackTrace(new PrintWriter(sw));
        return sw.toString();
    }

    /** Ghi một dòng vào Nhật ký sự cố (giữ khoảng 40.000 ký tự gần nhất). */
    public static void log(Context c, String where, String detail, boolean now) {
        if (c == null) return;
        SharedPreferences p = c.getSharedPreferences(Fm.PREFS, Context.MODE_PRIVATE);
        String old = p.getString("incident_log", "");
        String time = new SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.US).format(new Date());
        String head = time + " | " + where + " | " + Build.MANUFACTURER + " " + Build.MODEL
                + ", Android " + Build.VERSION.RELEASE + "\n";
        String body = detail == null ? "" : (detail.length() > 3000 ? detail.substring(0, 3000) : detail);
        String text = old + head + body + "\n\n";
        if (text.length() > 48000) text = text.substring(text.length() - 40000);
        SharedPreferences.Editor ed = p.edit().putString("incident_log", text);
        if (now) ed.commit();
        else ed.apply();
    }
}
