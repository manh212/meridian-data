package com.audiobook.blind;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;

/** Tải trang web / RSS công khai: tự theo chuyển hướng, giải nén gzip, nhận bảng mã. */
final class Net {
    private Net() {}

    static final String AGENT = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Mobile Safari/537.36";
    static final int LIMIT = 6 * 1024 * 1024;

    static final class Page {
        final String url, body;
        Page(String url, String body) { this.url = url; this.body = body; }
    }

    static Page get(String address) throws IOException {
        return get(address, false);
    }

    static Page article(String address) throws IOException {
        return get(address, true);
    }

    static String articleRedirect(String from, String location) throws IOException {
        try {
            String url = DocumentRequest.link(URI.create(from).resolve(location.trim().replace(" ", "%20")).toString());
            if (!url.isEmpty()) return url;
        } catch (IllegalArgumentException invalid) { /* same error as an empty URL */ }
        throw new IOException("Liên kết chuyển hướng của bài báo không hợp lệ.");
    }

    private static Page get(String address, boolean article) throws IOException {
        String url = article ? DocumentRequest.link(address) : address;
        if (article && url.isEmpty()) throw new IOException("Liên kết bài báo không hợp lệ.");
        String cookie = null;
        for (int hop = 0; hop < 8; hop++) {
            HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(12000);
            c.setReadTimeout(20000);
            c.setRequestProperty("User-Agent", AGENT);
            c.setRequestProperty("Accept", "*/*");
            c.setRequestProperty("Accept-Language", "vi-VN,vi;q=0.9,en;q=0.8");
            c.setRequestProperty("Accept-Encoding", "gzip");
            if (cookie != null) c.setRequestProperty("Cookie", cookie);
            try {
                int code;
                try { code = c.getResponseCode(); }
                catch (java.net.UnknownHostException e) { throw new IOException("Không có mạng hoặc không tìm thấy trang báo."); }
                catch (java.net.SocketTimeoutException e) { throw new IOException("Trang báo phản hồi quá chậm. Hãy thử lại."); }
                if (code >= 300 && code < 400) {
                    String loc = c.getHeaderField("Location");
                    if (loc == null) throw new IOException("Trang báo chuyển hướng không rõ địa chỉ.");
                    if (article) {
                        url = articleRedirect(url, loc);
                        cookie = null;
                    } else {
                        url = URI.create(url).resolve(loc.trim().replace(" ", "%20")).toString();
                    }
                    continue;
                }
                if (code == 403 || code == 401) throw new IOException("Trang báo không cho ứng dụng đọc (HTTP " + code + ").");
                if (code == 404 || code == 410) throw new IOException("Không tìm thấy trang (HTTP " + code + ").");
                if (code != 200) throw new IOException("Trang báo trả lỗi HTTP " + code + ".");
                InputStream in = c.getInputStream();
                if ("gzip".equalsIgnoreCase(c.getContentEncoding())) in = new GZIPInputStream(in);
                byte[] data = read(in);
                String body = decode(data, c.getContentType());
                // một số trang đặt cookie bằng JavaScript rồi tải lại (laodong.vn…)
                Matcher js = JS_COOKIE.matcher(body);
                if (body.length() < 600 && js.find() && cookie == null) { cookie = js.group(1); continue; }
                return new Page(url, body);
            } finally {
                c.disconnect();
            }
        }
        throw new IOException("Trang báo chuyển hướng quá nhiều lần.");
    }

    private static final Pattern JS_COOKIE = Pattern.compile("document\\.cookie\\s*=\\s*\"([A-Za-z0-9_]+=[A-Za-z0-9_]+)\"");
    private static final Pattern META_CHARSET = Pattern.compile("(?i)(?:charset|encoding)\\s*=\\s*[\"']?([A-Za-z0-9_-]+)");

    static String decode(byte[] data, String contentType) {
        Charset cs = null;
        if (contentType != null) {
            Matcher m = META_CHARSET.matcher(contentType);
            if (m.find()) cs = charset(m.group(1));
        }
        if (cs == null) {
            String head = new String(data, 0, Math.min(data.length, 2048), StandardCharsets.ISO_8859_1);
            Matcher m = META_CHARSET.matcher(head);
            if (m.find()) cs = charset(m.group(1));
        }
        return new String(data, cs == null ? StandardCharsets.UTF_8 : cs);
    }

    private static Charset charset(String name) {
        try { return Charset.forName(name.toUpperCase(Locale.ROOT)); } catch (Exception e) { return null; }
    }

    static byte[] read(InputStream in) throws IOException {
        try (InputStream input = in; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] b = new byte[32768];
            int n;
            while ((n = input.read(b)) != -1) {
                out.write(b, 0, n);
                if (out.size() > LIMIT) throw new IOException("Trang quá lớn.");
            }
            return out.toByteArray();
        }
    }

    static String host(String url) {
        try {
            String h = URI.create(url).getHost();
            return h == null ? "" : h.toLowerCase(Locale.ROOT).replaceFirst("^(www|m|amp)\\.", "");
        } catch (Exception e) { return ""; }
    }
}
