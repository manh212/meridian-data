package com.Braille;

import android.app.Activity;
import android.content.Context;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

public final class Grade2Read {
    private static final Map<String, String> ONSETS = index(
        "146:ch 245:gi 1245: 12356:kh 346:ng 12456:ngh 1246:nh 124:ph "
        + "2456:th 23456:tr 12345:qu 12:b 14:c 145:d 2346:đ 125:h 13:k 123:l 134:m "
        + "1345:n 1234:p 1235:r 234:s 2345:t 1236:v 1346:x");
    private static final Map<String, String> TONES = index("35:sắc 56:huyền 26:hỏi 36:ngã 6:nặng");

    private static Map<String, String> index(String text) {
        HashMap<String, String> map = new HashMap<>();
        for (String item : text.split(" ")) {
            String[] pair = item.split(":", 2);
            if (pair.length == 2) map.put(pair[0], pair[1]);
        }
        return map;
    }

    public static String cell(Context context, Grade2Buffer buffer, String dots) {
        String[] cells = buffer.cells();
        String raw = "Chấm " + dots.replaceAll("(?!^)", ", ");
        if (cells.length == 1) {
            String[] custom = buffer.candidates(context);
            if (custom != null) return custom.length == 1 ? custom[0] : raw;
            String onset = ONSETS.get(dots);
            if (onset != null && !onset.isEmpty()) return "Phụ âm đầu " + onset;
            return raw;
        }
        String[] words = buffer.candidates(context);
        String tone = TONES.get(dots);
        if (cells.length == 2 && tone != null) {
            if (words != null) return raw;
            if (ONSETS.containsKey(cells[0])) return "Thanh " + tone;
        }
        if (words != null && words.length == 1) {
            if (words[0].endsWith("?")) return "Dấu chấm hỏi. " + words[0];
            if (cells.length == 2) {
                String onset = ONSETS.get(cells[0]);
                if (onset != null && !onset.isEmpty() && words[0].startsWith(onset)
                    && words[0].length() > onset.length()) {
                    return words[0].substring(onset.length()) + ". " + words[0];
                }
            }
            return words[0];
        }
        return raw;
    }

    public static void open(Activity activity) {
        ArrayList<TableRows.Row> rows = new ArrayList<>();
        try (BufferedReader input = new BufferedReader(new InputStreamReader(
                BraillePluginAssets.open(activity, "braille_vi_g2_rows.tsv"), "UTF-8"))) {
            String line;
            while ((line = input.readLine()) != null) {
                String[] parts = line.split("\t", 3);
                if (parts.length == 3) rows.add(new TableRows.Row(parts[0], parts[1], parts[2], rows.size()));
            }
        } catch (IOException error) {
            OptionSpeech.speak(activity, "Không mở được dữ liệu bảng gõ tắt.");
        }
        TableRows.open(activity, "Tra bảng gõ tắt cấp 2", rows, null, null, null);
    }
}
