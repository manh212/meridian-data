package com.lephuong.filemanager;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.nio.charset.Charset;
import java.util.List;
import java.util.Locale;
import java.util.zip.GZIPInputStream;

/**
 * GIẢI NÉN NHIỀU ĐỊNH DẠNG
 *  - Có sẵn, không cần thư viện: TAR, GZ, TGZ (TAR.GZ).
 *  - Cần thêm thư viện Apache Commons Compress (và XZ) trong gói plugin: 7Z, BZ2, XZ, TAR.BZ2, TAR.XZ.
 *  - Cần thêm thư viện junrar: RAR đời cũ (RAR4). RAR5 chưa giải nén được.
 * Thư viện được gọi gián tiếp: chưa thêm thư viện thì ứng dụng vẫn chạy, chỉ báo cần thêm.
 */
public class FmArchive {

    // ----- Nhận biết loại -----

    public static boolean hasSevenZipJBinding() {
        return hasClass("net.sf.sevenzipjbinding.SevenZip");
    }

    public static String kind(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        if (n.endsWith(".tar.gz") || n.endsWith(".tgz")) return "tgz";
        if (n.endsWith(".tar.bz2") || n.endsWith(".tbz2") || n.endsWith(".tbz")) return "tbz";
        if (n.endsWith(".tar.xz") || n.endsWith(".txz")) return "txz";
        if (n.endsWith(".tar.zst") || n.endsWith(".tzst")) return "tzst";
        if (n.endsWith(".tar")) return "tar";
        if (n.endsWith(".gz")) return "gz";
        if (n.endsWith(".bz2")) return "bz2";
        if (n.endsWith(".xz")) return "xz";
        if (n.endsWith(".zst")) return "zst";
        if (n.endsWith(".lzma")) return "lzma";
        if (n.endsWith(".7z")) return "7z";
        if (n.endsWith(".rar")) return "rar";
        if (n.endsWith(".iso")) return "iso";
        if (n.endsWith(".cab")) return "cab";
        if (n.endsWith(".wim")) return "wim";
        if (n.endsWith(".cpio")) return "cpio";
        if (n.endsWith(".deb")) return "deb";
        if (n.endsWith(".rpm")) return "rpm";
        if (n.endsWith(".arj")) return "arj";
        if (n.endsWith(".lzh") || n.endsWith(".lha")) return "lzh";
        if (n.endsWith(".dmg")) return "dmg";
        return null;
    }

    /** Tên thư mục giải nén: bỏ đuôi nén. */
    public static String baseName(String name) {
        return name.replaceAll("(?i)(\\.tar\\.(gz|bz2|xz|zst)|\\.(tgz|tbz2|tbz|txz|tzst|tar|gz|bz2|xz|zst|lzma|7z|rar|iso|cab|wim|cpio|deb|rpm|arj|lzh|lha|dmg))$", "");
    }

    /** Loại này có cần thư viện ngoài không, và thư viện đã có chưa. null: dùng được. */
    public static String missingLibrary(String kind) {
        if ("tar".equals(kind) || "gz".equals(kind) || "tgz".equals(kind)) return null;
        if (hasSevenZipJBinding()) return null;
        if ("7z".equals(kind) || "bz2".equals(kind) || "tbz".equals(kind)) {
            return hasClass("org.apache.commons.compress.archivers.sevenz.SevenZFile") ? null : "commons";
        }
        if ("xz".equals(kind) || "txz".equals(kind)) {
            if (!hasClass("org.apache.commons.compress.compressors.xz.XZCompressorInputStream")) return "commons";
            return hasClass("org.tukaani.xz.XZInputStream") ? null : "xz";
        }
        if ("rar".equals(kind)) return hasClass("com.github.junrar.Archive") ? null : "junrar";
        return "7zip";
    }

    public static String libraryHelp(String lib) {
        if ("junrar".equals(lib)) return "Gói này chưa kèm thư viện junrar để giải nén tệp RAR.";
        if ("xz".equals(lib)) return "Gói này chưa kèm thư viện XZ (org.tukaani) để giải nén tệp XZ.";
        return "Gói này chưa kèm thư viện Apache Commons Compress để giải nén định dạng này.";
    }

    static boolean hasClass(String n) {
        try {
            Class.forName(n);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    // ----- Giải nén -----

    /** Đếm số byte đã đọc của tệp nén để báo tiến độ. */
    static class Counting extends FilterInputStream {
        final FileOps.Job j;

        Counting(InputStream in, FileOps.Job j) { super(in); this.j = j; }

        public int read() throws IOException {
            int c = super.read();
            if (c >= 0) j.doneBytes++;
            return c;
        }

        public int read(byte[] b, int o, int l) throws IOException {
            int n = super.read(b, o, l);
            if (n > 0) j.doneBytes += n;
            return n;
        }
    }

    static void extract(FileOps.Job j) throws Exception {
        File src = j.sources.get(0);
        String k = kind(src.getName());
        if (!"tar".equals(k) && !"gz".equals(k) && !"tgz".equals(k) && hasSevenZipJBinding()) {
            extractWithSevenZipJBinding(j, src);
            return;
        }
        if (k == null) throw new IOException("Không nhận ra loại tệp nén");
        String lib = missingLibrary(k);
        if (lib != null) throw new IOException(libraryHelp(lib));
        if (!j.dest.exists() && !j.dest.mkdirs()) throw new IOException("Không tạo được thư mục " + j.dest.getName());
        j.created.add(j.dest.getAbsolutePath());
        j.totalBytes = src.length();
        switch (k) {
            case "7z":
                sevenZip(j, src);
                return;
            case "rar":
                rar(j, src);
                return;
        }
        InputStream in = new Counting(new BufferedInputStream(new FileInputStream(src), 262144), j);
        try {
            switch (k) {
                case "tar": tar(j, in); break;
                case "tgz": tar(j, new GZIPInputStream(in, 65536)); break;
                case "tbz": tar(j, compressor("org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream", in)); break;
                case "txz": tar(j, compressor("org.apache.commons.compress.compressors.xz.XZCompressorInputStream", in)); break;
                case "gz": single(j, new GZIPInputStream(in, 65536), baseName(src.getName())); break;
                case "bz2": single(j, compressor("org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream", in), baseName(src.getName())); break;
                case "xz": single(j, compressor("org.apache.commons.compress.compressors.xz.XZCompressorInputStream", in), baseName(src.getName())); break;
            }
        } finally {
            in.close();
        }
    }

    private static InputStream compressor(String cls, InputStream in) throws Exception {
        Constructor<?> c = Class.forName(cls).getConstructor(InputStream.class);
        return (InputStream) c.newInstance(in);
    }

    private static void checkStop(FileOps.Job j) throws Exception {
        while (j.paused && !j.cancelled) Thread.sleep(200);
        if (j.cancelled) throw new InterruptedException("Đã huỷ");
    }

    /** Đường dẫn ra an toàn (chặn tệp nén ghi ra ngoài thư mục đích). */
    private static File safeOut(FileOps.Job j, String name) throws IOException {
        name = name.replace('\\', '/');
        while (name.startsWith("/")) name = name.substring(1);
        File out = new File(j.dest, name);
        if (!Fm.canon(out).startsWith(Fm.canon(j.dest) + "/") && !Fm.canon(out).equals(Fm.canon(j.dest))) {
            throw new IOException("Tệp nén có đường dẫn không an toàn: " + name);
        }
        return out;
    }

    private static void copy(FileOps.Job j, InputStream in, File out, long limit) throws Exception {
        File parent = out.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        j.current = out.getName();
        boolean ok = false;
        OutputStream os = new BufferedOutputStream(new FileOutputStream(out), 262144);
        try {
            byte[] buf = new byte[262144];
            long left = limit;
            while (limit < 0 || left > 0) {
                checkStop(j);
                int n = in.read(buf, 0, limit < 0 ? buf.length : (int) Math.min(buf.length, left));
                if (n < 0) break;
                os.write(buf, 0, n);
                left -= n;
            }
            ok = true;
        } finally {
            os.close();
            if (!ok) out.delete();
        }
        j.doneItems++;
    }

    private static void single(FileOps.Job j, InputStream in, String name) throws Exception {
        copy(j, in, safeOut(j, name), -1);
    }

    // ----- TAR (tự đọc) -----

    private static void readFully(InputStream in, byte[] b) throws IOException {
        int got = 0;
        while (got < b.length) {
            int n = in.read(b, got, b.length - got);
            if (n < 0) throw new IOException("Tệp TAR bị cắt cụt");
            got += n;
        }
    }

    private static void skip(InputStream in, long n) throws IOException {
        byte[] buf = new byte[65536];
        while (n > 0) {
            int r = in.read(buf, 0, (int) Math.min(buf.length, n));
            if (r < 0) throw new IOException("Tệp TAR bị cắt cụt");
            n -= r;
        }
    }

    private static String str(byte[] h, int off, int len) {
        int end = off;
        while (end < off + len && h[end] != 0) end++;
        return new String(h, off, end - off, Charset.forName("UTF-8"));
    }

    private static long octal(byte[] h, int off, int len) {
        if ((h[off] & 0x80) != 0) { // số lớn dạng nhị phân
            long v = 0;
            for (int i = off + 1; i < off + len; i++) v = (v << 8) | (h[i] & 0xff);
            return v;
        }
        long v = 0;
        for (int i = off; i < off + len; i++) {
            int c = h[i];
            if (c >= '0' && c <= '7') v = v * 8 + (c - '0');
            else if (c != ' ' && c != 0) break;
        }
        return v;
    }

    private static void tar(FileOps.Job j, InputStream in) throws Exception {
        byte[] h = new byte[512];
        String longName = null;
        while (true) {
            checkStop(j);
            readFully(in, h);
            boolean empty = true;
            for (byte b : h) if (b != 0) { empty = false; break; }
            if (empty) break; // hết tệp
            String name = str(h, 0, 100);
            String prefix = "ustar".equals(str(h, 257, 5)) ? str(h, 345, 155) : "";
            if (prefix.length() > 0) name = prefix + "/" + name;
            long size = octal(h, 124, 12);
            long mtime = octal(h, 136, 12) * 1000L;
            char type = (char) h[156];
            long padded = (size + 511) / 512 * 512;
            if (type == 'L') { // tên dài kiểu GNU
                if (size < 0 || size > 65536) throw new IOException("Tiêu đề tên tệp TAR quá lớn");
                byte[] b = new byte[(int) size];
                readFully(in, b);
                skip(in, padded - size);
                longName = new String(b, Charset.forName("UTF-8")).replace("\0", "");
                continue;
            }
            if (type == 'x' || type == 'g') { // tên dài kiểu PAX
                if (size < 0 || size > 65536) throw new IOException("Tiêu đề mở rộng TAR quá lớn");
                byte[] b = new byte[(int) size];
                readFully(in, b);
                skip(in, padded - size);
                String pax = new String(b, Charset.forName("UTF-8"));
                for (String rec : pax.split("\n")) {
                    int sp = rec.indexOf(' ');
                    if (sp > 0 && rec.startsWith("path=", sp + 1)) longName = rec.substring(sp + 6);
                }
                continue;
            }
            if (longName != null) {
                name = longName;
                longName = null;
            }
            if (type == '5' || name.endsWith("/")) {
                safeOut(j, name).mkdirs();
                j.doneItems++;
                continue;
            }
            if (type == '0' || type == 0 || type == '7') {
                File out = safeOut(j, name);
                copy(j, in, out, size);
                skip(in, padded - size);
                if (mtime > 0) out.setLastModified(mtime);
            } else {
                skip(in, padded); // liên kết và loại đặc biệt: bỏ qua
            }
        }
    }

    // ----- 7Z (Apache Commons Compress) -----

    private static void sevenZip(FileOps.Job j, File src) throws Exception {
        Class<?> cls = Class.forName("org.apache.commons.compress.archivers.sevenz.SevenZFile");
        RandomAccessFile raf = new RandomAccessFile(src, "r");
        Object z;
        try {
            Class<?> chan = Class.forName("java.nio.channels.SeekableByteChannel");
            if (j.password != null) {
                z = cls.getConstructor(chan, char[].class).newInstance(raf.getChannel(), j.password.toCharArray());
            } else {
                z = cls.getConstructor(chan).newInstance(raf.getChannel());
            }
        } catch (java.lang.reflect.InvocationTargetException e) {
            raf.close();
            throw passwordOr(e.getCause());
        }
        try {
            Method next = cls.getMethod("getNextEntry");
            Method read = cls.getMethod("read", byte[].class, int.class, int.class);
            // Tổng dung lượng sau giải nén, để báo phần trăm
            long total = 0;
            try {
                for (Object x : (Iterable<?>) cls.getMethod("getEntries").invoke(z)) {
                    total += (Long) x.getClass().getMethod("getSize").invoke(x);
                }
            } catch (Exception ignored) {
            }
            j.totalBytes = total;
            j.doneBytes = 0;
            Object e;
            while ((e = invoke(next, z)) != null) {
                Class<?> ec = e.getClass();
                String name = (String) ec.getMethod("getName").invoke(e);
                boolean dir = (Boolean) ec.getMethod("isDirectory").invoke(e);
                if (dir) {
                    safeOut(j, name).mkdirs();
                    continue;
                }
                File out = safeOut(j, name);
                File parent = out.getParentFile();
                if (parent != null && !parent.exists()) parent.mkdirs();
                j.current = out.getName();
                OutputStream os = new BufferedOutputStream(new FileOutputStream(out), 262144);
                try {
                    byte[] buf = new byte[262144];
                    int n;
                    while ((n = (Integer) invoke3(read, z, buf, 0, buf.length)) > 0) {
                        checkStop(j);
                        os.write(buf, 0, n);
                        j.doneBytes += n;
                    }
                } finally {
                    os.close();
                }
                j.doneItems++;
            }
        } finally {
            try {
                cls.getMethod("close").invoke(z);
            } catch (Exception ignored) {
            }
            raf.close();
        }
    }

    private static Object invoke(Method m, Object o) throws Exception {
        try {
            return m.invoke(o);
        } catch (java.lang.reflect.InvocationTargetException e) {
            throw passwordOr(e.getCause());
        }
    }

    private static Object invoke3(Method m, Object o, byte[] b, int off, int len) throws Exception {
        try {
            return m.invoke(o, b, off, len);
        } catch (java.lang.reflect.InvocationTargetException e) {
            throw passwordOr(e.getCause());
        }
    }

    /** Đổi lỗi thư viện thành lời dễ hiểu: cần mật khẩu, sai mật khẩu. */
    private static Exception passwordOr(Throwable t) {
        String c = t == null ? "" : t.getClass().getName() + " " + t.getMessage();
        if (c.contains("PasswordRequired")) return new IOException("Cần mật khẩu");
        if (c.toLowerCase(Locale.ROOT).contains("password") || c.contains("Checksum") || c.contains("CRC")) {
            return new IOException("Sai mật khẩu");
        }
        if (t instanceof Exception) return (Exception) t;
        return new IOException(String.valueOf(t));
    }

    // ----- RAR (junrar, chỉ RAR4) -----

    private static void rar(FileOps.Job j, File src) throws Exception {
        Class<?> ac = Class.forName("com.github.junrar.Archive");
        Object arc;
        try {
            arc = ac.getConstructor(File.class).newInstance(src);
        } catch (java.lang.reflect.InvocationTargetException e) {
            String n = e.getCause() == null ? "" : e.getCause().getClass().getName();
            if (n.contains("V5")) throw new IOException("Tệp RAR5 chưa giải nén được. Hãy dùng ứng dụng khác như ZArchiver");
            throw passwordOr(e.getCause());
        }
        try {
            if ((Boolean) ac.getMethod("isEncrypted").invoke(arc)) throw new IOException("Tệp RAR có mật khẩu chưa giải nén được");
            List<?> headers = (List<?>) ac.getMethod("getFileHeaders").invoke(arc);
            Method extractFile = null;
            for (Method m : ac.getMethods()) if (m.getName().equals("extractFile") && m.getParameterTypes().length == 2) extractFile = m;
            long total = 0;
            for (Object fh : headers) {
                try {
                    total += (Long) fh.getClass().getMethod("getFullUnpackSize").invoke(fh);
                } catch (Exception ignored) {
                }
            }
            j.totalBytes = total;
            j.doneBytes = 0;
            for (Object fh : headers) {
                checkStop(j);
                Class<?> hc = fh.getClass();
                String name;
                try {
                    name = (String) hc.getMethod("getFileName").invoke(fh);
                } catch (NoSuchMethodException e) {
                    name = (String) hc.getMethod("getFileNameString").invoke(fh);
                }
                boolean dir = (Boolean) hc.getMethod("isDirectory").invoke(fh);
                File out = safeOut(j, name);
                if (dir) {
                    out.mkdirs();
                    continue;
                }
                File parent = out.getParentFile();
                if (parent != null && !parent.exists()) parent.mkdirs();
                j.current = out.getName();
                boolean ok = false;
                OutputStream os = new BufferedOutputStream(new FileOutputStream(out), 262144);
                try {
                    extractFile.invoke(arc, fh, os);
                    ok = true;
                } catch (java.lang.reflect.InvocationTargetException e) {
                    throw passwordOr(e.getCause());
                } finally {
                    os.close();
                    if (!ok) out.delete();
                }
                j.doneBytes += out.length();
                j.doneItems++;
            }
        } finally {
            try {
                ac.getMethod("close").invoke(arc);
            } catch (Exception ignored) {
            }
        }
    }

    public static final class ArchiveEntry {
        public final String name;
        public final long size;
        public final boolean dir;

        public ArchiveEntry(String name, long size, boolean dir) {
            this.name = name;
            this.size = size;
            this.dir = dir;
        }
    }

    /** Liệt kê danh sách mục bên trong TAR, TAR.GZ, TAR.BZ2, TAR.XZ, 7Z hoặc RAR. */
    public static java.util.List<ArchiveEntry> listEntries(File f) throws Exception {
        java.util.List<ArchiveEntry> out = new java.util.ArrayList<>();
        String k = kind(f.getName());
        if (k == null) return out;
        if (!"tar".equals(k) && !"gz".equals(k) && !"tgz".equals(k) && hasSevenZipJBinding()) {
            return listWithSevenZipJBinding(f);
        }
        if ("7z".equals(k)) {
            Class<?> sf = Class.forName("org.apache.commons.compress.archivers.sevenz.SevenZFile");
            Object z = sf.getConstructor(File.class).newInstance(f);
            try {
                java.lang.reflect.Method next = sf.getMethod("getNextEntry");
                Object en;
                while ((en = next.invoke(z)) != null) {
                    String name = (String) en.getClass().getMethod("getName").invoke(en);
                    boolean dir = (Boolean) en.getClass().getMethod("isDirectory").invoke(en);
                    long sz = ((Number) en.getClass().getMethod("getSize").invoke(en)).longValue();
                    if (name != null) out.add(new ArchiveEntry(name.replace('\\', '/'), sz, dir));
                }
            } finally {
                try { sf.getMethod("close").invoke(z); } catch (Exception ignored) {}
            }
            return out;
        }
        if ("rar".equals(k)) {
            Class<?> ac = Class.forName("com.github.junrar.Archive");
            Object arc = ac.getConstructor(File.class).newInstance(f);
            try {
                java.lang.reflect.Method next = ac.getMethod("nextFileHeader");
                Object fh;
                while ((fh = next.invoke(arc)) != null) {
                    String name = (String) fh.getClass().getMethod("getFileName").invoke(fh);
                    boolean dir = (Boolean) fh.getClass().getMethod("isDirectory").invoke(fh);
                    long sz = ((Number) fh.getClass().getMethod("getFullUnpackSize").invoke(fh)).longValue();
                    if (name != null) out.add(new ArchiveEntry(name.replace('\\', '/'), sz, dir));
                }
            } finally {
                try { ac.getMethod("close").invoke(arc); } catch (Exception ignored) {}
            }
            return out;
        }
        if ("tar".equals(k) || "tar.gz".equals(k) || "tar.bz2".equals(k) || "tar.xz".equals(k)) {
            InputStream raw = new BufferedInputStream(new FileInputStream(f), 131072);
            try {
                InputStream in = raw;
                if ("tar.gz".equals(k)) in = new java.util.zip.GZIPInputStream(raw);
                else if ("tar.bz2".equals(k)) in = (InputStream) Class.forName("org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream").getConstructor(InputStream.class).newInstance(raw);
                else if ("tar.xz".equals(k)) in = (InputStream) Class.forName("org.apache.commons.compress.compressors.xz.XZCompressorInputStream").getConstructor(InputStream.class).newInstance(raw);
                byte[] hdr = new byte[512];
                while (readBlock(in, hdr) == 512) {
                    if (allZero(hdr)) break;
                    String name = tarStr(hdr, 0, 100);
                    String prefix = tarStr(hdr, 345, 155);
                    if (!prefix.isEmpty()) name = prefix + "/" + name;
                    long sz = tarOct(hdr, 124, 12);
                    byte type = hdr[156];
                    boolean dir = type == '5' || name.endsWith("/");
                    if (type != 'L' && type != 'x' && type != 'g' && !name.isEmpty()) {
                        out.add(new ArchiveEntry(name.replace('\\', '/'), sz, dir));
                    }
                    long pad = ((sz + 511) / 512) * 512;
                    skipFully(in, pad);
                }
            } finally {
                raw.close();
            }
        }
        return out;
    }

    /** Giải nén chọn lọc đúng 1 mục từ TAR/TAR.GZ/TAR.BZ2/TAR.XZ/7Z/RAR, có chống Zip-Slip. */
    public static File extractSingle(File f, String targetName, File destDir) throws Exception {
        String norm = targetName.replace('\\', '/');
        String baseName = norm.contains("/") ? norm.substring(norm.lastIndexOf('/') + 1) : norm;
        if (!Fm.validName(baseName)) throw new IOException("Tên mục không an toàn: " + baseName);
        File out = Fm.unique(destDir, baseName);
        if (!Fm.inside(out, destDir)) throw new IOException("Đường dẫn giải nén không an toàn");
        String k = kind(f.getName());
        if (!"tar".equals(k) && !"gz".equals(k) && !"tgz".equals(k) && hasSevenZipJBinding()) {
            return extractSingleWithSevenZipJBinding(f, norm, out);
        }
        if ("7z".equals(k)) {
            Class<?> sf = Class.forName("org.apache.commons.compress.archivers.sevenz.SevenZFile");
            Object z = sf.getConstructor(File.class).newInstance(f);
            try {
                java.lang.reflect.Method next = sf.getMethod("getNextEntry");
                java.lang.reflect.Method read = sf.getMethod("read", byte[].class);
                Object en;
                while ((en = next.invoke(z)) != null) {
                    String name = ((String) en.getClass().getMethod("getName").invoke(en)).replace('\\', '/');
                    if (!norm.equals(name)) continue;
                    try (OutputStream os = new BufferedOutputStream(new FileOutputStream(out), 131072)) {
                        byte[] buf = new byte[65536];
                        int n;
                        while ((n = (Integer) read.invoke(z, (Object) buf)) > 0) os.write(buf, 0, n);
                    }
                    return out;
                }
            } finally {
                try { sf.getMethod("close").invoke(z); } catch (Exception ignored) {}
            }
            throw new IOException("Không tìm thấy mục trong 7Z");
        }
        if ("rar".equals(k)) {
            Class<?> ac = Class.forName("com.github.junrar.Archive");
            Object arc = ac.getConstructor(File.class).newInstance(f);
            try {
                java.lang.reflect.Method next = ac.getMethod("nextFileHeader");
                java.lang.reflect.Method ex = ac.getMethod("extractFile", Class.forName("com.github.junrar.rarfile.FileHeader"), OutputStream.class);
                Object fh;
                while ((fh = next.invoke(arc)) != null) {
                    String name = ((String) fh.getClass().getMethod("getFileName").invoke(fh)).replace('\\', '/');
                    if (!norm.equals(name)) continue;
                    try (OutputStream os = new BufferedOutputStream(new FileOutputStream(out), 131072)) {
                        ex.invoke(arc, fh, os);
                    }
                    return out;
                }
            } finally {
                try { ac.getMethod("close").invoke(arc); } catch (Exception ignored) {}
            }
            throw new IOException("Không tìm thấy mục trong RAR");
        }
        if ("tar".equals(k) || "tar.gz".equals(k) || "tar.bz2".equals(k) || "tar.xz".equals(k)) {
            InputStream raw = new BufferedInputStream(new FileInputStream(f), 131072);
            try {
                InputStream in = raw;
                if ("tar.gz".equals(k)) in = new java.util.zip.GZIPInputStream(raw);
                else if ("tar.bz2".equals(k)) in = (InputStream) Class.forName("org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream").getConstructor(InputStream.class).newInstance(raw);
                else if ("tar.xz".equals(k)) in = (InputStream) Class.forName("org.apache.commons.compress.compressors.xz.XZCompressorInputStream").getConstructor(InputStream.class).newInstance(raw);
                byte[] hdr = new byte[512];
                while (readBlock(in, hdr) == 512) {
                    if (allZero(hdr)) break;
                    String name = tarStr(hdr, 0, 100);
                    String prefix = tarStr(hdr, 345, 155);
                    if (!prefix.isEmpty()) name = prefix + "/" + name;
                    long sz = tarOct(hdr, 124, 12);
                    if (norm.equals(name.replace('\\', '/'))) {
                        try (OutputStream os = new BufferedOutputStream(new FileOutputStream(out), 131072)) {
                            byte[] buf = new byte[65536];
                            long rem = sz;
                            while (rem > 0) {
                                int n = in.read(buf, 0, (int) Math.min(buf.length, rem));
                                if (n < 0) break;
                                os.write(buf, 0, n);
                                rem -= n;
                            }
                        }
                        return out;
                    }
                    skipFully(in, ((sz + 511) / 512) * 512);
                }
            } finally {
                raw.close();
            }
        }
        throw new IOException("Không tìm thấy mục cần giải nén");
    }

    private static int readBlock(InputStream in, byte[] b) throws IOException {
        int off = 0;
        while (off < b.length) {
            int n = in.read(b, off, b.length - off);
            if (n < 0) return off;
            off += n;
        }
        return off;
    }

    private static void skipFully(InputStream in, long n) throws IOException {
        byte[] buf = new byte[8192];
        while (n > 0) {
            int r = in.read(buf, 0, (int) Math.min(buf.length, n));
            if (r < 0) break;
            n -= r;
        }
    }

    private static boolean allZero(byte[] b) {
        for (byte x : b) if (x != 0) return false;
        return true;
    }

    private static String tarStr(byte[] b, int off, int len) {
        int end = off;
        while (end < off + len && b[end] != 0) end++;
        return new String(b, off, end - off, java.nio.charset.StandardCharsets.UTF_8).trim();
    }

    private static long tarOct(byte[] b, int off, int len) {
        String s = tarStr(b, off, len).trim();
        if (s.isEmpty()) return 0;
        try { return Long.parseLong(s, 8); } catch (Exception e) { return 0; }
    }

    // =====================================================================
    //  BỘ GIẢI NÉN 7-ZIP-JBINDING (Hỗ trợ RAR5 chuẩn 5, RAR4, 7Z, XZ, BZ2, ISO, CAB, WIM...)
    // =====================================================================

    private static java.util.List<ArchiveEntry> listWithSevenZipJBinding(File f) throws Exception {
        java.util.List<ArchiveEntry> out = new java.util.ArrayList<>();
        RandomAccessFile raf = new RandomAccessFile(f, "r");
        Object inArchive = null;
        try {
            Class<?> rafInCls = Class.forName("net.sf.sevenzipjbinding.impl.RandomAccessFileInStream");
            Class<?> szCls = Class.forName("net.sf.sevenzipjbinding.SevenZip");
            Class<?> iInCls = Class.forName("net.sf.sevenzipjbinding.IInStream");
            Class<?> fmtCls = Class.forName("net.sf.sevenzipjbinding.ArchiveFormat");
            Object stream = rafInCls.getConstructor(RandomAccessFile.class).newInstance(raf);
            inArchive = szCls.getMethod("openInArchive", fmtCls, iInCls).invoke(null, null, stream);
            Object simple = inArchive.getClass().getMethod("getSimpleInterface").invoke(inArchive);
            Object[] items = (Object[]) simple.getClass().getMethod("getArchiveItems").invoke(simple);
            for (Object item : items) {
                String path = (String) item.getClass().getMethod("getPath").invoke(item);
                Boolean isDir = (Boolean) item.getClass().getMethod("isFolder").invoke(item);
                Long sz = (Long) item.getClass().getMethod("getSize").invoke(item);
                if (path != null && !path.isEmpty()) {
                    out.add(new ArchiveEntry(path.replace('\\', '/'), sz == null ? 0L : sz, Boolean.TRUE.equals(isDir)));
                }
            }
        } finally {
            try { if (inArchive != null) inArchive.getClass().getMethod("close").invoke(inArchive); } catch (Exception ignored) {}
            try { raf.close(); } catch (Exception ignored) {}
        }
        return out;
    }

    private static File extractSingleWithSevenZipJBinding(File f, String targetNorm, final File out) throws Exception {
        RandomAccessFile raf = new RandomAccessFile(f, "r");
        Object inArchive = null;
        try {
            Class<?> rafInCls = Class.forName("net.sf.sevenzipjbinding.impl.RandomAccessFileInStream");
            Class<?> szCls = Class.forName("net.sf.sevenzipjbinding.SevenZip");
            Class<?> iInCls = Class.forName("net.sf.sevenzipjbinding.IInStream");
            Class<?> fmtCls = Class.forName("net.sf.sevenzipjbinding.ArchiveFormat");
            Class<?> seqOutCls = Class.forName("net.sf.sevenzipjbinding.ISequentialOutStream");
            Object stream = rafInCls.getConstructor(RandomAccessFile.class).newInstance(raf);
            inArchive = szCls.getMethod("openInArchive", fmtCls, iInCls).invoke(null, null, stream);
            Object simple = inArchive.getClass().getMethod("getSimpleInterface").invoke(inArchive);
            Object[] items = (Object[]) simple.getClass().getMethod("getArchiveItems").invoke(simple);
            for (Object item : items) {
                String path = (String) item.getClass().getMethod("getPath").invoke(item);
                if (path == null || !targetNorm.equals(path.replace('\\', '/'))) continue;
                final OutputStream os = new BufferedOutputStream(new FileOutputStream(out), 131072);
                try {
                    Object proxyOut = java.lang.reflect.Proxy.newProxyInstance(
                            seqOutCls.getClassLoader(), new Class<?>[]{seqOutCls},
                            new java.lang.reflect.InvocationHandler() {
                                public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
                                    if ("write".equals(method.getName()) && args != null && args.length == 1 && args[0] instanceof byte[]) {
                                        byte[] data = (byte[]) args[0];
                                        os.write(data);
                                        return data.length;
                                    }
                                    return 0;
                                }
                            });
                    item.getClass().getMethod("extractSlow", seqOutCls).invoke(item, proxyOut);
                } finally {
                    os.close();
                }
                return out;
            }
            throw new IOException("Không tìm thấy mục trong tệp nén");
        } finally {
            try { if (inArchive != null) inArchive.getClass().getMethod("close").invoke(inArchive); } catch (Exception ignored) {}
            try { raf.close(); } catch (Exception ignored) {}
        }
    }

    private static void extractWithSevenZipJBinding(final FileOps.Job j, File f) throws Exception {
        RandomAccessFile raf = new RandomAccessFile(f, "r");
        Object inArchive = null;
        try {
            Class<?> rafInCls = Class.forName("net.sf.sevenzipjbinding.impl.RandomAccessFileInStream");
            Class<?> szCls = Class.forName("net.sf.sevenzipjbinding.SevenZip");
            Class<?> iInCls = Class.forName("net.sf.sevenzipjbinding.IInStream");
            Class<?> fmtCls = Class.forName("net.sf.sevenzipjbinding.ArchiveFormat");
            Class<?> seqOutCls = Class.forName("net.sf.sevenzipjbinding.ISequentialOutStream");
            Object stream = rafInCls.getConstructor(RandomAccessFile.class).newInstance(raf);
            if (j.password != null && !j.password.isEmpty()) {
                inArchive = szCls.getMethod("openInArchive", fmtCls, iInCls, String.class).invoke(null, null, stream, j.password);
            } else {
                inArchive = szCls.getMethod("openInArchive", fmtCls, iInCls).invoke(null, null, stream);
            }
            Object simple = inArchive.getClass().getMethod("getSimpleInterface").invoke(inArchive);
            Object[] items = (Object[]) simple.getClass().getMethod("getArchiveItems").invoke(simple);
            j.totalItems = items.length;
            for (Object item : items) {
                if (j.cancelled) throw new IOException("Đã huỷ");
                String path = (String) item.getClass().getMethod("getPath").invoke(item);
                Boolean isDir = (Boolean) item.getClass().getMethod("isFolder").invoke(item);
                if (path == null || path.isEmpty()) continue;
                File out = safeOut(j, path.replace('\\', '/'));
                if (Boolean.TRUE.equals(isDir)) {
                    out.mkdirs();
                    j.doneItems++;
                    continue;
                }
                File parent = out.getParentFile();
                if (parent != null && !parent.exists()) parent.mkdirs();
                j.current = out.getName();
                boolean ok = false;
                final OutputStream os = new BufferedOutputStream(new FileOutputStream(out), 262144);
                try {
                    Object proxyOut = java.lang.reflect.Proxy.newProxyInstance(
                            seqOutCls.getClassLoader(), new Class<?>[]{seqOutCls},
                            new java.lang.reflect.InvocationHandler() {
                                public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
                                    if ("write".equals(method.getName()) && args != null && args.length == 1 && args[0] instanceof byte[]) {
                                        if (j.cancelled) throw new IOException("Đã huỷ");
                                        byte[] data = (byte[]) args[0];
                                        os.write(data);
                                        j.doneBytes += data.length;
                                        return data.length;
                                    }
                                    return 0;
                                }
                            });
                    Object res;
                    if (j.password != null && !j.password.isEmpty()) {
                        res = item.getClass().getMethod("extractSlow", seqOutCls, String.class).invoke(item, proxyOut, j.password);
                    } else {
                        res = item.getClass().getMethod("extractSlow", seqOutCls).invoke(item, proxyOut);
                    }
                    if (res != null && "WRONG_PASSWORD".equals(res.toString())) {
                        throw new FmZip.WrongPassword();
                    }
                    ok = true;
                } finally {
                    os.close();
                    if (!ok) out.delete();
                }
                j.doneItems++;
            }
        } finally {
            try { if (inArchive != null) inArchive.getClass().getMethod("close").invoke(inArchive); } catch (Exception ignored) {}
            try { raf.close(); } catch (Exception ignored) {}
        }
    }
}
