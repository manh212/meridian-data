package com.lephuong.filemanager;

import android.content.Context;
import android.os.Build;
import android.os.Environment;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import android.webkit.MimeTypeMap;

import java.io.File;
import java.text.Normalizer;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Các hàm dùng chung: tên loại tệp, định dạng dung lượng, ngày, ổ lưu trữ, tên trùng... */
public class Fm {

    public static final String PREFS = "file_manager";

    public static File internalRoot() {
        return Environment.getExternalStorageDirectory();
    }

    // ----- Định dạng -----

    public static String size(long bytes) {
        if (bytes < 1024) return bytes + " byte";
        double kb = bytes / 1024.0;
        if (kb < 1024) return num(kb) + " KB";
        double mb = kb / 1024.0;
        if (mb < 1024) return num(mb) + " MB";
        return num(mb / 1024.0) + " GB";
    }

    private static String num(double v) {
        String s = v >= 100 ? String.format(Locale.US, "%.0f", v) : String.format(Locale.US, "%.1f", v);
        if (s.endsWith(".0")) s = s.substring(0, s.length() - 2);
        return s.replace('.', ',');
    }

    /** "hôm nay 14:05", "hôm qua 09:10", "12/11/2026". */
    public static String date(long ms) {
        Calendar now = Calendar.getInstance(), c = Calendar.getInstance();
        c.setTimeInMillis(ms);
        String hm = new SimpleDateFormat("HH:mm", Locale.US).format(new Date(ms));
        if (sameDay(now, c)) return "hôm nay " + hm;
        now.add(Calendar.DAY_OF_YEAR, -1);
        if (sameDay(now, c)) return "hôm qua " + hm;
        return new SimpleDateFormat("dd/MM/yyyy", Locale.US).format(new Date(ms));
    }

    public static String dateFull(long ms) {
        return new SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.US).format(new Date(ms));
    }

    private static boolean sameDay(Calendar a, Calendar b) {
        return a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR);
    }

    /** "1 phút 20 giây". */
    public static String duration(long ms) {
        long s = Math.max(0, ms / 1000);
        long h = s / 3600, m = (s % 3600) / 60, sec = s % 60;
        StringBuilder b = new StringBuilder();
        if (h > 0) b.append(h).append(" giờ ");
        if (m > 0) b.append(m).append(" phút ");
        if (sec > 0 || b.length() == 0) b.append(sec).append(" giây");
        return b.toString().trim();
    }

    public static String clock(long ms) {
        long s = Math.max(0, ms / 1000);
        long h = s / 3600, m = (s % 3600) / 60, sec = s % 60;
        return h > 0 ? String.format(Locale.US, "%d:%02d:%02d", h, m, sec) : String.format(Locale.US, "%02d:%02d", m, sec);
    }

    // ----- Loại tệp -----

    public static String ext(String name) {
        int i = name.lastIndexOf('.');
        return (i > 0 && i < name.length() - 1) ? name.substring(i + 1).toLowerCase(Locale.ROOT) : "";
    }

    public static final String CAT_DIR = "folder", CAT_IMAGE = "image", CAT_AUDIO = "audio", CAT_VIDEO = "video",
            CAT_DOC = "document", CAT_ARCHIVE = "archive", CAT_APK = "apk", CAT_TEXT = "text", CAT_OTHER = "other";

    private static final Map<String, String> CAT = new HashMap<>();
    static {
        for (String e : new String[]{"jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif", "svg"}) CAT.put(e, CAT_IMAGE);
        for (String e : new String[]{"mp3", "m4a", "aac", "wav", "ogg", "oga", "opus", "flac", "amr", "awb", "mid", "midi", "wma", "m4b"}) CAT.put(e, CAT_AUDIO);
        for (String e : new String[]{"mp4", "mkv", "avi", "mov", "3gp", "webm", "wmv", "m4v", "flv", "ts"}) CAT.put(e, CAT_VIDEO);
        for (String e : new String[]{"pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "odt", "ods", "odp", "rtf", "epub"}) CAT.put(e, CAT_DOC);
        for (String e : new String[]{"zip", "rar", "7z", "tar", "gz", "bz2", "xz"}) CAT.put(e, CAT_ARCHIVE);
        CAT.put("apk", CAT_APK);
        CAT.put("apks", CAT_APK);
        CAT.put("xapk", CAT_APK);
        for (String e : new String[]{"txt", "lua", "json", "xml", "html", "htm", "js", "css", "md", "log", "ini", "conf", "sh",
                "prop", "properties", "csv", "tsv", "yaml", "yml", "toml", "gradle", "kt", "java", "py", "c", "cpp", "h",
                "sql", "bat", "srt", "vtt", "lrc"}) CAT.put(e, CAT_TEXT);
    }

    public static String category(File f) {
        if (f.isDirectory()) return CAT_DIR;
        String c = CAT.get(ext(f.getName()));
        return c == null ? CAT_OTHER : c;
    }

    /** Tên loại đọc lên, ví dụ "Âm thanh MP3", "Tài liệu Word". */
    public static String typeName(File f) {
        if (f.isDirectory()) return "Thư mục";
        String e = ext(f.getName());
        String up = e.toUpperCase(Locale.ROOT);
        switch (e) {
            case "doc": case "docx": return "Tài liệu Word";
            case "xls": case "xlsx": return "Bảng tính Excel";
            case "ppt": case "pptx": return "Trình chiếu PowerPoint";
            case "pdf": return "Tài liệu PDF";
            case "txt": return "Văn bản";
            case "apk": return "Tệp cài đặt ứng dụng";
            case "": return "Tệp không có đuôi";
        }
        switch (category(f)) {
            case CAT_IMAGE: return "Ảnh " + up;
            case CAT_AUDIO: return "Âm thanh " + up;
            case CAT_VIDEO: return "Video " + up;
            case CAT_DOC: return "Tài liệu " + up;
            case CAT_ARCHIVE: return "Tệp nén " + up;
            case CAT_TEXT: return "Văn bản " + up;
        }
        return "Tệp " + up;
    }

    public static String mime(String name) {
        String e = ext(name);
        switch (e) {
            case "apk": return "application/vnd.android.package-archive";
            case "mkv": return "video/x-matroska";
            case "m4b": return "audio/mp4";
            case "opus": return "audio/opus";
            case "md": return "text/markdown";
            case "lua": case "log": case "srt": case "lrc": return "text/plain";
        }
        String m = e.length() == 0 ? null : MimeTypeMap.getSingleton().getMimeTypeFromExtension(e);
        return m == null ? "*/*" : m;
    }

    // ----- Tên và đường dẫn -----

    public static boolean validName(String n) {
        if (n == null || n.trim().length() == 0 || n.equals(".") || n.equals("..")) return false;
        for (int i = 0; i < n.length(); i++) {
            char c = n.charAt(i);
            if (c < 32 || c == '/' || c == '\\' || c == ':' || c == '*' || c == '?'
                    || c == '"' || c == '<' || c == '>' || c == '|') return false;
        }
        return true;
    }

    /** "báo cáo.docx" đã có thì trả về "báo cáo (2).docx". */
    public static File unique(File dir, String name) {
        File f = new File(dir, name);
        if (!f.exists()) return f;
        String base = name, ext = "";
        int i = name.lastIndexOf('.');
        if (i > 0 && !new File(dir, name).isDirectory()) {
            base = name.substring(0, i);
            ext = name.substring(i);
        }
        for (int n = 2; n < 10000; n++) {
            f = new File(dir, base + " (" + n + ")" + ext);
            if (!f.exists()) return f;
        }
        return new File(dir, base + " " + System.currentTimeMillis() + ext);
    }

    public static String canon(File f) {
        try {
            return f.getCanonicalPath();
        } catch (Exception e) {
            return f.getAbsolutePath();
        }
    }

    /** child nằm trong parent (hoặc chính là parent). */
    public static boolean inside(File child, File parent) {
        String c = canon(child), p = canon(parent);
        return c.equals(p) || c.startsWith(p.endsWith("/") ? p : p + "/");
    }

    /** Bỏ dấu tiếng Việt, chữ thường: dùng để tìm "bao cao" ra "Báo cáo". */
    public static String fold(String s) {
        if (s == null) return "";
        String n = Normalizer.normalize(s.toLowerCase(Locale.ROOT), Normalizer.Form.NFD);
        n = n.replaceAll("\\p{M}+", "");
        return n.replace('đ', 'd');
    }

    // ----- Ổ lưu trữ -----

    public static class Volume {
        public File root;
        public String label;
        public boolean removable;
    }

    public static List<Volume> volumes(Context c) {
        List<Volume> out = new ArrayList<>();
        Volume in = new Volume();
        in.root = internalRoot();
        in.label = "Bộ nhớ trong";
        out.add(in);
        try {
            if (Build.VERSION.SDK_INT >= 24) {
                StorageManager sm = (StorageManager) c.getSystemService(Context.STORAGE_SERVICE);
                for (StorageVolume v : sm.getStorageVolumes()) {
                    if (v.isPrimary()) continue;
                    if (!Environment.MEDIA_MOUNTED.equals(v.getState())) continue;
                    File dir = null;
                    if (Build.VERSION.SDK_INT >= 30) dir = v.getDirectory();
                    else {
                        try {
                            dir = new File((String) v.getClass().getMethod("getPath").invoke(v));
                        } catch (Exception ignored) {
                        }
                    }
                    if (dir == null) continue;
                    Volume x = new Volume();
                    x.root = dir;
                    x.removable = v.isRemovable();
                    String d = v.getDescription(c);
                    x.label = d != null && d.length() > 0 ? d : (v.isRemovable() ? "Thẻ nhớ hoặc USB" : "Bộ nhớ khác");
                    out.add(x);
                }
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    /** Ổ chứa đường dẫn này. */
    public static Volume volumeOf(Context c, File f) {
        Volume best = null;
        for (Volume v : volumes(c)) {
            if (inside(f, v.root) && (best == null || canon(v.root).length() > canon(best.root).length())) best = v;
        }
        return best;
    }

    /** Đường dẫn đọc lên: "Bộ nhớ trong › Download › Zalo". */
    public static String spokenPath(Context c, File f) {
        Volume v = volumeOf(c, f);
        if (v == null) return f.getAbsolutePath();
        String rest = canon(f).substring(Math.min(canon(f).length(), canon(v.root).length()));
        StringBuilder b = new StringBuilder(v.label);
        for (String part : rest.split("/")) if (part.length() > 0) b.append(" › ").append(part);
        return b.toString();
    }

    public static boolean isVolumeRoot(Context c, File f) {
        for (Volume v : volumes(c)) if (canon(v.root).equals(canon(f))) return true;
        return false;
    }

    public static String folderTitle(Context c, File f) {
        for (Volume v : volumes(c)) if (canon(v.root).equals(canon(f))) return v.label;
        return f.getName();
    }

    /** Dung lượng thư mục (có thể chậm; chạy ở luồng nền). counts[0]=tệp, counts[1]=thư mục. */
    public static boolean isSymlink(File f) {
        try {
            File p = f.getParentFile();
            return p != null && !canon(f).equals(new File(canon(p), f.getName()).getPath());
        } catch (Exception e) {
            return false;
        }
    }

    public static long folderSize(File dir, long[] counts, int depth) {
        if (depth > 64 || isSymlink(dir)) return 0;
        File[] list = dir.listFiles();
        if (list == null) return 0;
        long total = 0;
        for (File f : list) {
            if (Thread.currentThread().isInterrupted()) return total;
            if (f.isDirectory()) {
                if (isSymlink(f)) continue;
                if (counts != null) counts[1]++;
                total += folderSize(f, counts, depth + 1);
            } else {
                if (counts != null) counts[0]++;
                total += f.length();
            }
        }
        return total;
    }
}
