package com.ngocnhi.meridian;

import android.content.SharedPreferences;
import android.location.Location;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Location and source of one request. A city centre is never a device fix. */
final class WidgetLocation {
    final double lat, lon;
    final String name, scope;
    final long time;

    private WidgetLocation(double lat, double lon, String name, long time, String mode) {
        this.lat = lat;
        this.lon = lon;
        this.name = name;
        this.time = time;
        this.scope = mode + ":" + lat + "," + lon + ("gps".equals(mode) ? "" : ":" + name);
    }

    static boolean valid(double lat, double lon) {
        return Math.abs(lat) <= 90 && Math.abs(lon) <= 180;
    }

    private static double read(SharedPreferences p, String key) {
        try { return Double.parseDouble(p.getString(key, "")); }
        catch (NumberFormatException invalid) { return Double.NaN; }
    }

    static WidgetLocation saved(SharedPreferences p) {
        double lat = read(p, "w_last_gps_lat"), lon = read(p, "w_last_gps_lon");
        long time = p.getLong("w_last_gps_ts", 0);
        if (!valid(lat, lon) || time <= 0 || time > System.currentTimeMillis()) return null;
        return new WidgetLocation(lat, lon, p.getString("w_last_gps_place", "").trim(),
                p.getLong("w_last_gps_sample_ts", 0) == time ? time : -1, "gps");
    }

    static WidgetLocation selected(SharedPreferences p, boolean address) {
        boolean auto = p.getBoolean("w_use_gps", true);
        if (address || auto) {
            WidgetLocation saved = saved(p);
            if (address || saved != null) return saved;
        }
        String name = p.getString("w_city_name", "").trim();
        double lat = read(p, "w_city_lat"), lon = read(p, "w_city_lon");
        if (name.isEmpty() || !valid(lat, lon)) return null;
        // Old automatic mode overwrote the manual coordinates with Hanoi, keeping the old label.
        if (auto && lat == 21.0285 && lon == 105.8542 && !p.getBoolean("w_city_manual_valid", false))
            return null;
        return new WidgetLocation(lat, lon, name, 0, auto ? "fallback" : "manual");
    }

    static void remember(SharedPreferences p, Location location) {
        if (location == null) return;
        double lat = location.getLatitude(), lon = location.getLongitude();
        long time = location.getTime();
        if (!valid(lat, lon) || time <= 0 || time > System.currentTimeMillis()) return;
        synchronized (p) {
            WidgetLocation last = saved(p);
            if (last != null && time <= last.time) return;
            SharedPreferences.Editor edit = p.edit()
                    .putString("w_last_gps_lat", Double.toString(lat))
                    .putString("w_last_gps_lon", Double.toString(lon))
                    .putLong("w_last_gps_ts", time).putLong("w_last_gps_sample_ts", time);
            if (last == null || last.lat != lat || last.lon != lon) {
                edit.remove("w_last_gps_place");
                if (p.getBoolean("w_use_gps", true)) clearForecast(edit);
            }
            edit.apply();
        }
    }

    static void clearForecast(SharedPreferences.Editor e) {
        e.remove("w_weather_scope").remove("w_weather_summary").remove("w_weather_detail").remove("w_weather_ts")
         .remove("w_rain_summary").remove("w_rain_detail").remove("w_aqi_scope").remove("w_aqi_summary").remove("w_aqi_ts")
         .remove("w_nearby_scope").remove("w_nearby_sum").remove("w_nearby_det").remove("w_nearby_ts");
    }

    String label() {
        if (time == 0) return scope.startsWith("fallback:") ? name + " (nơi đã chọn, chưa có GPS)" : name;
        if (time < 0) return (name.isEmpty() ? "" : name + ", ") + "vị trí đã lưu, chưa rõ thời điểm";
        String at = new SimpleDateFormat("HH:mm dd/MM/yyyy", Locale.getDefault()).format(new Date(time));
        return (name.isEmpty() ? "" : name + ", ") + "vị trí ghi nhận lúc " + at;
    }
}
