package com.Braille;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.Arrays;

public final class LayoutProfiles {
    private static void copy(SharedPreferences sharedPreferences, SharedPreferences sharedPreferences2) {
        SharedPreferences.Editor edit = sharedPreferences2.edit();
        for (String str : new String[]{"use_calibrated_points", "eight_cal_valid", "eight_dot_fixed_layout", "slate_and_stylus", "invert_180"}) {
            edit.putBoolean(str, sharedPreferences.getBoolean(str, false));
        }
        for (String str2 : new String[]{"cal_x_", "cal_y_", "eight_cal_x_", "eight_cal_y_"}) {
            for (int i = 1; i <= 8; i++) {
                String concat = str2.concat(Integer.toString(i));
                edit.putFloat(concat, sharedPreferences.getFloat(concat, 0.0f));
            }
        }
        edit.putInt("calibrated_touch_radius", sharedPreferences.getInt("calibrated_touch_radius", 0));
        edit.putInt("letter_delay_ms", sharedPreferences.getInt("letter_delay_ms", 500));
        edit.putInt("chord_insertion_delay_choice", sharedPreferences.getInt("chord_insertion_delay_choice", 0));
        edit.apply();
    }

    private static SharedPreferences database(Context context) {
        return prefs(context, "BrailleNamedLayouts");
    }

    public static String[] names(Context context) {
        String[] strArr = (String[]) database(context).getAll().keySet().toArray(new String[0]);
        Arrays.sort(strArr);
        return strArr;
    }

    private static SharedPreferences prefs(Context context, String str) {
        return context.getSharedPreferences(str, 0);
    }

    private static SharedPreferences profile(Context context, String str) {
        return prefs(context, "BrailleLayout_".concat(str));
    }

    public static boolean restore(Context context, String str) {
        boolean z = database(context).getBoolean(str, false);
        if (z) {
            copy(profile(context, str), state(context));
        }
        return z;
    }

    public static boolean save(Context context, String str) {
        int length = str.length();
        if (length <= 0 || length > 60 || str.contains("/")) {
            return false;
        }
        copy(state(context), profile(context, str));
        SharedPreferences.Editor edit = database(context).edit();
        edit.putBoolean(str, true);
        edit.apply();
        return true;
    }

    private static SharedPreferences state(Context context) {
        return prefs(context, "BraillePhoneBreakthroughV2Prefs");
    }
}
