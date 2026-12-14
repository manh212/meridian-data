package com.audiobook.blind;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Dịch báo quốc tế sang tiếng Việt (bản 2.4). Có khóa API Google thì dịch bằng mô hình Gemini người dùng chọn;
 * chưa có khóa (hoặc Gemini lỗi) thì dùng Google Dịch. Bản dịch được nhớ lại để không dịch lại.
 */
final class Translate {
    private Translate() {}

    static final String KEY_PAGE = "https://aistudio.google.com/apikey";
    private static final String GEMINI = "https://generativelanguage.googleapis.com/v1beta/";
    private static final int MAX_CACHE = 3000;

    private static final Map<String, String> CACHE = Collections.synchronizedMap(new LinkedHashMap<String, String>(256, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, String> e) { return size() > MAX_CACHE; }
    });

    /** Khóa và mô hình đang dùng (đặt từ cài đặt khi mở ứng dụng hoặc khi lưu). */
    static volatile String key = "", model = "";

    static void use(Prefs prefs) {
        String k = prefs.apiKey().trim(), m = prefs.apiModel().trim();
        if (!k.equals(key) || !m.equals(model)) { geminiOffUntil = 0; geminiProblem = ""; }   // khóa hoặc mô hình mới: thử lại Gemini
        key = k; model = m;
    }

    /**
     * Khi khóa API hết hạn, sai, hết lượt dùng hoặc Gemini trục trặc: tạm dịch bằng Google Dịch một thời gian
     * (không thử lại Gemini ở mỗi đoạn cho đỡ chậm), hết thời gian thì thử Gemini lại.
     */
    static volatile long geminiOffUntil;
    static volatile String geminiProblem = "";

    /** true nếu đang có khóa API nhưng tạm dịch bằng Google Dịch vì khóa lỗi. */
    static boolean usingFallback() { return !key.isEmpty() && System.currentTimeMillis() < geminiOffUntil; }

    static String cached(String text) { return text == null ? null : CACHE.get(text.trim()); }

    /** Dịch một đoạn. Lỗi thì ném IOException. */
    static String text(String text) throws IOException {
        if (text == null || text.trim().isEmpty()) return "";
        String t = text.trim(), hit = CACHE.get(t);
        if (hit != null) return hit;
        List<String> one = new ArrayList<>();
        one.add(t);
        return many(one).get(0);
    }

    /** Dịch nhiều đoạn (tiêu đề, các đoạn của bài), giữ đúng thứ tự. */
    static List<String> many(List<String> texts) throws IOException {
        List<String> out = new ArrayList<>(texts.size());
        List<String> todo = new ArrayList<>();
        for (String s : texts) {
            String t = s == null ? "" : s.trim();
            out.add(t.isEmpty() ? "" : CACHE.get(t));
            if (!t.isEmpty() && CACHE.get(t) == null && !todo.contains(t)) todo.add(t);
        }
        if (!todo.isEmpty()) {
            // gom thành từng lô vừa phải
            List<String> batch = new ArrayList<>();
            int size = 0;
            for (String t : todo) {
                if (!batch.isEmpty() && (size + t.length() > 3500 || batch.size() >= 40)) { run(batch); batch.clear(); size = 0; }
                batch.add(t); size += t.length();
            }
            if (!batch.isEmpty()) run(batch);
            for (int i = 0; i < texts.size(); i++) if (out.get(i) == null) {
                String t = texts.get(i).trim(), v = CACHE.get(t);
                out.set(i, v == null ? t : v);
            }
        }
        return out;
    }

    private static void run(List<String> batch) throws IOException {
        List<String> got = null;
        String k = key, m = model;
        long now = System.currentTimeMillis();
        if (!k.isEmpty() && now >= geminiOffUntil) {
            try {
                got = gemini(k, m.isEmpty() ? "gemini-2.5-flash" : m, batch);
                geminiProblem = "";
            } catch (IOException e) {
                String why = e.getMessage() == null ? "" : e.getMessage();
                geminiProblem = why;
                // khóa hết hạn hoặc sai: 6 giờ; hết lượt dùng: 30 phút; lỗi mạng, trả lạ: 5 phút
                long wait = why.startsWith("Khóa API") ? 6 * 3600_000L : why.contains("giới hạn") ? 30 * 60_000L
                        : why.contains("thiếu dòng") ? 0 : 5 * 60_000L;
                if (wait > 0) geminiOffUntil = now + wait;
            } catch (RuntimeException e) {
                geminiProblem = "Gemini trả kết quả lạ.";
                geminiOffUntil = now + 5 * 60_000L;
            }
        }
        if (got == null) got = google(batch);
        for (int i = 0; i < batch.size() && i < got.size(); i++) if (!got.get(i).isEmpty()) CACHE.put(batch.get(i), got.get(i));
    }

    // ------------------------------------------------------------------ Google Dịch

    static List<String> google(List<String> batch) throws IOException {
        List<String> out = new ArrayList<>();
        if (batch.size() == 1) { out.add(googleOne(batch.get(0))); return out; }
        // mỗi đoạn một dòng; Google Dịch giữ nguyên các dấu xuống dòng
        StringBuilder joined = new StringBuilder();
        for (String s : batch) joined.append(joined.length() == 0 ? "" : "\n").append(s.replace('\n', ' '));
        String[] lines = googleOne(joined.toString()).split("\n");
        if (lines.length == batch.size()) { for (String l : lines) out.add(l.trim()); return out; }
        out.clear();
        for (String s : batch) out.add(googleOne(s));   // số dòng lệch: dịch từng đoạn
        return out;
    }

    private static String googleOne(String text) throws IOException {
        String body = "client=gtx&sl=auto&tl=vi&dt=t&q=" + URLEncoder.encode(text, "UTF-8");
        String json = post("https://translate.googleapis.com/translate_a/single", "application/x-www-form-urlencoded;charset=UTF-8", body, null);
        try {
            JSONArray parts = new JSONArray(json).getJSONArray(0);
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < parts.length(); i++) {
                JSONArray p = parts.optJSONArray(i);
                if (p != null && !p.isNull(0)) b.append(p.getString(0));
            }
            return b.toString().trim();
        } catch (Exception e) {
            throw new IOException("Google Dịch trả kết quả lạ.");
        }
    }

    // ------------------------------------------------------------------ Gemini

    private static final Pattern NUMBERED = Pattern.compile("(?m)^\\s*\\[(\\d+)]\\s*(.*)$");

    static List<String> gemini(String apiKey, String modelName, List<String> batch) throws IOException {
        StringBuilder prompt = new StringBuilder("Dịch các đoạn tin tức sau sang tiếng Việt tự nhiên, đúng văn phong báo chí Việt Nam. "
                + "Giữ nguyên tên riêng phổ biến, đổi đơn vị và số liệu cho dễ hiểu khi đọc thành tiếng. "
                + "Trả lời đúng " + batch.size() + " dòng, mỗi dòng bắt đầu bằng số thứ tự trong ngoặc vuông như [1], không thêm gì khác.\n\n");
        for (int i = 0; i < batch.size(); i++) prompt.append('[').append(i + 1).append("] ").append(batch.get(i).replace('\n', ' ')).append('\n');
        String reply;
        try {
            JSONObject req = new JSONObject()
                    .put("contents", new JSONArray().put(new JSONObject().put("parts", new JSONArray().put(new JSONObject().put("text", prompt.toString())))))
                    .put("generationConfig", new JSONObject().put("temperature", 0.2));
            String name = modelName.startsWith("models/") ? modelName : "models/" + modelName;
            String json = post(GEMINI + name + ":generateContent", "application/json", req.toString(), apiKey);
            JSONArray ps = new JSONObject(json).getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts");
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < ps.length(); i++) b.append(ps.getJSONObject(i).optString("text"));
            reply = b.toString();
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new IOException("Gemini trả kết quả lạ.");
        }
        String[] got = new String[batch.size()];
        Matcher m = NUMBERED.matcher(reply);
        while (m.find()) {
            int i = Integer.parseInt(m.group(1)) - 1;
            if (i >= 0 && i < got.length && got[i] == null) got[i] = m.group(2).trim();
        }
        List<String> out = new ArrayList<>();
        for (String g : got) { if (g == null || g.isEmpty()) throw new IOException("Gemini trả thiếu dòng."); out.add(g); }
        return out;
    }

    /** Danh sách mô hình dùng được để dịch (tạo nội dung) của khóa API. */
    static List<String> models(String apiKey) throws IOException {
        List<String> out = new ArrayList<>();
        String page = "";
        for (int round = 0; round < 5; round++) {
            String json = get(GEMINI + "models?pageSize=100" + (page.isEmpty() ? "" : "&pageToken=" + URLEncoder.encode(page, "UTF-8")), apiKey);
            try {
                JSONObject o = new JSONObject(json);
                JSONArray a = o.optJSONArray("models");
                if (a != null) for (int i = 0; i < a.length(); i++) {
                    JSONObject x = a.getJSONObject(i);
                    JSONArray methods = x.optJSONArray("supportedGenerationMethods");
                    if (methods == null || !methods.toString().contains("\"generateContent\"")) continue;
                    String name = x.getString("name").replaceFirst("^models/", "");
                    if (name.contains("embedding") || name.contains("tts") || name.contains("image") || name.contains("audio")) continue;
                    out.add(name);
                }
                page = o.optString("nextPageToken");
            } catch (Exception e) { throw new IOException("Danh sách mô hình trả về không đọc được."); }
            if (page.isEmpty()) break;
        }
        return out;
    }

    // ------------------------------------------------------------------ mạng

    private static String get(String address, String apiKey) throws IOException { return request("GET", address, null, null, apiKey); }

    private static String post(String address, String type, String body, String apiKey) throws IOException { return request("POST", address, type, body, apiKey); }

    private static String request(String method, String address, String type, String body, String apiKey) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(address).openConnection();
        try {
            c.setRequestMethod(method);
            c.setConnectTimeout(12000);
            c.setReadTimeout(60000);
            c.setRequestProperty("User-Agent", Net.AGENT);
            if (apiKey != null) c.setRequestProperty("x-goog-api-key", apiKey);
            if (body != null) {
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", type);
                try (OutputStream o = c.getOutputStream()) { o.write(body.getBytes(StandardCharsets.UTF_8)); }
            }
            int code;
            try { code = c.getResponseCode(); }
            catch (java.net.UnknownHostException e) { throw new IOException("Không có mạng."); }
            catch (java.net.SocketTimeoutException e) { throw new IOException("Máy chủ dịch phản hồi quá chậm."); }
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            String text = in == null ? "" : new String(Net.read(in), StandardCharsets.UTF_8);
            if (code == 400 || code == 401 || code == 403) {
                String msg = "";
                try { msg = new JSONObject(text).getJSONObject("error").optString("message"); } catch (Exception ignored) { }
                throw new IOException("Khóa API không dùng được" + (msg.isEmpty() ? "" : ": " + msg));
            }
            if (code == 404 && apiKey != null) throw new IOException("Khóa API không dùng được: không tìm thấy mô hình đã chọn.");
            if (code == 429) throw new IOException("Đã dùng quá giới hạn của máy chủ dịch, hãy thử lại sau.");
            if (code != 200) throw new IOException("Máy chủ dịch trả lỗi HTTP " + code + ".");
            return text;
        } finally {
            c.disconnect();
        }
    }
}
