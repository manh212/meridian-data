package com.audiobook.blind;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * Tủ bài "Đọc sau" ngoại tuyến: lưu toàn văn từng bài báo lẻ để nghe lại khi không có mạng.
 */
final class SavedArticles {
    private SavedArticles() {}

    private static final String FILE_NAME = "saved_articles.json";
    private static final int MAX_ITEMS = 100;

    private static File file(Context c) {
        return new File(c.getApplicationContext().getFilesDir(), FILE_NAME);
    }

    private static synchronized JSONArray loadRaw(Context c) {
        File f = file(c);
        if (!f.isFile()) return new JSONArray();
        try {
            String text = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
            return new JSONArray(text);
        } catch (Throwable ignored) {
            return new JSONArray();
        }
    }

    private static synchronized void saveRaw(Context c, JSONArray arr) {
        try (FileOutputStream out = new FileOutputStream(file(c))) {
            out.write(arr.toString().getBytes(StandardCharsets.UTF_8));
        } catch (Throwable ignored) { }
    }

    static synchronized boolean isSaved(Context c, String url) {
        if (c == null || url == null || url.isEmpty()) return false;
        JSONArray arr = loadRaw(c);
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null && url.equals(o.optString("url"))) return true;
        }
        return false;
    }

    static synchronized void save(Context c, Feed.Story s, List<String> paragraphs) {
        if (c == null || s == null || s.url == null || s.url.isEmpty()) return;
        JSONArray old = loadRaw(c);
        JSONArray next = new JSONArray();
        try {
            JSONObject item = new JSONObject()
                    .put("url", s.url)
                    .put("title", s.title == null ? "" : s.title)
                    .put("source", s.source == null ? "" : s.source)
                    .put("summary", s.summary == null ? "" : s.summary)
                    .put("time", s.time)
                    .put("english", s.english)
                    .put("savedAt", System.currentTimeMillis());
            JSONArray ps = new JSONArray();
            if (paragraphs != null) {
                for (String p : paragraphs) {
                    if (p != null && !p.trim().isEmpty()) ps.put(p);
                }
            }
            item.put("paragraphs", ps);
            next.put(item);
        } catch (Throwable ignored) { }

        for (int i = 0; i < old.length() && next.length() < MAX_ITEMS; i++) {
            JSONObject o = old.optJSONObject(i);
            if (o != null && !s.url.equals(o.optString("url"))) next.put(o);
        }
        saveRaw(c, next);
    }

    static synchronized void remove(Context c, String url) {
        if (c == null || url == null || url.isEmpty()) return;
        JSONArray old = loadRaw(c);
        JSONArray next = new JSONArray();
        for (int i = 0; i < old.length(); i++) {
            JSONObject o = old.optJSONObject(i);
            if (o != null && !url.equals(o.optString("url"))) next.put(o);
        }
        saveRaw(c, next);
    }

    static synchronized int count(Context c) {
        return c == null ? 0 : loadRaw(c).length();
    }

    static synchronized List<Feed.Story> listStories(Context c) {
        List<Feed.Story> out = new ArrayList<>();
        if (c == null) return out;
        JSONArray arr = loadRaw(c);
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            out.add(new Feed.Story(
                    o.optString("title"),
                    o.optString("url"),
                    o.optString("summary"),
                    o.optLong("time"),
                    o.optString("source"),
                    o.optBoolean("english")));
        }
        return out;
    }

    static synchronized Extract.Article loadOffline(Context c, String url) {
        if (c == null || url == null || url.isEmpty()) return null;
        JSONArray arr = loadRaw(c);
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null || !url.equals(o.optString("url"))) continue;
            JSONArray ps = o.optJSONArray("paragraphs");
            if (ps == null || ps.length() == 0) return null;
            List<String> list = new ArrayList<>(ps.length());
            for (int j = 0; j < ps.length(); j++) {
                String p = ps.optString(j, "");
                if (!p.isEmpty()) list.add(p);
            }
            if (list.isEmpty()) return null;
            return new Extract.Article(o.optString("title"), url, list);
        }
        return null;
    }
}
