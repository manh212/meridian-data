package com.Braille;

import android.content.Context;
import android.content.SharedPreferences;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.LinearLayout;

public final class HoldSwipeSettings implements CompoundButton.OnCheckedChangeListener {
    private final SharedPreferences preferences;

    private HoldSwipeSettings(SharedPreferences sharedPreferences) {
        this.preferences = sharedPreferences;
    }

    public static void addCheckBox(Context context, LinearLayout linearLayout) {
        CheckBox checkBox = new CheckBox(context);
        checkBox.setText("Cho phép giữ một chấm và vuốt chấm khác");
        checkBox.setChecked(isEnabled(context));
        OptionSpeech.attach(checkBox, new HoldSwipeSettings(preferences(context)));
        linearLayout.addView(checkBox);
    }

    public static boolean isEnabled(Context context) {
        return preferences(context).getBoolean("enable_hold_swipe", false);
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("BraillePhoneBreakthroughV2Prefs", 0);
    }

    @Override // android.widget.CompoundButton.OnCheckedChangeListener
    public void onCheckedChanged(CompoundButton compoundButton, boolean z) {
        this.preferences.edit().putBoolean("enable_hold_swipe", z).apply();
    }
}
