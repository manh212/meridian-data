package com.khiemthi.dienthoai;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;

/** Phím tắt nhanh: bấm 1–9 hoặc 11–99 rồi bấm gọi để gọi ngay một số đã gán. */
final class SpeedDial {
    private SpeedDial() {}

    static final class Entry {
        final int key; final String number; final String name;
        Entry(int key, String number, String name) { this.key = key; this.number = number; this.name = name == null ? "" : name; }
        String label() { return name.isEmpty() ? PhoneNumbers.pretty(number) : name; }
    }

    /** 1 to 9 and 11 to 99, written without a leading zero. */
    static boolean isKey(String typed) {
        if (typed == null || !typed.matches("[1-9][0-9]?")) return false;
        int k = Integer.parseInt(typed);
        return k != 10;
    }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("speed_dial", Context.MODE_PRIVATE); }

    static Entry get(Context c, String typed) {
        if (!isKey(typed)) return null;
        String v = prefs(c).getString(typed, null);
        if (v == null) return null;
        String[] parts = v.split("\t", 2);
        return new Entry(Integer.parseInt(typed), parts[0], parts.length > 1 ? parts[1] : "");
    }

    static void put(Context c, int key, String number, String name) {
        prefs(c).edit().putString(String.valueOf(key), PhoneNumbers.clean(number) + "\t" + (name == null ? "" : name.trim())).apply();
    }

    static void remove(Context c, int key) { prefs(c).edit().remove(String.valueOf(key)).apply(); }

    static List<Entry> all(Context c) {
        List<Entry> out = new ArrayList<>();
        for (int k = 1; k <= 99; k++) {
            Entry e = get(c, String.valueOf(k));
            if (e != null) out.add(e);
        }
        return out;
    }
}
