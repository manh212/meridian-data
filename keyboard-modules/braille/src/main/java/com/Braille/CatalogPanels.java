package com.Braille;

import android.app.AlertDialog;
import android.widget.Button;
import android.widget.LinearLayout;

public final class CatalogPanels {
    static void addMainButtons(MainActivity activity, LinearLayout layout) {
        addButton(activity, layout, "Bảng gõ tắt cấp 3", () -> open(activity, 4));
        for (int mode = 1; mode <= 3; mode++) {
            final int subject = mode;
            addButton(activity, layout, "Bảng " + TableMode.NAMES[mode + 3],
                () -> open(activity, subject + 4));
        }
    }

    static void addButton(MainActivity activity, LinearLayout layout, String label, Runnable action) {
        Button button = new Button(activity);
        button.setAllCaps(false);
        button.setText(label);
        button.setOnClickListener(view -> action.run());
        layout.addView(button);
    }

    public static void open(MainActivity activity, int group) {
        String action = "Mở bảng tra cứu";
        try {
            if (group == 4) {
                Grade3Table.open(activity);
            } else if (group >= 5 && group <= 7) {
                ScienceReference.open(activity, group - 4);
            } else if (group == 1) {
                new AlertDialog.Builder(activity).setTitle("Bảng gõ tắt cấp 2")
                    .setItems(new String[]{"Tra và quản lý bảng gõ tắt cấp 2"},
                        (dialog, index) -> openGrade2(activity))
                    .setView(TableControls.create(activity, 1, "Sử dụng bảng gõ tắt cấp 2"))
                    .setNeutralButton("Thêm ký hiệu", (dialog, which) -> Grade2Editor.open(activity))
                    .setNegativeButton("Đóng", null).show();
            } else {
                openMusic(activity);
            }
        } catch (RuntimeException | LinkageError error) {
            TablePicker.report(activity, action, error);
        }
    }

    private static void openGrade2(MainActivity activity) {
        try {
            Grade2Browse.open(activity);
        } catch (RuntimeException | LinkageError error) {
            TablePicker.report(activity, "Bảng gõ tắt cấp 2", error);
        }
    }

    private static void openMusic(MainActivity activity) {
        new AlertDialog.Builder(activity).setTitle("Bảng âm nhạc")
            .setItems(new String[]{"Tra chữ nổi âm nhạc", "Tra ký hiệu nhạc hiển thị",
                "Dùng chữ nổi âm nhạc", "Dùng ký hiệu nhạc hiển thị"},
                (dialog, index) -> {
                    try {
                        if (index == 0) MusicBraille.open(activity);
                        else if (index == 1) MusicSymbols.open(activity);
                        else {
                            TableMode.set(activity, index);
                            OptionSpeech.speak(activity, TableMode.describe(activity));
                        }
                    } catch (RuntimeException | LinkageError error) {
                        TablePicker.report(activity, "Bảng âm nhạc", error);
                    }
                })
            .setView(TableControls.create(activity, 2, "Sử dụng bảng âm nhạc"))
            .setNegativeButton("Đóng", null).show();
    }
}
