package com.lephuong.filemanager;

import android.content.Context;

import org.json.JSONObject;

import java.io.File;
import java.util.Iterator;

/**
 * Lưu trữ chú thích tìm kiếm được gắn kèm từng tệp (mô tả ảnh AI, chữ OCR, mã QR, ghi chú cá nhân).
 * Lưu nguyên tử tại filesDir/fm_notes.json, giúp người dùng vuốt qua là nghe ngay nội dung ảnh
 * và tìm kiếm tệp bằng từ khóa trong chú thích.
 */
public final class FmNotesStore {

    private static final String FILE_NAME = "fm_notes.json";
    private static JSONObject cache = null;

    private static File storeFile(Context ctx) {
        return new File(ctx.getFilesDir(), FILE_NAME);
    }

    private static synchronized JSONObject load(Context ctx) {
        if (cache != null) return cache;
        cache = new JSONObject();
        if (ctx == null) return cache;
        try {
            File f = storeFile(ctx);
            if (f.isFile()) {
                String raw = FmViewers.readText(f, 2 * 1024 * 1024);
                if (raw != null && !raw.trim().isEmpty()) {
                    cache = new JSONObject(raw);
                }
            }
        } catch (Throwable ignored) {
            cache = new JSONObject();
        }
        return cache;
    }

    private static synchronized void save(Context ctx) {
        if (ctx == null || cache == null) return;
        try {
            FmViewers.writeTextAtomic(storeFile(ctx), cache.toString());
        } catch (Throwable ignored) {
        }
    }

    /** Dùng cho kiểm thử đơn vị để nạp lại từ đĩa. */
    public static synchronized void resetCache() {
        cache = null;
    }

    public static synchronized void putField(Context ctx, String filePath, String field, String value) {
        if (ctx == null || filePath == null || filePath.isEmpty() || field == null) return;
        try {
            JSONObject root = load(ctx);
            JSONObject entry = root.optJSONObject(filePath);
            if (entry == null) entry = new JSONObject();
            String clean = value == null ? "" : value.trim();
            if (clean.isEmpty()) {
                entry.remove(field);
            } else {
                entry.put(field, clean);
            }
            entry.put("updated", System.currentTimeMillis());
            if (entry.optString("desc", "").isEmpty()
                    && entry.optString("ocr", "").isEmpty()
                    && entry.optString("qr", "").isEmpty()
                    && entry.optString("note", "").isEmpty()) {
                root.remove(filePath);
            } else {
                root.put(filePath, entry);
            }
            save(ctx);
        } catch (Throwable ignored) {
        }
    }

    public static void saveDescription(Context ctx, String filePath, String description) {
        putField(ctx, filePath, "desc", description);
    }

    public static void saveOcr(Context ctx, String filePath, String ocrText) {
        putField(ctx, filePath, "ocr", ocrText);
    }

    public static void saveQr(Context ctx, String filePath, String qrText) {
        putField(ctx, filePath, "qr", qrText);
    }

    public static void saveUserNote(Context ctx, String filePath, String note) {
        putField(ctx, filePath, "note", note);
    }

    public static synchronized JSONObject getEntry(Context ctx, String filePath) {
        if (ctx == null || filePath == null) return null;
        return load(ctx).optJSONObject(filePath);
    }

    /** Tóm tắt ngắn 1 dòng (tối đa ~90 ký tự) để trình đọc màn hình đọc kèm khi vuốt qua tệp. */
    public static String getSpokenSummary(Context ctx, String filePath) {
        JSONObject e = getEntry(ctx, filePath);
        if (e == null) return null;
        String desc = e.optString("desc", "").trim();
        String note = e.optString("note", "").trim();
        String qr = e.optString("qr", "").trim();
        String ocr = e.optString("ocr", "").trim();
        String pick;
        String prefix;
        if (!note.isEmpty()) {
            prefix = "ghi chú: ";
            pick = note;
        } else if (!desc.isEmpty()) {
            prefix = "mô tả AI: ";
            pick = desc;
        } else if (!qr.isEmpty()) {
            prefix = "mã QR: ";
            pick = qr;
        } else if (!ocr.isEmpty()) {
            prefix = "chữ trong ảnh: ";
            pick = ocr;
        } else {
            return null;
        }
        pick = pick.replaceAll("\\s+", " ").trim();
        if (pick.length() > 90) pick = pick.substring(0, 87).trim() + "...";
        return prefix + pick;
    }

    /** Ghép toàn bộ chú thích (mô tả AI, OCR, QR, ghi chú) phục vụ Hỏi đáp thư mục và Tìm kiếm. */
    public static String getCombinedText(Context ctx, String filePath) {
        JSONObject e = getEntry(ctx, filePath);
        if (e == null) return "";
        StringBuilder sb = new StringBuilder();
        appendPart(sb, "Ghi chú", e.optString("note", ""));
        appendPart(sb, "Mô tả ảnh", e.optString("desc", ""));
        appendPart(sb, "Mã QR", e.optString("qr", ""));
        appendPart(sb, "Chữ nhận dạng (OCR)", e.optString("ocr", ""));
        return sb.toString().trim();
    }

    private static void appendPart(StringBuilder sb, String label, String val) {
        if (val == null || val.trim().isEmpty()) return;
        if (sb.length() > 0) sb.append('\n');
        sb.append(label).append(": ").append(val.trim());
    }

    /** Kiểm tra xem tệp có khớp từ khóa đã chuẩn hóa (Fm.fold) trong chú thích hay không. */
    public static boolean matches(Context ctx, String filePath, String foldedQuery) {
        if (foldedQuery == null || foldedQuery.isEmpty()) return false;
        String combined = getCombinedText(ctx, filePath);
        return !combined.isEmpty() && Fm.fold(combined).contains(foldedQuery);
    }

    /** Dọn dẹp các đường dẫn tệp không còn tồn tại để giữ tệp chú thích gọn nhẹ. */
    public static synchronized void pruneMissing(Context ctx) {
        if (ctx == null) return;
        JSONObject root = load(ctx);
        boolean changed = false;
        Iterator<String> it = root.keys();
        java.util.List<String> toRemove = new ArrayListCompat<>();
        while (it.hasNext()) {
            String k = it.next();
            if (!new File(k).exists()) toRemove.add(k);
        }
        for (String k : toRemove) {
            root.remove(k);
            changed = true;
        }
        if (changed) save(ctx);
    }

    private static final class ArrayListCompat<T> extends java.util.ArrayList<T> {}
}
