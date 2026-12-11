package com.ngocnhi.tinnhan;

import android.content.Context;

/** Chuyển toàn bộ nhật ký sự cố sang cơ chế chẩn đoán của trình đọc màn hình Meridian. */
public final class TnInit {
    private TnInit() {}

    public static String stack(Throwable e) {
        if (e == null) return "";
        String msg = e.getMessage();
        return msg == null || msg.isEmpty() ? e.getClass().getSimpleName()
                : e.getClass().getSimpleName() + ": " + msg;
    }

    public static void log(Context c, String where, String detail, boolean now) {
        SmsDiagnostics.log(c, where, detail);
    }
}
