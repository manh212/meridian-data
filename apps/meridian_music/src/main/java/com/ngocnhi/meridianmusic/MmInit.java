package com.ngocnhi.meridianmusic;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.reflect.Method;

/**
 * Chuyển toàn bộ nhật ký chẩn đoán và lỗi của Meridian Music sang hệ thống ghi nhật ký
 * chuẩn của trình đọc màn hình Meridian (LogUtils -> debug-log.txt).
 * Khi người dùng bật nhật ký trình đọc màn hình, mọi sự kiện phát nhạc và hiệu ứng 3D
 * sẽ được ghi trực tiếp vào tệp nhật ký của trình đọc màn hình.
 */
public final class MmInit {
    private static final String TAG = "MeridianMusic";
    private static final String HOST_LOG_CLASS = "com.google.android.libraries.accessibility.utils.log.LogUtils";

    private static volatile boolean hostLogResolved = false;
    private static Method hostIsEnabled;
    private static Method hostLog;

    private MmInit() {}

    private static void resolveHostLogger(Context c) {
        if (hostLogResolved) return;
        synchronized (MmInit.class) {
            if (hostLogResolved) return;
            try {
                ClassLoader loader = c != null ? c.getApplicationContext().getClassLoader() : MmInit.class.getClassLoader();
                Class<?> cls = Class.forName(HOST_LOG_CLASS, false, loader);
                hostIsEnabled = cls.getMethod("isEnabled");
                hostLog = cls.getMethod("log", String.class, int.class, Throwable.class, String.class, Object[].class);
            } catch (Throwable ignored) {
                hostIsEnabled = null;
                hostLog = null;
            } finally {
                hostLogResolved = true;
            }
        }
    }

    private static boolean forwardToScreenReader(Context c, int priority, String msg) {
        resolveHostLogger(c);
        Method enabledFn = hostIsEnabled;
        Method logFn = hostLog;
        if (enabledFn == null || logFn == null) return false;
        try {
            if (!Boolean.TRUE.equals(enabledFn.invoke(null))) return false;
            if (msg == null || msg.isEmpty()) return true;
            String[] lines = msg.split("\r?\n");
            int written = 0;
            for (String line : lines) {
                if (line.trim().isEmpty()) continue;
                logFn.invoke(null, TAG, priority, null, "%s", new Object[]{line});
                if (++written >= 45) break;
            }
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** Dọn khoá nhật ký cũ nếu còn sót từ phiên bản trước. */
    public static void clearLegacyLog(Context c) {
        if (c == null) return;
        SharedPreferences p = c.getSharedPreferences(Mm.PREFS, Context.MODE_PRIVATE);
        if (p.contains("incident_log")) {
            p.edit().remove("incident_log").apply();
        }
    }

    public static Throwable unwrap(Throwable e) {
        Throwable cur = e;
        int depth = 0;
        while (cur != null && depth++ < 8) {
            Throwable next = null;
            if (cur instanceof java.lang.reflect.InvocationTargetException) {
                next = ((java.lang.reflect.InvocationTargetException) cur).getTargetException();
            } else if (cur instanceof java.util.concurrent.ExecutionException
                    || cur instanceof ExceptionInInitializerError) {
                next = cur.getCause();
            }
            if (next == null || next == cur) break;
            cur = next;
        }
        return cur != null ? cur : e;
    }

    public static String stack(Throwable e) {
        if (e == null) return "";
        Throwable root = unwrap(e);
        StringWriter sw = new StringWriter();
        PrintWriter pw = new PrintWriter(sw);
        if (root != e) {
            pw.println("ROOT CAUSE: " + root.getClass().getName() + ": " + root.getMessage());
            root.printStackTrace(pw);
            pw.println("--- wrapped by ---");
        }
        e.printStackTrace(pw);
        return sw.toString();
    }

    /** Ghi nhật ký chẩn đoán mức INFO vào nhật ký trình đọc màn hình (chỉ ghi khi đang bật). */
    public static void info(Context c, String where, String detail) {
        String msg = (where == null ? "" : "[" + where + "] ") + (detail == null ? "" : detail);
        forwardToScreenReader(c, Log.INFO, msg);
    }

    /** Ghi nhật ký cảnh báo/lỗi vào cả logcat và tệp nhật ký của trình đọc màn hình. */
    public static void log(Context c, String where, String detail, boolean fatal) {
        String msg = (where == null ? "" : where) + (detail == null || detail.isEmpty() ? "" : "\n" + detail);
        int priority = fatal ? Log.ERROR : Log.WARN;
        if (!forwardToScreenReader(c, priority, msg)) {
            if (fatal) Log.e(TAG, msg);
            else Log.w(TAG, msg);
        }
    }
}
