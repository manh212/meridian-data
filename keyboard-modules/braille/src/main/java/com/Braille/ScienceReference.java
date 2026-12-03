package com.Braille;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.widget.EditText;
import android.widget.LinearLayout;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Map;
import java.util.TreeMap;

public final class ScienceReference {
    private static final String[] TITLES = {"Toán", "Vật lý", "Hóa học"};

    private static final String[] TOGGLES = {
        "Sử dụng bảng ký hiệu Toán học",
        "Sử dụng ký hiệu Vật lý",
        "Sử dụng bảng ký hiệu Hóa học"
    };

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("BraillePhoneBreakthroughV2Prefs", Context.MODE_PRIVATE);
    }

    private static String key(int mode, int index) {
        return "science_reference_" + mode + "_" + index;
    }

    public static void open(final Activity activity, final int mode) {
        if (mode < 1 || mode > TITLES.length) return;
        ArrayList<TableRows.Row> rows = new ArrayList<>();
        BufferedReader file = null;
        try {
            file = new BufferedReader(new InputStreamReader(
                BraillePluginAssets.open(activity, "science_vi_" + mode + ".tsv"), "UTF-8"));
            String line;
            int id = 0;
            while ((line = file.readLine()) != null) {
                String saved = SettingRead.getString(preferences(activity), key(mode, id), line);
                if (!saved.isEmpty()) {
                    String[] values = saved.split("\t", -1);
                    if (values.length == 3) rows.add(new TableRows.Row(values[0], values[1], values[2], id));
                }
                id++;
            }
        } catch (IOException error) {
            throw new IllegalStateException("Không đọc được bảng ký hiệu", error);
        } finally {
            if (file != null) {
                try { file.close(); }
                catch (IOException error) { android.util.Log.w("BrailleCatalog", "Đóng tệp bảng ký hiệu", error); }
            }
        }
        Map<Integer, String> added = new TreeMap<>();
        String prefix = key(mode, 0);
        prefix = prefix.substring(0, prefix.length() - 1);
        for (Map.Entry<String, ?> saved : preferences(activity).getAll().entrySet()) {
            if (!saved.getKey().startsWith(prefix) || !(saved.getValue() instanceof String)) continue;
            try {
                int id = Integer.parseInt(saved.getKey().substring(prefix.length()));
                if (id < 0) added.put(id, (String) saved.getValue());
            } catch (NumberFormatException ignored) {
                // Skip malformed preference keys.
            }
        }
        for (Map.Entry<Integer, String> entry : added.entrySet()) {
            String[] values = entry.getValue().split("\t", -1);
            if (values.length == 3) rows.add(new TableRows.Row(values[0], values[1], values[2], entry.getKey()));
        }
        int nextId = added.isEmpty() ? -1 : added.keySet().iterator().next() - 1;
        TableRows.open(activity, TITLES[mode - 1] + " – chữ nổi Việt Nam", rows,
            new TableRows.Action() {
                @Override public void run(TableRows.Row row) { edit(activity, mode, row); }
            },
            new TableRows.Action() {
                @Override public void run(TableRows.Row row) { remove(activity, mode, row); }
            }, () -> edit(activity, mode, new TableRows.Row("", "", "", nextId)), TableControls.create(activity, mode + 3, TOGGLES[mode - 1]));
    }

    private static void remove(final Activity activity, final int mode, final TableRows.Row row) {
        new AlertDialog.Builder(activity).setTitle("Xóa khỏi bảng tra?")
            .setMessage(row.label).setNegativeButton("Hủy", null)
            .setPositiveButton("Xóa", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface dialog, int which) {
                    preferences(activity).edit().putString(key(mode, row.id), "").apply();
                    OptionSpeech.speak(activity, "Đã xóa " + row.label);
                    open(activity, mode);
                }
            }).show();
    }

    private static void edit(final Activity activity, final int mode, final TableRows.Row row) {
        LinearLayout fields = new LinearLayout(activity);
        fields.setOrientation(LinearLayout.VERTICAL);
        final EditText name = TableRows.field(activity, fields, "Tên ký hiệu", row.label);
        final EditText code = TableRows.field(activity, fields, "Chuỗi chấm", row.dots);
        final EditText symbol = TableRows.field(activity, fields, "Ký hiệu phổ thông để tra cứu", row.output);
        new AlertDialog.Builder(activity).setTitle(row.label.isEmpty() ? "Thêm ký hiệu tra cứu" : "Sửa mục tra cứu")
            .setView(fields).setNegativeButton("Hủy", null)
            .setPositiveButton("Lưu", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface dialog, int which) {
                    String label = name.getText().toString().trim();
                    String sign = symbol.getText().toString().trim();
                    String cells = code.getText().toString().replace(" ", "");
                    if (label.isEmpty() || label.contains("\t") || sign.contains("\t")
                            || !cells.matches("[1-6]{1,6}(-[1-6]{1,6})*")) {
                        OptionSpeech.speak(activity, "Hãy nhập tên và chuỗi chấm hợp lệ.");
                        edit(activity, mode, row);
                        return;
                    }
                    StringBuilder normalized = new StringBuilder();
                    for (String cell : cells.split("-")) {
                        String dots = TableRows.sortedDots(cell);
                        if (dots.isEmpty()) {
                            OptionSpeech.speak(activity, "Một ô chứa chấm bị trùng.");
                            edit(activity, mode, row);
                            return;
                        }
                        if (normalized.length() != 0) normalized.append('-');
                        normalized.append(dots);
                    }
                    preferences(activity).edit().putString(key(mode, row.id),
                        label + "\t" + normalized + "\t" + sign).apply();
                    OptionSpeech.speak(activity, "Đã lưu " + label);
                    open(activity, mode);
                }
            }).show();
    }

    public static String[] cell(String dots) {
        if (!dots.matches("[1-6]{1,6}")) return null;
        return new String[] {MusicBraille.unicode(dots), "Chấm " + dots.replaceAll("(?!^)", ", ")};
    }
}
