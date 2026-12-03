package com.Braille;

import android.content.Context;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

final class SettingsAdditions {
    static void addPositionTest(MainActivity activity, LinearLayout layout, View.OnClickListener listener) {
        Button button = new Button(activity);
        button.setAllCaps(false);
        button.setText("Thử vị trí các chấm");
        button.setOnClickListener(listener);
        layout.addView(button);
    }

    static void addTiming(LinearLayout layout, Button dots, Button swipe) {
        SettingsHeading.add(layout.getContext(), layout, "Tinh chỉnh thao tác");
        layout.addView(dots);
        layout.addView(swipe);
    }

    static void addPrivacyNote(LinearLayout layout) {
        TextView note = new TextView(layout.getContext());
        note.setText("Mặc định tắt đọc mật khẩu. Nếu bật, người ở gần có thể nghe các ký tự mật khẩu được đọc.");
        layout.addView(note);
    }

    static void addPreview(LinearLayout layout, Button setting, String label, View.OnClickListener listener) {
        Context context = layout.getContext();
        LinearLayout row = new LinearLayout(context);
        row.addView(setting, new LinearLayout.LayoutParams(0, -2, 1));
        Button preview = new Button(context);
        preview.setAllCaps(false);
        preview.setText(label);
        preview.setOnClickListener(listener);
        row.addView(preview);
        layout.addView(row);
    }

    static int normalizeFeedbackMode(int mode) {
        return mode >= 0 && mode <= 3 ? mode : 0;
    }

    static String vibrationStatus(int mode) {
        return mode == 0 || mode == 1
            ? "Phản hồi rung khi gõ đang bật."
            : "Phản hồi rung khi gõ đang tắt. Nút Thử rung vẫn cho phép thử mức đã chọn.";
    }

    static void announcePosition(MainActivity activity, int dot) {
        OptionSpeech.speak(activity, dot > 0 ? "Chấm " + dot : "Ngoài vùng chấm.");
    }
}
