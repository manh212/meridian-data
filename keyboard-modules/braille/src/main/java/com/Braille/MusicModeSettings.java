package com.Braille;

import android.content.Context;
import android.content.SharedPreferences;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.LinearLayout;

public final class MusicModeSettings implements CompoundButton.OnCheckedChangeListener {
    private final SharedPreferences preferences;

    private MusicModeSettings(SharedPreferences sharedPreferences) {
        this.preferences = sharedPreferences;
    }

    public static void addCheckBox(Context context, LinearLayout linearLayout) {
        CheckBox checkBox = new CheckBox(context);
        checkBox.setText("Sử dụng bảng ký hiệu thanh nhạc");
        checkBox.setChecked(isEnabled(context));
        OptionSpeech.attach(checkBox, new MusicModeSettings(preferences(context)));
        linearLayout.addView(checkBox);
    }

    public static boolean isEnabled(Context context) {
        return SettingRead.getBoolean(preferences(context), "enable_music_symbols", false);
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("BraillePhoneBreakthroughV2Prefs", 0);
    }

    public static boolean toggle(Context context) {
        boolean isEnabled = isEnabled(context);
        if (!isEnabled) {
            TableMode.set(context, 3);
            return true;
        }
        boolean z = !isEnabled;
        SharedPreferences.Editor edit = preferences(context).edit();
        edit.putBoolean("enable_music_symbols", z);
        edit.apply();
        return z;
    }

    @Override // android.widget.CompoundButton.OnCheckedChangeListener
    public void onCheckedChanged(CompoundButton compoundButton, boolean z) {
        if (z) {
            TableMode.set(compoundButton.getContext(), 3);
        } else {
            this.preferences.edit().putBoolean("enable_music_symbols", z).apply();
        }
    }
}
