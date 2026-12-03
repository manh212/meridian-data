package com.Braille;

import android.app.Activity;
import android.app.AlertDialog;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

final class SymbolPractice {
    static int[] cells(String dots) {
        String[] parts = dots.split("-", -1);
        int[] masks = new int[parts.length];
        for (int i = 0; i < parts.length; i++) {
            String sorted = TableRows.sortedDots(parts[i]);
            if (sorted.isEmpty()) return new int[0];
            for (int j = 0; j < sorted.length(); j++) {
                masks[i] |= 1 << (sorted.charAt(j) - '1');
            }
        }
        return masks;
    }

    static void addToEditor(AlertDialog.Builder builder, Activity activity, String title, String dots) {
        if (cells(dots).length != 0) {
            builder.setNeutralButton("Nhập thử", (dialog, which) -> open(activity, title, dots));
        }
    }

    static void open(Activity activity, String title, String dots) {
        int[] expected = cells(dots);
        if (expected.length == 0) return;
        new Exercise(activity, title, expected).show();
    }

    static String dotNames(int mask) {
        StringBuilder names = new StringBuilder();
        for (int i = 0; i < 8; i++) {
            if ((mask & (1 << i)) == 0) continue;
            if (names.length() != 0) names.append(", ");
            names.append(i + 1);
        }
        return names.toString();
    }

    static String feedback(int expected, int entered) {
        int missing = expected & ~entered;
        int extra = entered & ~expected;
        if (missing == 0 && extra == 0) return "Đúng.";
        String message = missing == 0 ? "" : "Thiếu chấm " + dotNames(missing) + ".";
        if (extra != 0) {
            if (!message.isEmpty()) message += " ";
            message += "Thừa chấm " + dotNames(extra) + ".";
        }
        return message;
    }

    private static final class Exercise {
        private final Activity activity;
        private final String title;
        private final int[] expected;
        private final CheckBox[] dots;
        private TextView prompt;
        private TextView result;
        private Button check;
        private int cell;

        Exercise(Activity activity, String title, int[] expected) {
            this.activity = activity;
            this.title = title;
            this.expected = expected;
            int count = 6;
            for (int mask : expected) {
                if ((mask & 0xc0) != 0) count = 8;
            }
            dots = new CheckBox[count];
        }

        void show() {
            ScrollView scroll = new ScrollView(activity);
            LinearLayout content = new LinearLayout(activity);
            content.setOrientation(LinearLayout.VERTICAL);
            scroll.addView(content);
            prompt = new TextView(activity);
            content.addView(prompt);
            for (int i = 0; i < dots.length; i += 2) {
                LinearLayout pair = new LinearLayout(activity);
                for (int j = i; j < i + 2; j++) {
                    CheckBox dot = new CheckBox(activity);
                    dot.setText("Chấm " + (j + 1));
                    dots[j] = dot;
                    pair.addView(dot, new LinearLayout.LayoutParams(0, -2, 1));
                }
                content.addView(pair);
            }
            check = new Button(activity);
            check.setText("Kiểm tra ô");
            check.setOnClickListener(view -> checkCell());
            content.addView(check);
            result = new TextView(activity);
            content.addView(result);
            updatePrompt();
            new AlertDialog.Builder(activity).setTitle(title).setView(scroll)
                .setNegativeButton("Đóng", null).show();
            OptionSpeech.speak(activity, title + ". " + prompt.getText());
        }

        private void updatePrompt() {
            prompt.setText("Ô " + (cell + 1) + " trên " + expected.length
                + ". Chấm " + dotNames(expected[cell]) + ". Chọn các chấm rồi bấm Kiểm tra ô.");
        }

        private void checkCell() {
            int entered = 0;
            for (int i = 0; i < dots.length; i++) {
                if (dots[i].isChecked()) entered |= 1 << i;
            }
            String message = feedback(expected[cell], entered);
            if (entered != expected[cell]) {
                result.setText(message);
                OptionSpeech.speak(activity, message);
                return;
            }
            cell++;
            if (cell == expected.length) {
                message = "Đúng. Đã nhập đủ " + expected.length + " ô.";
                check.setEnabled(false);
                for (CheckBox dot : dots) dot.setEnabled(false);
            } else {
                for (CheckBox dot : dots) dot.setChecked(false);
                updatePrompt();
                message += " " + prompt.getText();
            }
            result.setText(message);
            OptionSpeech.speak(activity, message);
        }
    }
}
