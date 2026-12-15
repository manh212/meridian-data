package com.ngocnhi.meridianmusic;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;

final class MmRoomBuffer {
    private static final long MAX_BYTES = 64L * 1024 * 1024;
    private static final long MAX_TIME_NS = 90_000_000_000L;
    private static final int MAX_MANIFEST_BYTES = 256 * 1024;
    private static final int MAX_SEGMENTS = 1024;
    private static final String NONE = "#EXT-X-KEY:METHOD=NONE";

    private MmRoomBuffer() {}

    static final class Unsupported extends IOException {
        Unsupported(String detail) { super(detail); }
    }

    static final class Limit extends IOException {
        Limit(String detail) { super(detail); }
    }

    static void checkCanceled(BooleanSupplier canceled) throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted() || canceled.getAsBoolean()) {
            throw new InterruptedIOException("Room buffer canceled");
        }
    }

    static String download(String address, boolean hls, String extension, File file,
                           BooleanSupplier canceled) throws IOException {
        long deadline = System.nanoTime() + MAX_TIME_NS;
        if (file.getParentFile().getUsableSpace() < MAX_BYTES + 16L * 1024 * 1024) {
            throw new Limit("Not enough cache space");
        }
        URL url = https(address);
        if (!hls) {
            try (FileOutputStream out = new FileOutputStream(file)) {
                copy(url, out, MAX_BYTES, deadline, canceled, false);
                out.getFD().sync();
            }
            return extension;
        }
        List<URL> segments = null;
        for (int i = 0; i <= 1 && segments == null; i++) {
            ByteArrayOutputStream text = new ByteArrayOutputStream();
            url = copy(url, text, MAX_MANIFEST_BYTES, deadline, canceled, true).url;
            List<String> lines = Arrays.asList(new String(text.toByteArray(), StandardCharsets.UTF_8).split("\\r?\\n"));
            URL child = variant(url, lines);
            if (child == null) {
                segments = media(url, lines);
            } else {
                url = child;
            }
        }
        if (segments == null || segments.isEmpty()) throw new Unsupported("No finite audio playlist");
        long available = MAX_BYTES;
        try (FileOutputStream out = new FileOutputStream(file)) {
            for (URL segment : segments) available -= copy(segment, out, available, deadline, canceled, false).bytes;
            out.getFD().sync();
        }
        String suffix = segments.get(0).getPath().toLowerCase(Locale.ROOT);
        if (suffix.endsWith(".mp4") || suffix.endsWith(".m4a") || suffix.endsWith(".m4s")) return "m4a";
        if (suffix.endsWith(".aac")) return "aac";
        if (suffix.endsWith(".mp3")) return "mp3";
        return "ts";
    }

    private static URL variant(URL base, List<String> lines) throws IOException {
        if (lines.isEmpty() || !lines.get(0).trim().equals("#EXTM3U")) throw new Unsupported("Invalid HLS");
        for (int i = 0; i + 1 < lines.size(); i++) {
            if (!lines.get(i).trim().startsWith("#EXT-X-STREAM-INF:")) continue;
            String next = lines.get(i + 1).trim();
            if (!next.isEmpty() && !next.startsWith("#")) return https(new URL(base, next).toExternalForm());
        }
        return null;
    }

    static List<URL> media(URL base, List<String> lines) throws IOException {
        if (lines.isEmpty() || !lines.get(0).trim().equals("#EXTM3U")) throw new Unsupported("Invalid HLS");
        List<URL> segments = new ArrayList<>();
        boolean ended = false, initialization = false, pendingSegment = false;
        for (String raw : lines) {
            String row = raw.trim();
            if (row.isEmpty()) continue;
            if (row.startsWith("#EXT-X-KEY:") && !row.equals(NONE)
                    || row.startsWith("#EXT-X-SESSION-KEY:") || row.startsWith("#EXT-X-BYTERANGE")
                    || row.startsWith("#EXT-X-DISCONTINUITY") || row.startsWith("#EXT-X-GAP")) {
                throw new Unsupported("Unsupported HLS layout");
            }
            if (row.startsWith("#EXT-X-MAP:")) {
                if (initialization || row.contains("BYTERANGE") || !segments.isEmpty()) {
                    throw new Unsupported("Unsupported HLS initialization");
                }
                int first = row.indexOf("URI=\"");
                int last = first < 0 ? -1 : row.indexOf('"', first + 5);
                if (last <= first + 5) throw new Unsupported("Missing initialization segment");
                segments.add(https(new URL(base, row.substring(first + 5, last)).toExternalForm()));
                initialization = true;
            } else if (row.equals("#EXT-X-ENDLIST")) {
                ended = true;
            } else if (row.startsWith("#EXTINF:")) {
                pendingSegment = true;
            } else if (!row.startsWith("#")) {
                if (!pendingSegment || ended || segments.size() >= MAX_SEGMENTS) {
                    throw new Unsupported("Unsupported HLS segment");
                }
                segments.add(https(new URL(base, row).toExternalForm()));
                pendingSegment = false;
            }
        }
        if (!ended || pendingSegment || segments.size() <= (initialization ? 1 : 0)) {
            throw new Unsupported("HLS not complete");
        }
        return segments;
    }

    private static URL https(String raw) throws IOException {
        URL url = new URL(raw);
        if (!"https".equalsIgnoreCase(url.getProtocol()) || url.getUserInfo() != null
                || url.getHost().isEmpty()) throw new Unsupported("Unsupported media transport");
        return url;
    }

    private static final class Body {
        final URL url;
        final long bytes;

        Body(URL url, long bytes) { this.url = url; this.bytes = bytes; }
    }

    private static Body copy(URL url, OutputStream out, long budget, long deadline,
                             BooleanSupplier canceled, boolean text) throws IOException {
        byte[] bytes = new byte[32 * 1024];
        for (int i = 0; i <= 3; i++) {
            checkCanceled(canceled);
            if (System.nanoTime() - deadline >= 0L) throw new Limit("Room buffer timed out");
            HttpURLConnection request = (HttpURLConnection) url.openConnection();
            request.setConnectTimeout(15_000);
            request.setReadTimeout(20_000);
            request.setInstanceFollowRedirects(false);
            request.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36");
            request.setRequestProperty("Accept-Encoding", "identity");
            try {
                int status = request.getResponseCode();
                if (status >= 300 && status <= 399) {
                    String target = request.getHeaderField("Location");
                    if (target == null) throw new IOException("Missing redirect");
                    url = https(new URL(url, target).toExternalForm());
                    continue;
                }
                if (status != 200) throw new IOException("Media service is unavailable");
                String mime = request.getContentType();
                if (mime != null) {
                    mime = mime.toLowerCase(Locale.ROOT);
                    if (mime.startsWith("text/html") || mime.startsWith("application/json")
                            || !text && (mime.startsWith("text/") || mime.contains("mpegurl"))) {
                        throw new Unsupported("Unexpected media content");
                    }
                }
                String length = request.getHeaderField("Content-Length");
                long expected = -1;
                if (length != null) {
                    try { expected = Long.parseLong(length); }
                    catch (NumberFormatException e) { throw new IOException("Invalid media length"); }
                }
                if (expected == 0 || expected > budget) throw new Limit("Media exceeds room buffer");
                long count = 0;
                try (InputStream input = request.getInputStream()) {
                    while (true) {
                        checkCanceled(canceled);
                        if (System.nanoTime() - deadline >= 0L) throw new Limit("Room buffer timed out");
                        int n = input.read(bytes);
                        if (n < 0) break;
                        if (n == 0) continue;
                        count += n;
                        if (count > budget || expected > 0 && count > expected) {
                            throw new Limit("Media exceeds room buffer");
                        }
                        out.write(bytes, 0, n);
                    }
                }
                if (count == 0 || expected > 0 && count != expected) throw new IOException("Incomplete media");
                return new Body(url, count);
            } finally {
                request.disconnect();
            }
        }
        throw new IOException("Too many redirects");
    }
}
