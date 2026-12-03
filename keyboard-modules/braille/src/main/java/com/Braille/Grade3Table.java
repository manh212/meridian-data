package com.Braille;

import android.app.Activity;
import android.app.AlertDialog;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.content.Context;
import android.util.Log;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

final class Grade3Table {
    private static final String CUSTOM = "grade3_custom_";
    private static List<TableRows.Row> rows;
    private static Map<String, String> words;

    static List<TableRows.Row> read(Reader reader) throws IOException {
        BufferedReader input = new BufferedReader(reader);
        List<TableRows.Row> result = new ArrayList<>();
        String line;
        while ((line = input.readLine()) != null) {
            String[] item = line.split("\t", -1);
            if (item.length != 2 || item[0].isEmpty() ||
                    !item[1].matches("[1-6]{1,6}(-[1-6]{1,6})?")) {
                throw new IOException("Invalid Grade 3 row " + (result.size() + 1));
            }
            result.add(new TableRows.Row(item[0], item[1], "", result.size()));
        }
        return result;
    }

    static Map<String, String> index(List<TableRows.Row> entries) {
        Map<String, String> result = new LinkedHashMap<>();
        for (TableRows.Row row : entries) {
            result.put(row.dots, merge(result.get(row.dots), row.label));
        }
        return result;
    }

    static String merge(String first, String second) {
        if (first == null || first.isEmpty()) return second;
        if (second == null || second.isEmpty()) return first;
        LinkedHashSet<String> candidates = new LinkedHashSet<>();
        for (String item : first.split("\\|")) candidates.add(item);
        for (String item : second.split("\\|")) candidates.add(item);
        return android.text.TextUtils.join("|", candidates);
    }

    private static synchronized void load(Context context) throws IOException {
        if (rows != null) return;
        InputStreamReader input = new InputStreamReader(
            BraillePluginAssets.open(context, "braille_vi_g3.tsv"), "UTF-8");
        try {
            List<TableRows.Row> loaded = read(input);
            words = index(loaded);
            rows = loaded;
        } finally {
            input.close();
        }
    }

    static String addCandidates(Context context, String dots, String grade2) {
        if (!TableMode.grade3(context)) return grade2;
        try {
            load(context);
            String custom = SettingRead.getString(TableMode.prefs(context), CUSTOM + dots, null);
            return merge(merge(custom, words.get(dots)), grade2);
        } catch (IOException error) {
            Log.e("BrailleCatalog", "Không đọc được dữ liệu cấp 3.", error);
            return grade2;
        }
    }

    static void open(Activity activity) {
        try {
            load(activity);
        } catch (IOException error) {
            throw new IllegalStateException("Không đọc được bảng gõ tắt cấp 3.", error);
        }
        List<TableRows.Row> shown = new ArrayList<>(rows);
        for (Map.Entry<String, ?> entry : TableMode.prefs(activity).getAll().entrySet()) {
            if (entry.getKey().startsWith(CUSTOM) && entry.getValue() instanceof String) {
                String code = entry.getKey().substring(CUSTOM.length());
                for (String word : ((String) entry.getValue()).split("\\|")) {
                    if (!word.isEmpty()) shown.add(new TableRows.Row(word, code, "", -1));
                }
            }
        }
        TableRows.open(activity, "Bảng gõ tắt cấp 3", shown, null, null, () -> add(activity),
            TableControls.create(activity, TableMode.GRADE3, "Sử dụng bảng gõ tắt cấp 3"));
    }

    private static void add(Activity activity) {
        LinearLayout fields = new LinearLayout(activity);
        fields.setOrientation(LinearLayout.VERTICAL);
        EditText code = TableRows.field(activity, fields, "Chuỗi chấm, ví dụ 12 hoặc 26-456", "");
        EditText text = TableRows.field(activity, fields, "Nội dung chèn khi chốt", "");
        AlertDialog dialog = new AlertDialog.Builder(activity).setTitle("Thêm ký hiệu cấp 3")
            .setView(fields).setNegativeButton("Hủy", null).setPositiveButton("Lưu", null).create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String dots = code.getText().toString().replace(" ", "");
            String word = text.getText().toString().trim();
            if (!dots.matches("[1-6]{1,6}(-[1-6]{1,6}){0,31}")) {
                TableRows.error(activity, code, "Nhập các ô chấm 1 đến 6, cách nhau bằng dấu gạch nối.");
                return;
            }
            StringBuilder normalized = new StringBuilder();
            for (String cell : dots.split("-")) {
                String sorted = TableRows.sortedDots(cell);
                if (sorted.isEmpty()) {
                    TableRows.error(activity, code, "Một ô chứa chấm bị trùng.");
                    return;
                }
                if (normalized.length() > 0) normalized.append('-');
                normalized.append(sorted);
            }
            if (word.isEmpty() || word.contains("|")) {
                TableRows.error(activity, text, "Nhập nội dung và tránh dấu gạch đứng.");
                return;
            }
            String key = CUSTOM + normalized;
            String previous = SettingRead.getString(TableMode.prefs(activity), key, null);
            TableMode.prefs(activity).edit().putString(key, merge(word, previous)).apply();
            dialog.dismiss();
            OptionSpeech.speak(activity, "Đã thêm " + word);
            open(activity);
        });
    }
}
