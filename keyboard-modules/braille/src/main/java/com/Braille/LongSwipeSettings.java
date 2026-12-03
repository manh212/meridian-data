package com.Braille;

import android.content.Context;
import android.content.SharedPreferences;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.LinearLayout;

public final class LongSwipeSettings implements CompoundButton.OnCheckedChangeListener {
    private final SharedPreferences preferences;

    private LongSwipeSettings(SharedPreferences sharedPreferences) {
        this.preferences = sharedPreferences;
    }

    public static void addCheckBox(Context context, LinearLayout linearLayout) {
        CheckBox checkBox = new CheckBox(context);
        checkBox.setText("Sử dụng cử chỉ vuốt dài");
        checkBox.setChecked(isEnabled(context));
        OptionSpeech.attach(checkBox, new LongSwipeSettings(preferences(context)));
        linearLayout.addView(checkBox);
    }

    public static boolean isEnabled(Context context) {
        SharedPreferences prefs = preferences(context);
        if (prefs.contains("swipe_long_larger")) {
            return prefs.getBoolean("swipe_long_larger", false);
        }
        return prefs.getBoolean(BrailleSpeedSettings.KEY_DISTINGUISH_SWIPE_LENGTH, false);
    }

    public static void setEnabled(SharedPreferences prefs, boolean enabled) {
        prefs.edit()
                .putBoolean("swipe_long_larger", enabled)
                .putBoolean(BrailleSpeedSettings.KEY_DISTINGUISH_SWIPE_LENGTH, enabled)
                .apply();
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("BraillePhoneBreakthroughV2Prefs", 0);
    }

    @Override
    public void onCheckedChanged(CompoundButton compoundButton, boolean z) {
        setEnabled(this.preferences, z);
    }
}
