package com.audiobook.blind;

import android.content.Context;
import android.content.SharedPreferences;

import com.google.android.accessibility.talkback.appstore.PluginHostBridge;

/**
 * Cầu nối lấy thông tin thời tiết từ ứng dụng Meridian Launcher (nếu đã cài đặt).
 * Không tự tải lại thời tiết hay xin quyền vị trí để tránh trùng lặp trong hệ sinh thái.
 */
final class Weather {
    private Weather() {}

    private static final String LAUNCHER_ID = "meridian_launcher";
    private static final String LAUNCHER_PREFS = "meridian_launcher";
    private static final String KEY_SUMMARY = "w_weather_summary";
    private static final String PLACEHOLDER = "Thời tiết: chạm đúp để tải dữ liệu";

    static boolean isLauncherInstalled(Context c) {
        if (c == null) return false;
        try {
            return PluginHostBridge.getInstalledPluginIds(c).contains(LAUNCHER_ID);
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** Trả về câu thời tiết từ Meridian Launcher, hoặc chuỗi rỗng nếu chưa cài / chưa có dữ liệu. */
    static String sentenceFromLauncher(Context c) {
        if (!isLauncherInstalled(c)) return "";
        try {
            SharedPreferences sp = c.getSharedPreferences(LAUNCHER_PREFS, Context.MODE_PRIVATE);
            String summary = sp.getString(KEY_SUMMARY, "");
            if (summary == null) return "";
            summary = summary.trim();
            if (summary.isEmpty() || PLACEHOLDER.equals(summary)) return "";
            return summary.endsWith(".") ? summary : summary + ".";
        } catch (Throwable ignored) {
            return "";
        }
    }
}
