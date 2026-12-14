package com.loibaihat;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.net.URLEncoder;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Consumer;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONArray;
import org.json.JSONObject;

final class ZingSource implements ZingMp3.Source {
    private static final String SITE = "https://zingmp3.vn";
    private static final String PARTNER_ORIGIN = "";
    private static final String API = (PARTNER_ORIGIN.isEmpty() ? SITE : PARTNER_ORIGIN) + "/api/v2";
    private static final ExecutorService NETWORK = Executors.newFixedThreadPool(2);
    private volatile Future<?> pending;

    private static final class Refused extends IOException {}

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
            } catch (Refused denied) {
                failure.accept("Zing MP3 không cho phép yêu cầu này. Hãy kiểm tra kết nối đối tác.");
            } catch (IOException error) {
                failure.accept("Không kết nối được Zing MP3. Hãy kiểm tra mạng.");
            } catch (Exception error) {
                failure.accept("Không đọc được dữ liệu Zing MP3.");
            }
        });
    }

    @Override public void search(String query, Consumer<JSONObject> success, Consumer<String> failure) {
        submit(() -> success.accept(data("/search/multi?q=" + URLEncoder.encode(query, "UTF-8"))), failure);
    }

    @Override public void lyrics(ZingMp3.BaiZing song, ZingMp3.Result success, Consumer<String> failure) {
        submit(() -> {
            String id = URLEncoder.encode(song.id, "UTF-8");
            String author = composers(song.json);
            if (author.isEmpty()) {
                try {
                    author = composers(data("/page/get/song?id=" + id));
                } catch (Exception unavailable) {
                    author = "";
                }
            }
            JSONObject payload = data("/lyric/get/lyric?id=" + id);
            String lrc = null;
            if (payload != null && ZingMp3.parseLines(payload, null).isEmpty()) {
                String url = payload.optString("file", "");
                if (url.startsWith("https://")) lrc = read(new URL(url), false);
            }
            String path = song.json.optString("link", "");
            String source = path.startsWith("/") && !path.startsWith("//")
                    ? "Zing MP3 - " + SITE + path : "Zing MP3";
            success.accept(payload, lrc, author, source);
        }, failure);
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

    private static JSONObject data(String path) throws Exception {
        JSONObject response = new JSONObject(read(new URL(API + path), true));
        if (response.optInt("err", 0) != 0) throw new Refused();
        return response.optJSONObject("data");
    }

    private static String read(URL url, boolean apiRequest) throws IOException {
        if (Thread.currentThread().isInterrupted()) throw new java.io.InterruptedIOException();
        String host = url.getHost().toLowerCase(Locale.ROOT);
        if (!"https".equals(url.getProtocol()) || url.getUserInfo() != null
                || (url.getPort() != -1 && url.getPort() != 443)
                || !((apiRequest && ("https://" + host).equals(PARTNER_ORIGIN))
                    || host.equals("zingmp3.vn") || host.endsWith(".zingmp3.vn")
                    || host.endsWith(".zmdcdn.me") || host.endsWith(".zadn.vn"))) throw new Refused();
        HttpsURLConnection request = (HttpsURLConnection) url.openConnection();
        request.setConnectTimeout(15000);
        request.setReadTimeout(15000);
        request.setInstanceFollowRedirects(false);
        request.setUseCaches(false);
        try {
            int status = request.getResponseCode();
            if (status == 401 || status == 403) throw new Refused();
            if (status != 200) throw new IOException();
            try (InputStream in = request.getInputStream();
                 ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[8192];
                int count;
                while ((count = in.read(buffer)) != -1) {
                    if (Thread.currentThread().isInterrupted()) throw new java.io.InterruptedIOException();
                    if (out.size() + count > 2097152) throw new IOException();
                    out.write(buffer, 0, count);
                }
                return out.toString("UTF-8");
            }
        } finally {
            request.disconnect();
        }
    }
}
