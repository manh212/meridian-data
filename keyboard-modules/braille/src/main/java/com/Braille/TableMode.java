package com.Braille;

import android.content.Context;
import android.content.SharedPreferences;

public final class TableMode {
    static final String[] NAMES = {"Gõ chữ thông thường", "Gõ tắt cấp 2", "Chữ nổi âm nhạc",
        "Ký hiệu nhạc hiển thị", "Toán", "Vật lý", "Hóa học", "Gõ tắt cấp 3"};
    static final int GRADE3 = 7;
    private static final String GRADE2_KEY = "enable_vi_grade2";
    private static final String GRADE3_KEY = "enable_vi_grade3";
    private static final String STANDARD = "enable_music_braille";

    private static final String LAST_MUSIC = "music_last_mode";

    static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("BraillePhoneBreakthroughV2Prefs", Context.MODE_PRIVATE);
    }

    public static boolean music(Context context) {
        return SettingRead.getBoolean(prefs(context), STANDARD, false);
    }

    public static void set(Context context, int selected) {
        boolean science = selected >= 4 && selected <= 6;
        SharedPreferences.Editor edit = prefs(context).edit()
            .putBoolean(STANDARD, selected == 2)
            .putBoolean("enable_music_symbols", selected == 3)
            .putInt("science_symbol_mode", science ? selected - 3 : 0);
        if (selected == 1 || selected == GRADE3) {
            edit.putBoolean(selected == 1 ? GRADE2_KEY : GRADE3_KEY, true);
        }
        int musicMode = isMusicMode(selected) ? selected : current(context);
        if (isMusicMode(musicMode)) edit.putInt(LAST_MUSIC, musicMode);
        if (science) edit.putInt("science_last_mode", selected - 3);
        edit.apply();
    }

    static int current(Context context) {
        int science = ScienceMenu.mode(context);
        if (science >= 1 && science <= 3) return science + 3;
        if (music(context)) return 2;
        if (MusicModeSettings.isEnabled(context)) return 3;
        if (grade3(context)) return GRADE3;
        return Grade2Settings.isEnabled(context) ? 1 : 0;
    }

    static boolean grade3(Context context) {
        return SettingRead.getBoolean(prefs(context), GRADE3_KEY, false);
    }

    static boolean contractions(Context context) {
        return grade3(context) || Grade2Settings.isEnabled(context);
    }

    static String describe(Context context) {
        int mode = current(context);
        if (mode == GRADE3 && Grade2Settings.isEnabled(context)) return "Đang nhập gõ tắt cấp 2 và cấp 3";
        return "Đang nhập " + NAMES[mode];
    }

    static int nextScience(int current) {
        return current >= 1 && current <= 3 ? (current + 1) % 4 : 1;
    }

    public static void cycle(Context context) {
        int next = nextScience(ScienceMenu.mode(context));
        set(context, next == 0 ? 0 : next + 3);
    }

    private static boolean isMusicMode(int mode) {
        return mode == 2 || mode == 3;
    }

    static boolean isEnabled(Context context, int mode) {
        if (mode == 1) return Grade2Settings.isEnabled(context);
        if (mode == GRADE3) return grade3(context);
        return matches(current(context), mode);
    }

    private static boolean matches(int active, int mode) {
        return active == mode || (mode == 2 && active == 3);
    }

    static void setEnabled(Context context, int mode, boolean enabled) {
        if (enabled == isEnabled(context, mode)) return;
        if (mode == 1 || mode == GRADE3) {
            if (enabled) set(context, mode);
            else prefs(context).edit().putBoolean(mode == 1 ? GRADE2_KEY : GRADE3_KEY, false).apply();
            return;
        }
        if (!enabled) {
            set(context, 0);
        } else if (mode == 2) {
            int last = SettingRead.getInt(prefs(context), LAST_MUSIC, 2);
            set(context, last == 3 ? 3 : 2);
        } else {
            set(context, mode);
        }
    }

}
