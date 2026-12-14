package com.ngocnhi.meridian;

import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONException;
import org.json.JSONObject;

/** Only layout and portable presentation settings travel. Widget data and device state stay local. */
final class LauncherLayoutBackup {
    private static final String FORMAT = "meridian-launcher-layout";
    private static final String EMPTY = "_";

    private static boolean structural(String key) {
        return "screen".equals(key) || "screen_names".equals(key) || "screen_name".equals(key)
                || "dock".equals(key) || "dock_names".equals(key) || "folders".equals(key)
                || "home_greeting".equals(key) || key.startsWith("folder_name_")
                || key.startsWith("folder_items_") || key.startsWith("name_");
    }

    private static boolean portable(String key) {
        switch (key) {
            case "grid_mode": case "grid_cols": case "grid_rows":
            case "w_time_seconds": case "w_time_week": case "w_water_goal": case "w_steps_goal":
            case "w_horo_sign": case "w_news_cat": case "w_lot_region": case "w_tv_channel":
                return true;
            default: return structural(key);
        }
    }

    private static boolean integer(Object v, int min, int max) {
        return v instanceof Integer && (Integer)v >= min && (Integer)v <= max;
    }

    private static boolean valid(String key, Object v) {
        switch (key) {
            case "grid_mode": case "w_time_seconds": case "w_time_week": return v instanceof Boolean;
            case "grid_cols": case "grid_rows": return integer(v, 1, 12);
            case "w_steps_goal": return integer(v, 500, 100000);
            case "w_water_goal": return integer(v, 1, Integer.MAX_VALUE);
            case "w_horo_sign": return integer(v, 0, OnlineExtraFetchers.ZODIAC_SIGNS.length - 1);
            case "w_news_cat": return integer(v, 0, OnlineExtraFetchers.NEWS_FEEDS.length - 1);
            case "w_lot_region": return integer(v, 0, OnlineExtraFetchers.LOTTERY_FEEDS.length - 1);
            case "w_tv_channel": return v instanceof String && ((String)v).matches("VTV[1-5789]");
            default: return structural(key) && v instanceof String;
        }
    }

    static JSONObject export(Map<String, ?> current) throws JSONException {
        JSONObject layout = new JSONObject().put("grid_mode", false).put("grid_cols", 4).put("grid_rows", 5);
        for (Map.Entry<String, ?> e : current.entrySet()) {
            if (portable(e.getKey())) layout.put(e.getKey(), e.getValue());
        }
        JSONObject backup = new JSONObject().put("format", FORMAT).put("version", 2).put("layout", layout);
        read(backup);
        return backup;
    }

    static Map<String,Object> read(JSONObject backup) throws JSONException {
        Object version = backup.opt("version");
        if (!FORMAT.equals(backup.opt("format")) || !integer(version, 1, 2))
            throw new JSONException("Unsupported layout");
        boolean legacy = (Integer)version == 1;
        Map<String,Object> result = new HashMap<>();
        JSONObject entries = backup.getJSONObject("layout");
        java.util.Iterator<String> keys = entries.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            Object v = entries.get(key);
            if (legacy) {
                if (!(v instanceof String)) throw new JSONException("Invalid legacy type");
                // v1 exported all w_* strings. Do not import GPS caches, notes, contacts or
                // untyped data over Boolean/Integer settings. Only the portable channel is text.
                if (key.startsWith("w_") && !"w_tv_channel".equals(key)) continue;
            }
            if (!valid(key, v)) throw new JSONException("Invalid layout value");
            result.put(key, v);
        }
        if (!result.containsKey("screen") || !result.containsKey("dock")
                || (!legacy && !(result.containsKey("grid_mode") && result.containsKey("grid_cols")
                && result.containsKey("grid_rows")))) throw new JSONException("Missing layout");
        for (String page : ((String)result.get("dock")).split("\\|", -1)) {
            for (String key : page.split(",")) {
                if (key.startsWith("#f:") || LauncherWidgets.isWidgetKey(key))
                    throw new JSONException("Unsupported dock item");
            }
        }
        return result;
    }

    /** Split overflow before rendering. Keep page boundaries, slot gaps and each original title. */
    static boolean loadPages(String items, String titles, int capacity, List<List<String>> pages, List<String> names) {
        if (capacity < 1) throw new IllegalArgumentException("Invalid capacity");
        String[] title = titles.split("\\|", -1);
        String[] raw = items.split("\\|", -1);
        boolean changed = false;
        for (int i=0; i<raw.length; i++) {
            List<String> current = new ArrayList<>();
            pages.add(current);
            names.add(i < title.length ? title[i] : "");
            for (String key : raw[i].split(",")) {
                if (key.isEmpty()) continue;
                if (current.size() >= capacity) {
                    changed = true;
                    if (EMPTY.equals(key)) continue;
                    int hole = current.indexOf(EMPTY);
                    if (hole >= 0) { current.set(hole, key); continue; }
                    current = new ArrayList<>();
                    pages.add(current);
                    names.add("");
                }
                current.add(key);
            }
        }
        return changed;
    }

    private static void put(SharedPreferences.Editor e, String k, Object v) {
        if (v == null) e.remove(k);
        else if (v instanceof Boolean) e.putBoolean(k, (Boolean)v);
        else if (v instanceof Integer) e.putInt(k, (Integer)v);
        else if (v instanceof String) e.putString(k, (String)v);
        else if (v instanceof Long) e.putLong(k, (Long)v);
        else if (v instanceof Float) e.putFloat(k, (Float)v);
        else if (v instanceof java.util.Set) e.putStringSet(k, (java.util.Set<String>)v);
        else throw new IllegalArgumentException("Invalid stored type");
    }

    /** One durable edit, retaining just the touched keys for rollback if storage or rendering fails. */
    static boolean replace(SharedPreferences prefs, Map<String,Object> incoming, Runnable reload) {
        if (!(incoming.get("screen") instanceof String) || !(incoming.get("dock") instanceof String))
            return false;
        Map<String, ?> before = prefs.getAll();
        Map<String, Object> undo = new HashMap<>();
        // Overflow reflow can synthesize page names when an older file omitted them.
        undo.put("screen_names",before.get("screen_names"));
        undo.put("dock_names",before.get("dock_names"));
        SharedPreferences.Editor e = prefs.edit();
        for (String k : before.keySet()) if (structural(k) && !incoming.containsKey(k)) {
            undo.put(k, before.get(k));
            e.remove(k);
        }
        for (Map.Entry<String,Object> entry : incoming.entrySet()) {
            String k = entry.getKey();
            if (!valid(k,entry.getValue())) return false;
            undo.put(k, before.get(k));
            put(e,k,entry.getValue());
        }
        try {
            if (e.commit()) { reload.run(); return true; }
        } catch (RuntimeException failure) { /* Roll back below. */ }
        SharedPreferences.Editor rollback = prefs.edit();
        undo.forEach((k,v) -> put(rollback,k,v));
        rollback.commit();
        try { reload.run(); } catch (RuntimeException ignored) { /* Do not claim success. */ }
        return false;
    }

    private LauncherLayoutBackup() {}
}
