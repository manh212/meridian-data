package com.khiemthi.dienthoai;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Ghi chú nhanh cho số lạ (không cần lưu vào danh bạ), ví dụ: "Shipper Shopee", "Thợ điều hòa".
 */
final class CallerNotes {
    private CallerNotes() {}

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("caller_notes", Context.MODE_PRIVATE);
    }

    static String get(Context c, String number) {
        if (c == null || number == null) return "";
        String key = PhoneNumbers.key(number);
        if (key.isEmpty()) return "";
        String val = prefs(c).getString(key, "");
        return val == null ? "" : val.trim();
    }

    static void set(Context c, String number, String note) {
        if (c == null || number == null) return;
        String key = PhoneNumbers.key(number);
        if (key.isEmpty()) return;
        String clean = note == null ? "" : note.trim();
        if (clean.length() > 120) clean = clean.substring(0, 120).trim();
        if (clean.isEmpty()) {
            prefs(c).edit().remove(key).apply();
        } else {
            prefs(c).edit().putString(key, clean).apply();
        }
        CallManager.clearNameCache();
    }

    static void remove(Context c, String number) {
        set(c, number, "");
    }

    static Map<String, String> all(Context c) {
        Map<String, String> out = new LinkedHashMap<>();
        if (c == null) return out;
        for (Map.Entry<String, ?> e : prefs(c).getAll().entrySet()) {
            if (e.getValue() instanceof String) {
                String v = ((String) e.getValue()).trim();
                if (!v.isEmpty()) out.put(e.getKey(), v);
            }
        }
        return out;
    }
}
