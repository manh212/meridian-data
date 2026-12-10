package com.lephuong.filemanager;

import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

final class FmAudioMarks {
    static final int LIMIT = 100;

    static final class Mark {
        final String id, title;
        final int position;

        Mark(String id, String title, int position) {
            this.id = id;
            this.title = title;
            this.position = position;
        }
    }

    private static String key(File file) {
        return "audio_marks_" + file.getAbsolutePath();
    }

    static List<Mark> list(SharedPreferences prefs, File file) {
        List<Mark> result = new ArrayList<>();
        if (prefs == null || file == null) return result;
        try {
            JSONArray data = new JSONArray(prefs.getString(key(file), "[]"));
            for (int i = 0; i < data.length(); i++) {
                JSONObject row = data.optJSONObject(i);
                if (row == null) continue;
                String id = row.optString("id");
                int at = row.optInt("position", -1);
                if (!id.isEmpty() && at >= 0) result.add(new Mark(id, row.optString("title"), at));
            }
        } catch (JSONException ignored) {}
        Collections.sort(result, new Comparator<Mark>() {
            public int compare(Mark a, Mark b) { return Integer.compare(a.position, b.position); }
        });
        return result;
    }

    static boolean save(SharedPreferences prefs, File file, Mark existing, int position, String title) {
        if (prefs == null || file == null || position < 0 || title == null) return false;
        List<Mark> marks = list(prefs, file);
        if (existing == null) {
            if (marks.size() >= LIMIT) return false;
            marks.add(new Mark(UUID.randomUUID().toString(), title, position));
        } else {
            boolean found = false;
            for (int i = 0; i < marks.size(); i++) {
                Mark mark = marks.get(i);
                if (mark.id.equals(existing.id)) {
                    marks.set(i, new Mark(mark.id, title, mark.position));
                    found = true;
                    break;
                }
            }
            if (!found) return false;
        }
        return write(prefs, file, marks);
    }

    static boolean remove(SharedPreferences prefs, File file, Mark selected) {
        if (prefs == null || file == null || selected == null) return false;
        List<Mark> marks = list(prefs, file);
        for (int i = 0; i < marks.size(); i++) {
            if (marks.get(i).id.equals(selected.id)) {
                marks.remove(i);
                return write(prefs, file, marks);
            }
        }
        return false;
    }

    private static boolean write(SharedPreferences prefs, File file, List<Mark> marks) {
        if (marks.isEmpty()) {
            prefs.edit().remove(key(file)).apply();
            return true;
        }
        JSONArray records = new JSONArray();
        try {
            for (Mark mark : marks) {
                records.put(new JSONObject()
                        .put("id", mark.id)
                        .put("title", mark.title)
                        .put("position", mark.position));
            }
            prefs.edit().putString(key(file), records.toString()).apply();
            return true;
        } catch (JSONException e) {
            return false;
        }
    }
}
