package com.Braille;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Vibrator;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.LinearLayout;

public final class DotLocatorSettings implements CompoundButton.OnCheckedChangeListener {
    private final SharedPreferences preferences;

    private DotLocatorSettings(SharedPreferences sharedPreferences) {
        this.preferences = sharedPreferences;
    }

    public static void addCheckBox(Context context, LinearLayout linearLayout) {
        CheckBox checkBox = new CheckBox(context);
        checkBox.setText("Rung định vị chấm 1 và 4");
        checkBox.setChecked(isEnabled(context));
        OptionSpeech.attach(checkBox, new DotLocatorSettings(preferences(context)));
        linearLayout.addView(checkBox);
    }

    public static boolean isEnabled(Context context) {
        return preferences(context).getBoolean("vibrate_locate_index_dots", false);
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("BraillePhoneBreakthroughV2Prefs", 0);
    }

    public static void vibrateForDot(Context context, int i) {
        Vibrator vibrator;
        if ((i == 1 || i == 4) && (vibrator = (Vibrator) context.getSystemService("vibrator")) != null && vibrator.hasVibrator()) {
            if (i == 1) {
                vibrator.vibrate(35L);
            } else {
                vibrator.vibrate(new long[]{0, 35, 64, 35}, -1);
            }
        }
    }

    @Override // android.widget.CompoundButton.OnCheckedChangeListener
    public void onCheckedChanged(CompoundButton compoundButton, boolean z) {
        this.preferences.edit().putBoolean("vibrate_locate_index_dots", z).apply();
    }
}
