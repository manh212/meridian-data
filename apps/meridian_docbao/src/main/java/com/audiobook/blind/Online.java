package com.audiobook.blind;

import android.content.Context;

import com.google.android.accessibility.talkback.appstore.PluginHostBridge;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Giọng đọc online. Hai trang đang chạy được (thử ngày 11/12/2026):
 * · AI Dancing (audio.aidancing.net): 51 giọng tiếng Việt, mỗi lần một đoạn tối đa 2.000 chữ.
 * · ZeroTTS (Hugging Face, lấy từ Meridian Reader): 8 giọng tiếng Việt.
 * Trả về tệp WAV đã lưu tạm trong máy.
 */
final class Online {
    private Online() {}

    static final String AIDANCING = "aidancing", ZERO = "zerotts", ASSISTANT = "meridian_assistant", AI_VOICE = "internal.ai.voice";
    static final int QUALITY_LOW = 0, QUALITY_MEDIUM = 1, QUALITY_HIGH = 2;

    static int clampQuality(int q) {
        return (q < QUALITY_LOW || q > QUALITY_HIGH) ? QUALITY_MEDIUM : q;
    }

    static String[] aiQualityLabels() {
        return new String[] {"Thấp (nhanh nhất)", "Trung bình (cân bằng)", "Cao (mượt nhất)"};
    }

    static String aiQualityLabel(int q) {
        return aiQualityLabels()[clampQuality(q)];
    }

    static String encodeAiVoice(String voiceId, int quality) {
        String base = (voiceId == null || voiceId.isEmpty()) ? "default" : stripAiQuality(voiceId);
        return base + "|q=" + clampQuality(quality);
    }

    static String stripAiQuality(String voiceId) {
        if (voiceId == null) return "";
        int idx = voiceId.indexOf("|q=");
        return idx >= 0 ? voiceId.substring(0, idx) : voiceId;
    }

    static int parseAiQuality(String voiceId, int fallback) {
        if (voiceId != null) {
            int idx = voiceId.indexOf("|q=");
            if (idx >= 0) {
                try { return clampQuality(Integer.parseInt(voiceId.substring(idx + 3))); } catch (NumberFormatException ignored) {}
            }
        }
        return clampQuality(fallback);
    }
    static final String AID_BASE = "https://audio.aidancing.net";
    static final String ZERO_BASE = "https://hugging-apps-zerotts-vietnamese-demo.hf.space";
    private static volatile Context appContext;

    static void init(Context c) {
        if (c != null) appContext = c.getApplicationContext();
    }

    static boolean isAssistantAvailable(Context c) {
        Context ctx = c != null ? c : appContext;
        if (ctx == null) return false;
        try {
            return PluginHostBridge.isAssistantVoiceAvailable(ctx);
        } catch (Throwable ignored) {
            return false;
        }
    }

    static boolean isAiVoiceReady(Context c) {
        Context ctx = c != null ? c : appContext;
        if (ctx == null) return false;
        try {
            Object r = PluginHostBridge.class.getMethod("isAiVoiceReady", Context.class).invoke(null, ctx);
            return Boolean.TRUE.equals(r);
        } catch (Throwable ignored) {
            return false;
        }
    }

    static void ensureAiVoiceDownloading(Context c) {
        Context ctx = c != null ? c : appContext;
        if (ctx == null) return;
        try {
            PluginHostBridge.class.getMethod("ensureAiVoiceDownloading", Context.class).invoke(null, ctx);
        } catch (Throwable ignored) {}
    }

    static String aiVoiceDownloadStatus(Context c) {
        Context ctx = c != null ? c : appContext;
        if (ctx == null) return null;
        try {
            Object r = PluginHostBridge.class.getMethod("getAiVoiceDownloadStatus", Context.class).invoke(null, ctx);
            return r instanceof String ? (String) r : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    static List<VoiceInfo> aiVoices(Context c) {
        List<VoiceInfo> out = new ArrayList<>();
        Context ctx = c != null ? c : appContext;
        if (ctx != null) {
            try {
                Object raw = PluginHostBridge.class.getMethod("getAiVoiceIds", Context.class).invoke(null, ctx);
                if (raw instanceof List) {
                    for (Object item : (List<?>) raw) {
                        if (!(item instanceof String)) continue;
                        String id = (String) item;
                        out.add(new VoiceInfo(AI_VOICE, id, aiVoiceLabel(ctx, id)));
                    }
                }
            } catch (Throwable ignored) {}
        }
        if (out.isEmpty()) {
            out.add(new VoiceInfo(AI_VOICE, "ai-nu", "Giọng nữ AI"));
        }
        return out;
    }

    static String aiVoiceLabel(Context c, String voiceId) {
        String cleanId = stripAiQuality(voiceId);
        if (cleanId.isEmpty() || "default".equals(cleanId)) return "Giọng nữ AI";
        Context ctx = c != null ? c : appContext;
        if (ctx != null) {
            try {
                Object r = PluginHostBridge.class.getMethod("getAiVoiceLabel", Context.class, String.class)
                        .invoke(null, ctx, cleanId);
                if (r instanceof String && !((String) r).isEmpty()) return (String) r;
            } catch (Throwable ignored) {}
        }
        return "Giọng nữ AI";
    }

    static boolean speakWithAiVoice(Context c, String text, String voiceId, float rate, float pitch, float volume, int stream, boolean flush, int quality) {
        Context ctx = c != null ? c : appContext;
        if (ctx == null || text == null || text.trim().isEmpty()) return false;
        String cleanId = stripAiQuality(voiceId);
        String vid = (cleanId.isEmpty() || "default".equals(cleanId)) ? null : cleanId;
        int q = parseAiQuality(voiceId, quality);
        try {
            PluginHostBridge.class.getMethod(
                    "speakWithAiVoice", Context.class, String.class, String.class,
                    float.class, float.class, float.class, int.class, boolean.class, int.class)
                    .invoke(null, ctx, text, vid, rate, pitch, volume, stream, flush, q);
            return true;
        } catch (NoSuchMethodException fallback) {
            try {
                PluginHostBridge.class.getMethod(
                        "speakWithAiVoice", Context.class, String.class, String.class,
                        float.class, float.class, float.class, int.class, boolean.class)
                        .invoke(null, ctx, text, vid, rate, pitch, volume, stream, flush);
                return true;
            } catch (Throwable ignored) {
                return false;
            }
        } catch (Throwable ignored) {
            return false;
        }
    }

    static boolean synthesizeAiVoiceToWav(Context c, String text, String voiceId, File outFile, float speed, float pitch, int quality) {
        Context ctx = c != null ? c : appContext;
        if (ctx == null || text == null || text.trim().isEmpty() || outFile == null) return false;
        String cleanId = stripAiQuality(voiceId);
        String vid = (cleanId.isEmpty() || "default".equals(cleanId)) ? null : cleanId;
        int q = parseAiQuality(voiceId, quality);
        try {
            Object r = PluginHostBridge.class.getMethod(
                    "synthesizeAiVoiceToWav", Context.class, String.class, String.class,
                    File.class, float.class, float.class, int.class)
                    .invoke(null, ctx, text, vid, outFile, speed, pitch, q);
            return Boolean.TRUE.equals(r);
        } catch (NoSuchMethodException fallback) {
            try {
                Object r = PluginHostBridge.class.getMethod(
                        "synthesizeAiVoiceToWav", Context.class, String.class, String.class,
                        File.class, float.class, float.class)
                        .invoke(null, ctx, text, vid, outFile, speed, pitch);
                return Boolean.TRUE.equals(r);
            } catch (Throwable ignored) {
                return false;
            }
        } catch (Throwable ignored) {
            return false;
        }
    }

    static String serviceName(String id) {
        if (AI_VOICE.equals(id)) return "Giọng nói AI";
        if (ASSISTANT.equals(id)) return "Giọng Trợ lý Meridian";
        return ZERO.equals(id) ? "ZeroTTS" : "AI Dancing";
    }

    static final String[] SERVICES = {AIDANCING, ZERO};

    static final class VoiceInfo {
        final String service, id, name;
        VoiceInfo(String service, String id, String name) { this.service = service; this.id = id; this.name = name; }
    }

    private static final String[][] AID = {
            {"0", "Giọng Adam"}, {"1", "Trung Caha, rõ ràng, chắc chắn"}, {"2", "Kiều Linh"}, {"3", "Tùng Đặng, trầm, ấm áp"},
            {"4", "Hạnh, mượt mà, rõ ràng"}, {"5", "Tùng Đặng, ấm áp, điềm tĩnh"}, {"6", "Ngân Nguyễn"}, {"7", "Triều Dương, trầm, điềm tĩnh"},
            {"8", "Như, điềm tĩnh, tự tin"}, {"9", "Mai, tự nhiên, tươi sáng"}, {"10", "Hải Ly, trầm, nghiêm túc"}, {"11", "Tuyết, sắc nét, trang trọng"},
            {"12", "Hiền, ấm áp, trầm"}, {"13", "Ninh Đôn, trầm, ấm áp"}, {"14", "Sơn Trần, thoải mái, đối thoại"}, {"15", "Tuấn, thân thiện, điềm tĩnh"},
            {"16", "Nhật"}, {"17", "Huyền, điềm tĩnh, thân thiện"}, {"18", "Trung, nhẹ nhàng, mượt mà"}, {"19", "Đức, rõ ràng, điềm tĩnh"},
            {"20", "Quang Nguyễn, ấm áp, sôi nổi"}, {"21", "Ly, rõ ràng, điềm tĩnh"}, {"22", "Trang, rõ ràng, mượt mà"}, {"23", "Hùng Trần, trầm, điềm tĩnh"},
            {"24", "Kênh"}, {"25", "Anh, ấm áp, điềm tĩnh"}, {"26", "Hoàng Đặng, trầm, mượt mà"}, {"27", "Viên, ấm áp, rõ ràng"},
            {"28", "Ngân, rộn ràng"}, {"29", "Dũng, trầm, vang vọng"}, {"30", "Sang Trương, trầm, điềm tĩnh"}, {"31", "Huyền, rõ ràng, tự tin"},
            {"32", "Thắm"}, {"33", "Thảo, nhẹ nhàng, điềm tĩnh"}, {"34", "Hào, ấm áp, dịu dàng"}, {"35", "My, nhẹ nhàng, ấm áp"},
            {"36", "Liam, ấm áp"}, {"37", "Thanh, rõ ràng, ổn định"}, {"38", "Giang, ấm áp, tự tin"}, {"39", "Huy Lê, điềm tĩnh, rõ ràng"},
            {"40", "Huỳnh Dương, năng động, tự tin"}, {"41", "Phương, mượt mà, an ủi"}, {"42", "Minh, rõ ràng, chắc chắn"}, {"43", "An Nhiên"},
            {"44", "Xuân, năng động"}, {"45", "Quỳnh Anh"}, {"46", "Emma, điềm tĩnh, êm dịu"}, {"47", "Phong, ấm áp, rõ ràng"},
            {"48", "Nhung, rõ ràng, trang trọng"}, {"49", "Trang, nhẹ nhàng"}, {"50", "Viết Linh"},
    };

    private static final String[][] ZEROV = {
            {"maichi", "Mai Chi, nữ"}, {"baotrang", "Bảo Trang, nữ"}, {"hamy", "Hà My, nữ"}, {"kimoanh", "Kim Oanh, nữ"},
            {"giahuy", "Gia Huy, nam"}, {"huuduc", "Hữu Đức, nam"}, {"quangminh", "Quang Minh, nam"}, {"tiendat", "Tiến Đạt, nam"},
    };

    static List<VoiceInfo> voices(String service) {
        List<VoiceInfo> out = new ArrayList<>();
        for (String[] v : ZERO.equals(service) ? ZEROV : AID) out.add(new VoiceInfo(service, v[0], v[1]));
        return out;
    }

    /** Độ dài tối đa một đoạn gửi đi. */
    static int chunk(String service) {
        if (AI_VOICE.equals(service)) return 900;
        if (ASSISTANT.equals(service)) return 1200;
        return ZERO.equals(service) ? 700 : 1800;
    }

    // ---------- tạo âm thanh ----------

    /** Hủy được giữa chừng (khi người dùng bấm dừng hoặc qua bài). */
    static final class Call {
        volatile boolean cancelled;
        volatile HttpURLConnection active;
        void cancel() { cancelled = true; HttpURLConnection c = active; if (c != null) c.disconnect(); }
        void check() throws IOException { if (cancelled || Thread.currentThread().isInterrupted()) throw new IOException("Đã hủy."); }
    }

    private static final CookieManager COOKIES = new CookieManager(null, CookiePolicy.ACCEPT_ALL);
    private static final Object AID_LOCK = new Object();

    /** Đọc đoạn text bằng giọng đã chọn, lưu WAV vào thư mục tạm; dùng lại tệp nếu đã có. */
    static File speak(File cacheDir, String service, String voice, String text, Call call) throws IOException {
        if (!ReaderAccess.enabled(appContext)) throw new IOException(ReaderAccess.MESSAGE);
        File dir = new File(cacheDir, "online");
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("Không tạo được thư mục tạm.");
        File out = new File(dir, digest(service + "|" + voice + "|" + text) + ".wav");
        if (out.isFile() && out.length() > 100) { out.setLastModified(System.currentTimeMillis()); return out; }
        File part = new File(dir, out.getName() + ".part");
        if (AI_VOICE.equals(service)) {
            call.check();
            Context c = appContext;
            if (c == null) throw new IOException("Chưa khởi tạo Giọng nói AI.");
            if (!isAiVoiceReady(c)) {
                ensureAiVoiceDownloading(c);
                String st = aiVoiceDownloadStatus(c);
                throw new IOException(st != null && !st.isEmpty() ? st : "Đang tải xuống dữ liệu giọng nói. Vui lòng chờ hoàn tất.");
            }
            int q = parseAiQuality(voice, new Prefs(c).aiQuality());
            if (!synthesizeAiVoiceToWav(c, text, voice, part, 1.0f, 1.0f, q)
                    || !part.isFile() || part.length() < 100) {
                //noinspection ResultOfMethodCallIgnored
                part.delete();
                throw new IOException("Giọng nói AI chưa tạo được âm thanh.");
            }
        } else if (ASSISTANT.equals(service)) {
            call.check();
            Context c = appContext;
            if (c == null) throw new IOException("Chưa khởi tạo giọng Trợ lý Meridian.");
            if (!isAssistantAvailable(c)) throw new IOException("Chưa tải gói Giọng Trợ lý trong Meridian.");
            if (!PluginHostBridge.synthesizeAssistantVoiceToWav(c, text, part, 1.0f)
                    || !part.isFile() || part.length() < 100) {
                //noinspection ResultOfMethodCallIgnored
                part.delete();
                throw new IOException("Giọng Trợ lý Meridian chưa tạo được âm thanh.");
            }
        } else {
            byte[] audio;
            if (ZERO.equals(service)) audio = zero(voice, text, call);
            else synchronized (AID_LOCK) {
                // có thể việc nền vừa tạo xong đúng đoạn này trong lúc chờ
                if (out.isFile() && out.length() > 100) return out;
                audio = aidancing(voice, text, call);
            }
            if (audio.length < 100) throw new IOException("Trang giọng online trả âm thanh rỗng.");
            try (OutputStream o = new FileOutputStream(part)) { o.write(audio); }
        }
        if (!part.renameTo(out)) throw new IOException("Không lưu được âm thanh.");
        trim(dir);
        return out;
    }

    /** Giữ thư mục tạm dưới 80 MB. */
    private static void trim(File dir) {
        File[] files = dir.listFiles();
        if (files == null) return;
        List<File> list = new ArrayList<>();
        Collections.addAll(list, files);
        Collections.sort(list, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        long total = 0;
        for (File f : list) { total += f.length(); if (total > 80L * 1024 * 1024) //noinspection ResultOfMethodCallIgnored
            f.delete(); }
    }

    private static byte[] aidancing(String voice, String text, Call call) throws IOException {
        synchronized (AID_LOCK) {   // trang chỉ cho mỗi phiên một việc cùng lúc
            try {
                http(AID_BASE + "/", null, call, 2_000_000);
                JSONObject job = new JSONObject().put("text", text).put("lang", "vi").put("voiceIndex", voice);
                String uid = new JSONObject(new String(http(AID_BASE + "/jobs", job, call, 200_000), StandardCharsets.UTF_8)).getString("jobUid");
                if (!uid.matches("[A-Za-z0-9_-]{1,100}")) throw new IOException("AI Dancing trả mã không hợp lệ.");
                http(AID_BASE + "/jobs/" + uid + "/start", new JSONObject(), call, 200_000);
                long end = System.currentTimeMillis() + 6 * 60_000;
                boolean restarted = false;
                while (System.currentTimeMillis() < end) {
                    call.check();
                    JSONArray jobs = new JSONArray(new String(http(AID_BASE + "/jobs", null, call, 2_000_000), StandardCharsets.UTF_8));
                    JSONObject mine = null;
                    for (int i = 0; i < jobs.length(); i++) {
                        JSONObject j = jobs.optJSONObject(i);
                        if (j != null && (uid.equals(j.optString("jobUid")) || uid.equals(j.optString("uid")))) mine = j;
                    }
                    if (mine == null) throw new IOException("AI Dancing không còn đoạn đang tạo.");
                    String status = mine.optString("status");
                    if ("COMPLETED".equals(status)) {
                        String url = mine.optString("outputUrl");
                        if (url.isEmpty()) throw new IOException("AI Dancing chưa có tệp âm thanh.");
                        return http(URI.create(AID_BASE + "/").resolve(url).toString(), null, call, 15_000_000);
                    }
                    if ("FAILED".equals(status)) throw new IOException("AI Dancing báo tạo giọng thất bại.");
                    if ("WAITING_UPLOAD".equals(status) && !restarted) { http(AID_BASE + "/jobs/" + uid + "/start", new JSONObject(), call, 200_000); restarted = true; }
                    try { Thread.sleep(1500); } catch (InterruptedException e) { throw new IOException("Đã hủy."); }
                }
                throw new IOException("AI Dancing xử lý quá lâu.");
            } catch (org.json.JSONException e) {
                throw new IOException("AI Dancing trả dữ liệu lạ.");
            }
        }
    }

    private static byte[] zero(String voice, String text, Call call) throws IOException {
        try {
            JSONArray data = new JSONArray().put(text).put(voice).put(1.0).put(0.8).put(25).put(0.95).put(1.2).put(1).put(true).put(15);
            String id = new JSONObject(new String(http(ZERO_BASE + "/gradio_api/call/synthesize", new JSONObject().put("data", data), call, 200_000),
                    StandardCharsets.UTF_8)).getString("event_id");
            String events = new String(http(ZERO_BASE + "/gradio_api/call/synthesize/" + id, null, call, 2_000_000), StandardCharsets.UTF_8);
            int done = events.lastIndexOf("event: complete");
            if (done < 0) throw new IOException(events.contains("error") ? "ZeroTTS đang bận hoặc lỗi. Hãy thử lại sau." : "ZeroTTS chưa trả âm thanh.");
            String json = events.substring(events.indexOf("data:", done) + 5).trim();
            JSONObject file = new JSONArray(json).getJSONObject(0);
            String url = file.optString("url");
            if (url.isEmpty()) url = ZERO_BASE + "/gradio_api/file=" + file.getString("path");
            if (!url.startsWith(ZERO_BASE + "/")) throw new IOException("ZeroTTS trả địa chỉ lạ.");
            return http(url, null, call, 15_000_000);
        } catch (org.json.JSONException e) {
            throw new IOException("ZeroTTS trả dữ liệu lạ.");
        }
    }

    private static byte[] http(String address, JSONObject body, Call call, int limit) throws IOException {
        call.check();
        if (!address.startsWith(AID_BASE + "/") && !address.startsWith(ZERO_BASE + "/") && !address.equals(AID_BASE + "/"))
            throw new IOException("Địa chỉ giọng online không hợp lệ.");
        URI uri = URI.create(address);
        HttpURLConnection c = (HttpURLConnection) new URL(address).openConnection();
        call.active = c;
        try {
            c.setConnectTimeout(15000);
            c.setReadTimeout(body == null && address.contains("/gradio_api/call/") ? 180000 : 45000);
            c.setRequestProperty("User-Agent", Net.AGENT);
            c.setRequestProperty("Referer", address.startsWith(AID_BASE) ? AID_BASE + "/" : ZERO_BASE + "/");
            StringBuilder cookie = new StringBuilder();
            for (java.net.HttpCookie h : COOKIES.getCookieStore().get(uri)) cookie.append(cookie.length() == 0 ? "" : "; ").append(h.getName()).append('=').append(h.getValue());
            if (cookie.length() > 0) c.setRequestProperty("Cookie", cookie.toString());
            if (body != null) {
                byte[] b = body.toString().getBytes(StandardCharsets.UTF_8);
                c.setRequestMethod("POST");
                c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                c.setDoOutput(true);
                c.setFixedLengthStreamingMode(b.length);
                try (OutputStream o = c.getOutputStream()) { o.write(b); }
            }
            int code = c.getResponseCode();
            Map<String, List<String>> headers = c.getHeaderFields();
            COOKIES.put(uri, headers);
            if (code < 200 || code >= 300) throw new IOException(serviceName(address.startsWith(ZERO_BASE) ? ZERO : AIDANCING) + " trả lỗi HTTP " + code + ".");
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[32768];
                for (int n; (n = in.read(buf)) != -1; ) {
                    call.check();
                    out.write(buf, 0, n);
                    if (out.size() > limit) throw new IOException("Dữ liệu giọng online quá lớn.");
                }
                return out.toByteArray();
            }
        } catch (java.net.UnknownHostException e) {
            throw new IOException("Không có mạng để dùng giọng online.");
        } finally {
            call.active = null;
            c.disconnect();
        }
    }

    static String digest(String s) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < 16; i++) b.append(String.format(Locale.ROOT, "%02x", d[i] & 255));
            return b.toString();
        } catch (Exception e) { throw new IllegalStateException(e); }
    }
}
