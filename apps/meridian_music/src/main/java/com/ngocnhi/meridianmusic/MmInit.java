package com.ngocnhi.meridianmusic;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import java.io.PrintWriter;
import java.io.StringWriter;

/**
 * Chuyển toàn bộ nhật ký lỗi của Meridian Music sang hệ thống ghi nhật ký chuẩn
 * của trình đọc màn hình Meridian (thu thập trong Trợ giúp và phản hồi).
 * Không cài UncaughtExceptionHandler riêng để không ghi đè CrashLog của Meridian.
 */
public final class MmInit {
    private static final String TAG = "MeridianMusic";

    private MmInit() {}

    /** Dọn khoá nhật ký cũ nếu còn sót từ phiên bản trước. */
    public static void clearLegacyLog(Context c) {
        if (c == null) return;
        SharedPreferences p = c.getSharedPreferences(Mm.PREFS, Context.MODE_PRIVATE);
        if (p.contains("incident_log")) {
            p.edit().remove("incident_log").apply();
        }
    }

    public static String stack(Throwable e) {
        if (e == null) return "";
        StringWriter sw = new StringWriter();
        e.printStackTrace(new PrintWriter(sw));
        return sw.toString();
    }

    /** Ghi nhật ký vào logcat của tiến trình Meridian để Trợ giúp và phản hồi thu thập. */
    public static void log(Context c, String where, String detail, boolean fatal) {
        String msg = (where == null ? "" : where) + (detail == null || detail.isEmpty() ? "" : "\n" + detail);
        if (fatal) Log.e(TAG, msg);
        else Log.w(TAG, msg);
    }
}
