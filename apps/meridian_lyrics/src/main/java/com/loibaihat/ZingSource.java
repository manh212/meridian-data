package com.loibaihat;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Consumer;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.json.JSONArray;
import org.json.JSONObject;

final class ZingSource implements ZingMp3.Source {
    private static final String SITE = "https://zingmp3.vn";
    private static final String USER_AGENT =
            "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36";

    // { version, apiKey, secretKey } — thử lần lượt, bộ nào chạy thì dùng
    private static final String[][] KEYS = {
        {"1.6.34", "88265e23d4284f25963e6eedac8fbfa3", "2aa2d1c561e809b267f3638c4a307aab"},
        {"1.11.11", "X5BM3w8N7MKozC0B85o4KMlzLZKhV00y", "acOrvUS15XRW2o9JksiK1KgQ6Vbds8ZW"},
    };

    private static final ExecutorService NETWORK = Executors.newFixedThreadPool(2);
    private volatile Future<?> pending;
    private volatile String cachedCookie;
    private volatile String[] cachedKey;

    private static final class ApiError extends Exception {
        ApiError(String message) {
            super(message);
        }
    }

    void cancel() {
        Future<?> task = pending;
        pending = null;
        if (task != null) task.cancel(true);
    }

    private interface Operation { void run() throws Exception; }

    private void submit(Operation operation, Consumer<String> failure) {
        cancel();
        pending = NETWORK.submit(() -> {
            try {
                operation.run();
            } catch (InterruptedIOException cancelled) {
                // Yêu cầu đã bị hủy
            } catch (ApiError error) {
                failure.accept(error.getMessage());
            } catch (IOException error) {
                failure.accept("Không kết nối được Zing MP3. Hãy kiểm tra mạng.");
            } catch (Exception error) {
                failure.accept("Không đọc được dữ liệu Zing MP3.");
            }
        });
    }

    @Override
    public void search(String query, Consumer<JSONObject> success, Consumer<String> failure) {
        submit(() -> {
            String cookie = fetchCookie();
            Exception lastError = null;
            for (String[] key : orderedKeys()) {
                try {
                    JSONObject data = searchWithKey(query, cookie, key);
                    cachedCookie = cookie;
                    cachedKey = key;
                    success.accept(data);
                    return;
                } catch (InterruptedIOException cancelled) {
                    throw cancelled;
                } catch (Exception error) {
                    lastError = error;
                }
            }
            if (lastError != null) throw lastError;
            throw new ApiError("Không tìm được bài hát trên Zing MP3.");
        }, failure);
    }

    @Override
    public void lyrics(ZingMp3.BaiZing song, ZingMp3.Result success, Consumer<String> failure) {
        submit(() -> {
            String cookie = cachedCookie != null ? cachedCookie : fetchCookie();
            Exception lastError = null;
            for (int attempt = 0; attempt < 2; attempt++) {
                for (String[] key : orderedKeys()) {
                    try {
                        fetchLyricsWithKey(song, cookie, key, success);
                        cachedCookie = cookie;
                        cachedKey = key;
                        return;
                    } catch (InterruptedIOException cancelled) {
                        throw cancelled;
                    } catch (Exception error) {
                        lastError = error;
                    }
                }
                if (attempt == 0 && cachedCookie != null) {
                    cookie = fetchCookie();
                    cachedCookie = cookie;
                } else {
                    break;
                }
            }
            if (lastError != null) throw lastError;
            throw new ApiError("Không lấy được lời bài hát từ Zing MP3.");
        }, failure);
    }

    private List<String[]> orderedKeys() {
        List<String[]> order = new ArrayList<>();
        String[] preferred = cachedKey;
        if (preferred != null) order.add(preferred);
        for (String[] key : KEYS) {
            if (key != preferred) order.add(key);
        }
        return order;
    }

    private static JSONObject searchWithKey(String query, String cookie, String[] key) throws Exception {
        String version = key[0], apiKey = key[1], secret = key[2];
        String ctime = String.valueOf(System.currentTimeMillis() / 1000);
        String path = "/api/v2/search/multi";
        String sig = hmac512(path + sha256("ctime=" + ctime + "version=" + version), secret);
        String url = SITE + path
                + "?q=" + URLEncoder.encode(query, "UTF-8")
                + "&sig=" + sig
                + "&ctime=" + ctime
                + "&version=" + version
                + "&apiKey=" + apiKey;
        return readJson(url, cookie).optJSONObject("data");
    }

    private static void fetchLyricsWithKey(
            ZingMp3.BaiZing song, String cookie, String[] key, ZingMp3.Result success) throws Exception {
        String version = key[0], apiKey = key[1], secret = key[2];
        String ctime = String.valueOf(System.currentTimeMillis() / 1000);
        String id = song.id;

        String author = fetchAuthor(song.json, id, cookie, version, apiKey, secret, ctime);

        String lyricPath = "/api/v2/lyric/get/lyric";
        String sig = hmac512(lyricPath + sha256("ctime=" + ctime + "id=" + id + "version=" + version), secret);
        String lyricUrl = SITE + lyricPath
                + "?id=" + URLEncoder.encode(id, "UTF-8")
                + "&sig=" + sig
                + "&ctime=" + ctime
                + "&version=" + version
                + "&apiKey=" + apiKey;
        JSONObject payload = readJson(lyricUrl, cookie).optJSONObject("data");

        String lrc = null;
        if (payload != null && ZingMp3.parseLines(payload, null).isEmpty()) {
            String fileUrl = payload.optString("file", "");
            if (fileUrl.startsWith("http://") || fileUrl.startsWith("https://")) {
                lrc = readText(fileUrl, cookie);
            }
        }

        String path = song.json == null ? "" : song.json.optString("link", "");
        String source = path.startsWith("/") && !path.startsWith("//")
                ? "Zing MP3 - " + SITE + path : "Zing MP3";
        success.accept(payload, lrc, author, source);
    }

    private static String fetchAuthor(
            JSONObject songJson, String id, String cookie,
            String version, String apiKey, String secret, String ctime) {
        String author = composers(songJson);
        if (!author.isEmpty()) return author;
        try {
            String path = "/api/v2/page/get/song";
            String sig = hmac512(path + sha256("ctime=" + ctime + "id=" + id + "version=" + version), secret);
            String url = SITE + path
                    + "?id=" + URLEncoder.encode(id, "UTF-8")
                    + "&sig=" + sig
                    + "&ctime=" + ctime
                    + "&version=" + version
                    + "&apiKey=" + apiKey;
            JSONObject data = readJson(url, cookie).optJSONObject("data");
            if (data != null) return composers(data);
        } catch (Exception ignored) {
            // Không lấy được tác giả vẫn lưu bài bình thường
        }
        return "";
    }

    private static String composers(JSONObject song) {
        JSONArray authors = song == null ? null : song.optJSONArray("composers");
        StringBuilder names = new StringBuilder();
        for (int i = 0; authors != null && i < authors.length(); i++) {
            JSONObject author = authors.optJSONObject(i);
            if (author == null) continue;
            String name = author.optString("name", "").trim();
            if (name.isEmpty()) continue;
            if (names.length() > 0) names.append(", ");
            names.append(name);
        }
        return names.toString();
    }

    private static JSONObject readJson(String url, String cookie) throws Exception {
        JSONObject response = new JSONObject(readText(url, cookie));
        int err = response.optInt("err", 0);
        if (err != 0) {
            throw new ApiError("Zing MP3 báo lỗi: " + response.optString("msg", "mã " + err));
        }
        return response;
    }

    private static String fetchCookie() throws IOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
        HttpURLConnection conn = (HttpURLConnection) new URL(SITE + "/").openConnection();
        conn.setRequestProperty("User-Agent", USER_AGENT);
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(15000);
        conn.setUseCaches(false);
        try {
            conn.getResponseCode();
            StringBuilder cookies = new StringBuilder();
            for (Map.Entry<String, List<String>> entry : conn.getHeaderFields().entrySet()) {
                if (entry.getKey() != null && entry.getKey().equalsIgnoreCase("Set-Cookie")) {
                    for (String value : entry.getValue()) {
                        String pair = value.split(";", 2)[0];
                        if (cookies.length() > 0) cookies.append("; ");
                        cookies.append(pair);
                    }
                }
            }
            return cookies.toString();
        } finally {
            conn.disconnect();
        }
    }

    private static String readText(String url, String cookie) throws IOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setRequestProperty("User-Agent", USER_AGENT);
        if (cookie != null && !cookie.isEmpty()) conn.setRequestProperty("Cookie", cookie);
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(15000);
        conn.setUseCaches(false);
        try {
            InputStream in = conn.getResponseCode() >= 400 ? conn.getErrorStream() : conn.getInputStream();
            if (in == null) throw new IOException("Phản hồi rỗng từ Zing MP3");
            try (InputStream stream = in; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[8192];
                int count;
                while ((count = stream.read(buffer)) != -1) {
                    if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
                    if (out.size() + count > 2097152) throw new IOException("Phản hồi quá lớn");
                    out.write(buffer, 0, count);
                }
                return out.toString("UTF-8");
            }
        } finally {
            conn.disconnect();
        }
    }

    private static String sha256(String input) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        return hex(md.digest(input.getBytes(StandardCharsets.UTF_8)));
    }

    private static String hmac512(String input, String secret) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA512");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA512"));
        return hex(mac.doFinal(input.getBytes(StandardCharsets.UTF_8)));
    }

    private static String hex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) sb.append(String.format("%02x", b));
        return sb.toString();
    }
}
