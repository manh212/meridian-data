package vn.meridian.instrumental;

import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry;
import org.apache.commons.compress.archivers.sevenz.SevenZFile;
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream;
import org.tukaani.xz.XZInputStream;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.channels.ClosedChannelException;
import java.nio.channels.NonWritableChannelException;
import java.nio.channels.SeekableByteChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Unlimited streaming downloader & archive extractor for SoundFont (.sf2 / .sf3 / .zip / .7z / .tar.xz / .tar.gz / .tar.bz2) files.
 * - Zero file size limit (64-bit long byte counters, streams directly to disk).
 * - Zero artificial timeout cap (readTimeout = 0 for multi-GB / slow mirrors).
 * - Supports HTTP redirects, Range resume for partial downloads, cancellation,
 *   and 100% pure-Java streaming extraction for ZIP, 7Z, TAR.XZ, TAR.GZ, and TAR.BZ2 with zip-slip protection.
 */
public final class SoundFontDownloader {
    private static final String USER_AGENT = "MeridianInstrumental/1.3 (Android)";
    private static final int BUFFER_SIZE = 64 * 1024;
    private static final int MAX_REDIRECTS = 10;

    public interface Listener {
        void onProgress(long downloadedBytes, long totalBytes, String statusText);
    }

    private SoundFontDownloader() {}

    public static synchronized List<File> downloadItem(SoundFontCatalog.Item item,
                                          File targetDir,
                                          AtomicBoolean cancelled,
                                          Listener listener) throws IOException {
        if (!targetDir.exists() && !targetDir.mkdirs()) {
            throw new IOException("Không tạo được thư mục lưu SoundFont.");
        }
        if (item.regions != null) return VcslBank.install(item, targetDir, cancelled, listener);
        String url = item.downloadUrl;
        if (url == null || url.trim().isEmpty()) {
            url = SoundFontCatalog.resolveDownloadUrl(item);
        }
        if (url == null || url.trim().isEmpty()) {
            throw new IOException("Không tìm thấy liên kết tải trực tiếp cho mục này.");
        }

        String ext = guessExtension(url, item.format);
        String safeName = SoundFontLibrary.sanitizeFilename(item.suggestedFileName(), ext);
        File partFile = new File(targetDir, java.util.UUID.nameUUIDFromBytes((url + "|" + item.key()).getBytes(java.nio.charset.StandardCharsets.UTF_8)) + ".part");
        long existingBytes = partFile.isFile() ? partFile.length() : 0L;

        HttpURLConnection conn = openWithRedirects(url, existingBytes);
        try {
            int code = conn.getResponseCode();
            boolean resumed = (code == HttpURLConnection.HTTP_PARTIAL && existingBytes > 0L);
            if (code != HttpURLConnection.HTTP_OK && !resumed) {
                if (existingBytes > 0L && code == 416) {
                    conn.disconnect();
                    partFile.delete();
                    existingBytes = 0L;
                    conn = openWithRedirects(url, 0L);
                    code = conn.getResponseCode();
                }
                if (code != HttpURLConnection.HTTP_OK && code != HttpURLConnection.HTTP_PARTIAL) {
                    throw new IOException("Máy chủ trả về mã lỗi HTTP " + code);
                }
            }

            if (resumed) {
                String range=conn.getHeaderField("Content-Range");
                if(range==null || !range.startsWith("bytes "+existingBytes+"-")){
                    partFile.delete();throw new IOException("Kho trả sai vị trí tải tiếp");
                }
            }
            long contentLength = readContentLengthLong(conn);
            long totalBytes = resumed
                    ? (contentLength > 0 ? existingBytes + contentLength : item.sizeBytes)
                    : (contentLength > 0 ? contentLength : item.sizeBytes);
            long written = resumed ? existingBytes : 0L;

            String finalUrl = conn.getURL() != null ? conn.getURL().toString() : url;
            String cdName = parseContentDispositionFilename(conn.getHeaderField("Content-Disposition"));
            if (cdName != null && !cdName.isEmpty()) {
                safeName = SoundFontLibrary.sanitizeFilename(cdName, ext);
            } else {
                String finalExt = guessExtension(finalUrl, item.format);
                if (!safeName.toLowerCase(Locale.ROOT).endsWith(finalExt)) {
                    safeName = SoundFontLibrary.sanitizeFilename(safeName, finalExt);
                }
            }

            if (listener != null) {
                listener.onProgress(written, totalBytes, resumed ? "Đang tải tiếp..." : "Đang tải xuống...");
            }

            try (InputStream in = new BufferedInputStream(conn.getInputStream(), BUFFER_SIZE);
                 OutputStream out = new BufferedOutputStream(new FileOutputStream(partFile, resumed), BUFFER_SIZE)) {
                byte[] buf = new byte[BUFFER_SIZE];
                long lastNotify = 0L;
                int n;
                while ((n = in.read(buf)) >= 0) {
                    if (Thread.currentThread().isInterrupted() || (cancelled != null && cancelled.get())) {
                        throw new IOException("Đã hủy tải xuống.");
                    }
                    if (n > 0) {
                        out.write(buf, 0, n);
                        written += n;
                        long now = System.currentTimeMillis();
                        if (listener != null && (now - lastNotify >= 250L)) {
                            lastNotify = now;
                            listener.onProgress(written, totalBytes, "Đang tải xuống...");
                        }
                    }
                }
                out.flush();
            }

            if (contentLength > 0 && written != totalBytes) throw new IOException("Tệp chưa tải đủ");
            if (!item.blob.isEmpty() && !VcslBank.verify(partFile, item.blob)) {
                partFile.delete();
                throw new IOException("Mã kiểm tra tệp không khớp");
            }
            long finalTotal = totalBytes > 0 ? totalBytes : written;
            if (listener != null) {
                listener.onProgress(written, finalTotal, "Đang hoàn tất tệp...");
            }

            // Detect archive format by magic bytes (ZIP / 7Z / XZ-TAR / GZ-TAR)
            ArchiveType archiveType = detectArchiveType(partFile);
            if (archiveType != ArchiveType.NONE) {
                if (listener != null) {
                    listener.onProgress(written, finalTotal, "Đang giải nén SoundFont (" + archiveType.label + ")...");
                }
                File stage = new File(targetDir,".studio-unpack-"+java.util.UUID.randomUUID());
                if(!stage.mkdir())throw new IOException("Không tạo được thư mục giải nén");
                List<File> installed=new ArrayList<>();
                boolean complete=false;
                try {
                    List<File> extracted;
                    if (archiveType == ArchiveType.ZIP) {
                        extracted = extractSoundFontsFromZip(partFile, stage, cancelled);
                    } else if (archiveType == ArchiveType.SEVEN_Z) {
                        extracted = extractSoundFontsFrom7z(partFile, stage, cancelled);
                    } else if (archiveType == ArchiveType.XZ) {
                        extracted = extractSoundFontsFromXz(partFile, stage, safeName, cancelled);
                    } else if (archiveType == ArchiveType.BZIP2) {
                        extracted = extractSoundFontsFromBzip2(partFile, stage, safeName, cancelled);
                    } else {
                        extracted = extractSoundFontsFromGzip(partFile, stage, safeName, cancelled);
                    }
                    if(extracted.isEmpty())throw new IOException("Gói không có tệp SoundFont");
                    for(File f:extracted){checkCancelled(cancelled);validate(f);}
                    for(File f:extracted){
                        checkCancelled(cancelled);
                        File dest=SharedFiles.reserve(targetDir,f.getName());
                        installed.add(dest);
                        if(!f.renameTo(dest))throw new IOException("Không lưu được tệp trong gói");
                    }
                    complete=true;
                    return installed;
                } finally {
                    if(!complete)for(File f:installed)f.delete();
                    File[] rest=stage.listFiles();
                    if(rest!=null)for(File f:rest)f.delete();
                    stage.delete();
                    partFile.delete();
                }
            }

            try { validate(partFile); }
            catch (IOException ex) { partFile.delete(); throw ex; }
            if (!item.blob.isEmpty() || item.id.startsWith("sc_"))
                safeName = SoundFontLibrary.sanitizeFilename(item.name + "." + item.format, ext);
            if (!SoundFontLibrary.isSoundFontFileName(safeName))
                safeName+="sf3".equalsIgnoreCase(item.format)?".sf3":".sf2";
            checkCancelled(cancelled);
            File finalFile = SharedFiles.reserve(targetDir,safeName);
            if (!partFile.renameTo(finalFile)) {
                try {copyFile(partFile, finalFile);} catch(IOException e){finalFile.delete();throw e;}
                partFile.delete();
            }
            List<File> result = new ArrayList<>(1);
            result.add(finalFile);
            return result;
        } finally {
            conn.disconnect();
        }
    }

    static void validate(File file) throws IOException {
        try (SoundFontBank bank = new SoundFontBank(file)) {
            if (bank.getPresets().isEmpty()) throw new IOException("Gói không chứa tiếng");
        } catch (RuntimeException e) { throw new IOException("SoundFont không hợp lệ",e); }
    }

    enum ArchiveType {
        NONE(""),
        ZIP("ZIP"),
        SEVEN_Z("7Z"),
        XZ("TAR.XZ"),
        GZIP("TAR.GZ"),
        BZIP2("TAR.BZ2");

        final String label;
        ArchiveType(String label) { this.label = label; }
    }

    static ArchiveType detectArchiveType(File f) {
        if (!f.isFile() || f.length() < 6) return ArchiveType.NONE;
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] sig = new byte[6];
            int n = in.read(sig);
            if (n < 4) return ArchiveType.NONE;
            // ZIP: 50 4B 03 04
            if (sig[0] == 0x50 && sig[1] == 0x4B && sig[2] == 0x03 && sig[3] == 0x04) {
                return ArchiveType.ZIP;
            }
            // 7Z: 37 7A BC AF 27 1C
            if (n >= 6 && sig[0] == 0x37 && sig[1] == 0x7A
                    && (sig[2] & 0xFF) == 0xBC && (sig[3] & 0xFF) == 0xAF
                    && sig[4] == 0x27 && sig[5] == 0x1C) {
                return ArchiveType.SEVEN_Z;
            }
            // XZ: FD 37 7A 58 5A 00
            if (n >= 6 && (sig[0] & 0xFF) == 0xFD && sig[1] == 0x37 && sig[2] == 0x7A
                    && sig[3] == 0x58 && sig[4] == 0x5A && sig[5] == 0x00) {
                return ArchiveType.XZ;
            }
            // GZIP: 1F 8B
            if (sig[0] == 0x1F && (sig[1] & 0xFF) == 0x8B) {
                return ArchiveType.GZIP;
            }
            // BZIP2: 42 5A 68 ('B','Z','h')
            if (sig[0] == 0x42 && sig[1] == 0x5A && sig[2] == 0x68) {
                return ArchiveType.BZIP2;
            }
        } catch (IOException ignored) {}
        return ArchiveType.NONE;
    }

    static List<File> extractSoundFontsFromZip(File zipFile, File targetDir, AtomicBoolean cancelled)
            throws IOException {
        List<File> extracted = new ArrayList<>();
        File canonicalBase = targetDir.getCanonicalFile();
        try (ZipInputStream zis = new ZipInputStream(new BufferedInputStream(new FileInputStream(zipFile), BUFFER_SIZE))) {
            ZipEntry entry;
            byte[] buf = new byte[BUFFER_SIZE];
            while ((entry = zis.getNextEntry()) != null) {
                checkCancelled(cancelled);
                if (entry.isDirectory()) continue;
                String baseName = new File(entry.getName()).getName();
                if (!SoundFontLibrary.isSoundFontFileName(baseName)) continue;
                File outFile = safeOutputFile(targetDir, canonicalBase, baseName);
                try (OutputStream out = new BufferedOutputStream(new FileOutputStream(outFile), BUFFER_SIZE)) {
                    int n;
                    while ((n = zis.read(buf)) >= 0) {
                        if (Thread.currentThread().isInterrupted() || (cancelled != null && cancelled.get())) {
                            outFile.delete();
                            throw new IOException("Đã hủy giải nén.");
                        }
                        if (n > 0) out.write(buf, 0, n);
                    }
                }
                extracted.add(outFile);
            }
        }
        return extracted;
    }

    static List<File> extractSoundFontsFrom7z(File sevenZFile, File targetDir, AtomicBoolean cancelled)
            throws IOException {
        List<File> extracted = new ArrayList<>();
        File canonicalBase = targetDir.getCanonicalFile();
        try (SeekableByteChannel channel = new RandomAccessFileChannel(sevenZFile);
             SevenZFile sz = new SevenZFile(channel)) {
            SevenZArchiveEntry entry;
            byte[] buf = new byte[BUFFER_SIZE];
            while ((entry = sz.getNextEntry()) != null) {
                checkCancelled(cancelled);
                if (entry.isDirectory()) continue;
                String baseName = new File(entry.getName()).getName();
                if (!SoundFontLibrary.isSoundFontFileName(baseName)) continue;
                File outFile = safeOutputFile(targetDir, canonicalBase, baseName);
                try (OutputStream out = new BufferedOutputStream(new FileOutputStream(outFile), BUFFER_SIZE)) {
                    int n;
                    while ((n = sz.read(buf)) >= 0) {
                        if (Thread.currentThread().isInterrupted() || (cancelled != null && cancelled.get())) {
                            outFile.delete();
                            throw new IOException("Đã hủy giải nén.");
                        }
                        if (n > 0) out.write(buf, 0, n);
                    }
                }
                extracted.add(outFile);
            }
        }
        return extracted;
    }

    static List<File> extractSoundFontsFromXz(File xzFile, File targetDir, String fallbackName, AtomicBoolean cancelled)
            throws IOException {
        try (InputStream rawIn = new BufferedInputStream(new FileInputStream(xzFile), BUFFER_SIZE);
             InputStream xzIn = new XZInputStream(rawIn)) {
            return extractSoundFontsFromCompressedStream(xzIn, targetDir, fallbackName, cancelled);
        }
    }

    static List<File> extractSoundFontsFromGzip(File gzFile, File targetDir, String fallbackName, AtomicBoolean cancelled)
            throws IOException {
        try (InputStream rawIn = new BufferedInputStream(new FileInputStream(gzFile), BUFFER_SIZE);
             InputStream gzIn = new GZIPInputStream(rawIn, BUFFER_SIZE)) {
            return extractSoundFontsFromCompressedStream(gzIn, targetDir, fallbackName, cancelled);
        }
    }

    static List<File> extractSoundFontsFromBzip2(File bz2File, File targetDir, String fallbackName, AtomicBoolean cancelled)
            throws IOException {
        try (InputStream rawIn = new BufferedInputStream(new FileInputStream(bz2File), BUFFER_SIZE);
             InputStream bzIn = new BZip2CompressorInputStream(rawIn, true)) {
            return extractSoundFontsFromCompressedStream(bzIn, targetDir, fallbackName, cancelled);
        }
    }

    private static List<File> extractSoundFontsFromCompressedStream(InputStream decompressed,
                                                                    File targetDir,
                                                                    String fallbackName,
                                                                    AtomicBoolean cancelled) throws IOException {
        BufferedInputStream bis = new BufferedInputStream(decompressed, BUFFER_SIZE);
        bis.mark(16);
        byte[] head = new byte[12];
        int read = readFullyUpTo(bis, head);
        bis.reset();

        File canonicalBase = targetDir.getCanonicalFile();
        // Raw single compressed SoundFont (.sf2.xz / .sf2.gz)
        if (read >= 12 && head[0] == 'R' && head[1] == 'I' && head[2] == 'F' && head[3] == 'F'
                && head[8] == 's' && head[9] == 'f' && head[10] == 'b' && head[11] == 'k') {
            String base = fallbackName.replaceAll("(?i)\\.(tar\\.xz|txz|xz|tar\\.gz|tgz|gz|tar\\.bz2|tbz2|bz2)$", "");
            if (!SoundFontLibrary.isSoundFontFileName(base)) base = base + ".sf2";
            File outFile = safeOutputFile(targetDir, canonicalBase, base);
            byte[] buf = new byte[BUFFER_SIZE];
            try (OutputStream out = new BufferedOutputStream(new FileOutputStream(outFile), BUFFER_SIZE)) {
                int n;
                while ((n = bis.read(buf)) >= 0) {
                    if (Thread.currentThread().isInterrupted() || (cancelled != null && cancelled.get())) {
                        outFile.delete();
                        throw new IOException("Đã hủy giải nén.");
                    }
                    if (n > 0) out.write(buf, 0, n);
                }
            }
            List<File> single = new ArrayList<>(1);
            single.add(outFile);
            return single;
        }

        // Standard TAR archive (.tar.xz / .tar.gz)
        List<File> extracted = new ArrayList<>();
        try (TarArchiveInputStream tis = new TarArchiveInputStream(bis)) {
            TarArchiveEntry entry;
            byte[] buf = new byte[BUFFER_SIZE];
            while ((entry = tis.getNextTarEntry()) != null) {
                checkCancelled(cancelled);
                if (entry.isDirectory()) continue;
                String baseName = new File(entry.getName()).getName();
                if (!SoundFontLibrary.isSoundFontFileName(baseName)) continue;
                File outFile = safeOutputFile(targetDir, canonicalBase, baseName);
                try (OutputStream out = new BufferedOutputStream(new FileOutputStream(outFile), BUFFER_SIZE)) {
                    int n;
                    while ((n = tis.read(buf)) >= 0) {
                        if (Thread.currentThread().isInterrupted() || (cancelled != null && cancelled.get())) {
                            outFile.delete();
                            throw new IOException("Đã hủy giải nén.");
                        }
                        if (n > 0) out.write(buf, 0, n);
                    }
                }
                extracted.add(outFile);
            }
        }
        return extracted;
    }

    private static int readFullyUpTo(InputStream in, byte[] buf) throws IOException {
        int total = 0;
        while (total < buf.length) {
            int n = in.read(buf, total, buf.length - total);
            if (n < 0) break;
            total += n;
        }
        return total;
    }

    private static File safeOutputFile(File targetDir, File canonicalBase, String baseName) throws IOException {
        File outFile = uniqueFile(targetDir, SoundFontLibrary.sanitizeFilename(baseName, ".sf2"));
        File canonicalOut = outFile.getCanonicalFile();
        if (!canonicalOut.getPath().startsWith(canonicalBase.getPath() + File.separator)) {
            throw new IOException("Đường dẫn tệp nén không hợp lệ.");
        }
        return outFile;
    }

    private static void checkCancelled(AtomicBoolean cancelled) throws IOException {
        if (Thread.currentThread().isInterrupted() || (cancelled != null && cancelled.get())) {
            throw new IOException("Đã hủy giải nén.");
        }
    }

    /**
     * Read-only SeekableByteChannel backed by RandomAccessFile so SevenZFile streams
     * directly from disk on all Android API 24+ devices without java.nio.file.Path.
     */
    private static final class RandomAccessFileChannel implements SeekableByteChannel {
        private final RandomAccessFile raf;
        private boolean open = true;

        RandomAccessFileChannel(File file) throws IOException {
            this.raf = new RandomAccessFile(file, "r");
        }

        @Override
        public int read(ByteBuffer dst) throws IOException {
            if (!open) throw new ClosedChannelException();
            int rem = dst.remaining();
            if (rem == 0) return 0;
            byte[] tmp = new byte[Math.min(rem, BUFFER_SIZE)];
            int n = raf.read(tmp, 0, tmp.length);
            if (n > 0) dst.put(tmp, 0, n);
            return n;
        }

        @Override
        public int write(ByteBuffer src) {
            throw new NonWritableChannelException();
        }

        @Override
        public long position() throws IOException {
            if (!open) throw new ClosedChannelException();
            return raf.getFilePointer();
        }

        @Override
        public SeekableByteChannel position(long newPosition) throws IOException {
            if (!open) throw new ClosedChannelException();
            raf.seek(newPosition);
            return this;
        }

        @Override
        public long size() throws IOException {
            if (!open) throw new ClosedChannelException();
            return raf.length();
        }

        @Override
        public SeekableByteChannel truncate(long size) {
            throw new NonWritableChannelException();
        }

        @Override
        public boolean isOpen() {
            return open;
        }

        @Override
        public void close() throws IOException {
            if (open) {
                open = false;
                raf.close();
            }
        }
    }

    static HttpURLConnection openWithRedirects(String urlStr, long rangeStart) throws IOException {
        String current = urlStr;
        for (int i = 0; i < MAX_REDIRECTS; i++) {
            HttpURLConnection conn = (HttpURLConnection) new URL(current).openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(30000);
            conn.setReadTimeout(45000);
            conn.setRequestProperty("User-Agent", USER_AGENT);
            if (rangeStart > 0L) {
                conn.setRequestProperty("Range", "bytes=" + rangeStart + "-");
            }
            int code = conn.getResponseCode();
            if (code == HttpURLConnection.HTTP_MOVED_PERM
                    || code == HttpURLConnection.HTTP_MOVED_TEMP
                    || code == HttpURLConnection.HTTP_SEE_OTHER
                    || code == 307 || code == 308) {
                String loc = conn.getHeaderField("Location");
                conn.disconnect();
                if (loc == null || loc.isEmpty()) {
                    throw new IOException("Chuyển hướng không hợp lệ.");
                }
                current = new URL(new URL(current), loc).toString();
                continue;
            }
            return conn;
        }
        throw new IOException("Quá nhiều lần chuyển hướng khi tải tệp.");
    }

    private static long readContentLengthLong(HttpURLConnection conn) {
        String hdr = conn.getHeaderField("Content-Length");
        if (hdr != null) {
            try {
                return Long.parseLong(hdr.trim());
            } catch (NumberFormatException ignored) {}
        }
        return -1L;
    }

    private static String parseContentDispositionFilename(String cd) {
        if (cd == null) return null;
        int idx = cd.toLowerCase(Locale.ROOT).indexOf("filename=");
        if (idx < 0) return null;
        String val = cd.substring(idx + 9).trim();
        if (val.startsWith("\"")) {
            int end = val.indexOf('"', 1);
            if (end > 1) return val.substring(1, end);
        }
        int semi = val.indexOf(';');
        if (semi >= 0) val = val.substring(0, semi).trim();
        return val.replace("\"", "").trim();
    }

    private static String guessExtension(String url, String format) {
        String lower = url == null ? "" : url.toLowerCase(Locale.ROOT);
        int q = lower.indexOf('?');
        if (q >= 0) lower = lower.substring(0, q);
        if (lower.endsWith(".sf3")) return ".sf3";
        if (lower.endsWith(".sf2")) return ".sf2";
        if (lower.endsWith(".tar.xz")) return ".tar.xz";
        if (lower.endsWith(".txz")) return ".txz";
        if (lower.endsWith(".tar.gz")) return ".tar.gz";
        if (lower.endsWith(".tgz")) return ".tgz";
        if (lower.endsWith(".tar.bz2")) return ".tar.bz2";
        if (lower.endsWith(".tbz2")) return ".tbz2";
        if (lower.endsWith(".bz2")) return ".bz2";
        if (lower.endsWith(".7z")) return ".7z";
        if (lower.endsWith(".zip")) return ".zip";
        if (format != null) {
            String fl = format.toLowerCase(Locale.ROOT);
            if (fl.contains("sf3")) return ".sf3";
            if (fl.contains("7z")) return ".7z";
            if (fl.contains("tar.xz") || fl.contains("xz")) return ".tar.xz";
            if (fl.contains("tar.bz2") || fl.contains("bz2")) return ".tar.bz2";
            if (fl.contains("zip")) return ".zip";
        }
        return ".sf2";
    }

    private static File uniqueFile(File dir, String fileName) {
        File f = new File(dir, fileName);
        if (!f.exists()) return f;
        int dot = fileName.lastIndexOf('.');
        String base = dot > 0 ? fileName.substring(0, dot) : fileName;
        String ext = dot > 0 ? fileName.substring(dot) : "";
        for (int i = 2; i <= 10000; i++) {
            File cand = new File(dir, base + " (" + i + ")" + ext);
            if (!cand.exists()) return cand;
        }
        return new File(dir, base + "_" + System.currentTimeMillis() + ext);
    }

    private static void copyFile(File src, File dst) throws IOException {
        try (InputStream in = new BufferedInputStream(new FileInputStream(src), BUFFER_SIZE);
             OutputStream out = new BufferedOutputStream(new FileOutputStream(dst), BUFFER_SIZE)) {
            byte[] buf = new byte[BUFFER_SIZE];
            int n;
            while ((n = in.read(buf)) >= 0) {
                if (n > 0) out.write(buf, 0, n);
            }
        }
    }
}
