package com.lephuong.filemanager;

import java.io.BufferedOutputStream;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.io.SequenceInputStream;
import java.nio.charset.Charset;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import java.util.zip.Inflater;
import java.util.zip.InflaterInputStream;

/**
 * ZIP CÓ MẬT KHẨU VÀ XEM BÊN TRONG ZIP
 * Tự đọc và ghi cấu trúc ZIP, không cần thư viện ngoài.
 *  - Mật khẩu kiểu ZipCrypto (kiểu Windows, WinRAR, 7-Zip đều mở được).
 *  - Tệp nén mã hoá AES (WinRAR/7-Zip chọn AES) chưa giải nén được: sẽ báo rõ.
 *  - Chưa hỗ trợ ZIP lớn hơn 4 GB (ZIP64).
 */
public class FmZip {

    public static class Entry {
        public String name;
        public int flags, method, time, date;
        public long crc, csize, usize, offset;
        Object zip4jHeader;

        public boolean encrypted() { return (flags & 1) != 0; }
        public boolean isDir() { return name.endsWith("/"); }
        public boolean aes() { return method == 99; }
    }

    public static class WrongPassword extends IOException {
        public WrongPassword() { super("Sai mật khẩu"); }
    }

    // ----- Đọc danh sách -----

    private static int u16(RandomAccessFile r) throws IOException {
        int a = r.read(), b = r.read();
        return a | (b << 8);
    }

    private static long u32(RandomAccessFile r) throws IOException {
        long a = r.read(), b = r.read(), c = r.read(), d = r.read();
        return a | (b << 8) | (c << 16) | (d << 24);
    }

    public static boolean hasZip4j() {
        try {
            Class.forName("net.lingala.zip4j.ZipFile");
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    @SuppressWarnings("unchecked")
    private static List<Entry> listWithZip4j(File zip) throws IOException {
        try {
            Class<?> zfCls = Class.forName("net.lingala.zip4j.ZipFile");
            Object zf = zfCls.getConstructor(File.class).newInstance(zip);
            List<?> headers = (List<?>) zfCls.getMethod("getFileHeaders").invoke(zf);
            List<Entry> out = new ArrayList<>(headers.size());
            for (Object h : headers) {
                Entry e = new Entry();
                e.name = (String) h.getClass().getMethod("getFileName").invoke(h);
                Boolean enc = (Boolean) h.getClass().getMethod("isEncrypted").invoke(h);
                e.flags = Boolean.TRUE.equals(enc) ? 1 : 0;
                e.csize = ((Number) h.getClass().getMethod("getCompressedSize").invoke(h)).longValue();
                e.usize = ((Number) h.getClass().getMethod("getUncompressedSize").invoke(h)).longValue();
                e.crc = ((Number) h.getClass().getMethod("getCrc").invoke(h)).longValue();
                e.zip4jHeader = h;
                out.add(e);
            }
            return out;
        } catch (Exception ex) {
            Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
            if (cause instanceof IOException) throw (IOException) cause;
            throw new IOException(cause.getMessage(), cause);
        }
    }

    private static void extractWithZip4j(File zip, Entry e, String password, OutputStream out, FileOps.Job j) throws Exception {
        Class<?> zfCls = Class.forName("net.lingala.zip4j.ZipFile");
        Class<?> fhCls = Class.forName("net.lingala.zip4j.model.FileHeader");
        Object zf = password != null
                ? zfCls.getConstructor(File.class, char[].class).newInstance(zip, password.toCharArray())
                : zfCls.getConstructor(File.class).newInstance(zip);
        Object fh = e.zip4jHeader != null
                ? e.zip4jHeader
                : zfCls.getMethod("getFileHeader", String.class).invoke(zf, e.name);
        if (fh == null) throw new IOException("Không tìm thấy mục trong tệp ZIP: " + e.name);
        InputStream in = null;
        try {
            in = (InputStream) zfCls.getMethod("getInputStream", fhCls).invoke(zf, fh);
            byte[] buf = new byte[262144];
            int n;
            while ((n = in.read(buf)) > 0) {
                if (j != null) {
                    while (j.paused && !j.cancelled) Thread.sleep(200);
                    if (j.cancelled) throw new InterruptedException("Đã huỷ");
                    j.doneBytes += n;
                }
                out.write(buf, 0, n);
            }
        } catch (Exception ex) {
            Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
            String msg = String.valueOf(cause.getMessage()).toLowerCase();
            if (cause.getClass().getName().endsWith("ZipException")) {
                try {
                    Object type = cause.getClass().getMethod("getType").invoke(cause);
                    if (type != null && "WRONG_PASSWORD".equals(type.toString())) {
                        throw new WrongPassword();
                    }
                } catch (WrongPassword wp) {
                    throw wp;
                } catch (Exception ignored) {
                }
            }
            if (msg.contains("wrong password") || msg.contains("empty or null password")) {
                throw new WrongPassword();
            }
            if (cause instanceof Exception) throw (Exception) cause;
            throw new IOException(cause.getMessage(), cause);
        } finally {
            if (in != null) try { in.close(); } catch (Exception ignored) {}
        }
    }

    private static void writeEncryptedWithZip4j(FileOps.Job j) throws Exception {
        File stage = java.nio.file.Files.createTempDirectory(j.dest.getParentFile().toPath(), ".meridian-").toFile();
        File tmp = new File(stage, "archive.zip");
        try {
            Class<?> zfCls = Class.forName("net.lingala.zip4j.ZipFile");
            Class<?> zpCls = Class.forName("net.lingala.zip4j.model.ZipParameters");
            Class<?> emCls = Class.forName("net.lingala.zip4j.model.enums.EncryptionMethod");
            Object zf = zfCls.getConstructor(File.class, char[].class).newInstance(tmp, j.password.toCharArray());
            Object zp = zpCls.getConstructor().newInstance();
            zpCls.getMethod("setEncryptFiles", boolean.class).invoke(zp, true);
            @SuppressWarnings("unchecked")
            Object stdMethod = Enum.valueOf((Class<? extends Enum>) emCls, "ZIP_STANDARD");
            zpCls.getMethod("setEncryptionMethod", emCls).invoke(zp, stdMethod);
            zpCls.getMethod("setIncludeRootFolder", boolean.class).invoke(zp, true);
            for (File s : j.sources) {
                if (j.cancelled) throw new InterruptedException("Đã huỷ");
                j.current = s.getName();
                if (s.isDirectory()) {
                    zfCls.getMethod("addFolder", File.class, zpCls).invoke(zf, s, zp);
                } else {
                    zfCls.getMethod("addFile", File.class, zpCls).invoke(zf, s, zp);
                }
                j.doneItems++;
            }
            FileOps.publishZip(j, tmp);
        } catch (Exception ex) {
            Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
            if (cause instanceof Exception) throw (Exception) cause;
            throw new IOException(cause.getMessage(), cause);
        } finally {
            tmp.delete();
            stage.delete();
        }
    }

    public static List<Entry> list(File zip) throws IOException {
        if (hasZip4j()) return listWithZip4j(zip);
        RandomAccessFile r = new RandomAccessFile(zip, "r");
        try {
            long len = r.length();
            long start = Math.max(0, len - 65557);
            byte[] tail = new byte[(int) (len - start)];
            r.seek(start);
            r.readFully(tail);
            int eocd = -1;
            for (int i = tail.length - 22; i >= 0; i--) {
                if (tail[i] == 0x50 && tail[i + 1] == 0x4b && tail[i + 2] == 5 && tail[i + 3] == 6) {
                    eocd = i;
                    break;
                }
            }
            if (eocd < 0) throw new IOException("Không phải tệp ZIP hợp lệ");
            r.seek(start + eocd + 10);
            int count = u16(r);
            u32(r); // kích thước mục lục
            long cdOff = u32(r);
            if (cdOff == 0xFFFFFFFFL || count == 0xFFFF) throw new IOException("Tệp ZIP lớn hơn 4 GB, bản này chưa hỗ trợ");
            List<Entry> out = new ArrayList<>();
            r.seek(cdOff);
            for (int n = 0; n < count; n++) {
                if (u32(r) != 0x02014b50L) throw new IOException("Mục lục ZIP bị hỏng");
                Entry e = new Entry();
                u16(r);
                u16(r);
                e.flags = u16(r);
                e.method = u16(r);
                e.time = u16(r);
                e.date = u16(r);
                e.crc = u32(r);
                e.csize = u32(r);
                e.usize = u32(r);
                int nl = u16(r), xl = u16(r), cl = u16(r);
                u16(r);
                u16(r);
                u32(r);
                e.offset = u32(r);
                byte[] nb = new byte[nl];
                r.readFully(nb);
                e.name = decodeName(nb, (e.flags & 0x800) != 0);
                r.skipBytes(xl + cl);
                out.add(e);
            }
            return out;
        } finally {
            r.close();
        }
    }

    private static String decodeName(byte[] b, boolean utf8) {
        if (utf8) return new String(b, Charset.forName("UTF-8"));
        // Không có cờ UTF-8: thử UTF-8 trước, sai thì dùng bảng mã Windows cũ
        String s = new String(b, Charset.forName("UTF-8"));
        if (s.indexOf('�') < 0) return s;
        return new String(b, Charset.forName("IBM437"));
    }

    public static boolean isEncrypted(File zip) {
        try {
            for (Entry e : list(zip)) if (e.encrypted() && !e.isDir()) return true;
        } catch (Exception ignored) {
        }
        return false;
    }

    public static boolean hasAes(File zip) {
        if (hasZip4j()) return false;
        try {
            for (Entry e : list(zip)) if (e.aes()) return true;
        } catch (Exception ignored) {
        }
        return false;
    }

    // ----- ZipCrypto -----

    private static final int[] CRC = new int[256];
    static {
        for (int i = 0; i < 256; i++) {
            int c = i;
            for (int k = 0; k < 8; k++) c = (c & 1) != 0 ? 0xEDB88320 ^ (c >>> 1) : c >>> 1;
            CRC[i] = c;
        }
    }

    static class Keys {
        int k0 = 0x12345678, k1 = 0x23456789, k2 = 0x34567890;

        Keys(String password) {
            for (byte b : password.getBytes(Charset.forName("UTF-8"))) update(b & 0xff);
        }

        void update(int c) {
            k0 = (k0 >>> 8) ^ CRC[(k0 ^ c) & 0xff];
            k1 = k1 + (k0 & 0xff);
            k1 = k1 * 134775813 + 1;
            k2 = (k2 >>> 8) ^ CRC[(k2 ^ (k1 >>> 24)) & 0xff];
        }

        int stream() {
            int t = (k2 | 2) & 0xffff;
            return ((t * (t ^ 1)) >>> 8) & 0xff;
        }

        int decrypt(int c) {
            int p = (c ^ stream()) & 0xff;
            update(p);
            return p;
        }

        int encrypt(int p) {
            int c = (p ^ stream()) & 0xff;
            update(p);
            return c;
        }
    }

    /** Đọc một đoạn liên tục trong tệp. */
    static class RangeStream extends InputStream {
        final RandomAccessFile r;
        long left;

        RangeStream(RandomAccessFile r, long start, long len) throws IOException {
            this.r = r;
            r.seek(start);
            left = len;
        }

        public int read() throws IOException {
            if (left <= 0) return -1;
            left--;
            return r.read();
        }

        public int read(byte[] b, int off, int len) throws IOException {
            if (left <= 0) return -1;
            int n = r.read(b, off, (int) Math.min(len, left));
            if (n > 0) left -= n;
            return n;
        }
    }

    static class DecryptStream extends InputStream {
        final InputStream in;
        final Keys k;

        DecryptStream(InputStream in, Keys k) { this.in = in; this.k = k; }

        public int read() throws IOException {
            int c = in.read();
            return c < 0 ? -1 : k.decrypt(c);
        }

        public int read(byte[] b, int off, int len) throws IOException {
            int n = in.read(b, off, len);
            for (int i = 0; i < n; i++) b[off + i] = (byte) k.decrypt(b[off + i] & 0xff);
            return n;
        }
    }

    /** Giải nén một mục ra out. password có thể null nếu mục không có mật khẩu. */
    public static void extract(File zip, Entry e, String password, OutputStream out, FileOps.Job j) throws Exception {
        if (hasZip4j()) {
            extractWithZip4j(zip, e, password, out, j);
            return;
        }
        if (e.aes()) throw new IOException("Tệp nén dùng mã hoá AES, bản này chưa giải nén được. Hãy dùng ứng dụng khác như ZArchiver");
        if (e.method != 0 && e.method != 8) throw new IOException("Kiểu nén chưa hỗ trợ: " + e.name);
        RandomAccessFile r = new RandomAccessFile(zip, "r");
        try {
            r.seek(e.offset);
            if (u32(r) != 0x04034b50L) throw new IOException("Tệp ZIP bị hỏng ở " + e.name);
            r.seek(e.offset + 26);
            int nl = u16(r), xl = u16(r);
            long data = e.offset + 30 + nl + xl;
            InputStream in = new RangeStream(r, data, e.csize);
            if (e.encrypted()) {
                if (password == null) throw new WrongPassword();
                Keys k = new Keys(password);
                int last = 0;
                for (int i = 0; i < 12; i++) last = k.decrypt(in.read());
                int check = (e.flags & 8) != 0 ? (e.time >> 8) & 0xff : (int) ((e.crc >>> 24) & 0xff);
                if (last != check) throw new WrongPassword();
                in = new DecryptStream(in, k);
            }
            if (e.method == 8) {
                in = new InflaterInputStream(new SequenceInputStream(in, new ByteArrayInputStream(new byte[1])),
                        new Inflater(true), 65536);
            }
            CRC32 crc = new CRC32();
            byte[] buf = new byte[262144];
            int n;
            while ((n = in.read(buf)) > 0) {
                if (j != null) {
                    while (j.paused && !j.cancelled) Thread.sleep(200);
                    if (j.cancelled) throw new InterruptedException("Đã huỷ");
                    j.doneBytes += n;
                }
                crc.update(buf, 0, n);
                out.write(buf, 0, n);
            }
            if (crc.getValue() != e.crc) {
                throw e.encrypted() ? new WrongPassword() : new IOException("Dữ liệu bị hỏng: " + e.name);
            }
        } finally {
            r.close();
        }
    }

    // Không ghi cả thư mục vào danh sách hoàn tác nếu nó đã có trước.
    static void prepareDestination(FileOps.Job j) throws IOException {
        String path = j.dest.getAbsolutePath();
        if (j.created.contains(path) && j.dest.isDirectory()) return; // Trợ lý đã tạo.
        if (!j.dest.mkdirs()) throw new IOException("Không tạo được thư mục " + j.dest.getName() + ", không ghi đè.");
        j.created.add(path);
        j.extractionDirectoryKey = directoryKey(j.dest);
    }

    private static Object directoryKey(File dir) {
        try {
            java.nio.file.attribute.BasicFileAttributes attrs = java.nio.file.Files.readAttributes(
                    dir.toPath(), java.nio.file.attribute.BasicFileAttributes.class, java.nio.file.LinkOption.NOFOLLOW_LINKS);
            return attrs.isDirectory() ? attrs.fileKey() : null;
        } catch (IOException | SecurityException ignored) {
            return null;
        }
    }

    // Sai mật khẩu: chỉ bỏ thư mục trống do việc này tạo, không xoá đệ quy.
    static void discardEmptyDestination(FileOps.Job j) {
        if (j.dest != null && j.created.contains(j.dest.getAbsolutePath()) && j.extractionDirectoryKey != null
                && j.extractionDirectoryKey.equals(directoryKey(j.dest))) j.dest.delete();
    }

    static OutputStream newOutput(File out) throws IOException {
        try {
            return new BufferedOutputStream(java.nio.file.Files.newOutputStream(out.toPath(),
                    java.nio.file.StandardOpenOption.CREATE_NEW, java.nio.file.StandardOpenOption.WRITE), 262144);
        } catch (java.nio.file.FileAlreadyExistsException conflict) {
            throw new IOException("Đã có " + out.getName() + ", không ghi đè.", conflict);
        }
    }

    /** Giải nén toàn bộ vào j.dest, có mật khẩu j.password. */
    static void extractAll(FileOps.Job j) throws Exception {
        File zip = j.sources.get(0);
        List<Entry> entries = list(zip);
        long total = 0;
        for (Entry e : entries) total += e.usize;
        j.totalBytes = total;
        j.totalItems = entries.size();
        prepareDestination(j);
        String root = Fm.canon(j.dest) + "/";
        for (Entry e : entries) {
            if (j.cancelled) throw new InterruptedException("Đã huỷ");
            File out = new File(j.dest, e.name);
            if (!(Fm.canon(out) + (e.isDir() ? "/" : "")).startsWith(root)) {
                throw new IOException("Tệp nén có đường dẫn không an toàn: " + e.name);
            }
            if (e.isDir()) {
                if (!out.mkdirs() && !out.isDirectory()) throw new IOException("Không tạo được thư mục " + out.getName());
                j.doneItems++;
                continue;
            }
            j.current = out.getName();
            extractNew(zip, e, j.password, out, j);
            out.setLastModified(dosToMillis(e.date, e.time));
            j.doneItems++;
        }
    }

    /** Lấy một tệp trong ZIP ra (dùng khi xem bên trong ZIP). */
    public static File extractOne(File zip, Entry e, String password, File dest) throws Exception {
        extractNew(zip, e, password, dest, null);
        return dest;
    }

    private static void extractNew(File zip, Entry e, String password, File dest, FileOps.Job j) throws Exception {
        File parent = dest.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        OutputStream owned = newOutput(dest);
        boolean ok = false;
        try {
            try (OutputStream os = owned) {
                extract(zip, e, password, os, j);
            }
            ok = true;
        } finally {
            if (!ok) dest.delete();
        }
    }

    // ----- Ghi ZIP có mật khẩu -----

    static class CountOut extends FilterOutputStream {
        long count;

        CountOut(OutputStream o) { super(o); }

        public void write(int b) throws IOException {
            out.write(b);
            count++;
        }

        public void write(byte[] b, int off, int len) throws IOException {
            out.write(b, off, len);
            count += len;
        }
    }

    private static void w16(OutputStream o, int v) throws IOException {
        o.write(v & 0xff);
        o.write((v >>> 8) & 0xff);
    }

    private static void w32(OutputStream o, long v) throws IOException {
        o.write((int) (v & 0xff));
        o.write((int) ((v >>> 8) & 0xff));
        o.write((int) ((v >>> 16) & 0xff));
        o.write((int) ((v >>> 24) & 0xff));
    }

    private static int[] dos(long ms) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(ms);
        int year = Math.max(1980, c.get(Calendar.YEAR));
        int time = (c.get(Calendar.HOUR_OF_DAY) << 11) | (c.get(Calendar.MINUTE) << 5) | (c.get(Calendar.SECOND) / 2);
        int date = ((year - 1980) << 9) | ((c.get(Calendar.MONTH) + 1) << 5) | c.get(Calendar.DAY_OF_MONTH);
        return new int[]{time, date};
    }

    static long dosToMillis(int date, int time) {
        Calendar c = Calendar.getInstance();
        c.set(((date >> 9) & 0x7f) + 1980, ((date >> 5) & 0xf) - 1, date & 0x1f,
                (time >> 11) & 0x1f, (time >> 5) & 0x3f, (time & 0x1f) * 2);
        return c.getTimeInMillis();
    }

    static class Rec {
        byte[] name;
        int flags, method, time, date;
        long crc, csize, usize, offset;
        boolean dir;
    }

    /** Nén j.sources thành j.dest, đặt mật khẩu j.password. */
    static void writeEncrypted(FileOps.Job j) throws Exception {
        if (hasZip4j()) {
            writeEncryptedWithZip4j(j);
            return;
        }
        File tmp = File.createTempFile(".meridian-", ".dangnen", j.dest.getParentFile());
        CountOut out = null;
        List<Rec> recs = new ArrayList<>();
        SecureRandom rnd = new SecureRandom();
        try {
            out = new CountOut(new BufferedOutputStream(new FileOutputStream(tmp), 262144));
            for (File s : j.sources) addRec(j, out, recs, s, s.getName(), rnd);
            long cdStart = out.count;
            for (Rec r : recs) {
                w32(out, 0x02014b50L);
                w16(out, 20);
                w16(out, 20);
                w16(out, r.flags);
                w16(out, r.method);
                w16(out, r.time);
                w16(out, r.date);
                w32(out, r.crc);
                w32(out, r.csize);
                w32(out, r.usize);
                w16(out, r.name.length);
                w16(out, 0);
                w16(out, 0);
                w16(out, 0);
                w16(out, 0);
                w32(out, r.dir ? 0x10 : 0);
                w32(out, r.offset);
                out.write(r.name);
            }
            long cdSize = out.count - cdStart;
            if (out.count > 0xFFFFFFFFL || recs.size() > 0xFFFF) throw new IOException("Tệp ZIP quá 4 GB, bản này chưa hỗ trợ");
            w32(out, 0x06054b50L);
            w16(out, 0);
            w16(out, 0);
            w16(out, recs.size());
            w16(out, recs.size());
            w32(out, cdSize);
            w32(out, cdStart);
            w16(out, 0);
            out.close();
            out = null;
            FileOps.publishZip(j, tmp);
        } finally {
            if (out != null) try {
                out.close();
            } catch (Exception ignored) {
            }
            if (tmp.exists()) tmp.delete();
        }
    }

    private static void addRec(FileOps.Job j, CountOut out, List<Rec> recs, File f, String name, SecureRandom rnd) throws Exception {
        if (j.cancelled) throw new InterruptedException("Đã huỷ");
        Rec r = new Rec();
        int[] dt = dos(f.lastModified());
        r.time = dt[0];
        r.date = dt[1];
        r.offset = out.count;
        r.dir = f.isDirectory();
        r.name = (r.dir ? name + "/" : name).getBytes(Charset.forName("UTF-8"));
        r.flags = 0x800 | (r.dir ? 0 : 0x0009); // UTF-8; tệp: có mật khẩu + kích thước ghi sau
        r.method = r.dir ? 0 : 8;
        w32(out, 0x04034b50L);
        w16(out, 20);
        w16(out, r.flags);
        w16(out, r.method);
        w16(out, r.time);
        w16(out, r.date);
        w32(out, 0);
        w32(out, 0);
        w32(out, 0);
        w16(out, r.name.length);
        w16(out, 0);
        out.write(r.name);
        if (r.dir) {
            recs.add(r);
            File[] l = f.listFiles();
            if (l == null) throw new IOException("Không đọc được thư mục " + f.getName());
            for (File c : l) addRec(j, out, recs, c, name + "/" + c.getName(), rnd);
            j.doneItems++;
            return;
        }
        j.current = f.getName();
        Keys k = new Keys(j.password);
        long dataStart = out.count;
        byte[] head = new byte[12];
        rnd.nextBytes(head);
        head[11] = (byte) ((r.time >> 8) & 0xff); // kiểm tra mật khẩu theo giờ (có cờ kích thước ghi sau)
        for (byte b : head) out.write(k.encrypt(b & 0xff));
        Deflater def = new Deflater(Deflater.DEFAULT_COMPRESSION, true);
        CRC32 crc = new CRC32();
        byte[] buf = new byte[262144], obuf = new byte[262144];
        InputStream in = new FileInputStream(f);
        long usize = 0;
        try {
            int n;
            while ((n = in.read(buf)) > 0) {
                while (j.paused && !j.cancelled) Thread.sleep(200);
                if (j.cancelled) throw new InterruptedException("Đã huỷ");
                crc.update(buf, 0, n);
                usize += n;
                j.doneBytes += n;
                def.setInput(buf, 0, n);
                while (!def.needsInput()) {
                    int m = def.deflate(obuf);
                    for (int i = 0; i < m; i++) obuf[i] = (byte) k.encrypt(obuf[i] & 0xff);
                    out.write(obuf, 0, m);
                }
            }
            def.finish();
            while (!def.finished()) {
                int m = def.deflate(obuf);
                for (int i = 0; i < m; i++) obuf[i] = (byte) k.encrypt(obuf[i] & 0xff);
                out.write(obuf, 0, m);
            }
        } finally {
            in.close();
            def.end();
        }
        r.crc = crc.getValue();
        r.usize = usize;
        r.csize = out.count - dataStart;
        w32(out, 0x08074b50L);
        w32(out, r.crc);
        w32(out, r.csize);
        w32(out, r.usize);
        recs.add(r);
        j.doneItems++;
    }
}
