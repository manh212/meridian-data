package com.lephuong.filemanager;

import android.content.Context;
import android.graphics.BitmapFactory;
import android.media.ExifInterface;
import android.media.MediaMetadataRetriever;
import android.os.Build;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;

/** Thuộc tính của tệp hoặc thư mục, giống hộp Properties của Windows. Chạy ở luồng nền. */
public class FmInfo {

    static String properties(Context c, File f) {
        StringBuilder b = new StringBuilder();
        b.append("Tên: ").append(f.getName()).append('\n');
        b.append("Loại: ").append(Fm.typeName(f)).append('\n');
        b.append("Vị trí: ").append(Fm.spokenPath(c, f.getParentFile() != null ? f.getParentFile() : f)).append('\n');
        if (f.isDirectory()) {
            long[] counts = new long[2];
            long size = Fm.folderSize(f, counts, 0);
            b.append("Dung lượng: ").append(Fm.size(size)).append('\n');
            b.append("Gồm: ").append(counts[0]).append(" tệp, ").append(counts[1]).append(" thư mục\n");
        } else {
            b.append("Dung lượng: ").append(Fm.size(f.length())).append('\n');
        }
        if (Build.VERSION.SDK_INT >= 26) {
            try {
                BasicFileAttributes at = Files.readAttributes(f.toPath(), BasicFileAttributes.class);
                long cr = at.creationTime().toMillis();
                if (cr > 0 && cr != f.lastModified()) b.append("Ngày tạo: ").append(Fm.dateFull(cr)).append('\n');
            } catch (Exception ignored) {
            }
        }
        b.append("Ngày sửa: ").append(Fm.dateFull(f.lastModified())).append('\n');
        String cat = Fm.category(f);
        if (Fm.CAT_AUDIO.equals(cat) || Fm.CAT_VIDEO.equals(cat)) b.append(media(f));
        if (Fm.CAT_IMAGE.equals(cat)) b.append(image(f));
        b.append("Quyền: ").append(f.canRead() ? "đọc được" : "không đọc được")
                .append(", ").append(f.canWrite() ? "ghi được" : "chỉ đọc").append('\n');
        if (f.getName().startsWith(".")) b.append("Mục ẩn (tên bắt đầu bằng dấu chấm)\n");
        b.append("Đường dẫn đầy đủ: ").append(f.getAbsolutePath());
        return b.toString();
    }

    static String media(File f) {
        StringBuilder b = new StringBuilder();
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(f.getAbsolutePath());
            add(b, "Tiêu đề", r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE));
            add(b, "Nghệ sĩ", r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST));
            add(b, "Album", r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM));
            String dur = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            if (dur != null) add(b, "Thời lượng", Fm.duration(Long.parseLong(dur)));
            String br = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE);
            if (br != null) add(b, "Tốc độ bit", (Long.parseLong(br) / 1000) + " kbps");
            String w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH);
            String h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT);
            if (w != null && h != null) add(b, "Độ phân giải", w + " nhân " + h);
        } catch (Exception ignored) {
        } finally {
            try {
                r.release();
            } catch (Exception ignored) {
            }
        }
        return b.toString();
    }

    static String image(File f) {
        StringBuilder b = new StringBuilder();
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getAbsolutePath(), o);
        if (o.outWidth > 0) add(b, "Kích thước ảnh", o.outWidth + " nhân " + o.outHeight + " điểm ảnh");
        add(b, "Ngày chụp", imageTaken(f));
        try {
            ExifInterface ex = new ExifInterface(f.getAbsolutePath());
            String make = ex.getAttribute(ExifInterface.TAG_MAKE), model = ex.getAttribute(ExifInterface.TAG_MODEL);
            if (model != null) add(b, "Máy chụp", (make != null && !model.startsWith(make) ? make + " " : "") + model);
        } catch (Exception ignored) {
        }
        return b.toString();
    }

    /** "12/11/2026 14:05" hoặc null. */
    static String imageTaken(File f) {
        try {
            ExifInterface ex = new ExifInterface(f.getAbsolutePath());
            String d = ex.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL);
            if (d == null) d = ex.getAttribute(ExifInterface.TAG_DATETIME);
            if (d == null || d.length() < 16) return null;
            // "2026:11:12 14:05:33"
            return d.substring(8, 10) + "/" + d.substring(5, 7) + "/" + d.substring(0, 4) + " " + d.substring(11, 16);
        } catch (Exception e) {
            return null;
        }
    }

    private static void add(StringBuilder b, String k, String v) {
        if (v != null && v.trim().length() > 0) b.append(k).append(": ").append(v.trim()).append('\n');
    }

    /** Mã băm MD5 hoặc SHA-256 (để so tệp trùng, kiểm tra tải về đúng). */
    static String hash(File f, String algo) throws Exception {
        MessageDigest md = MessageDigest.getInstance(algo);
        InputStream in = new BufferedInputStream(new FileInputStream(f), 262144);
        try {
            byte[] buf = new byte[262144];
            int n;
            while ((n = in.read(buf)) > 0) {
                if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
                md.update(buf, 0, n);
            }
        } finally {
            in.close();
        }
        StringBuilder b = new StringBuilder();
        for (byte x : md.digest()) b.append(String.format("%02x", x & 0xff));
        return b.toString();
    }
}
