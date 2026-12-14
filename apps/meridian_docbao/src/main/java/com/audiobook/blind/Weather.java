package com.audiobook.blind;

import android.content.Context;
import java.util.Map;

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
    private static final long TTL_MS = 30 * 60_000L; // Same as Launcher weather, not last refresh attempt.

    static boolean isLauncherInstalled(Context c) {
        if (c == null) return false;
        try {
            return PluginHostBridge.getInstalledPluginIds(c).contains(LAUNCHER_ID);
        } catch (Throwable ignored) {
            return false;
        }
    }

    // Launcher is a separate process. Request a read-only reload and always check a
    // single snapshot: separate getters can mix an old summary and a new selection.
    @SuppressWarnings("deprecation")
    static String sentenceFromLauncher(Context c) {
        if (!isLauncherInstalled(c)) return "";
        try {
            Map<String, ?> snapshot = c.getSharedPreferences(LAUNCHER_PREFS,
                    Context.MODE_PRIVATE | Context.MODE_MULTI_PROCESS).getAll();
            String summary = text(snapshot, KEY_SUMMARY);
            long now = System.currentTimeMillis();
            if (!summary.startsWith("Thời tiết ") || !fresh(timestamp(snapshot, "w_weather_ts"), now)
                    || !matchesSelection(snapshot, summary, now)) return "";
            return summary.endsWith(".") ? summary : summary + ".";
        } catch (RuntimeException ignored) {
            return "";
        }
    }

    // Match the scope written by Meridian Launcher WidgetLocation. A successful
    // forecast fetch is not evidence of a new location sample.
    private static boolean matchesSelection(Map<String, ?> data, String summary, long now) {
        String scope = text(data, "w_weather_scope");
        boolean auto = !Boolean.FALSE.equals(data.get("w_use_gps"));
        if (auto && scope.startsWith("gps:")) {
            long sample = timestamp(data, "w_last_gps_sample_ts");
            String point = coordinates(data, "w_last_gps");
            return fresh(sample, now) && sample == timestamp(data, "w_last_gps_ts")
                    && !point.isEmpty() && scope.equals("gps:" + point);
        }
        String place = text(data, "w_city_name");
        String point = coordinates(data, "w_city");
        if (point.isEmpty() || place.isEmpty()) return false;
        if (!auto) {
            // Older launchers have no scope. Only an exact manual city label
            // is safe in that case; never infer a GPS fix from a cached string.
            return summary.startsWith("Thời tiết " + place + ":")
                    && (!data.containsKey("w_weather_scope") || scope.equals("manual:" + point + ":" + place));
        }
        // A saved city can be the automatic fallback only until a GPS fix exists.
        long recorded = timestamp(data, "w_last_gps_ts");
        if (recorded > 0 && recorded <= now && !coordinates(data, "w_last_gps").isEmpty()) return false;
        return scope.equals("fallback:" + point + ":" + place)
                && (!"21.0285,105.8542".equals(point) || Boolean.TRUE.equals(data.get("w_city_manual_valid")))
                && summary.startsWith("Thời tiết " + place + " (nơi đã chọn, chưa có GPS):");
    }

    private static String text(Map<String, ?> data, String key) {
        Object value = data.get(key);
        return value instanceof String ? ((String) value).trim() : "";
    }

    private static String coordinates(Map<String, ?> data, String prefix) {
        try {
            double lat = Double.parseDouble(text(data, prefix + "_lat"));
            double lon = Double.parseDouble(text(data, prefix + "_lon"));
            return Math.abs(lat) <= 90 && Math.abs(lon) <= 180 ? lat + "," + lon : "";
        } catch (NumberFormatException ignored) {
            return "";
        }
    }

    private static long timestamp(Map<String, ?> data, String key) {
        Object value = data.get(key);
        return value instanceof Long ? (Long) value : 0L;
    }

    private static boolean fresh(long time, long now) {
        return time > 0 && time <= now && now - time < TTL_MS;
    }
}
