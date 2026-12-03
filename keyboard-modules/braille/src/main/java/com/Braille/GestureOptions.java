package com.Braille;

import android.content.Context;
import android.widget.CheckBox;
import android.widget.LinearLayout;

final class GestureOptions {
    private static final String CHORDS = "enable_chord_gestures";

    static boolean commands(Context context) {
        return SettingRead.getBoolean(TableMode.prefs(context), CHORDS, false);
    }

    static boolean visible(Context context, String key) {
        if (MultiSwipe.isKey(key)) return MultiSwipe.enabled(context);
        boolean eight = EightDotMode.isEnabled(context);
        if (!eight && (key.indexOf('7') >= 0 || key.indexOf('8') >= 0)) return false;
        if (MultiSwipe.isDotKey(key)) {
            return MultiSwipe.byDotsEnabled(context)
                && (!MultiSwipe.isLongDotKey(key) || LongSwipeSettings.isEnabled(context));
        }
        if (key.startsWith("LONG_")) return LongSwipeSettings.isEnabled(context);
        if (key.startsWith("HOLD_") && key.indexOf('_', 5) >= 0) {
            return HoldSwipeSettings.isEnabled(context);
        }
        if (key.startsWith("TAP_") || key.startsWith("CHORD_") || key.startsWith("HOLD_")) {
            return commands(context);
        }
        return true;
    }

    static void add(Context context, LinearLayout layout) {
        CheckBox box = new CheckBox(context);
        box.setText("Sử dụng cử chỉ chạm và giữ trong chế độ lệnh");
        box.setChecked(commands(context));
        OptionSpeech.attach(box, (button, checked) ->
            TableMode.prefs(context).edit().putBoolean(CHORDS, checked).apply());
        layout.addView(box);
        MultiSwipe.addOption(context, layout);
    }
}
