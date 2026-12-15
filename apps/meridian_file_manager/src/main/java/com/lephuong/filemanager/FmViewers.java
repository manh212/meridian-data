package com.lephuong.filemanager;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Xem và sửa văn bản, đọc chữ trong Word (DOCX), xem ảnh: ngay trong ứng dụng. */
public class FmViewers {

    static final long MAX_EDIT = Long.MAX_VALUE, MAX_READ = Long.MAX_VALUE;

    // =====================================================================
    //  VĂN BẢN
    // =====================================================================

    static String readText(File f, long limit) throws Exception {
        InputStream in = new FileInputStream(f);
        try {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[65536];
            int n;
            long total = 0;
            while ((n = in.read(buf)) > 0 && (limit <= 0 || total < limit)) {
                bo.write(buf, 0, n);
                total += n;
            }
            byte[] b = bo.toByteArray();
            if (b.length >= 3 && (b[0] & 0xff) == 0xEF && (b[1] & 0xff) == 0xBB && (b[2] & 0xff) == 0xBF) {
                return new String(b, 3, b.length - 3, Charset.forName("UTF-8"));
            }
            if (b.length >= 2 && (b[0] & 0xff) == 0xFF && (b[1] & 0xff) == 0xFE) {
                return new String(b, 2, b.length - 2, Charset.forName("UTF-16LE"));
            }
            if (b.length >= 2 && (b[0] & 0xff) == 0xFE && (b[1] & 0xff) == 0xFF) {
                return new String(b, 2, b.length - 2, Charset.forName("UTF-16BE"));
            }
            return new String(b, Charset.forName("UTF-8"));
        } finally {
            in.close();
        }
    }

    /** Ghi vào tệp tạm rồi mới thay, để không mất nội dung nếu đang ghi thì bị dừng. */
    static void writeTextAtomic(File f, String text) throws Exception {
        File tmp = new File(f.getParentFile(), "." + f.getName() + ".dangluu");
        FileOutputStream out = new FileOutputStream(tmp);
        try {
            out.write(text.getBytes("UTF-8"));
            out.getFD().sync();
        } finally {
            out.close();
        }
        long t = System.currentTimeMillis();
        if (f.exists() && !f.delete()) {
            tmp.delete();
            throw new Exception("không thay được tệp cũ");
        }
        if (!tmp.renameTo(f)) throw new Exception("không ghi được tệp");
        f.setLastModified(t);
    }

    /** Xoá thư mục hoặc tệp, bỏ qua lỗi (dùng cho bộ nhớ đệm của ứng dụng). */
    static void deleteQuiet(File f) {
        if (f == null || !f.exists()) return;
        File[] l = f.listFiles();
        if (l != null) for (File c : l) deleteQuiet(c);
        f.delete();
    }

    static void full(Dialog d) {
        try {
            d.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        } catch (Exception ignored) {
        }
    }

    // =====================================================================
    //  WORD (DOCX): lấy chữ, mỗi đoạn một dòng
    // =====================================================================

    private static String decodeXmlEntities(String s) {
        if (s == null || s.indexOf('&') < 0) return s == null ? "" : s;
        StringBuilder out = new StringBuilder(s.length());
        int n = s.length();
        for (int i = 0; i < n; i++) {
            char c = s.charAt(i);
            if (c == '&') {
                int semi = s.indexOf(';', i + 1);
                if (semi > i + 1 && semi - i <= 12) {
                    String ent = s.substring(i + 1, semi);
                    if ("lt".equals(ent)) { out.append('<'); i = semi; continue; }
                    if ("gt".equals(ent)) { out.append('>'); i = semi; continue; }
                    if ("quot".equals(ent)) { out.append('"'); i = semi; continue; }
                    if ("apos".equals(ent)) { out.append('\''); i = semi; continue; }
                    if ("amp".equals(ent)) { out.append('&'); i = semi; continue; }
                    if (ent.startsWith("#")) {
                        try {
                            int cp = (ent.length() > 1 && (ent.charAt(1) == 'x' || ent.charAt(1) == 'X'))
                                    ? Integer.parseInt(ent.substring(2), 16)
                                    : Integer.parseInt(ent.substring(1), 10);
                            if (Character.isValidCodePoint(cp)) {
                                out.appendCodePoint(cp);
                                i = semi;
                                continue;
                            }
                        } catch (Exception ignored) {
                        }
                    }
                }
            }
            out.append(c);
        }
        return out.toString();
    }

    static String docxText(File f) throws Exception {
        ZipFile z = new ZipFile(f);
        try {
            ZipEntry e = z.getEntry("word/document.xml");
            if (e == null) throw new Exception("không phải tệp Word hợp lệ");
            InputStream in = z.getInputStream(e);
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) {
                bo.write(buf, 0, n);
            }
            in.close();
            String xml = bo.toString("UTF-8");
            xml = xml.replaceAll("</w:p>", "\n").replaceAll("</w:tr>", "\n")
                    .replaceAll("<w:tab/>", "\t").replaceAll("<w:br[^>]*/?>", "\n").replaceAll("<w:cr/>", "\n");
            xml = xml.replaceAll("<[^>]+>", "");
            xml = decodeXmlEntities(xml);
            return xml.replaceAll("\n{3,}", "\n\n").trim();
        } finally {
            z.close();
        }
    }

    // =====================================================================
    //  ẢNH
    // =====================================================================

    private static Bitmap applyExifRotation(File f, Bitmap bm) {
        try {
            android.media.ExifInterface ex = new android.media.ExifInterface(f.getAbsolutePath());
            int ori = ex.getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, android.media.ExifInterface.ORIENTATION_NORMAL);
            int deg = 0;
            if (ori == android.media.ExifInterface.ORIENTATION_ROTATE_90) deg = 90;
            else if (ori == android.media.ExifInterface.ORIENTATION_ROTATE_180) deg = 180;
            else if (ori == android.media.ExifInterface.ORIENTATION_ROTATE_270) deg = 270;
            if (deg == 0) return bm;
            android.graphics.Matrix mx = new android.graphics.Matrix();
            mx.postRotate(deg);
            Bitmap rotated = Bitmap.createBitmap(bm, 0, 0, bm.getWidth(), bm.getHeight(), mx, true);
            if (rotated != bm) bm.recycle();
            return rotated;
        } catch (Throwable ignored) {
            return bm;
        }
    }

    static void showImage(Activity a, File f) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getAbsolutePath(), o);
        int sample = 1;
        while (o.outWidth > 0 && o.outHeight > 0
                && ((long) (o.outWidth / sample) * (long) (o.outHeight / sample) * 4L) > 96L * 1024L * 1024L) {
            sample *= 2;
        }
        Bitmap bm = null;
        for (int attempt = 0; attempt < 5 && bm == null; attempt++) {
            BitmapFactory.Options o2 = new BitmapFactory.Options();
            o2.inSampleSize = sample;
            try {
                bm = BitmapFactory.decodeFile(f.getAbsolutePath(), o2);
                if (bm == null) break;
            } catch (OutOfMemoryError oom) {
                sample *= 2;
            }
        }
        if (bm == null) {
            FileActivity.say(a, "Không mở được ảnh này");
            return;
        }
        bm = applyExifRotation(f, bm);
        final Dialog d = new Dialog(a, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        ImageView iv = new ImageView(a);
        iv.setImageBitmap(bm);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        String desc = f.getName() + ", ảnh " + o.outWidth + " nhân " + o.outHeight + " điểm ảnh";
        String taken = FmInfo.imageTaken(f);
        if (taken != null) desc += ", chụp " + taken;
        iv.setContentDescription(desc + ". Chạm đúp để đóng");
        iv.setClickable(true);
        iv.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { d.dismiss(); }
        });
        d.setContentView(iv);
        d.show();
        FileActivity.say(a, desc);
    }
}
