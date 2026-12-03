package com.Braille;

import android.content.Context;
import android.content.SharedPreferences;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.LinearLayout;

public final class HoldToleranceSettings implements CompoundButton.OnCheckedChangeListener {
    private final SharedPreferences preferences;

    private HoldToleranceSettings(SharedPreferences sharedPreferences) {
        this.preferences = sharedPreferences;
    }

    public static void addCheckBox(Context context, LinearLayout linearLayout) {
        CheckBox checkBox = new CheckBox(context);
        checkBox.setText("Giữ–vuốt: cho phép ngón giữ dịch nhẹ hơn");
        checkBox.setChecked(isEnabled(context));
        OptionSpeech.attach(checkBox, new HoldToleranceSettings(preferences(context)));
        linearLayout.addView(checkBox);
    }

    public static boolean isEnabled(Context context) {
        return preferences(context).getBoolean("hold_swipe_relaxed", false);
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("BraillePhoneBreakthroughV2Prefs", 0);
    }

    @Override // android.widget.CompoundButton.OnCheckedChangeListener
    public void onCheckedChanged(CompoundButton compoundButton, boolean z) {
        this.preferences.edit().putBoolean("hold_swipe_relaxed", z).apply();
    }
}
