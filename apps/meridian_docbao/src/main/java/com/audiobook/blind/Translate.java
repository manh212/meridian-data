package com.audiobook.blind;

import android.content.Context;

import com.google.android.accessibility.talkback.appstore.PluginHostBridge;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Dịch báo quốc tế bằng công cụ dịch thuật do người dùng chọn trong Trình đọc màn hình Meridian
 * (Google Dịch, Trên thiết bị, AI, Google Cloud, DeepL, Microsoft, LibreTranslate).
 */
final class Translate {
    private Translate() {}

    private static final int MAX_CACHE = 3000;
    private static volatile Context appContext;

    private static final Map<String, String> CACHE = Collections.synchronizedMap(new LinkedHashMap<String, String>(256, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, String> e) { return size() > MAX_CACHE; }
    });

    static void init(Context c) {
        if (c != null) appContext = c.getApplicationContext();
    }

    static void use(Prefs prefs) {
        // Giữ tương thích chữ ký cũ; công cụ dịch được lấy trực tiếp từ cài đặt của Meridian.
    }

    static String cached(String text) { return text == null ? null : CACHE.get(text.trim()); }

    /** Dịch một đoạn. Lỗi thì ném IOException. */
    static String text(String text) throws IOException {
        if (text == null || text.trim().isEmpty()) return "";
        String t = text.trim(), hit = CACHE.get(t);
        if (hit != null) return hit;
        List<String> one = new ArrayList<>();
        one.add(t);
        return many(one).get(0);
    }

    /** Dịch nhiều đoạn (tiêu đề, các đoạn của bài), giữ đúng thứ tự. */
    static List<String> many(List<String> texts) throws IOException {
        List<String> out = new ArrayList<>(texts.size());
        List<String> todo = new ArrayList<>();
        for (String s : texts) {
            String t = s == null ? "" : s.trim();
            out.add(t.isEmpty() ? "" : CACHE.get(t));
            if (!t.isEmpty() && CACHE.get(t) == null && !todo.contains(t)) todo.add(t);
        }
        if (!todo.isEmpty()) {
            List<String> batch = new ArrayList<>();
            int size = 0;
            for (String t : todo) {
                if (!batch.isEmpty() && (size + t.length() > 3500 || batch.size() >= 40)) {
                    run(batch);
                    batch.clear();
                    size = 0;
                }
                batch.add(t);
                size += t.length();
            }
            if (!batch.isEmpty()) run(batch);
            for (int i = 0; i < texts.size(); i++) {
                if (out.get(i) == null) {
                    String t = texts.get(i).trim(), v = CACHE.get(t);
                    out.set(i, v == null ? t : v);
                }
            }
        }
        return out;
    }

    private static void run(List<String> batch) throws IOException {
        List<String> got = translateBatch(batch);
        for (int i = 0; i < batch.size() && i < got.size(); i++) {
            if (!got.get(i).isEmpty()) CACHE.put(batch.get(i), got.get(i));
        }
    }

    private static List<String> translateBatch(List<String> batch) throws IOException {
        List<String> out = new ArrayList<>(batch.size());
        if (batch.size() == 1) {
            out.add(translateOne(batch.get(0)));
            return out;
        }
        StringBuilder joined = new StringBuilder();
        for (String s : batch) joined.append(joined.length() == 0 ? "" : "\n").append(s.replace('\n', ' '));
        String[] lines = translateOne(joined.toString()).split("\n");
        if (lines.length == batch.size()) {
            for (String l : lines) out.add(l.trim());
            return out;
        }
        out.clear();
        for (String s : batch) out.add(translateOne(s));
        return out;
    }

    private static String translateOne(String text) throws IOException {
        Context c = appContext;
        if (c == null) throw new IOException("Chưa khởi tạo bộ dịch của Meridian.");
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<String> ref = new AtomicReference<>("");
        PluginHostBridge.translateText(c, text, "en", "vi", result -> {
            ref.set(result == null ? "" : result.trim());
            latch.countDown();
        });
        try {
            if (!latch.await(30, TimeUnit.SECONDS)) {
                throw new IOException("Quá thời gian chờ dịch từ Meridian.");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Đã hủy thao tác dịch.");
        }
        String translated = ref.get();
        if (translated.isEmpty()) {
            throw new IOException("Không dịch được bằng công cụ dịch hiện tại của Meridian.");
        }
        return translated;
    }
}
