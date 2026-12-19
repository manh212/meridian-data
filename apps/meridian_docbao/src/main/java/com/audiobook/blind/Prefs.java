package com.audiobook.blind;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Mọi cài đặt của ứng dụng. */
final class Prefs {
    private final SharedPreferences p;

    Prefs(Context c) {
        p = c.getApplicationContext().getSharedPreferences("docbao", Context.MODE_PRIVATE);
        if (!p.contains("migrated")) {   // giữ cài đặt giọng của bản 1.1
            SharedPreferences old = c.getApplicationContext().getSharedPreferences("reader", Context.MODE_PRIVATE);
            SharedPreferences.Editor e = p.edit().putBoolean("migrated", true);
            if (old.contains("voice_engine")) e.putString("engine", old.getString("voice_engine", ""));
            if (old.contains("voice_name")) e.putString("voice_vi", old.getString("voice_name", ""));
            if (old.contains("speed")) e.putFloat("rate", old.getFloat("speed", 1f));
            if (old.contains("pitch")) e.putFloat("pitch", old.getFloat("pitch", 1f));
            e.apply();
        }
        migrateVoiceSettings(p);
    }

    static void migrateVoiceSettings(SharedPreferences p) {
        if (p.getBoolean("local_speech_only_v1", false)) return;
        SharedPreferences.Editor e = p.edit().putBoolean("local_speech_only_v1", true);
        for (String key : new String[]{"online", "daily_online", "service", "rotate", "online_speed",
                "voices", "daily_pool", "daily_prepare", "even_voices", "tr_tool", "tr_online",
                "slot_voices_MORNING", "slot_voices_NOON", "slot_voices_EVENING", "slot_voices_NIGHT"}) e.remove(key);
        if (Online.legacyRemote(p.getString("engine", ""))) {
            e.remove("engine").remove("voice_vi").remove("voice_en");
        }
        if (Online.legacyRemote(p.getString("tr_engine", ""))) {
            e.remove("tr_engine").remove("tr_voice");
        }
        e.apply();
    }

    // ---------- giọng hệ thống ----------
    String engine() { return p.getString("engine", ""); }
    String voiceVi() { return p.getString("voice_vi", ""); }
    String voiceEn() { return p.getString("voice_en", ""); }
    float rate() { return p.getFloat("rate", 1.0f); }
    float pitch() { return p.getFloat("pitch", 1.0f); }
    boolean englishVoice() { return p.getBoolean("english_voice", true); }
    void system(String engine, String vi, String en, float rate, float pitch, boolean english) {
        p.edit().putString("engine", engine).putString("voice_vi", vi).putString("voice_en", en)
                .putFloat("rate", rate).putFloat("pitch", pitch).putBoolean("english_voice", english).apply();
    }
    int aiQuality() { return Online.clampQuality(p.getInt("ai_quality", Online.QUALITY_MEDIUM)); }
    void aiQuality(int q) { p.edit().putInt("ai_quality", Online.clampQuality(q)).apply(); }
    int trAiQuality() { return Online.clampQuality(p.getInt("tr_ai_quality", Online.QUALITY_MEDIUM)); }
    void trAiQuality(int q) { p.edit().putInt("tr_ai_quality", Online.clampQuality(q)).apply(); }

    // ---------- giọng online ----------
    boolean online() { return false; }
    void online(boolean on) { p.edit().putBoolean("online", on).apply(); }
    String service() { return p.getString("service", Online.AIDANCING); }
    void service(String id) { p.edit().putString("service", id).apply(); }
    boolean rotate() { return p.getBoolean("rotate", true); }
    void rotate(boolean on) { p.edit().putBoolean("rotate", on).apply(); }
    float onlineSpeed() { return p.getFloat("online_speed", 1.0f); }
    void onlineSpeed(float v) { p.edit().putFloat("online_speed", v).apply(); }

    /** Một giọng online đã chọn: trang, mã giọng, tên đọc to, có đang dùng không. */
    static final class Voice {
        final String service, id, name;
        boolean on;
        Voice(String service, String id, String name, boolean on) { this.service = service; this.id = id; this.name = name; this.on = on; }
        String label() { return name + " · " + Online.serviceName(service); }
        String key() { return service + "|" + id; }
    }

    List<Voice> voices() {
        List<Voice> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(p.getString("voices", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                out.add(new Voice(o.getString("s"), o.getString("i"), o.getString("n"), o.optBoolean("on", true)));
            }
        } catch (Exception ignored) { }
        return out;
    }

    void voices(List<Voice> list) {
        JSONArray a = new JSONArray();
        try { for (Voice v : list) a.put(new JSONObject().put("s", v.service).put("i", v.id).put("n", v.name).put("on", v.on)); }
        catch (Exception ignored) { }
        p.edit().putString("voices", a.toString()).apply();
    }

    List<Voice> activeVoices() {
        List<Voice> out = new ArrayList<>();
        for (Voice v : voices()) if (v.on) out.add(v);
        return out;
    }

    // ---------- cài đặt chung ----------
    boolean autoRead() { return p.getBoolean("auto_read", true); }
    void autoRead(boolean on) { p.edit().putBoolean("auto_read", on).apply(); }
    boolean continuous() { return p.getBoolean("continuous", false); }
    void continuous(boolean on) { p.edit().putBoolean("continuous", on).apply(); }
    boolean keepScreenOn() { return p.getBoolean("keep_screen_reading", false); }
    void keepScreenOn(boolean value) { p.edit().putBoolean("keep_screen_reading", value).apply(); }
    int shakeMode() { return Math.max(0, Math.min(2, p.getInt("shake_next", ReadingMotion.OFF))); }
    void shakeMode(int value) { p.edit().putInt("shake_next", value).apply(); }
    int shakeLevel() { return Math.max(0, Math.min(2, p.getInt("shake_level", 1))); }
    void shakeLevel(int value) { p.edit().putInt("shake_level", value).apply(); }
    void englishVoice(boolean enabled) { p.edit().putBoolean("english_voice", enabled).apply(); }
    void voiceEn(String name) { p.edit().putString("voice_en", name).apply(); }
    boolean chime() { return p.getBoolean("chime", true); }
    void chime(boolean on) { p.edit().putBoolean("chime", on).apply(); }
    /** Bản tin đã bắt đầu nghe (ngày/tên tệp), để biết bản tin nào chưa nghe. */
    Set<String> heard() { return new java.util.HashSet<>(p.getStringSet("heard_bulletins", new java.util.HashSet<String>())); }
    void heard(Set<String> s) { p.edit().putStringSet("heard_bulletins", new java.util.HashSet<>(s)).apply(); }
    /** Âm lượng hiệu ứng âm thanh (0–100 phần trăm so với mức cũ của bản 2.6). */
    int sfxVolume() { return Math.max(0, Math.min(100, p.getInt("sfx_volume", 60))); }
    void sfxVolume(int v) { p.edit().putInt("sfx_volume", Math.max(0, Math.min(100, v))).apply(); }
    float sfxGain() { return sfxVolume() / 100f; }
    int textSize() { return p.getInt("text_size", 20); }
    void textSize(int sp) { p.edit().putInt("text_size", sp).apply(); }

    // ---------- trang chủ ----------
    String source() { return p.getString("source", Catalog.ALL.get(0).id()); }
    int topic() { return p.getInt("topic", 0); }
    void place(String source, int topic) { p.edit().putString("source", source).putInt("topic", topic).apply(); }
    String homeSource() { return p.getString("home_source", ""); }
    String homeCommon() { return p.getString("home_common", Catalog.Common.LATEST.name()); }
    String homeCategory() { return p.getString("home_category", ""); }
    void saveHomeSelection(String sourceId, String commonName, String categoryKey) {
        p.edit()
                .putString("home_source", sourceId == null ? "" : sourceId)
                .putString("home_common", commonName == null ? Catalog.Common.LATEST.name() : commonName)
                .putString("home_category", categoryKey == null ? "" : categoryKey)
                .apply();
    }

    // ---------- điểm tin nhanh ----------
    Set<String> briefSources() {
        Set<String> d = new HashSet<>();
        d.add("https://vnexpress.net"); d.add("https://tuoitre.vn"); d.add("https://dantri.com.vn");
        return new HashSet<>(p.getStringSet("brief_sources", d));
    }
    Set<String> briefTopics() { return new HashSet<>(p.getStringSet("brief_topics", new HashSet<String>())); }
    int briefCount() { return p.getInt("brief_count", 10); }
    /** 0: tóm tắt của báo, 1–3: số câu đầu bài, -1: chỉ đọc tiêu đề. */
    int briefDepth() { return p.getInt("brief_depth", 0); }
    boolean briefMusic() { return p.getBoolean("brief_music", true); }
    boolean briefGreeting() { return p.getBoolean("brief_greeting", true); }
    boolean briefTransition() { return p.getBoolean("brief_transition", true); }
    boolean briefEnding() { return p.getBoolean("brief_ending", true); }
    String briefName() { return p.getString("brief_name", ""); }
    void brief(Set<String> sources, Set<String> topics, int count, int depth) {
        p.edit().putStringSet("brief_sources", sources).putStringSet("brief_topics", topics).putInt("brief_count", count).putInt("brief_depth", depth).apply();
    }
    void briefEffects(boolean music, boolean greeting, boolean transition, boolean ending, String name) {
        p.edit().putBoolean("brief_music", music).putBoolean("brief_greeting", greeting).putBoolean("brief_transition", transition)
                .putBoolean("brief_ending", ending).putString("brief_name", name).apply();
    }

    // ---------- bản tin trong ngày ----------
    boolean dailyAuto() { return p.getBoolean("daily_auto", false); }
    void dailyAuto(boolean on) { p.edit().putBoolean("daily_auto", on).apply(); }
    Set<String> dailySlots() {
        Set<String> d = new HashSet<>(java.util.Arrays.asList("MORNING", "NOON", "EVENING", "NIGHT"));
        return new HashSet<>(p.getStringSet("daily_slots", d));
    }
    void dailySlots(Set<String> v) { p.edit().putStringSet("daily_slots", v).apply(); }
    Set<String> dailyInterests() { return new HashSet<>(p.getStringSet("daily_interests", new HashSet<String>())); }
    void dailyInterests(Set<String> v) { p.edit().putStringSet("daily_interests", v).apply(); }
    int dailyCount() { return Math.max(12, Math.min(20, p.getInt("daily_count", 15))); }
    void dailyCount(int n) { p.edit().putInt("daily_count", n).apply(); }
    boolean dailyMine() { return p.getBoolean("daily_mine", false); }
    void dailyMine(boolean on) { p.edit().putBoolean("daily_mine", on).apply(); }
    /** Bản tin trong ngày đọc bằng giọng online, mỗi tin một giọng. */
    // A missing preference is not consent to submit new bulletins for background speech.
    boolean dailyOnline() { return false; }
    void dailyOnline(boolean on) { p.edit().putBoolean("daily_online", on).apply(); }
    /** 0: AI Dancing, 1: ZeroTTS, 2: cả hai trang, 3: danh sách giọng của tôi. */
    int dailyPool() { return 0; }
    void dailyPool(int v) { p.edit().putInt("daily_pool", v).apply(); }
    boolean dailyPrepare() { return p.getBoolean("daily_prepare", true); }
    void dailyPrepare(boolean on) { p.edit().putBoolean("daily_prepare", on).apply(); }
    boolean dailyNotify() { return p.getBoolean("daily_notify", true); }
    void dailyNotify(boolean on) { p.edit().putBoolean("daily_notify", on).apply(); }

    // ---------- bản tin tự tạo, tốc độ phát ----------
    String customs() { return p.getString("customs", "[]"); }
    void customs(String json) { p.edit().putString("customs", json).apply(); }
    boolean customsMigrated() { return p.getBoolean("customs_migrated", false); }
    void customsMigrated(boolean v) { p.edit().putBoolean("customs_migrated", v).apply(); }
    /** Tốc độ phát chung (nhân thêm vào tốc độ giọng): 0,8 đến 2 lần. */
    float playSpeed() { return p.getFloat("play_speed", 1.0f); }
    void playSpeed(float v) { p.edit().putFloat("play_speed", v).apply(); }
    /** Tự tăng tốc các giọng online đọc chậm cho đều nhau. */
    boolean evenVoices() { return p.getBoolean("even_voices", true); }
    void evenVoices(boolean v) { p.edit().putBoolean("even_voices", v).apply(); }

    // ---------- bản 2.3: thời tiết, tin nóng, bản tin tuần ----------
    boolean weather() { return p.getBoolean("weather", true); }
    void weather(boolean on) { p.edit().putBoolean("weather", on).apply(); }
    /** "" tự động theo vị trí, hoặc tên tỉnh/thành người dùng chọn. */
    String weatherPlace() { return p.getString("weather_place", ""); }
    void weatherPlace(String v) { p.edit().putString("weather_place", v).apply(); }
    /** Vị trí gần nhất đã lấy được khi mở ứng dụng: {vĩ độ, kinh độ, thời điểm}; null nếu chưa có. */
    double[] lastLocation() {
        String v = p.getString("last_location", "");
        try { String[] x = v.split(","); return new double[]{Double.parseDouble(x[0]), Double.parseDouble(x[1]), Double.parseDouble(x[2])}; }
        catch (Exception e) { return null; }
    }
    void lastLocation(double lat, double lon, long time) { p.edit().putString("last_location", lat + "," + lon + "," + time).apply(); }
    boolean askedLocation() { return p.getBoolean("asked_location", false); }
    void askedLocation(boolean v) { p.edit().putBoolean("asked_location", v).apply(); }

    boolean hotOn() { return p.getBoolean("hot_on", true); }
    void hotOn(boolean on) { p.edit().putBoolean("hot_on", on).apply(); }
    /** Số tin nóng thông báo tối đa mỗi ngày. */
    int hotMax() { return p.getInt("hot_max", 5); }
    void hotMax(int v) { p.edit().putInt("hot_max", v).apply(); }
    /** Khoảng cách tối thiểu giữa hai thông báo tin nóng, phút. */
    int hotGap() { return p.getInt("hot_gap", 60); }
    void hotGap(int v) { p.edit().putInt("hot_gap", v).apply(); }
    /** Không báo tin nóng ban đêm (22 giờ đến 6 giờ). */
    boolean hotQuiet() { return p.getBoolean("hot_quiet", true); }
    void hotQuiet(boolean on) { p.edit().putBoolean("hot_quiet", on).apply(); }
    String hotState() { return p.getString("hot_state", "{}"); }
    void hotState(String json) { p.edit().putString("hot_state", json).apply(); }

    boolean weekOn() { return p.getBoolean("week_on", true); }
    void weekOn(boolean on) { p.edit().putBoolean("week_on", on).apply(); }
    /** Đã tổng hợp bản tin đầu tiên sau khi cài (chỉ làm một lần). */
    boolean firstBuilt() { return p.getBoolean("first_built", false); }
    void firstBuilt(boolean v) { p.edit().putBoolean("first_built", v).apply(); }

    // ---------- bản 2.4: dịch báo quốc tế ----------
    boolean trTitle() { return p.getBoolean("tr_title", true); }
    void trTitle(boolean v) { p.edit().putBoolean("tr_title", v).apply(); }
    boolean trContent() { return p.getBoolean("tr_content", true); }
    void trContent(boolean v) { p.edit().putBoolean("tr_content", v).apply(); }
    static final int READ_ORIGINAL = 0, READ_BOTH = 1, READ_TRANSLATED = 2;
    /** Chế độ đọc báo quốc tế: 0 chỉ đọc nội dung gốc, 1 song ngữ, 2 chỉ đọc nội dung dịch. */
    int readMode() { return p.getInt("read_mode", READ_BOTH); }
    void readMode(int v) { p.edit().putInt("read_mode", v).apply(); }
    /** Chế độ thực sự dùng: tắt dịch nội dung thì luôn đọc bản gốc. */
    int effectiveReadMode() { return trContent() ? readMode() : READ_ORIGINAL; }
    /** Khoảng nghỉ giữa giọng gốc và giọng dịch khi đọc song ngữ, giây. */
    int trGap() { return p.getInt("tr_gap", 3); }
    void trGap(int v) { p.edit().putInt("tr_gap", v).apply(); }
    /** Âm lượng giọng gốc và giọng dịch, 0 đến 100. */
    int volOriginal() { return p.getInt("vol_original", 100); }
    void volOriginal(int v) { p.edit().putInt("vol_original", v).apply(); }
    int volTranslated() { return p.getInt("vol_translated", 100); }
    void volTranslated(int v) { p.edit().putInt("vol_translated", v).apply(); }
    /** Công cụ đọc bản dịch: 0 giọng hệ thống, 1 giọng online. */
    int trTool() { return 0; }
    String trEngine() { return p.getString("tr_engine", ""); }
    String trVoiceName() { return p.getString("tr_voice", ""); }
    float trRate() { return p.getFloat("tr_rate", 1.0f); }
    /** Giọng online đọc bản dịch; null nếu chưa chọn. */
    Voice trOnline() {
        String[] x = p.getString("tr_online", "").split("\\|", 3);
        return x.length == 3 ? new Voice(x[0], x[1], x[2], true) : null;
    }
    void trVoice(String engine, String voice, float rate) {
        p.edit().putString("tr_engine", engine).putString("tr_voice", voice).putFloat("tr_rate", rate).apply();
    }
    /** Khóa API Google (Gemini) và mô hình; trống thì dịch bằng Google Dịch. */
    String apiKey() { return p.getString("api_key", ""); }
    String apiModel() { return p.getString("api_model", ""); }
    void api(String key, String model) { p.edit().putString("api_key", key).putString("api_model", model).apply(); }

    /** Giọng người dùng chọn cho một khung giờ bản tin (đọc xoay vòng theo đúng thứ tự); trống là theo Bộ giọng. */
    List<Voice> slotVoices(String slot) {
        List<Voice> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(p.getString("slot_voices_" + slot, "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                out.add(new Voice(o.getString("s"), o.getString("i"), o.getString("n"), true));
            }
        } catch (Exception ignored) { }
        return out;
    }
    void slotVoices(String slot, List<Voice> list) {
        JSONArray a = new JSONArray();
        try { for (Voice v : list) a.put(new JSONObject().put("s", v.service).put("i", v.id).put("n", v.name)); }
        catch (Exception ignored) { }
        p.edit().putString("slot_voices_" + slot, a.toString()).apply();
    }

    // ---------- nhớ vị trí đọc dở từng bài ----------
    int articlePosition(String url) {
        if (url == null || url.isEmpty()) return 0;
        try {
            JSONObject o = new JSONObject(p.getString("article_positions", "{}"));
            return Math.max(0, o.optInt(url, 0));
        } catch (Exception ignored) {
            return 0;
        }
    }

    synchronized void articlePosition(String url, int index) {
        if (url == null || url.isEmpty()) return;
        try {
            JSONObject old = new JSONObject(p.getString("article_positions", "{}"));
            JSONObject next = new JSONObject();
            if (index > 0) next.put(url, index);
            java.util.Iterator<String> keys = old.keys();
            while (keys.hasNext() && next.length() < 200) {
                String k = keys.next();
                if (!url.equals(k)) next.put(k, old.optInt(k, 0));
            }
            p.edit().putString("article_positions", next.toString()).apply();
        } catch (Exception ignored) { }
    }

    /** Nhật ký chạy nền (giờ báo thức, giờ bắt đầu và xong tổng hợp), mới nhất ở đầu. */
    String bgLog() { return p.getString("bg_log", ""); }
    synchronized void bgLog(String line) {
        String old = bgLog();
        String[] lines = old.isEmpty() ? new String[0] : old.split("\n");
        StringBuilder b = new StringBuilder(line);
        for (int i = 0; i < lines.length && i < 29; i++) b.append('\n').append(lines[i]);
        p.edit().putString("bg_log", b.toString()).apply();
    }
}
