package com.lephuong.filemanager;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.pdf.PdfRenderer;
import android.os.Build;
import android.os.ParcelFileDescriptor;

import com.google.android.accessibility.talkback.appstore.PluginHostBridge;

import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserFactory;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Trình đọc PDF và EPUB tối ưu cho trình đọc màn hình Meridian:
 * - Trích chữ theo từng trang (PDF) hoặc từng chương (EPUB)
 * - Tự động gọi OCR (offline_ocr) nếu trang PDF là ảnh chụp / scan không có lớp chữ
 * - Nhớ trang / chương đang đọc dở trong SharedPreferences
 * - Hỗ trợ nhảy tới trang/chương, mở trong Trình soạn thảo Meridian và xuất toàn bộ sang .txt
 */
public final class FmDocumentReader {

    public static final class Chapter {
        public final int index;
        public final String title;
        public final String entryPath;

        public Chapter(int index, String title, String entryPath) {
            this.index = index;
            this.title = title;
            this.entryPath = entryPath;
        }
    }

    public static boolean isPdf(File f) {
        return f != null && "pdf".equals(Fm.ext(f.getName()));
    }

    public static boolean isEpub(File f) {
        return f != null && "epub".equals(Fm.ext(f.getName()));
    }

    public static boolean isSupported(File f) {
        return isPdf(f) || isEpub(f);
    }

    // =========================================================================
    //  NHỚ VỊ TRÍ ĐỌC DỞ (TRANG PDF / CHƯƠNG EPUB)
    // =========================================================================

    private static String posKey(File f) {
        return "doc_pos_" + f.getAbsolutePath();
    }

    public static int getSavedPosition(Context ctx, File f) {
        if (ctx == null || f == null) return 0;
        SharedPreferences p = ctx.getSharedPreferences(Fm.PREFS, Context.MODE_PRIVATE);
        return Math.max(0, p.getInt(posKey(f), 0));
    }

    public static void savePosition(Context ctx, File f, int zeroBasedIndex) {
        if (ctx == null || f == null) return;
        SharedPreferences p = ctx.getSharedPreferences(Fm.PREFS, Context.MODE_PRIVATE);
        p.edit().putInt(posKey(f), Math.max(0, zeroBasedIndex)).apply();
    }

    public static String savedPositionLabel(Context ctx, File f) {
        if (ctx == null || f == null || !isSupported(f)) return null;
        int saved = getSavedPosition(ctx, f);
        if (saved <= 0) return null;
        return isPdf(f) ? ("đang đọc dở trang " + (saved + 1)) : ("đang đọc dở chương " + (saved + 1));
    }

    // =========================================================================
    //  PDF: ĐẾM TRANG, TRÍCH CHỮ & TỰ ĐỘNG OCR KHI TRANG LÀ ẢNH CHỤP
    // =========================================================================

    public static int pdfPageCount(File f) {
        if (f == null || !f.isFile()) return 0;
        if (Build.VERSION.SDK_INT >= 21) {
            ParcelFileDescriptor pfd = null;
            PdfRenderer renderer = null;
            try {
                pfd = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
                renderer = new PdfRenderer(pfd);
                int count = renderer.getPageCount();
                if (count > 0) return count;
            } catch (Throwable ignored) {
            } finally {
                if (renderer != null) try { renderer.close(); } catch (Throwable ignored) {}
                if (pfd != null) try { pfd.close(); } catch (Throwable ignored) {}
            }
        }
        return FmQuickPeek.pdfPageCount(f);
    }

    /**
     * Trích chữ của một trang PDF (0-based). Nếu trang không có lớp chữ (ảnh chụp/scan)
     * và allowOcr = true, tự động kết xuất trang thành ảnh rồi gọi PluginHostBridge.recognizeImageText.
     */
    public static String extractPdfPageText(Context ctx, File f, int pageIndex, boolean allowOcr) {
        int total = pdfPageCount(f);
        if (total <= 0) return "";
        int idx = Math.max(0, Math.min(pageIndex, total - 1));

        // 1. Thử trích chữ nhẹ theo từng trang nếu có thể
        String light = extractPdfPageLight(f, idx, total);
        if (light != null && light.trim().length() >= 25) {
            return light.trim();
        }

        // 2. Nếu là ảnh chụp/scan -> tự động kết xuất trang bằng PdfRenderer rồi gọi OCR
        if (allowOcr && ctx != null && Build.VERSION.SDK_INT >= 21) {
            String ocr = ocrPdfPage(ctx, f, idx);
            if (ocr != null && !ocr.trim().isEmpty()) {
                return "[OCR trang " + (idx + 1) + "]\n" + ocr.trim();
            }
        }
        return light == null ? "" : light.trim();
    }

    /**
     * Trích toàn bộ văn bản PDF (tối đa maxPages trang) để mở trong Trình soạn thảo hoặc xuất .txt.
     */
    public static String extractFullPdfText(Context ctx, File f, boolean allowOcr, int maxPages) {
        int total = pdfPageCount(f);
        if (total <= 0) return "";
        int limit = maxPages > 0 ? Math.min(total, maxPages) : total;

        // Thử trích nhanh toàn bộ trước nếu không cần OCR từng trang
        String allLight = FmQuickPeek.extractPdfTextLight(f, 500000);
        boolean hasGoodTextLayer = allLight != null && allLight.trim().length() >= Math.min(total * 30, 120);

        StringBuilder sb = new StringBuilder();
        sb.append(f.getName()).append(" (").append(total).append(" trang)\n\n");

        if (hasGoodTextLayer && !allowOcr) {
            sb.append(allLight.trim());
            return sb.toString();
        }

        for (int i = 0; i < limit; i++) {
            String pageText = extractPdfPageText(ctx, f, i, allowOcr);
            sb.append("=== Trang ").append(i + 1).append(" / ").append(total).append(" ===\n");
            if (pageText.isEmpty()) {
                sb.append("(Trang trống hoặc không nhận dạng được chữ)\n\n");
            } else {
                sb.append(pageText).append("\n\n");
            }
        }
        if (limit < total) {
            sb.append("... (còn ").append(total - limit).append(" trang chưa trích)\n");
        }
        return sb.toString().trim();
    }

    private static String extractPdfPageLight(File f, int pageIndex, int totalPages) {
        // Trích văn bản nhẹ rồi chia tương đối theo tỷ lệ trang khi PDF dùng stream chung
        String all = FmQuickPeek.extractPdfTextLight(f, 400000);
        if (all == null || all.trim().isEmpty()) return "";
        if (totalPages <= 1) return all.trim();
        String[] paras = all.split("\n+");
        if (paras.length < totalPages) {
            return pageIndex == 0 ? all.trim() : "";
        }
        int start = (int) ((long) pageIndex * paras.length / totalPages);
        int end = (int) ((long) (pageIndex + 1) * paras.length / totalPages);
        if (end <= start) end = Math.min(paras.length, start + 1);
        StringBuilder sb = new StringBuilder();
        for (int i = start; i < end; i++) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(paras[i]);
        }
        return sb.toString().trim();
    }

    private static String ocrPdfPage(Context ctx, File f, int pageIndex) {
        if (!ReaderAccess.enabled(ctx)) return "";
        if (Build.VERSION.SDK_INT < 21) return "";
        ParcelFileDescriptor pfd = null;
        PdfRenderer renderer = null;
        PdfRenderer.Page page = null;
        Bitmap bmp = null;
        File tmp = null;
        try {
            pfd = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
            renderer = new PdfRenderer(pfd);
            if (pageIndex < 0 || pageIndex >= renderer.getPageCount()) return "";
            page = renderer.openPage(pageIndex);
            int w = page.getWidth();
            int h = page.getHeight();
            float scale = 2.0f;
            int maxDim = Math.max(w, h);
            if (maxDim * scale > 1800) {
                scale = 1800f / Math.max(1, maxDim);
            }
            int bw = Math.max(100, Math.round(w * scale));
            int bh = Math.max(100, Math.round(h * scale));
            bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bmp);
            canvas.drawColor(Color.WHITE);
            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);

            tmp = new File(ctx.getCacheDir(), "fm_pdf_ocr_" + System.currentTimeMillis() + "_" + pageIndex + ".png");
            try (FileOutputStream fos = new FileOutputStream(tmp)) {
                bmp.compress(Bitmap.CompressFormat.PNG, 95, fos);
            }
            String text = PluginHostBridge.recognizeImageText(ctx, tmp);
            return text == null ? "" : text.trim();
        } catch (Throwable ignored) {
            return "";
        } finally {
            if (tmp != null) try { tmp.delete(); } catch (Throwable ignored) {}
            if (bmp != null) try { bmp.recycle(); } catch (Throwable ignored) {}
            if (page != null) try { page.close(); } catch (Throwable ignored) {}
            if (renderer != null) try { renderer.close(); } catch (Throwable ignored) {}
            if (pfd != null) try { pfd.close(); } catch (Throwable ignored) {}
        }
    }

    // =========================================================================
    //  EPUB: DANH SÁCH CHƯƠNG & TRÍCH CHỮ SẠCH TỪ XHTML
    // =========================================================================

    public static List<Chapter> listEpubChapters(File f) {
        List<Chapter> out = new ArrayList<>();
        if (f == null || !f.isFile()) return out;
        try (ZipFile zip = new ZipFile(f)) {
            String opfPath = findOpfPath(zip);
            if (opfPath == null) return fallbackHtmlChapters(zip);
            String baseDir = "";
            int slash = opfPath.lastIndexOf('/');
            if (slash >= 0) baseDir = opfPath.substring(0, slash + 1);

            ZipEntry opfEntry = zip.getEntry(opfPath);
            if (opfEntry == null) return fallbackHtmlChapters(zip);

            Map<String, String> manifest = new HashMap<>();
            List<String> spineIds = new ArrayList<>();
            parseOpf(zip.getInputStream(opfEntry), manifest, spineIds);

            int idx = 0;
            for (String idref : spineIds) {
                String href = manifest.get(idref);
                if (href == null || href.isEmpty()) continue;
                int hash = href.indexOf('#');
                if (hash >= 0) href = href.substring(0, hash);
                String fullPath = normalizeZipPath(baseDir + href);
                ZipEntry ze = zip.getEntry(fullPath);
                if (ze == null) continue;
                String title = extractHtmlTitle(readZipUtf8(zip, ze, 8192));
                if (title.isEmpty()) title = "Chương " + (idx + 1);
                out.add(new Chapter(idx, title, fullPath));
                idx++;
            }
            if (out.isEmpty()) return fallbackHtmlChapters(zip);
        } catch (Throwable ignored) {
        }
        return out;
    }

    public static String extractEpubChapterText(File f, Chapter ch) {
        if (f == null || ch == null) return "";
        try (ZipFile zip = new ZipFile(f)) {
            ZipEntry ze = zip.getEntry(ch.entryPath);
            if (ze == null) return "";
            String html = readZipUtf8(zip, ze, 512 * 1024);
            return htmlToPlainText(html);
        } catch (Throwable ignored) {
            return "";
        }
    }

    public static String extractFullEpubText(File f, int maxChapters) {
        List<Chapter> chapters = listEpubChapters(f);
        if (chapters.isEmpty()) return "";
        int limit = maxChapters > 0 ? Math.min(chapters.size(), maxChapters) : chapters.size();
        StringBuilder sb = new StringBuilder();
        sb.append(f.getName()).append(" (").append(chapters.size()).append(" chương)\n\n");
        try (ZipFile zip = new ZipFile(f)) {
            for (int i = 0; i < limit; i++) {
                Chapter ch = chapters.get(i);
                ZipEntry ze = zip.getEntry(ch.entryPath);
                if (ze == null) continue;
                String body = htmlToPlainText(readZipUtf8(zip, ze, 512 * 1024));
                if (body.isEmpty()) continue;
                sb.append("=== Chương ").append(i + 1).append(": ").append(ch.title).append(" ===\n");
                sb.append(body).append("\n\n");
            }
        } catch (Throwable ignored) {
        }
        if (limit < chapters.size()) {
            sb.append("... (còn ").append(chapters.size() - limit).append(" chương chưa trích)\n");
        }
        return sb.toString().trim();
    }

    private static List<Chapter> fallbackHtmlChapters(ZipFile zip) {
        List<Chapter> out = new ArrayList<>();
        java.util.Enumeration<? extends ZipEntry> en = zip.entries();
        List<String> names = new ArrayList<>();
        while (en.hasMoreElements()) {
            ZipEntry ze = en.nextElement();
            if (ze.isDirectory()) continue;
            String n = ze.getName().toLowerCase(Locale.ROOT);
            if (n.endsWith(".xhtml") || n.endsWith(".html") || n.endsWith(".htm")) {
                names.add(ze.getName());
            }
        }
        java.util.Collections.sort(names);
        for (int i = 0; i < names.size(); i++) {
            out.add(new Chapter(i, "Phần " + (i + 1), names.get(i)));
        }
        return out;
    }

    private static String findOpfPath(ZipFile zip) {
        try {
            ZipEntry ce = zip.getEntry("META-INF/container.xml");
            if (ce == null) return null;
            XmlPullParser xp = XmlPullParserFactory.newInstance().newPullParser();
            xp.setInput(zip.getInputStream(ce), "UTF-8");
            int ev = xp.getEventType();
            while (ev != XmlPullParser.END_DOCUMENT) {
                if (ev == XmlPullParser.START_TAG && "rootfile".equalsIgnoreCase(xp.getName())) {
                    String fp = xp.getAttributeValue(null, "full-path");
                    if (fp != null && !fp.isEmpty()) return fp;
                }
                ev = xp.next();
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static void parseOpf(InputStream in, Map<String, String> manifest, List<String> spineIds) {
        try {
            XmlPullParser xp = XmlPullParserFactory.newInstance().newPullParser();
            xp.setInput(in, "UTF-8");
            int ev = xp.getEventType();
            while (ev != XmlPullParser.END_DOCUMENT) {
                if (ev == XmlPullParser.START_TAG) {
                    String tag = xp.getName();
                    if ("item".equalsIgnoreCase(tag)) {
                        String id = xp.getAttributeValue(null, "id");
                        String href = xp.getAttributeValue(null, "href");
                        if (id != null && href != null) manifest.put(id, href);
                    } else if ("itemref".equalsIgnoreCase(tag)) {
                        String idref = xp.getAttributeValue(null, "idref");
                        if (idref != null && !idref.isEmpty()) spineIds.add(idref);
                    }
                }
                ev = xp.next();
            }
        } catch (Throwable ignored) {
        } finally {
            try { in.close(); } catch (Throwable ignored) {}
        }
    }

    private static String normalizeZipPath(String p) {
        String[] parts = p.replace('\\', '/').split("/");
        List<String> stack = new ArrayList<>();
        for (String s : parts) {
            if (s.isEmpty() || ".".equals(s)) continue;
            if ("..".equals(s)) {
                if (!stack.isEmpty()) stack.remove(stack.size() - 1);
            } else {
                stack.add(s);
            }
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < stack.size(); i++) {
            if (i > 0) sb.append('/');
            sb.append(stack.get(i));
        }
        return sb.toString();
    }

    private static String readZipUtf8(ZipFile zip, ZipEntry ze, int maxBytes) {
        try (InputStream in = zip.getInputStream(ze)) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int total = 0, n;
            while ((n = in.read(buf)) > 0 && total < maxBytes) {
                int take = Math.min(n, maxBytes - total);
                bos.write(buf, 0, take);
                total += take;
            }
            return new String(bos.toByteArray(), StandardCharsets.UTF_8);
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static final Pattern P_HEADING = Pattern.compile("(?is)<(h1|h2|h3|title)[^>]*>(.*?)</\\1>");
    private static final Pattern P_STRIP_BLOCK = Pattern.compile("(?is)<(script|style|head)[^>]*>.*?</\\1>");
    private static final Pattern P_LINE_BREAK = Pattern.compile("(?i)<(br\\s*/?|/p|/div|/h[1-6]|/li|/tr)>");
    private static final Pattern P_ANY_TAG = Pattern.compile("(?s)<[^>]+>");
    private static final Pattern P_NUM_ENTITY = Pattern.compile("&#(x?[0-9a-fA-F]+);");

    static String extractHtmlTitle(String html) {
        if (html == null || html.isEmpty()) return "";
        Matcher m = P_HEADING.matcher(html);
        while (m.find()) {
            String t = decodeEntities(P_ANY_TAG.matcher(m.group(2)).replaceAll(" ")).replaceAll("\\s+", " ").trim();
            if (!t.isEmpty() && t.length() <= 120) return t;
        }
        return "";
    }

    public static String htmlToPlainText(String html) {
        if (html == null || html.isEmpty()) return "";
        String s = P_STRIP_BLOCK.matcher(html).replaceAll(" ");
        s = P_LINE_BREAK.matcher(s).replaceAll("\n");
        s = P_ANY_TAG.matcher(s).replaceAll(" ");
        s = decodeEntities(s);
        String[] lines = s.split("\n");
        StringBuilder out = new StringBuilder();
        for (String line : lines) {
            String t = line.replace('\u00A0', ' ').replaceAll("[ \\t\\r]+", " ").trim();
            if (t.isEmpty()) continue;
            if (out.length() > 0) out.append("\n\n");
            out.append(t);
        }
        return out.toString().trim();
    }

    private static String decodeEntities(String s) {
        if (s == null || !s.contains("&")) return s == null ? "" : s;
        String r = s.replace("&nbsp;", " ")
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&apos;", "'")
                .replace("&#39;", "'")
                .replace("&mdash;", "—")
                .replace("&ndash;", "–")
                .replace("&hellip;", "…");
        Matcher m = P_NUM_ENTITY.matcher(r);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String code = m.group(1);
            try {
                int cp = code.startsWith("x") || code.startsWith("X")
                        ? Integer.parseInt(code.substring(1), 16)
                        : Integer.parseInt(code, 10);
                m.appendReplacement(sb, Matcher.quoteReplacement(new String(Character.toChars(cp))));
            } catch (Throwable ignored) {
                m.appendReplacement(sb, "");
            }
        }
        m.appendTail(sb);
        return sb.toString();
    }

    /** Xuất văn bản đã trích ra tệp .txt cùng thư mục (tự đặt tên không trùng). */
    public static File exportToTxt(File sourceFile, String text) throws Exception {
        File dir = sourceFile.getParentFile();
        if (dir == null || !dir.canWrite()) dir = Fm.internalRoot();
        String base = sourceFile.getName();
        int dot = base.lastIndexOf('.');
        if (dot > 0) base = base.substring(0, dot);
        File out = Fm.unique(dir, base + ".txt");
        FmViewers.writeTextAtomic(out, text == null ? "" : text);
        return out;
    }
}
