package com.ngocnhi.meridianmusic;

import android.content.Context;
import android.media.MediaScannerConnection;
import android.os.Environment;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Bộ đệm đĩa cục bộ thông minh (LRU 200 MB) + Lưu ngoại tuyến cho nhạc trực tuyến YouTube / SoundCloud:
 * - Tải phân đoạn HTTP Range (2 MB/đoạn, tự thử lại 3 lần) giúp chống bóp băng thông và chống đứt kết nối trên YouTube.
 * - Hỗ trợ đầy đủ tải & ghép phân đoạn HLS (.m3u8, kể cả master playlist và #EXT-X-MAP fMP4) cho SoundCloud.
 * - Bài <= 25 MB: tải đệm về cacheDir/online_cache/ để phát qua Mm8D (Steam Audio 3D, BRIR, AutoEQ, Sonic WSOLA,
 *   và tách 4 stem AI Demucs) với khả năng tua tức thì và không bị lỗi hết hạn URL giữa bài.
 * - Khi người dùng chọn "Tải về máy": sao chép ngay từ bộ đệm sang Music/Meridian Online/ không cần tải lại.
 */
public final class MmOnlineCache {

    private static final long MAX_CACHE_BYTES = 200L * 1024L * 1024L; // 200 MB LRU
    private static final long MAX_PRECACHE_BYTES = 25L * 1024L * 1024L; // 25 MB threshold
    private static final long RANGE_CHUNK_BYTES = 2L * 1024L * 1024L; // 2 MB mỗi đoạn chống bóp băng thông YouTube
    private static final int MAX_RETRIES = 3;
    private static final String UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";

    private MmOnlineCache() {}

    static boolean shouldPrecache(long bytes) {
        return bytes > 0 && bytes <= MAX_PRECACHE_BYTES;
    }

    public static File cacheDir(Context ctx) {
        File dir = new File(ctx.getApplicationContext().getCacheDir(), "online_cache");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    /** Tìm tệp đã đệm hoàn chỉnh trong bộ nhớ đệm (nếu có). */
    public static File findCachedFile(Context ctx, String onlineUri) {
        if (ctx == null || !MmOnlineExtractor.isOnlineUri(onlineUri)) return null;
        String key = hashKey(onlineUri);
        File dir = cacheDir(ctx);
        String[] exts = {"m4a", "webm", "mp3", "opus", "ogg", "aac", "ts"};
        for (String ext : exts) {
            File f = new File(dir, key + "." + ext);
            if (f.isFile() && f.length() > 4096L) {
                f.setLastModified(System.currentTimeMillis());
                return f;
            }
        }
        return null;
    }

    static final class SpatialSource {
        final String source, reason;
        SpatialSource(String source, String reason) { this.source = source; this.reason = reason; }
    }

    /** A permitted, complete copy for spatial decoding, or the same ordinary stream and a safe reason. */
    static SpatialSource prepareSpatialSource(Context ctx, String onlineUri,
                                               java.util.function.BooleanSupplier canceled) throws IOException {
        MmRoomBuffer.checkCanceled(canceled);
        File cached = findCachedFile(ctx, onlineUri);
        if (cached != null) return new SpatialSource(cached.getAbsolutePath(), "");
        if (MmOnlineExtractor.isYouTubeUri(onlineUri)) {
            File local = importMusic(ctx, onlineUri, false);
            MmRoomBuffer.checkCanceled(canceled);
            return new SpatialSource(local.getAbsolutePath(), "");
        }
        return bufferSpatialSource(ctx, onlineUri, MmOnlineExtractor.resolveAudioStream(ctx, onlineUri), canceled);
    }

    static SpatialSource bufferSpatialSource(Context ctx, String onlineUri, MmOnlineExtractor.ResolvedStream stream,
                                             java.util.function.BooleanSupplier canceled) throws IOException {
        MmRoomBuffer.checkCanceled(canceled);
        if (!MmPlaybackGuard.remote(stream.streamUrl)) throw new IOException("Invalid media URL");
        File dir = cacheDir(ctx);
        File work = null;
        try {
            work = File.createTempFile("spatial_buffer_", ".part", ctx.getCacheDir());
            String ext = MmRoomBuffer.download(stream.streamUrl, stream.isHls, safeExt(stream.ext), work, canceled);
            MmRoomBuffer.checkCanceled(canceled);
            if (work.length() <= 4096L) throw new IOException("Incomplete spatial buffer");
            File ready = findCachedFile(ctx, onlineUri);
            if (ready != null) return new SpatialSource(ready.getAbsolutePath(), "");
            File output = new File(dir, hashKey(onlineUri) + "." + ext);
            if (!work.renameTo(output)) throw new IOException("Unable to finalize spatial buffer");
            // The completed file may be reused by a later generation, but never start the old request.
            trimLruCache(ctx);
            if (!output.isFile()) throw new IOException("Spatial buffer no longer exists");
            return new SpatialSource(output.getAbsolutePath(), "");
        } catch (MmRoomBuffer.Unsupported e) {
            MmRoomBuffer.checkCanceled(canceled);
            return new SpatialSource(stream.streamUrl, "buffer_unsupported");
        } catch (MmRoomBuffer.Limit e) {
            MmRoomBuffer.checkCanceled(canceled);
            return new SpatialSource(stream.streamUrl, "buffer_limit");
        } catch (IOException | SecurityException e) {
            MmRoomBuffer.checkCanceled(canceled);
            return new SpatialSource(stream.streamUrl, "buffer_failed");
        } finally {
            if (work != null) work.delete();
        }
    }

    public static String preparePlayableSource(Context ctx, String onlineUri) throws IOException {
        File cached = findCachedFile(ctx, onlineUri);
        if (cached != null) return cached.getAbsolutePath();
        if (MmOnlineExtractor.isYouTubeUri(onlineUri)) return onlineUri;

        MmOnlineExtractor.ResolvedStream rs = MmOnlineExtractor.resolveAudioStream(ctx, onlineUri);
        if (!MmPlaybackGuard.remote(rs.streamUrl)) throw new IOException("Invalid media URL");
        if (rs.isHls) return rs.streamUrl;

        long contentLen = probeContentLength(rs.streamUrl);
        // A failed HEAD returns -1. Never try to pre-download an unknown-length or
        // live stream to completion before starting the platform player.
        if (shouldPrecache(contentLen)) {
            String ext = safeExt(rs.ext);
            File dst = new File(cacheDir(ctx), hashKey(onlineUri) + "." + ext);
            File part = new File(cacheDir(ctx), hashKey(onlineUri) + "." + ext + ".part");
            try {
                downloadProgressiveRange(rs.streamUrl, part, contentLen);
                if (part.isFile() && part.length() > 4096L && part.length() == contentLen) {
                    if (dst.exists()) dst.delete();
                    if (part.renameTo(dst)) {
                        trimLruCache(ctx);
                        return dst.getAbsolutePath();
                    }
                }
            } catch (IOException | SecurityException ignored) {
                // Keep the resolved URL playable if caching failed.
            } finally {
                if (part.exists()) part.delete();
            }
        }
        return rs.streamUrl;
    }

    /** Tải hoặc sao chép bài trực tuyến (cả progressive YouTube lẫn HLS .m3u8 SoundCloud) sang Music/Meridian Online/. */
    public static File saveToOfflineMusic(Context ctx, String onlineUri) throws IOException {
        if (ctx == null || !MmOnlineExtractor.isOnlineUri(onlineUri)) {
            throw new IOException("Chỉ hỗ trợ tải bài nhạc trực tuyến.");
        }
        MmOnlineExtractor.OnlineTrack meta = MmOnlineExtractor.loadMeta(ctx, onlineUri);
        File cached = findCachedFile(ctx, onlineUri);
        if (cached == null && MmOnlineExtractor.isYouTubeUri(onlineUri)) cached = importMusic(ctx, onlineUri, true);
        String ext = "m4a";
        if (cached != null) {
            int dot = cached.getName().lastIndexOf('.');
            if (dot > 0) ext = cached.getName().substring(dot + 1);
        } else {
            MmOnlineExtractor.ResolvedStream rs = MmOnlineExtractor.resolveAudioStream(ctx, onlineUri);
            if (rs.isHls) {
                File tmpPart = new File(cacheDir(ctx), hashKey(onlineUri) + ".hls.part");
                try {
                    ext = downloadHlsToFile(rs.streamUrl, tmpPart);
                    cached = new File(cacheDir(ctx), hashKey(onlineUri) + "." + ext);
                    if (cached.exists()) cached.delete();
                    if (!tmpPart.renameTo(cached)) {
                        throw new IOException("Không thể lưu tệp ghép HLS.");
                    }
                } catch (IOException e) {
                    if (tmpPart.exists()) tmpPart.delete();
                    throw e;
                }
            } else {
                ext = safeExt(rs.ext);
                cached = new File(cacheDir(ctx), hashKey(onlineUri) + "." + ext);
                File part = new File(cacheDir(ctx), hashKey(onlineUri) + "." + ext + ".part");
                try {
                    long len = probeContentLength(rs.streamUrl);
                    downloadProgressiveRange(rs.streamUrl, part, len);
                    if (cached.exists()) cached.delete();
                    if (!part.renameTo(cached)) {
                        throw new IOException("Không thể lưu tệp đệm.");
                    }
                } catch (IOException e) {
                    if (part.exists()) part.delete();
                    throw e;
                }
            }
            trimLruCache(ctx);
            meta = MmOnlineExtractor.loadMeta(ctx, onlineUri);
        }

        File musicRoot = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC);
        File outDir = new File(musicRoot, "Meridian Online");
        if (!outDir.exists() && !outDir.mkdirs()) {
            outDir = new File(ctx.getExternalFilesDir(Environment.DIRECTORY_MUSIC), "Meridian Online");
            if (!outDir.exists()) outDir.mkdirs();
        }
        String baseName = (meta != null && !meta.title.isEmpty()) ? meta.title : ("track_" + hashKey(onlineUri).substring(0, 8));
        if (meta != null && !meta.artist.isEmpty() && !baseName.toLowerCase(Locale.ROOT).contains(meta.artist.toLowerCase(Locale.ROOT))) {
            baseName = baseName + " - " + meta.artist;
        }
        String cleanName = sanitizeFileName(baseName) + "." + ext;
        File outFile = new File(outDir, cleanName);
        copyFile(cached, outFile);
        try {
            MediaScannerConnection.scanFile(ctx.getApplicationContext(),
                    new String[]{outFile.getAbsolutePath()}, null, null);
        } catch (Throwable ignored) {
        }
        return outFile;
    }

    /**
     * Tải tệp progressive bằng HTTP Range từng đoạn 2 MB (chống bóp băng thông YouTube),
     * tự thử lại tối đa 3 lần mỗi đoạn và tự chuyển về tải 1 mạch nếu máy chủ trả 200 OK.
     */
    static void downloadProgressiveRange(String urlStr, File out, long knownLength) throws IOException {
        try (FileOutputStream fos = new FileOutputStream(out)) {
            long offset = 0L;
            long totalLen = knownLength;
            byte[] buf = new byte[16384];

            while (true) {
                long end = (totalLen > 0L)
                        ? Math.min(totalLen - 1L, offset + RANGE_CHUNK_BYTES - 1L)
                        : (offset + RANGE_CHUNK_BYTES - 1L);
                if (totalLen > 0L && offset >= totalLen) break;

                boolean chunkDone = false;
                IOException lastErr = null;
                for (int attempt = 0; attempt < MAX_RETRIES && !chunkDone; attempt++) {
                    HttpURLConnection conn = null;
                    try {
                        conn = (HttpURLConnection) new URL(urlStr).openConnection();
                        conn.setConnectTimeout(15000);
                        conn.setReadTimeout(25000);
                        conn.setInstanceFollowRedirects(true);
                        conn.setRequestProperty("User-Agent", UA);
                        conn.setRequestProperty("Range", "bytes=" + offset + "-" + end);

                        int code = conn.getResponseCode();
                        String type = conn.getContentType();
                        if (type != null) {
                            String mime = type.toLowerCase(Locale.ROOT);
                            if (mime.startsWith("text/html") || mime.startsWith("application/json"))
                                throw new IOException("Expected audio, received an error document");
                        }
                        if (code == 416) {
                            // Đã chạm cuối tệp
                            return;
                        }
                        if (code == 200) {
                            // Máy chủ không hỗ trợ Range -> đọc trọn luồng từ đầu trong 1 lượt
                            fos.getChannel().truncate(0L);
                            fos.getChannel().position(0L);
                            offset = 0L;
                            try (InputStream in = conn.getInputStream()) {
                                int n;
                                while ((n = in.read(buf)) >= 0) {
                                    if (n > 0) {
                                        if (totalLen > 0 && fos.getChannel().position() + n > totalLen)
                                            throw new IOException("Media exceeds advertised length");
                                        fos.write(buf, 0, n);
                                    }
                                }
                            }
                            if (totalLen > 0 && fos.getChannel().position() != totalLen)
                                throw new IOException("Incomplete media response");
                            return;
                        }
                        if (code != 206) {
                            throw new IOException("Tải phân đoạn thất bại: HTTP " + code);
                        }

                        if (totalLen <= 0L) {
                            long parsed = parseTotalFromContentRange(conn.getHeaderField("Content-Range"));
                            if (parsed > 0L) totalLen = parsed;
                        }

                        long gotBytes = 0L;
                        try (InputStream in = conn.getInputStream()) {
                            int n;
                            while ((n = in.read(buf)) >= 0) {
                                if (n > 0) {
                                    if (totalLen > 0 && offset + gotBytes + n > totalLen)
                                        throw new IOException("Invalid media range length");
                                    fos.write(buf, 0, n);
                                    gotBytes += n;
                                }
                            }
                        }
                        if (gotBytes <= 0L) {
                            return;
                        }
                        offset += gotBytes;
                        chunkDone = true;
                        if (totalLen <= 0L && gotBytes < RANGE_CHUNK_BYTES) {
                            return;
                        }
                    } catch (IOException e) {
                        // Never append a retried chunk after a partial copy.
                        fos.getChannel().truncate(offset);
                        fos.getChannel().position(offset);
                        lastErr = e;
                        sleepQuiet(400L * (attempt + 1));
                    } finally {
                        if (conn != null) conn.disconnect();
                    }
                }
                if (!chunkDone) {
                    throw lastErr != null ? lastErr : new IOException("Đứt kết nối khi tải luồng âm thanh.");
                }
            }
        }
    }

    /**
     * Tải và ghép toàn bộ phân đoạn của luồng HLS (.m3u8 — SoundCloud / stream phân mảnh) thành 1 tệp hoàn chỉnh.
     * Hỗ trợ master playlist (chọn băng thông cao nhất), #EXT-X-MAP (init segment fMP4) và tự thử lại từng đoạn.
     * Trả về đuôi tệp phù hợp ("mp3", "m4a", "aac", "ts").
     */
    static String downloadHlsToFile(String playlistUrl, File out) throws IOException {
        String mediaUrl = playlistUrl;
        List<String> lines = fetchLinesWithRetry(mediaUrl);

        // Nếu là Master Playlist (#EXT-X-STREAM-INF), chọn biến thể có BANDWIDTH cao nhất
        String bestVariant = pickBestHlsVariant(mediaUrl, lines);
        if (bestVariant != null) {
            mediaUrl = bestVariant;
            lines = fetchLinesWithRetry(mediaUrl);
        }

        List<String> segments = new ArrayList<>();
        boolean hasMp4Map = false;
        for (String raw : lines) {
            String line = raw == null ? "" : raw.trim();
            if (line.isEmpty()) continue;
            if (line.startsWith("#EXT-X-MAP:")) {
                String mapUri = extractQuotedAttr(line, "URI");
                if (mapUri != null && !mapUri.isEmpty()) {
                    segments.add(resolveUrl(mediaUrl, mapUri));
                    hasMp4Map = true;
                }
            } else if (!line.startsWith("#")) {
                segments.add(resolveUrl(mediaUrl, line));
            }
        }
        if (segments.isEmpty()) {
            throw new IOException("Danh sách phát HLS không có phân đoạn âm thanh hợp lệ.");
        }

        String ext = guessHlsExt(segments, hasMp4Map);
        byte[] buf = new byte[16384];
        try (FileOutputStream fos = new FileOutputStream(out)) {
            for (String segUrl : segments) {
                downloadSegmentWithRetry(segUrl, fos, buf);
            }
        }
        return ext;
    }

    private static String pickBestHlsVariant(String baseUrl, List<String> lines) {
        String bestUrl = null;
        long bestBw = -1L;
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i).trim();
            if (line.startsWith("#EXT-X-STREAM-INF:")) {
                long bw = 0L;
                int idx = line.indexOf("BANDWIDTH=");
                if (idx >= 0) {
                    String rest = line.substring(idx + 10);
                    int end = 0;
                    while (end < rest.length() && Character.isDigit(rest.charAt(end))) end++;
                    if (end > 0) {
                        try { bw = Long.parseLong(rest.substring(0, end)); } catch (Exception ignored) {}
                    }
                }
                for (int j = i + 1; j < lines.size(); j++) {
                    String next = lines.get(j).trim();
                    if (!next.isEmpty() && !next.startsWith("#")) {
                        if (bw > bestBw) {
                            bestBw = bw;
                            bestUrl = resolveUrl(baseUrl, next);
                        }
                        break;
                    }
                }
            }
        }
        return bestUrl;
    }

    private static String extractQuotedAttr(String line, String attr) {
        String key = attr + "=\"";
        int idx = line.indexOf(key);
        if (idx < 0) return null;
        int start = idx + key.length();
        int end = line.indexOf('"', start);
        return end > start ? line.substring(start, end) : null;
    }

    private static String resolveUrl(String baseUrl, String ref) {
        try {
            return new URI(baseUrl).resolve(ref).toString();
        } catch (Exception e) {
            return ref;
        }
    }

    private static String guessHlsExt(List<String> segments, boolean hasMp4Map) {
        if (hasMp4Map) return "m4a";
        String sample = segments.get(segments.size() - 1).toLowerCase(Locale.ROOT);
        int q = sample.indexOf('?');
        if (q >= 0) sample = sample.substring(0, q);
        if (sample.endsWith(".mp3")) return "mp3";
        if (sample.endsWith(".m4s") || sample.endsWith(".mp4") || sample.endsWith(".m4a")) return "m4a";
        if (sample.endsWith(".aac")) return "aac";
        if (sample.endsWith(".opus") || sample.endsWith(".ogg")) return "ogg";
        return "ts";
    }

    private static List<String> fetchLinesWithRetry(String urlStr) throws IOException {
        IOException lastErr = null;
        for (int attempt = 0; attempt < MAX_RETRIES; attempt++) {
            HttpURLConnection conn = null;
            try {
                conn = (HttpURLConnection) new URL(urlStr).openConnection();
                conn.setConnectTimeout(15000);
                conn.setReadTimeout(20000);
                conn.setInstanceFollowRedirects(true);
                conn.setRequestProperty("User-Agent", UA);
                int code = conn.getResponseCode();
                if (code < 200 || code >= 300) throw new IOException("HTTP " + code);
                List<String> lines = new ArrayList<>();
                try (BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                    String l;
                    while ((l = br.readLine()) != null) lines.add(l);
                }
                return lines;
            } catch (IOException e) {
                lastErr = e;
                sleepQuiet(350L * (attempt + 1));
            } finally {
                if (conn != null) conn.disconnect();
            }
        }
        throw lastErr != null ? lastErr : new IOException("Không tải được danh sách phát HLS.");
    }

    private static void downloadSegmentWithRetry(String segUrl, FileOutputStream fos, byte[] buf) throws IOException {
        IOException lastErr = null;
        for (int attempt = 0; attempt < MAX_RETRIES; attempt++) {
            HttpURLConnection conn = null;
            try {
                conn = (HttpURLConnection) new URL(segUrl).openConnection();
                conn.setConnectTimeout(15000);
                conn.setReadTimeout(20000);
                conn.setInstanceFollowRedirects(true);
                conn.setRequestProperty("User-Agent", UA);
                int code = conn.getResponseCode();
                if (code < 200 || code >= 300) throw new IOException("HTTP " + code);
                try (InputStream in = conn.getInputStream()) {
                    int n;
                    while ((n = in.read(buf)) >= 0) {
                        if (n > 0) fos.write(buf, 0, n);
                    }
                }
                return;
            } catch (IOException e) {
                lastErr = e;
                sleepQuiet(350L * (attempt + 1));
            } finally {
                if (conn != null) conn.disconnect();
            }
        }
        throw lastErr != null ? lastErr : new IOException("Không tải được phân đoạn HLS.");
    }

    private static long parseTotalFromContentRange(String header) {
        if (header == null) return -1L;
        int slash = header.lastIndexOf('/');
        if (slash < 0 || slash + 1 >= header.length()) return -1L;
        String totalStr = header.substring(slash + 1).trim();
        if ("*".equals(totalStr)) return -1L;
        try {
            return Long.parseLong(totalStr);
        } catch (Exception e) {
            return -1L;
        }
    }

    private static void sleepQuiet(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException ignored) {}
    }

    static String sanitizeFileName(String name) {
        if (name == null || name.trim().isEmpty()) return "meridian_online";
        String s = name.replaceAll("[\\\\/:*?\"<>|\\r\\n\\t]", " ").replaceAll("\\s+", " ").trim();
        if (s.length() > 96) s = s.substring(0, 96).trim();
        return s.isEmpty() ? "meridian_online" : s;
    }

    static String hashKey(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            byte[] d = md.digest(input.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < Math.min(12, d.length); i++) {
                sb.append(String.format(Locale.US, "%02x", d[i] & 0xFF));
            }
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString(input.hashCode());
        }
    }

    private static String safeExt(String ext) {
        if (ext == null) return "m4a";
        String e = ext.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
        return e.isEmpty() ? "m4a" : e;
    }

    private static long probeContentLength(String urlStr) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setRequestMethod("HEAD");
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(8000);
            conn.setRequestProperty("User-Agent", UA);
            int code = conn.getResponseCode();
            if (code >= 200 && code < 400) {
                return conn.getContentLengthLong();
            }
        } catch (Throwable ignored) {
        } finally {
            if (conn != null) conn.disconnect();
        }
        return -1L;
    }

    private static File importMusic(Context ctx, String uri, boolean save) throws IOException {
        File source = MmYouTubeMusic.localFile(ctx, uri, save);
        long bytes = source.length();
        if (bytes <= 4096L || (!save && !shouldPrecache(bytes))) throw new IOException("Cache size");
        File part = File.createTempFile(hashKey(uri), ".part", cacheDir(ctx));
        try {
            copyFile(source, part);
            if (part.length() != bytes || Thread.currentThread().isInterrupted()) throw new IOException("Incomplete");
            String ext;
            try (FileInputStream in = new FileInputStream(part)) {
                int first = in.read();
                ext = first == 0x1a ? "webm" : first == 0x4f ? "ogg" : "m4a";
            }
            File target = new File(cacheDir(ctx), hashKey(uri) + "." + ext);
            if (!part.renameTo(target)) throw new IOException("Cache move");
            trimLruCache(ctx);
            return target;
        } finally {
            part.delete();
        }
    }

    private static void copyFile(File src, File dst) throws IOException {
        try (FileInputStream in = new FileInputStream(src);
             FileOutputStream out = new FileOutputStream(dst)) {
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) >= 0) {
                if (n > 0) out.write(buf, 0, n);
            }
        }
    }

    public static long cacheSizeBytes(Context ctx) {
        File dir = cacheDir(ctx);
        File[] files = dir.listFiles();
        if (files == null) return 0L;
        long total = 0L;
        for (File f : files) if (f.isFile()) total += f.length();
        return total;
    }

    public static long clearCache(Context ctx) {
        File dir = cacheDir(ctx);
        File[] files = dir.listFiles();
        if (files == null) return 0L;
        long freed = 0L;
        for (File f : files) {
            if (f.isFile()) {
                long len = f.length();
                if (f.delete()) freed += len;
            }
        }
        return freed;
    }

    private static void trimLruCache(Context ctx) {
        File dir = cacheDir(ctx);
        File[] files = dir.listFiles();
        if (files == null || files.length == 0) return;
        long total = 0L;
        for (File f : files) {
            if (f.isFile()) total += f.length();
        }
        if (total <= MAX_CACHE_BYTES) return;
        Arrays.sort(files, new Comparator<File>() {
            public int compare(File a, File b) {
                return Long.compare(a.lastModified(), b.lastModified());
            }
        });
        for (File f : files) {
            if (total <= MAX_CACHE_BYTES) break;
            if (f.isFile()) {
                long len = f.length();
                if (f.delete()) total -= len;
            }
        }
    }
}
