package com.lephuong.filemanager;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.BitmapFactory;
import android.graphics.pdf.PdfRenderer;
import android.media.ExifInterface;
import android.media.MediaMetadataRetriever;
import android.os.Build;
import android.os.ParcelFileDescriptor;

import com.google.android.accessibility.talkback.appstore.PluginHostBridge;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Đọc thông tin đa phương tiện/tài liệu tự nhiên bằng tiếng Việt,
 * Xem trước nhanh (Quick Peek) không cần rời danh sách,
 * và tóm tắt/hỏi đáp cục bộ dự phòng khi chưa cài Local LLM.
 */
public final class FmQuickPeek {

    private static final Pattern CAM_PAT = Pattern.compile(
            "(?i)(IMG|VID|PXL|Screenshot|MVIMG|DCIM)[_-]?(\\d{4})(\\d{2})(\\d{2})[_-](\\d{2})(\\d{2})(\\d{2})");
    private static final Pattern BARE_DATE_PAT = Pattern.compile(
            "^(\\d{4})(\\d{2})(\\d{2})[_-](\\d{2})(\\d{2})(\\d{2})");

    private FmQuickPeek() {}

    /** Chuẩn hóa tên tệp máy ảnh (IMG_20261208_170512.jpg -> "Ảnh chụp ngày 8 tháng 12 lúc 17 giờ 5 phút"). */
    public static String friendlyCameraName(String name) {
        if (name == null || name.isEmpty()) return null;
        Matcher m = CAM_PAT.matcher(name);
        String prefix = "Tệp";
        int y, mo, d, hh, mm;
        if (m.find()) {
            String tag = m.group(1).toUpperCase(Locale.ROOT);
            if ("VID".equals(tag)) prefix = "Video quay";
            else if ("SCREENSHOT".equals(tag)) prefix = "Ảnh chụp màn hình";
            else prefix = "Ảnh chụp";
            y = Integer.parseInt(m.group(2));
            mo = Integer.parseInt(m.group(3));
            d = Integer.parseInt(m.group(4));
            hh = Integer.parseInt(m.group(5));
            mm = Integer.parseInt(m.group(6));
        } else {
            Matcher b = BARE_DATE_PAT.matcher(name);
            if (!b.find()) return null;
            String cat = Fm.category(new File(name));
            prefix = Fm.CAT_VIDEO.equals(cat) ? "Video quay" : (Fm.CAT_IMAGE.equals(cat) ? "Ảnh chụp" : "Tệp tạo");
            y = Integer.parseInt(b.group(1));
            mo = Integer.parseInt(b.group(2));
            d = Integer.parseInt(b.group(3));
            hh = Integer.parseInt(b.group(4));
            mm = Integer.parseInt(b.group(5));
        }
        if (mo < 1 || mo > 12 || d < 1 || d > 31 || hh > 23 || mm > 59) return null;
        return prefix + " ngày " + d + " tháng " + mo + " năm " + y + " lúc " + hh + " giờ " + mm + " phút";
    }

    /** Đếm số trang PDF bằng PdfRenderer (API 21+). Trả về -1 nếu không đọc được. */
    public static int pdfPageCount(File f) {
        if (f == null || !f.isFile() || Build.VERSION.SDK_INT < 21) return -1;
        ParcelFileDescriptor pfd = null;
        PdfRenderer r = null;
        try {
            pfd = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
            r = new PdfRenderer(pfd);
            return r.getPageCount();
        } catch (Throwable ignored) {
            return -1;
        } finally {
            try { if (r != null) r.close(); } catch (Throwable ignored) {}
            try { if (pfd != null) pfd.close(); } catch (Throwable ignored) {}
        }
    }

    /** Trích chữ cơ bản từ tệp PDF (luồng văn bản ASCII/UTF-8), hoặc trả về rỗng nếu là PDF ảnh quét. */
    public static String extractPdfTextLight(File f, int maxChars) {
        if (f == null || !f.isFile()) return "";
        try {
            String raw = FmViewers.readText(f, FmViewers.MAX_READ);
            StringBuilder sb = new StringBuilder();
            Matcher m = Pattern.compile("\\(([^()\\\\]{2,200})\\)\\s*Tj").matcher(raw);
            while (m.find() && (maxChars <= 0 || sb.length() < maxChars)) {
                String seg = m.group(1).trim();
                if (seg.length() >= 2 && isReadableText(seg)) {
                    if (sb.length() > 0) sb.append(' ');
                    sb.append(seg);
                }
            }
            return sb.toString().trim();
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static boolean isReadableText(String s) {
        int good = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isLetterOrDigit(c) || c == ' ' || c == '.' || c == ',' || c == ':' || c == '-') good++;
        }
        return good * 2 >= s.length();
    }

    /** Đọc nội dung văn bản thống nhất cho .txt, .md, .docx, .pdf (phục vụ Quick Peek, Tóm tắt, Hỏi đáp). */
    public static String readDocumentText(Context c, File f, int maxChars) {
        if (f == null || !f.isFile()) return "";
        String ext = Fm.ext(f.getName());
        try {
            String text;
            if ("docx".equals(ext)) {
                text = FmViewers.docxText(f);
            } else if ("pdf".equals(ext)) {
                text = extractPdfTextLight(f, maxChars);
                if ((text == null || text.trim().length() < 25) && c != null) {
                    text = FmDocumentReader.extractFullPdfText(c, f, true, 5);
                }
            } else if ("epub".equals(ext)) {
                text = FmDocumentReader.extractFullEpubText(f, 30);
            } else if ("csv".equals(ext) || "tsv".equals(ext) || "xlsx".equals(ext)) {
                text = FmTableReader.readTableText(f, 0, null, 200);
            } else if (Fm.CAT_IMAGE.equals(Fm.category(f)) && c != null) {
                String noteText = FmNotesStore.getCombinedText(c, f.getAbsolutePath());
                String ocr = ReaderAccess.enabled(c) ? PluginHostBridge.recognizeImageText(c, f) : null;
                if (noteText != null && !noteText.isEmpty() && ocr != null && !ocr.trim().isEmpty()) {
                    text = noteText + "\n" + ocr.trim();
                } else if (noteText != null && !noteText.isEmpty()) {
                    text = noteText;
                } else {
                    text = ocr == null ? "" : ocr;
                }
            } else {
                text = FmViewers.readText(f, FmViewers.MAX_READ);
            }
            if (text == null) return "";
            text = text.trim();
            return (maxChars > 0 && text.length() > maxChars) ? text.substring(0, maxChars) : text;
        } catch (Throwable ignored) {
            return "";
        }
    }

    /** Xem trước nhanh (Quick Peek) trả về 1 đoạn văn ngắn gọn, dễ nghe cho trình đọc màn hình. */
    public static String peek(Context c, File f) {
        if (f == null || !f.exists()) return "Tệp không còn tồn tại";
        if (f.isDirectory()) {
            String[] list = f.list();
            int n = list == null ? 0 : list.length;
            return "Thư mục " + f.getName() + ", có " + n + " mục.";
        }
        String cat = Fm.category(f), ext = Fm.ext(f.getName());
        if (Fm.CAT_TEXT.equals(cat) || "docx".equals(ext)) {
            String t = readDocumentText(c, f, 1200);
            String preview = firstLines(t, 3, 280);
            return preview.isEmpty() ? f.getName() + ", tệp trống." : f.getName() + ". " + preview;
        }
        if ("pdf".equals(ext)) {
            int pages = pdfPageCount(f);
            String t = extractPdfTextLight(f, 800);
            String head = f.getName() + (pages > 0 ? ", " + pages + " trang" : "") + ", " + Fm.size(f.length());
            String preview = firstLines(t, 3, 240);
            return preview.isEmpty() ? head + ". PDF dạng ảnh hoặc mã hoá." : head + ". " + preview;
        }
        if (Fm.CAT_AUDIO.equals(cat) || Fm.CAT_VIDEO.equals(cat)) {
            return peekMedia(f, Fm.CAT_VIDEO.equals(cat));
        }
        if (Fm.CAT_IMAGE.equals(cat) && !"svg".equals(ext)) {
            return peekImage(f);
        }
        if ("apk".equals(ext) && c != null) {
            return peekApk(c, f);
        }
        if ("zip".equals(ext)) {
            try {
                List<FmZip.Entry> en = FmZip.list(f);
                return f.getName() + ", tệp nén ZIP có " + en.size() + " mục, " + Fm.size(f.length()) + ".";
            } catch (Throwable ignored) {
            }
        }
        return f.getName() + ", " + Fm.typeName(f) + ", " + Fm.size(f.length()) + ", sửa " + Fm.date(f.lastModified()) + ".";
    }

    private static String peekMedia(File f, boolean isVideo) {
        MediaMetadataRetriever mmr = new MediaMetadataRetriever();
        try {
            mmr.setDataSource(f.getAbsolutePath());
            String durStr = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            String artist = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST);
            String album = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM);
            String title = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE);
            String bitrate = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE);
            String w = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH);
            String h = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT);
            StringBuilder sb = new StringBuilder();
            sb.append(title != null && !title.trim().isEmpty() ? title.trim() : f.getName());
            if (artist != null && !artist.trim().isEmpty()) sb.append(", ca sĩ ").append(artist.trim());
            if (album != null && !album.trim().isEmpty()) sb.append(", album ").append(album.trim());
            if (durStr != null) {
                long ms = Long.parseLong(durStr);
                if (ms > 0) sb.append(", dài ").append(Fm.duration((int) Math.min(ms, Integer.MAX_VALUE)));
            }
            if (isVideo && w != null && h != null) sb.append(", ").append(w).append(" nhân ").append(h);
            if (bitrate != null) {
                long bps = Long.parseLong(bitrate);
                if (bps >= 1000) sb.append(", ").append(bps / 1000).append(" kbps");
            }
            sb.append(", ").append(Fm.size(f.length())).append(".");
            return sb.toString();
        } catch (Throwable ignored) {
            return f.getName() + ", " + Fm.size(f.length()) + ".";
        } finally {
            try { mmr.release(); } catch (Throwable ignored) {}
        }
    }

    private static String peekImage(File f) {
        StringBuilder sb = new StringBuilder(f.getName());
        String cam = friendlyCameraName(f.getName());
        if (cam != null) sb.append(", ").append(cam);
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(f.getAbsolutePath(), o);
            if (o.outWidth > 0 && o.outHeight > 0) {
                sb.append(", độ phân giải ").append(o.outWidth).append(" nhân ").append(o.outHeight);
            }
        } catch (Throwable ignored) {
        }
        try {
            ExifInterface ex = new ExifInterface(f.getAbsolutePath());
            String dt = ex.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL);
            String model = ex.getAttribute(ExifInterface.TAG_MODEL);
            if (dt != null && !dt.trim().isEmpty()) sb.append(", chụp lúc ").append(dt.trim());
            if (model != null && !model.trim().isEmpty()) sb.append(", máy ").append(model.trim());
        } catch (Throwable ignored) {
        }
        sb.append(", ").append(Fm.size(f.length())).append(".");
        return sb.toString();
    }

    private static String peekApk(Context c, File f) {
        try {
            PackageManager pm = c.getPackageManager();
            PackageInfo pi = pm.getPackageArchiveInfo(f.getAbsolutePath(), 0);
            if (pi == null) return f.getName() + ", tệp cài đặt APK, " + Fm.size(f.length()) + ".";
            String label = f.getName();
            ApplicationInfo ai = pi.applicationInfo;
            if (ai != null) {
                ai.sourceDir = f.getAbsolutePath();
                ai.publicSourceDir = f.getAbsolutePath();
                CharSequence cs = pm.getApplicationLabel(ai);
                if (cs != null && cs.length() > 0) label = cs.toString();
            }
            return label + ", gói " + pi.packageName + ", phiên bản " + (pi.versionName == null ? "?" : pi.versionName)
                    + ", " + Fm.size(f.length()) + ".";
        } catch (Throwable ignored) {
            return f.getName() + ", tệp cài đặt APK, " + Fm.size(f.length()) + ".";
        }
    }

    public static String firstLines(String text, int maxLines, int maxChars) {
        if (text == null || text.trim().isEmpty()) return "";
        String[] lines = text.split("\\r?\\n");
        StringBuilder sb = new StringBuilder();
        int count = 0;
        for (String ln : lines) {
            String t = ln.trim();
            if (t.isEmpty()) continue;
            if (sb.length() > 0) sb.append(". ");
            sb.append(t);
            count++;
            if (count >= maxLines || sb.length() >= maxChars) break;
        }
        String out = sb.toString();
        return out.length() > maxChars ? out.substring(0, maxChars) + "..." : out;
    }

    /** Tóm tắt trích xuất 3-5 ý chính cục bộ (dùng khi chưa cài Local LLM). */
    public static String extractiveSummary(String text, int maxPoints) {
        if (text == null || text.trim().isEmpty()) return "";
        String[] raw = text.replace("\r", "").split("(?<=[.!?\\n])\\s+");
        List<String> sentences = new ArrayList<>();
        for (String s : raw) {
            String t = s.trim().replaceAll("\\s+", " ");
            if (t.length() >= 15) sentences.add(t);
        }
        if (sentences.isEmpty()) return firstLines(text, maxPoints, 400);
        int pick = Math.min(maxPoints, sentences.size());
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < pick; i++) {
            sb.append("- ").append(sentences.get(i)).append("\n");
        }
        return sb.toString().trim();
    }

    /** Hỏi đáp tìm đoạn khớp tốt nhất trong tệp (dự phòng khi chưa cài Local LLM). */
    public static String answerLocalFallback(String text, String question) {
        if (text == null || text.trim().isEmpty()) return "Tệp không có nội dung văn bản.";
        String[] qTokens = Fm.fold(question).split("[^a-z0-9]+");
        String[] lines = text.replace("\r", "").split("\\n+|(?<=[.!?])\\s+");
        final List<String> scored = new ArrayList<>();
        final List<Integer> scores = new ArrayList<>();
        for (String ln : lines) {
            String t = ln.trim();
            if (t.length() < 4) continue;
            String folded = Fm.fold(t);
            int score = 0;
            for (String tok : qTokens) {
                if (tok.length() >= 2 && folded.contains(tok)) score++;
            }
            if (score > 0) {
                scored.add(t);
                scores.add(score);
            }
        }
        if (scored.isEmpty()) return "Không tìm thấy đoạn nào khớp câu hỏi trong tệp.";
        List<Integer> idx = new ArrayList<>();
        for (int i = 0; i < scored.size(); i++) idx.add(i);
        Collections.sort(idx, new Comparator<Integer>() {
            public int compare(Integer a, Integer b) { return Integer.compare(scores.get(b), scores.get(a)); }
        });
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < Math.min(3, idx.size()); i++) {
            if (sb.length() > 0) sb.append("\n");
            sb.append("- ").append(scored.get(idx.get(i)));
        }
        return sb.toString();
    }
}
