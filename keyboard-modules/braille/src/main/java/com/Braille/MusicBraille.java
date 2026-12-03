package com.Braille;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.widget.EditText;
import android.widget.LinearLayout;
import java.util.ArrayList;
import java.util.Map;

public final class MusicBraille {
    private static final String ROW = "music_braille_row_";
    private static final String[] PITCHES = {"Đô", "Rê", "Mi", "Fa", "Sol", "La", "Si"};
    private static final String[] BASE = {"145", "15", "124", "1245", "125", "24", "245"};
    private static final String[] VALUES = {"móc đơn, móc năm hoặc móc chín", "trắng, móc ba hoặc móc bảy",
        "đen, móc tư hoặc móc tám", "tròn, móc đôi hoặc móc sáu"};
    private static final String[] VALUE_DOTS = {"", "3", "6", "36"};
    private static final String[] RESTS = {"1346", "136", "1236", "134"};

    private static ArrayList<TableRows.Row> builtins() {
        ArrayList<TableRows.Row> entries = new ArrayList<>();
        for (int pitch = 0; pitch < BASE.length; pitch++) {
            for (int value = 0; value < VALUES.length; value++) {
                add(entries, "Nốt " + PITCHES[pitch] + " " + VALUES[value],
                    TableRows.sortedDots(BASE[pitch] + VALUE_DOTS[value]));
            }
            String whole = TableRows.sortedDots(BASE[pitch] + "36");
            add(entries, "Nốt " + PITCHES[pitch] + " tròn kép", whole + "-45-14-" + whole);
        }
        for (int value = 0; value < RESTS.length; value++) add(entries, "Lặng " + VALUES[value], RESTS[value]);
        add(entries, "Lặng tròn kép", "134-45-14-134");
        String[] octaves = {"4", "45", "456", "5", "46", "56", "6"};
        for (int i = 0; i < octaves.length; i++) add(entries, "Bậc " + (i + 1), octaves[i]);
        add(entries, "Thấp hơn bậc 1", "4-4");
        add(entries, "Cao hơn bậc 7", "6-6");
        add(entries, "Dấu thăng", "146");
        add(entries, "Dấu giáng", "126");
        add(entries, "Dấu bình", "16");
        add(entries, "Dấu thăng kép", "146-146");
        add(entries, "Dấu giáng kép", "126-126");
        add(entries, "Dấu chấm dôi sau nốt hoặc lặng", "3");
        add(entries, "Báo trường độ nhóm lớn", "456-2-3-456");
        add(entries, "Báo trường độ nhóm nhỏ", "456-3-2-456");
        add(entries, "Vạch nhịp, chèn khoảng trắng", "");
        add(entries, "Vạch kép kết bài", "126-13");
        add(entries, "Nhịp 2/4", "3456-12-256");
        add(entries, "Nhịp 3/4", "3456-14-256");
        add(entries, "Nhịp 4/4", "3456-145-256");
        add(entries, "Nhịp 6/8", "3456-124-236");
        return entries;
    }

    private static void add(ArrayList<TableRows.Row> entries, String name, String dots) {
        entries.add(new TableRows.Row(name, dots, unicode(dots), entries.size()));
    }

    public static String unicode(String dots) {
        if (dots.isEmpty()) return " ";
        StringBuilder cells = new StringBuilder();
        for (String cell : dots.split("-")) {
            if (!cell.matches("[1-8]{1,8}")) return "";
            int mask = 0;
            for (int i = 0; i < cell.length(); i++) mask |= 1 << (cell.charAt(i) - '1');
            cells.append((char) (0x2800 + mask));
        }
        return cells.toString();
    }

    public static String output(Context context, String dots) {
        String value = SettingRead.getString(TableMode.prefs(context), ROW + dots, null);
        if (value != null && !value.isEmpty()) {
            String[] fields = value.split("\t", 2);
            if (fields.length == 2) return fields[1];
        }
        return unicode(dots);
    }

    public static String speech(Context context, String dots) {
        String value = SettingRead.getString(TableMode.prefs(context), ROW + dots, null);
        if (value != null && !value.isEmpty()) return value.split("\t", 2)[0];
        // A single cell can also be part of a longer sign such as a time signature.
        for (TableRows.Row row : Defaults.ROWS) {
            if (row.dots.equals(dots) && (row.label.startsWith("Nốt ") || row.label.startsWith("Lặng "))) return row.label;
        }
        return "Chấm " + dots.replaceAll("(?!^)", ", ");
    }

    private static class Defaults {
        static final ArrayList<TableRows.Row> ROWS = builtins();
    }

    public static void open(Activity activity) {
        ArrayList<TableRows.Row> rows = new ArrayList<>();
        Map<String, ?> edits = TableMode.prefs(activity).getAll();
        for (TableRows.Row row : Defaults.ROWS) {
            if (edits.containsKey(ROW + row.dots)) continue;
            rows.add(row);
        }
        for (Map.Entry<String, ?> item : edits.entrySet()) {
            if (!item.getKey().startsWith(ROW) || !(item.getValue() instanceof String)) continue;
            String[] data = ((String) item.getValue()).split("\t", 2);
            if (data.length == 2) rows.add(new TableRows.Row(data[0], item.getKey().substring(ROW.length()), data[1], -1));
        }
        TableRows.open(activity, "Chữ nổi âm nhạc", rows, row -> edit(activity, row),
            row -> new AlertDialog.Builder(activity).setTitle("Xóa ký hiệu khỏi bảng tra?")
                .setMessage(row.label).setPositiveButton("Xóa", (dialog, which) -> {
                    TableMode.prefs(activity).edit().putString(ROW + row.dots, "").apply();
                    OptionSpeech.speak(activity, "Đã xóa " + row.label);
                    open(activity);
                }).setNegativeButton("Hủy", (d, which) -> open(activity))
                .setOnCancelListener(d -> open(activity)).show(),
            () -> edit(activity, null));
    }

    private static void edit(Activity activity, TableRows.Row row) {
        boolean multipleCells = row != null && (row.dots.contains("-") || row.dots.isEmpty());
        LinearLayout fields = new LinearLayout(activity);
        fields.setOrientation(LinearLayout.VERTICAL);
        EditText label = TableRows.field(activity, fields, "Tên đọc", row == null ? "" : row.label);
        EditText dots = TableRows.field(activity, fields, "Một ô chấm", row == null ? "" : row.dots);
        if (row != null) dots.setEnabled(false);
        EditText output = TableRows.field(activity, fields, "Nội dung chèn. Để trống để chèn ô chữ nổi",
            row == null ? "" : row.output);
        if (multipleCells) output.setEnabled(false);
        AlertDialog dialog = new AlertDialog.Builder(activity).setView(fields)
            .setTitle(row == null ? "Thêm ký hiệu" : "Sửa ký hiệu")
            .setPositiveButton("Lưu", null).setNegativeButton("Hủy", (d, which) -> open(activity))
            .setOnCancelListener(d -> open(activity)).create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String name = label.getText().toString().trim();
            String code = multipleCells ? row.dots : TableRows.sortedDots(dots.getText().toString());
            String text = output.getText().toString();
            if (name.isEmpty() || name.indexOf('\t') >= 0) {
                TableRows.error(activity, label, "Nhập tên ký hiệu.");
                return;
            }
            if (!multipleCells && code.isEmpty()) {
                TableRows.error(activity, dots, "Nhập một ô từ chấm 1 đến 8.");
                return;
            }
            if (row == null && used(activity, code)) {
                TableRows.error(activity, dots, "Mã đã có. Hãy tìm và sửa mục tương ứng.");
                return;
            }
            TableMode.prefs(activity).edit().putString(ROW + code,
                name + "\t" + (text.isEmpty() ? unicode(code) : text)).apply();
            dialog.dismiss();
            OptionSpeech.speak(activity, "Đã lưu " + name);
            open(activity);
        }));
        dialog.show();
    }

    private static boolean used(Context context, String dots) {
        String saved = SettingRead.getString(TableMode.prefs(context), ROW + dots, null);
        if (saved != null) return !saved.isEmpty();
        for (TableRows.Row row : Defaults.ROWS) if (row.dots.equals(dots)) return true;
        return false;
    }
}
