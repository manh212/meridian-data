package com.ngocnhi.meridianmusic;

import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * Lưu và quản lý dấu trang âm thanh (audio bookmarks) theo từng tệp/bài hát.
 * Tối đa 100 dấu trang có tên cho mỗi bài, tự động sắp xếp theo mốc thời gian tăng dần.
 */
final class MmMarks {
    static final int LIMIT = 100;

    static final class Mark {
        final String id;
        final String title;
        final long positionMs;

        Mark(String id, String title, long positionMs) {
            this.id = id;
            this.title = title;
            this.positionMs = positionMs;
        }
    }

    private MmMarks() {}

    private static String key(String path) {
        return "audio_marks_" + path;
    }

    static List<Mark> list(SharedPreferences prefs, String path) {
        List<Mark> result = new ArrayList<>();
        if (prefs == null || path == null || path.isEmpty()) return result;
        try {
            JSONArray data = new JSONArray(prefs.getString(key(path), "[]"));
            for (int i = 0; i < data.length(); i++) {
                JSONObject row = data.optJSONObject(i);
                if (row == null) continue;
                String id = row.optString("id");
                long at = row.optLong("position", -1L);
                if (!id.isEmpty() && at >= 0) {
                    result.add(new Mark(id, row.optString("title"), at));
                }
            }
        } catch (JSONException ignored) {}
        Collections.sort(result, new Comparator<Mark>() {
            @Override
            public int compare(Mark a, Mark b) {
                return Long.compare(a.positionMs, b.positionMs);
            }
        });
        return result;
    }

    static boolean save(SharedPreferences prefs, String path, Mark existing, long positionMs, String title) {
        if (prefs == null || path == null || path.isEmpty() || positionMs < 0 || title == null) return false;
        String cleanTitle = title.trim();
        if (cleanTitle.isEmpty()) cleanTitle = "Dấu trang " + Mm.clock(positionMs);
        List<Mark> marks = list(prefs, path);
        if (existing == null) {
            if (marks.size() >= LIMIT) return false;
            marks.add(new Mark(UUID.randomUUID().toString(), cleanTitle, positionMs));
        } else {
            boolean found = false;
            for (int i = 0; i < marks.size(); i++) {
                Mark mark = marks.get(i);
                if (mark.id.equals(existing.id)) {
                    marks.set(i, new Mark(mark.id, cleanTitle, mark.positionMs));
                    found = true;
                    break;
                }
            }
            if (!found) return false;
        }
        return write(prefs, path, marks);
    }

    static boolean remove(SharedPreferences prefs, String path, Mark selected) {
        if (prefs == null || path == null || path.isEmpty() || selected == null) return false;
        List<Mark> marks = list(prefs, path);
        for (int i = 0; i < marks.size(); i++) {
            if (marks.get(i).id.equals(selected.id)) {
                marks.remove(i);
                return write(prefs, path, marks);
            }
        }
        return false;
    }

    private static boolean write(SharedPreferences prefs, String path, List<Mark> marks) {
        if (marks.isEmpty()) {
            prefs.edit().remove(key(path)).apply();
            return true;
        }
        JSONArray records = new JSONArray();
        try {
            for (Mark mark : marks) {
                records.put(new JSONObject()
                        .put("id", mark.id)
                        .put("title", mark.title)
                        .put("position", mark.positionMs));
            }
            prefs.edit().putString(key(path), records.toString()).apply();
            return true;
        } catch (JSONException e) {
            return false;
        }
    }
}
