package com.Braille;

import android.app.AlertDialog;
import android.content.Context;
import android.text.InputType;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;

final class GestureTiming {
    private static final String SWIPE_KEY = "held_swipe_lead_ms";
    private static final String HOLD_KEY = "command_hold_ms";

    static long swipeLead(Context context) {
        return value(context, true);
    }

    static boolean held(long latestDown, long firstUp, Context context) {
        return firstUp >= latestDown && firstUp - latestDown >= value(context, false);
    }

    static int bounded(int value, boolean swipe) {
        return value >= (swipe ? 0 : 100) && value <= (swipe ? 1000 : 3000)
            ? value : defaultValue(swipe);
    }

    private static int defaultValue(boolean swipe) {
        return swipe ? 180 : 600;
    }

    private static String key(boolean swipe) {
        return swipe ? SWIPE_KEY : HOLD_KEY;
    }

    private static int value(Context context, boolean swipe) {
        return bounded(SettingRead.getInt(TableMode.prefs(context), key(swipe), defaultValue(swipe)), swipe);
    }

    static void add(Context context, LinearLayout layout, boolean swipe) {
        String title = swipe ? "Thời gian giữ trước khi vuốt" : "Thời gian chạm và giữ lệnh";
        Button button = new Button(context);
        button.setAllCaps(false);
        button.setText(title + " (" + value(context, swipe) + " ms)");
        button.setOnClickListener(view -> {
            EditText input = new EditText(context);
            input.setInputType(InputType.TYPE_CLASS_NUMBER);
            input.setSingleLine();
            input.setHint("Mili giây");
            input.setText(Integer.toString(value(context, swipe)));
            int min = swipe ? 0 : 100;
            int max = swipe ? 1000 : 3000;
            String explanation = swipe
                ? "Khoảng cách giữa lúc đặt ngón giữ và lúc đặt ngón vuốt."
                : "Thời gian các ngón giữ đồng thời trước khi nhấc. Dùng chung cho một chấm và tổ hợp lệnh.";
            AlertDialog dialog = new AlertDialog.Builder(context).setTitle(title)
                .setMessage(explanation + " Nhập từ " + min + " đến " + max + " ms.")
                .setView(input).setNegativeButton("Hủy", null)
                .setNeutralButton("Mặc định", (d, which) -> save(context, swipe, defaultValue(swipe), button, title))
                .setPositiveButton("Lưu", null).create();
            dialog.show();
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                int entered = -1;
                try {
                    entered = Integer.parseInt(input.getText().toString().trim());
                } catch (NumberFormatException ignored) {
                    // Keep the dialog open so the value can be corrected.
                }
                if (entered < min || entered > max) {
                    input.setError("Nhập từ " + min + " đến " + max + " ms.");
                    OptionSpeech.speak(context, "Thời gian không hợp lệ.");
                    return;
                }
                save(context, swipe, entered, button, title);
                dialog.dismiss();
            });
        });
        layout.addView(button);
    }

    private static void save(Context context, boolean swipe, int ms, Button button, String title) {
        TableMode.prefs(context).edit().putInt(key(swipe), ms).apply();
        button.setText(title + " (" + ms + " ms)");
        OptionSpeech.speak(context, title + ". " + ms + " mili giây.");
    }
}
