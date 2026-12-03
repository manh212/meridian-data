package com.Braille;

import android.app.Activity;
import android.app.AlertDialog;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class TableRows {
    interface Action { void run(Row row); }

    static final class Row {
        final String label, dots, output;
        final int id;
        final String searchable;

        Row(String label, String dots, String output, int id) {
            this.label = label;
            this.dots = dots;
            this.output = output;
            this.id = id;
            searchable = normalized(label + " " + output);
        }

        @Override public String toString() {
            return label + ". " + (output.isEmpty() ? "" : output + ". ")
                + (dots.isEmpty() ? "" : "Chấm " + dots.replace("-", ", rồi "));
        }
    }

    static String sortedDots(String value) {
        String compact = value.replaceAll("[ ,]", "");
        if (!compact.matches("[1-8]{1,8}")) return "";
        int mask = 0;
        for (char dot : compact.toCharArray()) {
            int bit = 1 << (dot - '1');
            if ((mask & bit) != 0) return "";
            mask |= bit;
        }
        StringBuilder sorted = new StringBuilder();
        for (int i = 0; i < 8; i++) if ((mask & (1 << i)) != 0) sorted.append(i + 1);
        return sorted.toString();
    }

    private static String normalized(String value) {
        return Normalizer.normalize(value.toLowerCase(Locale.ROOT), Normalizer.Form.NFD)
            .replaceAll("\\p{M}+", "").replace('đ', 'd').trim();
    }

    static EditText field(Activity activity, LinearLayout parent, String hint, String text) {
        EditText field = new EditText(activity);
        field.setHint(hint);
        field.setContentDescription(hint);
        field.setSingleLine(true);
        field.setText(text);
        parent.addView(field);
        return field;
    }

    static void error(Activity activity, EditText field, String message) {
        field.setError(message);
        field.requestFocus();
        OptionSpeech.speak(activity, message);
    }

    static void open(Activity activity, String title, List<Row> rows,
                     Action tap, Action hold, Runnable add) {
        open(activity, title, rows, tap, hold, add, null);
    }

    static void open(Activity activity, String title, List<Row> rows,
                     Action tap, Action hold, Runnable add, View header) {
        LinearLayout layout = new LinearLayout(activity);
        layout.setOrientation(LinearLayout.VERTICAL);
        if (header != null) layout.addView(header);
        EditText query = field(activity, layout, "Tra theo tên, nội dung hoặc tổ hợp chấm", "");
        ListView list = new ListView(activity);
        ArrayList<Row> shown = new ArrayList<>(rows);
        ArrayAdapter<Row> adapter = new ArrayAdapter<>(activity, android.R.layout.simple_list_item_1, shown);
        list.setAdapter(adapter);
        layout.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        AlertDialog.Builder builder = new AlertDialog.Builder(activity).setTitle(title)
            .setView(layout).setNegativeButton("Đóng", null);
        if (add != null) builder.setNeutralButton("Thêm ký hiệu", (d, which) -> add.run());
        AlertDialog dialog = builder.create();
        dialog.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        list.setOnItemClickListener((parent, view, position, id) -> {
            Row row = adapter.getItem(position);
            if (SymbolPractice.cells(row.dots).length == 0) {
                if (tap != null) {
                    dialog.dismiss();
                    tap.run(row);
                } else {
                    OptionSpeech.speak(activity, row.toString());
                }
                return;
            }
            OptionSpeech.speak(activity, row.toString());
            AlertDialog.Builder details = new AlertDialog.Builder(activity)
                .setTitle(row.label).setMessage(row.toString())
                .setNegativeButton("Đóng", null)
                .setPositiveButton("Nhập thử", (d, which) ->
                    SymbolPractice.open(activity, row.label, row.dots));
            if (tap != null) details.setNeutralButton("Sửa", (d, which) -> {
                dialog.dismiss();
                tap.run(row);
            });
            details.show();
        });
        if (hold != null) list.setOnItemLongClickListener((parent, view, position, id) -> {
            Row row = adapter.getItem(position);
            dialog.dismiss();
            hold.run(row);
            return true;
        });
        query.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                String target = normalized(s.toString());
                String dots = target.replaceAll("[ ,]", "");
                boolean byCode = dots.matches("[1-8]+(-[1-8]+)*");
                if (byCode) {
                    String[] cells = dots.split("-");
                    for (int i = 0; i < cells.length; i++) cells[i] = sortedDots(cells[i]);
                    dots = android.text.TextUtils.join("-", cells);
                }
                shown.clear();
                for (Row row : rows) {
                    if (target.isEmpty() || (byCode
                        ? row.dots.equals(dots) || row.dots.startsWith(dots + "-")
                        : row.searchable.contains(target))) shown.add(row);
                }
                adapter.notifyDataSetChanged();
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        dialog.show();
    }
}
