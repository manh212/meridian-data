package com.Braille;

import android.content.Context;
import android.content.SharedPreferences;

public final class ScienceMenu {
    public static int mode(Context context) {
        return SettingRead.getInt(prefs(context), "science_symbol_mode", 0);
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("BraillePhoneBreakthroughV2Prefs", 0);
    }

    public static String status(int i) {
        return i != 0 ? i != 2 ? i != 3 ? "Đã bật bảng Toán." : "Đã bật bảng Hóa học." : "Đã bật bảng Vật lý." : "Đã tắt bảng Toán, Lý, Hóa.";
    }

    public static int toggle(Context context) {
        int mode = mode(context);
        SharedPreferences prefs = prefs(context);
        if (mode != 0) {
            SharedPreferences.Editor edit = prefs.edit();
            edit.putInt("science_last_mode", mode);
            edit.putInt("science_symbol_mode", 0);
            edit.apply();
            return 0;
        }
        int i = SettingRead.getInt(prefs, "science_last_mode", 1);
        if (i < 0 || i == 0 || i > 3) {
            i = 1;
        }
        TableMode.set(context, i + 3);
        return i;
    }
}
