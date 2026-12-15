package com.audiobook.blind;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;

/**
 * Bản tin trong ngày (6:30, 11:30, 18:00, 22:30), bản tin theo sở thích và các bản tin tự tạo của người dùng.
 * Mỗi tin đọc tiêu đề rồi một đến hai đoạn đầu bài, mỗi tin một giọng online khác nhau; giọng đọc được tạo sẵn ở nền.
 * Mỗi loại bản tin có bộ nhạc mở đầu, tiếng chuyển tin, nhạc kết và lời chúc riêng. Tin không lặp lại giữa các bản tin trong ngày.
 */
final class Daily {
    private Daily() {}

    static final TimeZone ZONE = TimeZone.getTimeZone("Asia/Ho_Chi_Minh");
    /** Bản tin trong ngày bắt đầu gom tin sớm hơn giờ phát vài phút để đúng giờ là có bản tin. */
    static final int LEAD_MINUTES = 5;
    static final int JOB = DocBaoHost.JOB_DAILY;
    static final int AUDIO_JOB = JOB + 1; // Tạo âm thanh do người dùng yêu cầu, không hẹn bản tin.
    static final String ALL = "all", MY = "my:", WEEK = "week";
    /** Kênh thông báo bản tin mới (bản 2.3: có âm thanh hệ thống; kênh cũ không có tiếng nên đổi tên kênh). */
    private static final String CHANNEL = "doc_bao_ban_tin_v2", OLD_CHANNEL = "doc_bao_ban_tin", LEGACY_CHANNEL = "doc_bao_ban_tin_moi";
    /** Bản tin đặc biệt "Tuần qua có gì": 20 giờ tối Chủ nhật. */
    static final int WEEK_HOUR = 20, WEEK_COUNT = 12;
    static final String WEEK_TITLE = "Tuần qua có gì";
    /** Được tổng hợp bù khi lỡ giờ trong vòng chừng này. */
    static final long CATCH_UP = 3 * 3600_000L;
    /** Một đoạn gửi trang giọng online (ZeroTTS nhận tối đa 700 chữ). */
    static final int MAX_TEXT = 680;
    /** Phần chi tiết của một tin: một đến hai đoạn, không quá chừng này chữ. */
    static final int MAX_DETAIL = 1100;

    // ------------------------------------------------------------------ khung giờ và sở thích

    enum Slot {
        MORNING(6, 30, "Bản tin tổng hợp buổi sáng", "Chào buổi sáng", 10, "Chúc bạn một ngày mới tràn đầy năng lượng và thật nhiều niềm vui."),
        NOON(11, 30, "Bản tin trưa", "Chào buổi trưa", 6, "Chúc bạn bữa trưa ngon miệng và một buổi chiều làm việc thật hiệu quả."),
        EVENING(18, 0, "Tin tức buổi chiều", "Chào buổi chiều", 8, "Chúc bạn một buổi tối ấm áp, vui vẻ bên gia đình và người thân."),
        NIGHT(22, 30, "Bản tin đêm khuya", "Chào buổi tối", 6, "Chúc bạn ngủ thật ngon và có những giấc mơ đẹp.");

        final int hour, minute, freshHours;
        final String title, hello, wish;
        Slot(int hour, int minute, String title, String hello, int freshHours, String wish) {
            this.hour = hour; this.minute = minute; this.title = title; this.hello = hello; this.freshHours = freshHours; this.wish = wish;
        }
        String clock() { return hour + ":" + (minute < 10 ? "0" : "") + minute; }
        String spoken() { return hour + " giờ" + (minute == 0 ? "" : " " + minute); }
        long at(long day) { return timeOn(day, hour, minute); }
        Sfx.Theme theme() { return Sfx.Theme.valueOf(name()); }
    }

    static long timeOn(long day, int hour, int minute) {
        Calendar c = Calendar.getInstance(ZONE);
        c.setTimeInMillis(day);
        c.set(Calendar.HOUR_OF_DAY, hour); c.set(Calendar.MINUTE, minute); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    /** Khung giờ theo giờ trong ngày (để chọn lời chào và lời chúc cho bản tin tự tạo). */
    static Slot partOfDay(long time) {
        Calendar c = Calendar.getInstance(ZONE);
        c.setTimeInMillis(time);
        int h = c.get(Calendar.HOUR_OF_DAY);
        return h >= 4 && h < 11 ? Slot.MORNING : h >= 11 && h < 14 ? Slot.NOON : h >= 14 && h < 20 ? Slot.EVENING : Slot.NIGHT;
    }

    enum Interest {
        POLITICS("Thời sự và chính trị", "thoi su|chinh tri|xa hoi|trong nuoc", "Cảm ơn bạn đã luôn quan tâm đến thời sự đất nước."),
        LIFE("Sức khỏe và đời sống", "suc khoe|y te|doi song|gia dinh|song khoe|gioi tre", "Hãy giữ gìn sức khỏe thật tốt nhé."),
        CULTURE("Văn hóa, du lịch và giải trí", "van hoa|du lich|giai tri|nghe thuat|am nhac|dien anh|van nghe|sao", "Chúc bạn có những phút giây thư giãn thật vui."),
        SPORTS("Thể thao", "the thao|bong da", "Chúc đội bóng bạn yêu thích luôn giành chiến thắng."),
        MARKET("Kinh tế và thị trường", "kinh te|kinh doanh|thi truong|tai chinh|chung khoan|bat dong san|tieu dung|nha dat", "Chúc bạn luôn có những quyết định tài chính sáng suốt."),
        LAW("Pháp luật và đời sống", "phap luat|phap dinh|an ninh|hinh su|toa an|ban doc", "Hãy luôn tỉnh táo để giữ an toàn cho bản thân và gia đình."),
        TECH("Công nghệ", "cong nghe|so hoa|khoa hoc|chuyen doi so|internet|vien thong|cong nghe so", "Chúc bạn luôn bắt kịp những công nghệ mới nhất."),
        WORLD("Tin thế giới", "the gioi|quoc te", "Hẹn gặp lại bạn với những tin thế giới mới nhất."),
        /** Bản tin từ báo quốc tế, đọc theo chế độ dịch trong mục Báo quốc tế (gốc, song ngữ hoặc bản dịch). */
        GLOBAL("Báo quốc tế (dịch song ngữ)", "top stories", "Hẹn gặp lại bạn với những tin quốc tế mới nhất.");

        final String label, wish;
        final Pattern names;
        Interest(String label, String regex, String wish) {
            this.label = label; this.wish = wish;
            names = Pattern.compile("(?:^| )(?:" + regex + ")(?:$| )");
        }
        List<String> feeds(Catalog.Source s) {
            List<String> out = new ArrayList<>();
            if (this == GLOBAL) { if (s.group == Catalog.Group.WORLD && !s.topics.isEmpty()) out.add(s.topics.get(0).url); return out; }
            for (Catalog.Topic t : s.topics) if (names.matcher(Catalog.normal(t.name)).find() && out.size() < 2) out.add(t.url);
            return out;
        }
        Sfx.Theme theme() { return Sfx.Theme.valueOf(this == GLOBAL ? WORLD.name() : name()); }
    }

    static Interest interest(String key) {
        try { return Interest.valueOf(key); } catch (IllegalArgumentException | NullPointerException e) { return null; }
    }

    static String label(String key) {
        if (ALL.equals(key)) return "Tổng hợp";
        Interest i = interest(key);
        return i != null ? i.label : key;
    }

    // ------------------------------------------------------------------ bản tin tự tạo

    /** Một bản tin người dùng tự thiết lập. Âm thanh: "" là mặc định, "theme:TÊN" là bộ có sẵn, còn lại là địa chỉ âm thanh trên máy. */
    static final class Custom {
        String id = Long.toString(System.currentTimeMillis(), 36), name = "Bản tin của tôi";
        Set<String> sources = new LinkedHashSet<>(), topics = new LinkedHashSet<>();
        int count = 15;
        /** Giờ tự tổng hợp "HH:mm"; trống là chỉ tổng hợp khi bấm. */
        List<String> times = new ArrayList<>();
        String intro = "", chime = "", outro = "";
        String introName = "", chimeName = "", outroName = "";

        JSONObject json() throws Exception {
            return new JSONObject().put("id", id).put("name", name).put("sources", new JSONArray(sources)).put("topics", new JSONArray(topics))
                    .put("count", count).put("times", new JSONArray(times)).put("intro", intro).put("chime", chime).put("outro", outro)
                    .put("introName", introName).put("chimeName", chimeName).put("outroName", outroName);
        }

        static Custom from(JSONObject o) throws Exception {
            Custom c = new Custom();
            c.id = o.getString("id"); c.name = o.optString("name", c.name); c.count = o.optInt("count", 15);
            JSONArray a = o.optJSONArray("sources"); if (a != null) for (int i = 0; i < a.length(); i++) c.sources.add(a.getString(i));
            a = o.optJSONArray("topics"); if (a != null) for (int i = 0; i < a.length(); i++) c.topics.add(a.getString(i));
            a = o.optJSONArray("times"); if (a != null) for (int i = 0; i < a.length(); i++) c.times.add(a.getString(i));
            c.intro = o.optString("intro"); c.chime = o.optString("chime"); c.outro = o.optString("outro");
            c.introName = o.optString("introName"); c.chimeName = o.optString("chimeName"); c.outroName = o.optString("outroName");
            return c;
        }

        Custom copy() { try { return from(json()); } catch (Exception e) { return this; } }
        String key() { return MY + id; }
    }

    static List<Custom> customs(Prefs prefs) {
        List<Custom> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs.customs());
            for (int i = 0; i < a.length(); i++) out.add(Custom.from(a.getJSONObject(i)));
        } catch (Exception ignored) { }
        return out;
    }

    static void saveCustoms(Prefs prefs, List<Custom> list) {
        JSONArray a = new JSONArray();
        for (Custom c : list) { try { a.put(c.json()); } catch (Exception ignored) { } }
        prefs.customs(a.toString());
    }

    static Custom custom(Prefs prefs, String id) {
        for (Custom c : customs(prefs)) if (c.id.equals(id)) return c;
        return null;
    }

    /** Chuyển "Bản tin của tôi" của bản 2.1 thành một bản tin tự tạo. */
    static void migrate(Prefs prefs) {
        if (prefs.customsMigrated()) return;
        List<Custom> list = customs(prefs);
        if (list.isEmpty()) {
            Custom c = new Custom();
            c.sources.addAll(prefs.briefSources());
            c.topics.addAll(prefs.briefTopics());
            c.count = Math.max(5, Math.min(30, prefs.briefCount()));
            if (prefs.dailyMine()) for (Slot s : Slot.values()) c.times.add(String.format(Locale.ROOT, "%02d:%02d", s.hour, s.minute));
            list.add(c);
            saveCustoms(prefs, list);
        }
        prefs.customsMigrated(true);
    }

    // ------------------------------------------------------------------ một bản tin đã tổng hợp

    static final class Bulletin {
        String key, date, title, theme = "", intro = "", chime = "", outro = "", label = "";
        /** Khung giờ của bản tin trong ngày; null với bản tin tự tạo. */
        Slot slot;
        long created;
        final List<Feed.Story> stories = new ArrayList<>();
        /** Lời đọc từng mục: 0 lời chào, 1..n các tin (tiêu đề và chi tiết), n+1 lời kết. */
        final List<String> scripts = new ArrayList<>();
        final List<Prefs.Voice> voices = new ArrayList<>();
        /** Bản tin quốc tế: bản dịch tiếng Việt của từng mục (null với mục không cần dịch); trống nếu không có. */
        final List<String> trans = new ArrayList<>();
        File file;

        int count() { return stories.size(); }
        boolean custom() { return key.startsWith(MY); }
        String customId() { return custom() ? key.substring(MY.length()) : ""; }

        JSONObject json() throws Exception {
            JSONObject o = new JSONObject().put("key", key).put("date", date).put("title", title).put("slot", slot == null ? "" : slot.name())
                    .put("created", created).put("theme", theme).put("intro", intro).put("chime", chime).put("outro", outro).put("label", label);
            JSONArray items = new JSONArray();
            for (Feed.Story s : stories) items.put(new JSONObject().put("t", s.title).put("u", s.url).put("s", s.summary).put("src", s.source)
                    .put("time", s.time).put("en", s.english));
            o.put("stories", items);
            o.put("scripts", new JSONArray(scripts));
            JSONArray vs = new JSONArray();
            for (Prefs.Voice v : voices) vs.put(v == null ? JSONObject.NULL : new JSONObject().put("s", v.service).put("i", v.id).put("n", v.name));
            o.put("voices", vs);
            if (!trans.isEmpty()) {
                JSONArray tr = new JSONArray();
                for (String t : trans) tr.put(t == null ? JSONObject.NULL : t);
                o.put("trans", tr);
            }
            return o;
        }

        static Bulletin from(JSONObject o) throws Exception {
            Bulletin b = new Bulletin();
            b.key = o.getString("key"); b.date = o.getString("date"); b.title = o.getString("title");
            String slot = o.optString("slot");
            b.slot = slot.isEmpty() ? null : Slot.valueOf(slot);
            b.created = o.optLong("created");
            b.theme = o.optString("theme"); b.intro = o.optString("intro"); b.chime = o.optString("chime"); b.outro = o.optString("outro");
            b.label = o.optString("label");
            JSONArray items = o.getJSONArray("stories");
            for (int i = 0; i < items.length(); i++) {
                JSONObject s = items.getJSONObject(i);
                b.stories.add(new Feed.Story(s.getString("t"), s.getString("u"), s.optString("s"), s.optLong("time"), s.optString("src"), s.optBoolean("en")));
            }
            JSONArray sc = o.getJSONArray("scripts");
            for (int i = 0; i < sc.length(); i++) b.scripts.add(sc.getString(i));
            JSONArray vs = o.getJSONArray("voices");
            for (int i = 0; i < vs.length(); i++) {
                JSONObject v = vs.optJSONObject(i);
                b.voices.add(v == null ? null : new Prefs.Voice(v.getString("s"), v.getString("i"), v.getString("n"), true));
            }
            JSONArray tr = o.optJSONArray("trans");
            if (tr != null) for (int i = 0; i < tr.length(); i++) b.trans.add(tr.isNull(i) ? null : tr.getString(i));
            return b;
        }

        boolean english(int item) {
            Feed.Story s = item >= 1 && item <= stories.size() ? stories.get(item - 1) : null;
            return s != null && s.english;
        }

        /** Lời tiếng Việt của một mục (bản dịch với tin tiếng Anh); null nếu mục chỉ có tiếng Anh. */
        String viText(int item) {
            if (!english(item)) return item < scripts.size() ? scripts.get(item) : null;
            String t = item < trans.size() ? trans.get(item) : null;
            return t == null || t.isEmpty() ? null : t;
        }

        boolean needsAudio(int item) { return voices.get(item) != null && viText(item) != null; }

        /** Số đoạn đã có sẵn giọng đọc / số đoạn cần giọng online. */
        int[] ready(File audio) {
            int need = 0, have = 0;
            for (int i = 0; i < scripts.size(); i++) {
                if (!needsAudio(i)) continue;
                for (String piece : pieces(viText(i))) {
                    need++;
                    if (new File(audio, audioName(voices.get(i), piece)).isFile()) have++;
                }
            }
            return new int[]{have, need};
        }

        Sfx.Theme themeOf() { return Sfx.Theme.of(theme); }

        // A saved bulletin can outlive its original voice selection. Never
        // submit it to a provider excluded by the current slot or voice pool.
        void useChosenVoices(Prefs prefs) {
            List<Prefs.Voice> choices = slot == null ? new ArrayList<>() : prefs.slotVoices(slot.name());
            if (choices.isEmpty()) choices = pool(prefs);
            Set<String> allowed = new HashSet<>();
            for (Prefs.Voice voice : choices) allowed.add(voice.key());
            while (voices.size() < scripts.size()) voices.add(null);
            for (int i = 0; i < voices.size(); i++) {
                Prefs.Voice voice = voices.get(i);
                if (voice != null && allowed.contains(voice.key())) continue;
                voices.set(i, choices.isEmpty() ? null : choices.get(Math.max(0, i - 1) % choices.size()));
            }
        }

        NewsService.Program program(Context c, boolean online) {
            if (online) useChosenVoices(new Prefs(c));
            NewsService.Program p = new NewsService.Program(title, stories, true, 0);
            p.scripts = new ArrayList<>(scripts);
            p.voices = new ArrayList<>(voices);
            if (!trans.isEmpty()) p.trans = new ArrayList<>(trans);
            p.audio = audioDir(c, date);
            p.file = file;
            p.forceOnline = online;
            p.theme = themeOf();
            p.intro = intro; p.chime = chime; p.outro = outro;
            return p;
        }
    }

    /** Cắt lời đọc thành các đoạn vừa trang giọng online (dùng chung khi tạo sẵn, khi phát và khi xuất MP3). */
    static List<String> pieces(String text) { return NewsService.chunks(text, MAX_TEXT); }

    // ------------------------------------------------------------------ chỗ lưu

    static String today(long now) {
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT);
        f.setTimeZone(ZONE);
        return f.format(new Date(now));
    }

    static String clockOf(long time) {
        SimpleDateFormat f = new SimpleDateFormat("HH:mm", Locale.ROOT);
        f.setTimeZone(ZONE);
        return f.format(new Date(time));
    }

    static File root(Context c) { return new File(c.getFilesDir(), "daily"); }
    static File dayDir(Context c, String date) { return new File(root(c), date); }
    static File audioDir(Context c, String date) { return new File(dayDir(c, date), "audio"); }

    static String audioName(Prefs.Voice v, String text) {
        return Online.digest(v.service + "|" + v.id + "|" + text) + ".mp3";
    }

    static List<Bulletin> list(Context c) {
        List<Bulletin> all = recent(c, System.currentTimeMillis());
        all.removeIf(b -> b.count() == 0);
        return all;
    }

    static NewsService.Program program(Context c, Bulletin b) {
        return b.program(c, new Prefs(c).dailyOnline());
    }

    static List<Bulletin> list(Context c, String date) {
        List<Bulletin> out = new ArrayList<>();
        File[] files = dayDir(c, date).listFiles((d, n) -> n.endsWith(".json"));
        if (files == null) return out;
        for (File f : files) {
            try {
                Bulletin b = Bulletin.from(new JSONObject(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8)));
                b.file = f;
                out.add(b);
            } catch (Exception ignored) { }
        }
        Collections.sort(out, (a, b) -> {
            if ((a.slot == null) != (b.slot == null)) return a.slot == null ? 1 : -1;
            if (a.slot == null) {
                if (WEEK.equals(a.key) != WEEK.equals(b.key)) return WEEK.equals(a.key) ? -1 : 1;
                return Long.compare(b.created, a.created);
            }
            return a.slot != b.slot ? a.slot.compareTo(b.slot) : Integer.compare(order(a.key), order(b.key));
        });
        return out;
    }

    private static int order(String key) {
        if (ALL.equals(key)) return -1;
        Interest i = interest(key);
        return i != null ? i.ordinal() : 50;
    }

    /** Đọc lại một bản tin đã lưu; null nếu tệp không còn. */
    static Bulletin read(File f) {
        try {
            Bulletin b = Bulletin.from(new JSONObject(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8)));
            b.file = f;
            return b;
        } catch (Exception e) { return null; }
    }

    static Bulletin find(Context c, String date, Slot slot, String key) {
        for (Bulletin b : list(c, date)) if (b.slot == slot && b.key.equals(key)) return b;
        return null;
    }

    /** Bản đã tổng hợp gần nhất của một bản tin tự tạo (hôm nay hoặc hôm qua). */
    static Bulletin latest(Context c, String customId) {
        long now = System.currentTimeMillis();
        for (String date : new String[]{today(now), today(now - 24 * 3600_000L)})
            for (Bulletin b : list(c, date)) if (b.custom() && b.customId().equals(customId)) return b;
        return null;
    }

    static void save(Context c, Bulletin b, String name) throws Exception {
        File dir = dayDir(c, b.date);
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("Không tạo được thư mục bản tin.");
        File f = new File(dir, name + ".json");
        File part = new File(dir, f.getName() + ".part");
        try (OutputStream o = new FileOutputStream(part)) { o.write(b.json().toString().getBytes(StandardCharsets.UTF_8)); }
        if (!part.renameTo(f)) throw new IOException("Không lưu được bản tin.");
        b.file = f;
    }

    static void resave(Context c, Bulletin b) throws Exception {
        if (b.file == null) return;
        String n = b.file.getName();
        save(c, b, n.substring(0, n.length() - 5));
    }

    static void clear(Context c, String date, Slot slot) {
        for (Bulletin b : list(c, date)) if (b.slot == slot && b.file != null) //noinspection ResultOfMethodCallIgnored
            b.file.delete();
    }

    /** Bản tin được giữ 2 ngày (48 giờ) kể từ lúc tổng hợp rồi tự xóa. */
    static final long KEEP = 48 * 3600_000L;
    private static final String ARCHIVE = "luu-tuan";

    /**
     * Xóa bản tin đã quá 2 ngày (cả âm thanh). Danh sách tin của bản tin bị xóa được giữ gọn thêm 8 ngày
     * (không có lời đọc, không có âm thanh) chỉ để làm bản tin "Tuần qua có gì".
     */
    static synchronized void cleanup(Context c, long now) {
        File[] days = root(c).listFiles();
        if (days == null) return;
        String old = today(now - 8 * 24 * 3600_000L);
        for (File d : days) {
            String n = d.getName();
            if (!n.matches("\\d{4}-\\d{2}-\\d{2}")) continue;
            File[] files = d.listFiles((x, name) -> name.endsWith(".json"));
            int left = 0;
            if (files != null) for (File f : files) {
                try {
                    Bulletin b = Bulletin.from(new JSONObject(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8)));
                    if (b.created > 0 && now - b.created <= KEEP) { left++; continue; }
                    archive(c, n, f.getName(), b);
                } catch (Exception ignored) { }
                //noinspection ResultOfMethodCallIgnored
                f.delete();
            }
            if (left == 0) delete(d);
        }
        File[] kept = new File(root(c), ARCHIVE).listFiles();
        if (kept != null) for (File d : kept) if (d.getName().compareTo(old) < 0) delete(d);
    }

    private static void archive(Context c, String date, String name, Bulletin b) {
        try {
            File dir = new File(new File(root(c), ARCHIVE), date);
            if (!dir.isDirectory() && !dir.mkdirs()) return;
            Bulletin x = new Bulletin();
            x.key = b.key; x.date = b.date; x.title = b.title; x.slot = b.slot; x.created = b.created; x.label = b.label;
            x.stories.addAll(b.stories);
            try (OutputStream o = new FileOutputStream(new File(dir, name))) { o.write(x.json().toString().getBytes(StandardCharsets.UTF_8)); }
        } catch (Exception ignored) { }
    }

    /** Bản tin đã xóa (chỉ còn danh sách tin) của một ngày, để làm bản tin tuần. */
    static List<Bulletin> archived(Context c, String date) {
        List<Bulletin> out = new ArrayList<>();
        File[] files = new File(new File(root(c), ARCHIVE), date).listFiles((d, n) -> n.endsWith(".json"));
        if (files != null) for (File f : files) {
            try { out.add(Bulletin.from(new JSONObject(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8)))); } catch (Exception ignored) { }
        }
        return out;
    }

    /** Các bản tin còn giữ (trong 2 ngày), mới nhất trước. */
    static List<Bulletin> recent(Context c, long now) {
        cleanup(c, now);
        List<Bulletin> out = new ArrayList<>();
        for (int d = 0; d < 3; d++) for (Bulletin b : list(c, today(now - d * 24 * 3600_000L))) if (now - b.created <= KEEP) out.add(b);
        Collections.sort(out, (a, b) -> Long.compare(b.created, a.created));
        return out;
    }

    /** Khung giờ sắp lên sóng (chưa tới giờ phát). */
    static final class Upcoming {
        final Slot slot;
        final long at;
        Upcoming(Slot slot, long at) { this.slot = slot; this.at = at; }
    }

    /** Hai khung giờ gần nhất chưa lên sóng. */
    static List<Upcoming> upcoming(long now, Set<Slot> enabled, int count) {
        List<Upcoming> out = new ArrayList<>();
        for (int day = 0; day < 2 && out.size() < count; day++) {
            long base = now + day * 24 * 3600_000L;
            for (Slot s : Slot.values()) {
                if (!enabled.contains(s)) continue;
                long t = s.at(base);
                if (t > now && out.size() < count) out.add(new Upcoming(s, t));
            }
        }
        return out;
    }

    /** Ghi nhật ký chạy nền (giờ chính xác). */
    static void log(Context c, String message) {
        try {
            java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("dd/MM HH:mm:ss", Locale.ROOT);
            f.setTimeZone(ZONE);
            new Prefs(c).bgLog(f.format(new java.util.Date()) + " · " + message);
        } catch (RuntimeException ignored) { }
    }

    static void delete(File f) {
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) delete(k);
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }

    static long size(File f) {
        File[] kids = f.listFiles();
        if (kids == null) return f.isFile() ? f.length() : 0;
        long n = 0;
        for (File k : kids) n += size(k);
        return n;
    }

    static void deleteAudio(Context c) {
        File[] days = root(c).listFiles();
        if (days != null) for (File d : days) delete(new File(d, "audio"));
    }

    // ------------------------------------------------------------------ chọn khung giờ

    /**
     * Khung giờ cần tổng hợp lúc này (bản 2.3): chỉ khi vừa tới giờ (sớm hơn vài phút, hoặc lỡ giờ không quá 3 tiếng).
     * Khung giờ đã qua lâu thì thôi, chờ khung giờ kế tiếp.
     */
    static Slot dueNow(long now, Set<Slot> enabled) {
        Slot s = due(now, enabled);
        return s != null && now - s.at(now) <= CATCH_UP ? s : null;
    }

    static Slot due(long now, Set<Slot> enabled) {
        Slot out = null;
        for (Slot s : Slot.values()) if (enabled.contains(s) && now >= s.at(now) - LEAD_MINUTES * 60_000L) out = s;
        return out;
    }

    /** Lần báo thức kế tiếp: khung giờ bản tin trong ngày (sớm hơn vài phút) hoặc giờ của bản tin tự tạo. */
    static long next(long now, Set<Slot> enabled, List<Custom> customs, boolean week) {
        long best = Long.MAX_VALUE;
        for (int day = 0; day < 8; day++) {
            long base = now + day * 24 * 3600_000L;
            for (Slot s : enabled) {
                // tổng hợp trước giờ lên sóng 5 phút; đúng giờ lên sóng kiểm tra lại một lần nữa (phòng khi lần trước mất mạng)
                long t = s.at(base) - LEAD_MINUTES * 60_000L;
                if (t > now) best = Math.min(best, t);
                else if (s.at(base) > now) best = Math.min(best, s.at(base));
            }
            if (week) {
                Calendar k = Calendar.getInstance(ZONE);
                k.setTimeInMillis(base);
                long t = timeOn(base, WEEK_HOUR, 0) - LEAD_MINUTES * 60_000L;
                if (k.get(Calendar.DAY_OF_WEEK) == Calendar.SUNDAY && t > now) best = Math.min(best, t);
            }
            for (Custom c : customs) for (String hm : c.times) {
                int[] x = parseTime(hm);
                if (x == null) continue;
                long t = timeOn(base, x[0], x[1]) - LEAD_MINUTES * 60_000L;
                if (t > now) best = Math.min(best, t);
            }
        }
        return best == Long.MAX_VALUE ? -1 : best;
    }

    static int[] parseTime(String hm) {
        try {
            String[] p = hm.split(":");
            int h = Integer.parseInt(p[0].trim()), m = Integer.parseInt(p[1].trim());
            return h >= 0 && h < 24 && m >= 0 && m < 60 ? new int[]{h, m} : null;
        } catch (Exception e) { return null; }
    }

    static Slot after(Slot s) { return Slot.values()[(s.ordinal() + 1) % Slot.values().length]; }

    // ------------------------------------------------------------------ tổng hợp (không cần Context, kiểm tra được trên máy tính)

    static final class Plan {
        String date;
        Slot slot;           // null: bản tin tự tạo
        long now;
        int count = 15;
        final List<String> keys = new ArrayList<>();
        final Map<String, Custom> customs = new HashMap<>();
        String name = "";
        final List<Feed.Story> used = new ArrayList<>();
        List<Prefs.Voice> pool = new ArrayList<>();
        /** true: người dùng tự chọn giọng cho khung giờ, đọc xoay vòng đúng thứ tự đã chọn. */
        boolean ordered;
        AtomicBoolean stop = new AtomicBoolean();
        /** Chỉ sử dụng bản tóm tắt còn hiệu lực từ Launcher. */
        Context context;
        boolean includeWeather;
    }

    static String weatherOf(Plan plan) {
        if (!plan.includeWeather || plan.context == null) return "";
        return Weather.sentenceFromLauncher(plan.context);
    }

    interface Progress { void on(String message); }

    static List<Bulletin> compose(Plan plan, Progress progress) {
        Seen seen = new Seen();
        for (Feed.Story s : plan.used) seen.add(s);
        Map<String, Map<Catalog.Source, List<String>>> wanted = new LinkedHashMap<>();
        for (String key : plan.keys) wanted.put(key, feedsFor(key, plan));
        Set<String> urls = new HashSet<>();
        for (Map<Catalog.Source, List<String>> m : wanted.values()) for (List<String> l : m.values()) urls.addAll(l);
        if (progress != null) progress.on("Đang tải " + urls.size() + " chuyên mục báo…");
        Map<String, List<Feed.Story>> loaded = loadAll(urls, wanted, plan.stop);

        List<Bulletin> out = new ArrayList<>();
        for (String key : plan.keys) {
            if (plan.stop.get()) break;
            Map<String, List<Feed.Story>> bySource = new LinkedHashMap<>();
            for (Map.Entry<Catalog.Source, List<String>> e : wanted.get(key).entrySet()) {
                List<Feed.Story> mine = new ArrayList<>();
                Set<String> ids = new HashSet<>();
                for (String u : e.getValue()) {
                    List<Feed.Story> l = loaded.get(u);
                    if (l != null) for (Feed.Story s : l) if (ids.add(identity(s.url))) mine.add(s);
                }
                Collections.sort(mine, (a, b) -> Long.compare(b.time, a.time));
                if (!mine.isEmpty()) bySource.put(e.getKey().name, mine);
            }
            Custom custom = plan.customs.get(key);
            int count = custom != null ? custom.count : plan.count;
            int fresh = plan.slot != null ? plan.slot.freshHours : 8;
            List<Feed.Story> picked = pick(bySource, seen, count, plan.now, fresh);
            if (picked.isEmpty()) continue;
            Bulletin b = new Bulletin();
            b.key = key; b.date = plan.date; b.slot = custom != null ? null : plan.slot; b.created = plan.now;
            if (custom != null) {
                b.title = custom.name;
                b.theme = "";
                b.intro = custom.intro; b.chime = custom.chime; b.outro = custom.outro;
                b.label = custom.name;
            } else {
                Interest in = interest(key);
                b.title = plan.slot.title + (in == null ? "" : ", " + in.label);
                b.theme = (in == null ? plan.slot.theme() : in.theme()).name();
                b.label = label(key);
            }
            b.stories.addAll(picked);
            out.add(b);
        }
        if (progress != null) progress.on("Đang lấy nội dung chi tiết các tin…");
        details(out, plan.stop);
        for (Bulletin b : out) {
            script(b, plan);
            voices(b, plan);
            // Mọi bản tin có tin báo nước ngoài (bản tin quốc tế, bản tin theo sở thích, bản tin tự tạo) đều dịch sẵn,
            // để đọc theo chế độ đã chọn ở Cài đặt chung › Báo quốc tế (song ngữ, chỉ bản dịch…).
            if (hasForeign(b) && !plan.stop.get()) {
                if (progress != null) progress.on("Đang dịch các tin báo nước ngoài…");
                translate(b);
            }
        }
        return out;
    }

    private static Map<Catalog.Source, List<String>> feedsFor(String key, Plan plan) {
        Map<Catalog.Source, List<String>> m = new LinkedHashMap<>();
        Custom custom = plan.customs.get(key);
        for (Catalog.Source s : Catalog.ALL) {
            List<String> l = new ArrayList<>();
            if (custom != null) {
                if (!custom.sources.contains(s.id())) continue;
                for (Catalog.Topic t : s.topics) if (custom.topics.contains(t.name)) l.add(t.url);
                if (l.isEmpty()) {
                    // chủ đề chung (khi chọn nhiều báo) hoặc tin mới nhất
                    for (Catalog.Common c : Catalog.Common.values()) if (custom.topics.contains(c.label)) { String u = c.feed(s); if (!u.isEmpty() && !l.contains(u)) l.add(u); }
                    if (l.isEmpty() && custom.topics.isEmpty()) l.add(s.topics.get(0).url);
                }
            } else {
                if (s.group != (Interest.GLOBAL.name().equals(key) ? Catalog.Group.WORLD : Catalog.Group.VN)) continue;
                if (ALL.equals(key)) {
                    l.add(s.topics.get(0).url);
                    // Báo quốc tế chỉ lấy chuyên mục đầu: có gần trăm nguồn, lấy thêm chuyên mục sẽ làm bản tin chậm.
                    if (s.group != Catalog.Group.WORLD) {
                        String v = Catalog.Common.VIETNAM.feed(s), w = Catalog.Common.WORLD.feed(s);
                        if (!v.isEmpty() && !l.contains(v)) l.add(v);
                        if (!w.isEmpty() && !l.contains(w)) l.add(w);
                    }
                } else {
                    Interest in = interest(key);
                    if (in != null) l.addAll(in.feeds(s));
                }
            }
            if (!l.isEmpty()) m.put(s, l);
        }
        return m;
    }

    private static Map<String, List<Feed.Story>> loadAll(Set<String> urls, Map<String, Map<Catalog.Source, List<String>>> wanted, AtomicBoolean stop) {
        Map<String, Catalog.Source> owner = new HashMap<>();
        for (Map<Catalog.Source, List<String>> m : wanted.values())
            for (Map.Entry<Catalog.Source, List<String>> e : m.entrySet()) for (String u : e.getValue()) owner.put(u, e.getKey());
        Map<String, List<Feed.Story>> out = Collections.synchronizedMap(new HashMap<String, List<Feed.Story>>());
        ExecutorService pool = Executors.newFixedThreadPool(12);
        try {
            List<Future<?>> tasks = new ArrayList<>();
            for (String u : urls) tasks.add(pool.submit(() -> {
                if (stop.get()) return;
                try { out.put(u, Feed.load(owner.get(u), u)); } catch (Exception ignored) { }
            }));
            for (Future<?> f : tasks) { try { f.get(60, TimeUnit.SECONDS); } catch (Exception ignored) { } }
        } finally { pool.shutdownNow(); }
        return out;
    }

    static List<Feed.Story> pick(Map<String, List<Feed.Story>> bySource, Seen seen, int count, long now, int freshHours) {
        List<Feed.Story> out = new ArrayList<>();
        long[] cutoffs = {now - freshHours * 3600_000L, now - 30 * 3600_000L, Long.MIN_VALUE};
        int perSource = Math.max(3, (count + Math.max(1, bySource.size()) - 1) / Math.max(1, bySource.size()));
        int[] caps = {perSource, perSource + 1, Integer.MAX_VALUE};
        Map<String, Integer> taken = new HashMap<>();
        for (int pass = 0; pass < cutoffs.length && out.size() < count; pass++) {
            Map<String, Integer> cursor = new HashMap<>();
            boolean any = true;
            while (any && out.size() < count) {
                any = false;
                for (Map.Entry<String, List<Feed.Story>> e : bySource.entrySet()) {
                    if (out.size() >= count) break;
                    String src = e.getKey();
                    if (taken.getOrDefault(src, 0) >= caps[pass]) continue;
                    List<Feed.Story> l = e.getValue();
                    int i = cursor.getOrDefault(src, 0);
                    while (i < l.size()) {
                        Feed.Story s = l.get(i++);
                        boolean fresh = s.time == 0 ? pass > 0 : s.time >= cutoffs[pass];
                        if (!fresh || s.title.length() < 12 || seen.has(s)) continue;
                        seen.add(s);
                        out.add(s);
                        taken.put(src, taken.getOrDefault(src, 0) + 1);
                        any = true;
                        break;
                    }
                    cursor.put(src, i);
                }
            }
        }
        return out;
    }

    static final class Seen {
        private final Set<String> ids = new HashSet<>();
        private final List<Set<String>> titles = new ArrayList<>();
        void add(Feed.Story s) { ids.add(identity(s.url)); titles.add(pairs(s.title)); }
        boolean has(Feed.Story s) {
            if (ids.contains(identity(s.url))) return true;
            Set<String> p = pairs(s.title);
            if (p.size() < 3) return false;
            for (Set<String> q : titles) {
                if (q.size() < 3) continue;
                int same = 0;
                for (String x : p) if (q.contains(x)) same++;
                if (same >= 3 && same * 2 >= Math.min(p.size(), q.size())) return true;
            }
            return false;
        }
        static Set<String> pairs(String title) {
            String[] w = Catalog.normal(title).split(" ");
            Set<String> out = new HashSet<>();
            for (int i = 0; i + 1 < w.length; i++) if (!w[i].isEmpty() && !w[i + 1].isEmpty()) out.add(w[i] + " " + w[i + 1]);
            return out;
        }
    }

    static String identity(String address) {
        String a = address.trim().toLowerCase(Locale.ROOT);
        int q = a.indexOf('#'); if (q >= 0) a = a.substring(0, q);
        q = a.indexOf('?'); if (q >= 0) a = a.substring(0, q);
        a = a.replaceFirst("^https?://", "").replaceFirst("^(www\\.|m\\.)", "");
        while (a.endsWith("/")) a = a.substring(0, a.length() - 1);
        return a;
    }

    // ------------------------------------------------------------------ nội dung chi tiết và lời đọc

    private static final Pattern PREFIX = Pattern.compile("^\\s*(?:\\([^)]{1,30}\\)|[A-ZĐ][A-Za-z.]{1,11})\\s*[-–—:]\\s*");

    static String cleanSummary(String title, String summary) {
        String s = summary == null ? "" : summary.replaceAll("\\s+", " ").trim();
        s = PREFIX.matcher(s).replaceFirst("");
        if (Catalog.normal(s).startsWith(Catalog.normal(title))) s = s.substring(Math.min(s.length(), title.length())).replaceFirst("^[\\s.:,–-]+", "");
        return s.trim();
    }

    /** Cắt văn bản theo câu, không quá max chữ. */
    static String cap(String text, int max) {
        if (text.length() <= max) return text;
        StringBuilder b = new StringBuilder();
        for (String sen : text.split("(?<=[.!?…])\\s+")) {
            if (b.length() > 0 && b.length() + sen.length() + 1 > max) break;
            if (b.length() == 0 && sen.length() > max) {
                int cut = sen.lastIndexOf(' ', max - 1);
                return sen.substring(0, cut > max / 2 ? cut : max - 1) + "…";
            }
            b.append(b.length() == 0 ? "" : " ").append(sen);
        }
        return b.toString();
    }

    /** Hai đoạn có cùng nội dung? (sapo của báo thường được lặp lại ở đầu bài) */
    static boolean same(String a, String b) {
        String x = Catalog.normal(a), y = Catalog.normal(b);
        if (x.isEmpty() || y.isEmpty()) return false;
        int n = Math.min(60, Math.min(x.length(), y.length()));
        return x.startsWith(y.substring(0, n)) || y.startsWith(x.substring(0, n)) || x.contains(y) || y.contains(x);
    }

    /** Chi tiết của một tin: một đến hai đoạn (đoạn mở đầu của báo và đoạn đầu bài). */
    static String detail(Feed.Story s, List<String> paragraphs) {
        String lead = cleanSummary(s.title, s.summary);
        List<String> parts = new ArrayList<>();
        int total = 0;
        if (lead.length() >= 40) { parts.add(lead); total += lead.length(); }
        if (paragraphs != null) for (String p : paragraphs) {
            if (parts.size() >= 2 || total >= 650) break;
            String t = cleanSummary(s.title, p.replaceAll("\\s+", " ").trim());
            if (t.length() < 50 || same(t, s.title)) continue;
            boolean dup = false;
            for (String q : parts) if (same(t, q)) dup = true;
            if (dup) continue;
            parts.add(t);
            total += t.length();
        }
        if (parts.isEmpty() && !lead.isEmpty()) parts.add(lead);
        StringBuilder b = new StringBuilder();
        for (String p : parts) {
            String q = p.matches(".*[.!?…\"”]$") ? p : p + ".";
            if (b.length() > 0 && b.length() + q.length() > MAX_DETAIL) { if (b.length() < 300) b.append(' ').append(cap(q, MAX_DETAIL - b.length() - 1)); break; }
            b.append(b.length() == 0 ? "" : " ").append(q);
        }
        return cap(b.toString(), MAX_DETAIL);
    }

    private static final Map<String, String> DETAILS = Collections.synchronizedMap(new HashMap<String, String>());

    private static void details(List<Bulletin> list, AtomicBoolean stop) {
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Future<?>> tasks = new ArrayList<>();
            for (Bulletin b : list) for (Feed.Story s : b.stories) tasks.add(pool.submit(() -> {
                if (stop.get()) return;
                List<String> ps = null;
                try { ps = Extract.load(s.url).paragraphs; } catch (Exception ignored) { }
                DETAILS.put(s.url, detail(s, ps));
            }));
            for (Future<?> f : tasks) { try { f.get(60, TimeUnit.SECONDS); } catch (Exception ignored) { } }
        } finally { pool.shutdownNow(); }
    }

    private static void script(Bulletin b, Plan plan) {
        Calendar c = Calendar.getInstance(ZONE);
        c.setTimeInMillis(plan.now);
        String[] days = {"Chủ nhật", "thứ Hai", "thứ Ba", "thứ Tư", "thứ Năm", "thứ Sáu", "thứ Bảy"};
        String date = days[c.get(Calendar.DAY_OF_WEEK) - 1] + ", ngày " + c.get(Calendar.DAY_OF_MONTH) + " tháng " + (c.get(Calendar.MONTH) + 1)
                + " năm " + c.get(Calendar.YEAR);
        String name = plan.name == null ? "" : plan.name.trim();
        Slot part = b.slot != null ? b.slot : partOfDay(plan.now);
        String weather = weatherOf(plan);
        b.scripts.add(part.hello + (name.isEmpty() ? "" : " " + name) + ". Hôm nay là " + date + ". Mời bạn nghe " + b.title
                + ", gồm " + b.count() + " tin, cập nhật lúc " + c.get(Calendar.HOUR_OF_DAY) + " giờ " + c.get(Calendar.MINUTE) + " phút."
                + (weather.isEmpty() ? "" : " " + weather));
        for (int i = 0; i < b.count(); i++) {
            Feed.Story s = b.stories.get(i);
            String head = s.title.trim();
            if (!head.matches(".*[.!?…\"”]$")) head += ".";
            String d = DETAILS.containsKey(s.url) ? DETAILS.get(s.url) : detail(s, null);
            b.scripts.add(d.isEmpty() ? head : head + " " + d);
        }
        StringBuilder end = new StringBuilder("Bạn vừa nghe " + b.title + ".");
        if (b.slot != null) {
            Slot n = after(b.slot);
            end.append(b.slot == Slot.NIGHT ? " Hẹn gặp lại bạn trong " + lower(n.title) + " lúc " + n.spoken() + " sáng mai."
                    : " Mời bạn đón nghe " + lower(n.title) + " lúc " + n.spoken() + ".");
        }
        end.append(" Cảm ơn bạn đã lắng nghe.");
        Interest in = interest(b.key);
        if (in != null) end.append(' ').append(in.wish);
        end.append(' ').append(part.wish);
        b.scripts.add(end.toString());
    }

    static boolean hasForeign(Bulletin b) {
        for (int i = 0; i < b.scripts.size(); i++) if (b.english(i)) return true;
        return false;
    }

    /** Bản tin có tin báo nước ngoài mà chưa có bản dịch (bản tin cũ, hoặc lúc tổng hợp dịch lỗi). */
    static boolean missingTranslation(Bulletin b) {
        for (int i = 0; i < b.scripts.size(); i++) if (b.english(i) && b.viText(i) == null) return true;
        return false;
    }

    /** Dịch các tin tiếng Anh của bản tin sang tiếng Việt; lỗi thì để trống (bản tin đọc bản gốc). */
    static void translate(Bulletin b) {
        b.trans.clear();
        List<String> en = new ArrayList<>();
        for (int i = 0; i < b.scripts.size(); i++) if (b.english(i)) en.add(b.scripts.get(i));
        List<String> vi = null;
        try { if (!en.isEmpty()) vi = Translate.many(en); } catch (Exception ignored) { }
        if (vi == null) return;
        int k = 0;
        for (int i = 0; i < b.scripts.size(); i++) b.trans.add(b.english(i) ? vi.get(k++) : null);
    }

    private static String lower(String s) { return s.isEmpty() ? s : Character.toLowerCase(s.charAt(0)) + s.substring(1); }

    static void voices(Bulletin b, Plan plan) {
        b.voices.clear();
        List<Prefs.Voice> pool = plan.pool;
        if (pool == null || pool.isEmpty()) { for (int i = 0; i < b.count() + 2; i++) b.voices.add(null); return; }
        if (plan.ordered) {
            b.voices.add(pool.get(0));
            for (int i = 0; i < b.count(); i++) b.voices.add(pool.get(i % pool.size()));
            b.voices.add(pool.get(0));
            return;
        }
        Prefs.Voice host = pool.get(0);
        List<Prefs.Voice> rest = new ArrayList<>(pool.subList(1, pool.size()));
        if (rest.isEmpty()) rest.add(host);
        Collections.shuffle(rest, new Random((b.date + b.slot + b.key + b.created).hashCode()));
        b.voices.add(host);
        for (int i = 0; i < b.count(); i++) b.voices.add(rest.get(i % rest.size()));
        b.voices.add(host);
    }

    static List<Prefs.Voice> pool(Prefs prefs) {
        int kind = prefs.dailyPool();
        List<Prefs.Voice> out = new ArrayList<>();
        if (kind == 3) {
            out.addAll(prefs.activeVoices());
            return out;
        }
        List<Online.VoiceInfo> a = Online.voices(Online.AIDANCING), z = Online.voices(Online.ZERO);
        if (kind == 1) { for (Online.VoiceInfo v : z) out.add(voice(v)); return out; }
        String[] hosts = {"4", "19", "0"};
        for (String h : hosts) for (Online.VoiceInfo v : a) if (v.id.equals(h)) { out.add(voice(v)); break; }
        for (Online.VoiceInfo v : a) if (!Arrays.asList(hosts).contains(v.id)) out.add(voice(v));
        if (kind == 2) {
            List<Prefs.Voice> mixed = new ArrayList<>();
            mixed.add(out.get(0));
            int zi = 0;
            for (int i = 1; i < out.size(); i++) {
                mixed.add(out.get(i));
                if (i % 3 == 0 && zi < z.size()) mixed.add(voice(z.get(zi++)));
            }
            while (zi < z.size()) mixed.add(voice(z.get(zi++)));
            return mixed;
        }
        return out;
    }

    private static Prefs.Voice voice(Online.VoiceInfo v) { return new Prefs.Voice(v.service, v.id, v.name, true); }

    // ------------------------------------------------------------------ chạy trên máy (cần Context)

    private static final Object BUILD = new Object();
    private static Handler main;
    private static volatile Runnable listener;
    static volatile String status = "";
    static volatile int version;

    static void listen(Runnable r) { listener = r; }
    static void changed(String message) {
        if (message != null) status = message;
        DailyService.progress(message);
        Runnable r = listener;
        if (r == null) return;
        synchronized (Daily.class) { if (main == null) main = new Handler(Looper.getMainLooper()); }
        main.post(r);
    }

    static Set<Slot> enabledSlots(Prefs prefs) {
        Set<Slot> out = new HashSet<>();
        for (String s : prefs.dailySlots()) { try { out.add(Slot.valueOf(s)); } catch (IllegalArgumentException ignored) { } }
        return out;
    }

    static List<String> keys(Prefs prefs) {
        List<String> keys = new ArrayList<>();
        keys.add(ALL);
        for (Interest i : Interest.values()) if (prefs.dailyInterests().contains(i.name())) keys.add(i.name());
        return keys;
    }

    private static Plan plan(Context c, Prefs prefs, long now, AtomicBoolean stop) {
        Plan plan = new Plan();
        plan.date = today(now); plan.now = now; plan.count = prefs.dailyCount();
        plan.name = prefs.briefName();
        plan.pool = pool(prefs);
        plan.stop = stop;
        plan.context = c.getApplicationContext();
        plan.includeWeather = prefs.weather();
        Online.init(c);
        Translate.init(c);
        for (Bulletin b : list(c, plan.date)) plan.used.addAll(b.stories);
        for (Bulletin b : list(c, today(now - 24 * 3600_000L))) if (b.slot == Slot.NIGHT || b.slot == Slot.EVENING || b.slot == null) plan.used.addAll(b.stories);
        return plan;
    }

    /** Tổng hợp các bản tin còn thiếu của một khung giờ hôm nay. Trả về số bản tin vừa tạo, -1 nếu không tải được tin. */
    static int build(Context c, Slot slot, AtomicBoolean stop, boolean notify) {
        return build(c, slot, stop, notify, false);
    }

    private static int build(Context c, Slot slot, AtomicBoolean stop, boolean notify, boolean scheduled) {
        if (!ReaderAccess.enabled(c)) return 0;
        synchronized (BUILD) {
            Prefs prefs = new Prefs(c);
            if (stop.get() || !ReaderAccess.enabled(c) || (scheduled && !prefs.dailyAuto())) return 0;
            long now = System.currentTimeMillis();
            cleanup(c, now);
            Plan plan = plan(c, prefs, now, stop);
            plan.slot = slot;
            List<Prefs.Voice> chosen = prefs.slotVoices(slot.name());
            if (!chosen.isEmpty()) { plan.pool = chosen; plan.ordered = true; }
            Set<String> have = new HashSet<>();
            for (Bulletin b : list(c, plan.date)) if (b.slot == slot) have.add(b.key);
            for (String k : keys(prefs)) if (!have.contains(k)) plan.keys.add(k);
            if (plan.keys.isEmpty()) return 0;
            log(c, "Bắt đầu tổng hợp " + slot.title + " (lên sóng " + slot.clock() + ")");
            changed("Đang tổng hợp " + slot.title + "…");
            List<Bulletin> made = compose(plan, m -> changed(slot.title + ": " + m));
            if (stop.get() || !ReaderAccess.enabled(c) || (scheduled && !prefs.dailyAuto())) { changed(""); return 0; }
            int saved = 0;
            for (Bulletin b : made) { try { save(c, b, slot.name() + "-" + b.key); saved++; } catch (Exception ignored) { } }
            if (saved == 0) { log(c, "Chưa tải được tin cho " + slot.title); changed("Chưa tải được tin cho " + slot.title + ". Sẽ thử lại khi có mạng."); return have.isEmpty() ? -1 : 0; }
            version++;
            log(c, "Xong " + slot.title + ": " + saved + " bản tin");
            changed("Đã tổng hợp " + slot.title + ".");
            if (notify && !stop.get() && (!scheduled || prefs.dailyAuto()) && prefs.dailyNotify()) notifyReady(c, 60 + slot.ordinal(), slot.title, made, slot.name());
            return saved;
        }
    }

    /** Tổng hợp một bản tin tự tạo. stamp: "HHmm" khi theo giờ hẹn, null khi người dùng bấm. Trả bản tin hoặc null. */
    static Bulletin buildCustom(Context c, Custom custom, String stamp, AtomicBoolean stop, boolean notify) {
        if (!ReaderAccess.enabled(c)) return null;
        synchronized (BUILD) {
            Prefs prefs = new Prefs(c);
            long now = System.currentTimeMillis();
            cleanup(c, now);
            Plan plan = plan(c, prefs, now, stop);
            plan.slot = null;
            plan.keys.add(custom.key());
            plan.customs.put(custom.key(), custom);
            changed("Đang tổng hợp " + custom.name + "…");
            List<Bulletin> made = compose(plan, m -> changed(custom.name + ": " + m));
            if (made.isEmpty()) { changed("Chưa tải được tin cho " + custom.name + "."); return null; }
            Bulletin b = made.get(0);
            // bản mới thay bản cũ của cùng bản tin
            for (Bulletin old : list(c, plan.date)) if (old.key.equals(b.key) && old.file != null) //noinspection ResultOfMethodCallIgnored
                old.file.delete();
            try { save(c, b, "my-" + custom.id + "-" + (stamp == null ? "bam" : stamp)); } catch (Exception e) { return null; }
            version++;
            changed("Đã tổng hợp " + custom.name + ".");
            if (notify && prefs.dailyNotify()) notifyReady(c, 70 + Math.abs(custom.id.hashCode() % 1000), custom.name, made, "my:" + custom.id);
            return b;
        }
    }

    private static String dueStamp(Custom cu, long now) {
        String latest = null;
        for (String hm : cu.times) {
            int[] x = parseTime(hm);
            if (x == null) continue;
            long t = timeOn(now, x[0], x[1]);
            if (now >= t - LEAD_MINUTES * 60_000L && now - t < CATCH_UP)
                latest = String.format(Locale.ROOT, "%02d%02d", x[0], x[1]);
        }
        return latest;
    }

    /** Các bản tin tự tạo đến giờ hẹn mà chưa tổng hợp (trong vòng 3 giờ). */
    private static void buildDueCustoms(Context c, AtomicBoolean stop) {
        Prefs prefs = new Prefs(c);
        long now = System.currentTimeMillis();
        String date = today(now);
        for (Custom cu : customs(prefs)) {
            String latestStamp = dueStamp(cu, now);
            if (latestStamp == null || stop.get()) continue;
            if (new File(dayDir(c, date), "my-" + cu.id + "-" + latestStamp + ".json").isFile()) continue;
            buildCustom(c, cu, latestStamp, stop, true);
        }
    }

    // ------------------------------------------------------------------ bản tin đặc biệt "Tuần qua có gì"

    /** Đúng tối Chủ nhật (từ 19 giờ 50 đến 23 giờ) mà chưa có bản tin tuần. */
    static boolean weekMissing(Context c, long now) {
        return weekDue(new Prefs(c), now) && !new File(dayDir(c, today(now)), WEEK + ".json").isFile();
    }

    private static boolean weekDue(Prefs prefs, long now) {
        if (!prefs.weekOn()) return false;
        Calendar k = Calendar.getInstance(ZONE);
        k.setTimeInMillis(now);
        if (k.get(Calendar.DAY_OF_WEEK) != Calendar.SUNDAY) return false;
        long at = timeOn(now, WEEK_HOUR, 0);
        return now >= at - LEAD_MINUTES * 60_000L && now <= at + CATCH_UP;
    }

    // Dùng chung báo thức và việc thử lại. Tuần và giờ tự đặt độc lập với bốn khung giờ trong ngày.
    static boolean scheduledWork(Prefs prefs, long now) {
        if ((prefs.dailyAuto() && !enabledSlots(prefs).isEmpty()) || weekDue(prefs, now)) return true;
        for (Custom custom : customs(prefs)) if (dueStamp(custom, now) != null) return true;
        return false;
    }

    /** Khung giờ đang tới hạn (5 phút trước giờ lên sóng đến 3 giờ sau) mà còn thiếu bản tin. */
    static boolean slotMissing(Context c, long now) {
        Prefs prefs = new Prefs(c);
        if (!prefs.dailyAuto() || !prefs.firstBuilt()) return false;
        Slot s = dueNow(now, enabledSlots(prefs));
        if (s == null) return false;
        Set<String> have = new HashSet<>();
        for (Bulletin b : list(c, today(now))) if (b.slot == s) have.add(b.key);
        for (String k : keys(prefs)) if (!have.contains(k)) return true;
        return false;
    }

    /** Bản tin tuần của tuần này (Chủ nhật gần nhất), null nếu chưa có. */
    static Bulletin latestWeek(Context c) {
        long now = System.currentTimeMillis();
        for (int d = 0; d < 7; d++) for (Bulletin b : list(c, today(now - d * 24 * 3600_000L))) if (WEEK.equals(b.key)) return b;
        return null;
    }

    private static final class Pick {
        Feed.Story story;
        double score;
        final List<Set<String>> pairs = new ArrayList<>();
        final Set<String> sources = new HashSet<>();
        boolean like(Set<String> p) { for (Set<String> q : pairs) if (Hot.similar(p, q)) return true; return false; }
    }

    private static Feed.Story timed(Feed.Story s, long time) {
        return s.time > 0 ? s : new Feed.Story(s.title, s.url, s.summary, time, s.source, s.english);
    }

    /**
     * Chọn các tin nổi bật nhất của 7 ngày qua: tin nóng đã ghi lại (nhiều báo cùng đưa) được ưu tiên,
     * rồi các sự việc xuất hiện nhiều lần trong các bản tin của tuần, cuối cùng là tin đang được nhiều báo đưa.
     * Không cần Context, kiểm tra được trên máy tính.
     */
    static Bulletin composeWeek(Plan plan, List<Hot.Entry> hot, List<Bulletin> past, Map<String, List<Feed.Story>> current, Progress progress) {
        long from = plan.now - 7 * 24 * 3600_000L;
        List<Pick> picks = new ArrayList<>();
        for (Hot.Entry e : hot) {
            if (e.seen < from) continue;
            Pick p = find(picks, e.story);
            if (p == null) { p = add(picks, timed(e.story, e.seen)); }
            p.score += 3 + 2 * e.sources + (e.sent ? 1 : 0);
            p.sources.add(e.story.source);
        }
        for (Bulletin b : past) {
            if (b.created < from || WEEK.equals(b.key)) continue;
            for (Feed.Story s : b.stories) {
                if (s.english || s.title.length() < 15) continue;
                Pick p = find(picks, s);
                if (p == null) { p = add(picks, timed(s, b.created)); p.score += 0.5; }
                else { p.score += 1; p.pairs.add(Seen.pairs(s.title)); }
                p.sources.add(s.source);
            }
        }
        if (current != null) for (Hot.Cluster cl : Hot.clusters(current, plan.now, 48 * 3600_000L)) {
            if (cl.sources.size() < 2) continue;
            Feed.Story lead = cl.lead();
            Pick p = find(picks, lead);
            if (p == null) p = add(picks, lead);
            p.score += cl.sources.size();
            p.sources.addAll(cl.sources);
        }
        for (Pick p : picks) p.score += 0.5 * Math.max(0, p.sources.size() - 1);
        Collections.sort(picks, (a, b) -> Double.compare(b.score, a.score));
        Seen seen = new Seen();
        List<Feed.Story> chosen = new ArrayList<>();
        for (Pick p : picks) {
            if (chosen.size() >= WEEK_COUNT) break;
            if (p.score < 1 || seen.has(p.story)) continue;
            seen.add(p.story);
            chosen.add(p.story);
        }
        if (chosen.isEmpty()) return null;
        Collections.sort(chosen, (a, b) -> Long.compare(a.time, b.time));
        Bulletin b = new Bulletin();
        b.key = WEEK; b.date = plan.date; b.slot = null; b.created = plan.now;
        b.title = "Bản tin đặc biệt " + WEEK_TITLE;
        b.label = WEEK_TITLE;
        b.theme = Sfx.Theme.WEEK.name();
        b.stories.addAll(chosen);
        List<Bulletin> one = new ArrayList<>();
        one.add(b);
        if (progress != null) progress.on("Đang lấy nội dung chi tiết các tin…");
        details(one, plan.stop);
        scriptWeek(b, plan);
        voices(b, plan);
        return b;
    }

    private static Pick find(List<Pick> picks, Feed.Story s) {
        Set<String> p = Seen.pairs(s.title);
        String id = identity(s.url);
        for (Pick x : picks) if (identity(x.story.url).equals(id) || x.like(p)) return x;
        return null;
    }

    private static Pick add(List<Pick> picks, Feed.Story s) {
        Pick p = new Pick();
        p.story = s;
        p.pairs.add(Seen.pairs(s.title));
        picks.add(p);
        return p;
    }

    static String dayName(long time) {
        Calendar c = Calendar.getInstance(ZONE);
        c.setTimeInMillis(time);
        String[] days = {"Chủ nhật", "Thứ Hai", "Thứ Ba", "Thứ Tư", "Thứ Năm", "Thứ Sáu", "Thứ Bảy"};
        return days[c.get(Calendar.DAY_OF_WEEK) - 1] + ", ngày " + c.get(Calendar.DAY_OF_MONTH) + " tháng " + (c.get(Calendar.MONTH) + 1);
    }

    private static void scriptWeek(Bulletin b, Plan plan) {
        String name = plan.name == null ? "" : plan.name.trim();
        long monday = plan.now - 6 * 24 * 3600_000L;
        String weather = weatherOf(plan);
        b.scripts.add("Chào buổi tối" + (name.isEmpty() ? "" : " " + name) + ". Hôm nay là " + lower(dayName(plan.now)) + ". Mời bạn nghe bản tin đặc biệt "
                + WEEK_TITLE + ", điểm lại " + b.count() + " tin tức nổi bật nhất trong tuần, từ " + lower(dayName(monday)) + " đến hôm nay."
                + (weather.isEmpty() ? "" : " " + weather));
        String lastDay = "";
        for (Feed.Story s : b.stories) {
            String day = dayName(s.time);
            String head = s.title.trim();
            if (!head.matches(".*[.!?…\"”]$")) head += ".";
            String d = DETAILS.containsKey(s.url) ? DETAILS.get(s.url) : detail(s, null);
            String prefix = day.equals(lastDay) ? "" : day + ". ";
            lastDay = day;
            b.scripts.add(prefix + (d.isEmpty() ? head : head + " " + d));
        }
        b.scripts.add("Bạn vừa nghe bản tin đặc biệt " + WEEK_TITLE + ". Hẹn gặp lại bạn lúc 20 giờ tối Chủ nhật tuần sau. "
                + "Cảm ơn bạn đã lắng nghe. Chúc bạn một tuần mới thật nhiều sức khỏe, niềm vui và thành công.");
    }

    /** Tổng hợp bản tin tuần (tự động tối Chủ nhật hoặc khi người dùng bấm). */
    static Bulletin buildWeek(Context c, AtomicBoolean stop, boolean notify) {
        if (!ReaderAccess.enabled(c)) return null;
        synchronized (BUILD) {
            Prefs prefs = new Prefs(c);
            long now = System.currentTimeMillis();
            cleanup(c, now);
            Plan plan = plan(c, prefs, now, stop);
            List<Bulletin> past = new ArrayList<>();
            for (int d = 0; d < 8; d++) { String day = today(now - d * 24 * 3600_000L); past.addAll(list(c, day)); past.addAll(archived(c, day)); }
            List<Hot.Entry> hot = Hot.log(Hot.logFile(c));
            changed("Đang tổng hợp bản tin " + WEEK_TITLE + "…");
            Map<String, List<Feed.Story>> current = hot.size() >= WEEK_COUNT ? null : Hot.load(stop);
            Bulletin b = composeWeek(plan, hot, past, current, m -> changed(WEEK_TITLE + ": " + m));
            if (b == null) { changed("Chưa tải được tin cho bản tin " + WEEK_TITLE + "."); return null; }
            try { save(c, b, WEEK); } catch (Exception e) { return null; }
            version++;
            changed("Đã tổng hợp bản tin " + WEEK_TITLE + ".");
            if (notify && prefs.dailyNotify()) {
                List<Bulletin> made = new ArrayList<>();
                made.add(b);
                notifyReady(c, 69, "bản tin đặc biệt " + WEEK_TITLE, made, WEEK);
            }
            return b;
        }
    }

    /** Việc nền: tổng hợp khung giờ và bản tin tự tạo đến hạn, rồi tạo sẵn giọng đọc. Trả false nếu cần thử lại sau. */
    static boolean work(Context c, AtomicBoolean stop) {
        if (!ReaderAccess.enabled(c)) return true;
        Prefs prefs = new Prefs(c);
        migrate(prefs);
        if (!scheduledWork(prefs, System.currentTimeMillis())) return true;
        boolean ok = true;
        for (int round = 0; round < 8 && !stop.get(); round++) {
            long now = System.currentTimeMillis();
            if (prefs.dailyAuto()) {
                // Lần đầu sau khi bật: tổng hợp một lần bản tin của khung giờ vừa qua. Sau đó chỉ tổng hợp khi tới giờ.
                Slot s = prefs.firstBuilt() ? dueNow(now, enabledSlots(prefs)) : due(now, enabledSlots(prefs));
                if (s != null) {
                    int made = build(c, s, stop, prefs.firstBuilt(), true);
                    if (prefs.dailyAuto() && !stop.get()) {
                        if (made < 0) ok = false; else prefs.firstBuilt(true);
                    }
                } else if (!prefs.firstBuilt() && due(now, enabledSlots(prefs)) == null) prefs.firstBuilt(true);
            }
            if (weekMissing(c, now) && buildWeek(c, stop, true) == null) ok = false;
            buildDueCustoms(c, stop);
            if (!prefs.dailyPrepare() || !prefs.dailyOnline() || !scheduledWork(prefs, now)) break;
            int did = prepare(c, stop, false);
            if (did < 0) { ok = false; break; }
            if (did == 0) break;
        }
        schedule(c);
        shortcuts(c);
        return ok || stop.get();
    }

    // ------------------------------------------------------------------ bản tin chưa nghe (lối tắt ở biểu tượng ứng dụng)

    static final String ACTION_UNHEARD = "vn.docbao.UNHEARD";

    /** Mã của một bản tin đã lưu: ngày/tên tệp. */
    static String heardId(Bulletin b) { return b.file == null ? b.date + "/" + b.key : b.date + "/" + b.file.getName(); }

    /** Đánh dấu đã nghe (khi bắt đầu phát bản tin), rồi cập nhật lối tắt. */
    static void heard(Context c, Bulletin b) {
        Prefs prefs = new Prefs(c);
        Set<String> s = new HashSet<>(prefs.heard());
        String keep = today(System.currentTimeMillis() - 3 * 24 * 3600_000L);
        for (java.util.Iterator<String> it = s.iterator(); it.hasNext(); ) if (it.next().compareTo(keep) < 0) it.remove();
        s.add(heardId(b));
        prefs.heard(s);
        shortcuts(c);
    }

    /** Bản tin còn giữ (2 ngày) mà người dùng chưa bấm nghe lần nào, mới nhất trước. */
    static List<Bulletin> unheard(Context c) {
        Set<String> heard = new Prefs(c).heard();
        List<Bulletin> out = new ArrayList<>();
        for (Bulletin b : recent(c, System.currentTimeMillis())) if (b.count() > 0 && !heard.contains(heardId(b))) out.add(b);
        return out;
    }

    /** Lối tắt khi nhấn giữ biểu tượng Đọc Báo: "Bản tin chưa nghe" (kèm số bản tin). */
    static void shortcuts(Context c) {
        // PluginProxyActivity là thành phần nội bộ (exported=false) nên không đăng ký lối tắt launcher trực tiếp.
        if (true) return;
        try {
            android.content.pm.ShortcutManager sm = c.getSystemService(android.content.pm.ShortcutManager.class);
            if (sm == null) return;
            int n = unheard(c).size();
            String label = n == 0 ? "Bản tin chưa nghe" : n + " bản tin chưa nghe";
            Intent open = DocBaoHost.activityIntent(c, DocBaoActivity.class).setAction(ACTION_UNHEARD)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            android.content.pm.ShortcutInfo info = new android.content.pm.ShortcutInfo.Builder(c, "unheard")
                    .setShortLabel(label)
                    .setLongLabel(n == 0 ? "Bản tin chưa nghe (đã nghe hết)" : "Nghe " + n + " bản tin chưa nghe")
                    .setIcon(android.graphics.drawable.Icon.createWithResource("android", android.R.drawable.ic_media_play))
                    .setIntent(open)
                    .build();
            List<android.content.pm.ShortcutInfo> list = new ArrayList<>();
            list.add(info);
            sm.setDynamicShortcuts(list);
        } catch (RuntimeException ignored) { }
    }

    private static final Object PREPARE = new Object();
    static volatile String priority = "";

    static int prepare(Context c, AtomicBoolean stop, boolean manual) {
        if (!ReaderAccess.enabled(c)) return 0;
        synchronized (PREPARE) {
            int made = 0, fails = 0;
            pass:
            while (!stop.get() && ReaderAccess.enabled(c)) {
                String first = priority;
                String date = today(System.currentTimeMillis());
                Prefs prefs = new Prefs(c);
                if (!prefs.dailyOnline() || !prefs.dailyPrepare()) return made;
                List<Bulletin> list = list(c, date);
                if (!manual && !prefs.dailyAuto()) list.removeIf(b -> b.slot != null);
                if (list.isEmpty()) return made;
                Collections.sort(list, (a, b) -> {
                    boolean pa = a.file != null && a.file.getName().equals(first), pb = b.file != null && b.file.getName().equals(first);
                    if (pa != pb) return pa ? -1 : 1;
                    if ((a.slot == null) != (b.slot == null)) return a.slot == null ? -1 : 1;   // bản tin tự tạo vừa hẹn giờ
                    if (a.slot == null) return Long.compare(b.created, a.created);
                    return a.slot != b.slot ? b.slot.compareTo(a.slot) : Integer.compare(order(a.key), order(b.key));
                });
                File audio = audioDir(c, date);
                if (!audio.isDirectory() && !audio.mkdirs()) return -1;
                int total = 0, have = 0;
                for (Bulletin b : list) b.useChosenVoices(prefs);
                for (Bulletin b : list) { int[] r = b.ready(audio); have += r[0]; total += r[1]; }
                for (Bulletin b : list) {
                    for (int i = 0; i < b.scripts.size(); i++) {
                        if (!b.needsAudio(i)) continue;
                        for (String piece : pieces(b.viText(i))) {
                            if (stop.get() || !prefs.dailyPrepare() || (!manual && b.slot != null && !prefs.dailyAuto())) return made;
                            Prefs.Voice v = b.voices.get(i);
                            if (new File(audio, audioName(v, piece)).isFile()) continue;
                            changed("Đang tạo sẵn giọng đọc " + (have + 1) + "/" + total + ": " + b.title);
                            Prefs.Voice used = synth(c, audio, v, piece, stop);
                            if (used == null && i > 0 && i <= b.count() && !stop.get()) {
                                for (Prefs.Voice alt : alternatives(v)) {
                                    if (stop.get() || !prefs.dailyPrepare() || (!manual && b.slot != null && !prefs.dailyAuto())) return made;
                                    // đổi giọng cả tin: các đoạn khác của tin cũng đọc bằng giọng mới
                                    used = synth(c, audio, alt, piece, stop);
                                    if (used != null) { b.voices.set(i, used); try { resave(c, b); } catch (Exception ignored) { } continue pass; }
                                }
                            }
                            if (used == null) {
                                if (stop.get()) return made;
                                if (++fails >= 4) { changed("Trang giọng online đang lỗi, sẽ thử lại sau."); return -1; }
                                continue;
                            }
                            fails = 0; made++; have++;
                            if (!first.equals(priority)) continue pass;
                        }
                    }
                }
                if (total > 0) changed(have >= total ? "Đã tạo sẵn giọng đọc cho mọi bản tin hôm nay." : "Đã tạo sẵn " + have + "/" + total + " đoạn giọng đọc.");
                break;
            }
            return made;
        }
    }

    private static List<Prefs.Voice> alternatives(Prefs.Voice v) {
        List<Prefs.Voice> out = new ArrayList<>();
        // A failed voice is not consent to send this text to a different provider.
        if (!Online.ZERO.equals(v.service) && !Online.AIDANCING.equals(v.service)) return out;
        List<Online.VoiceInfo> l = new ArrayList<>(Online.voices(v.service));
        l.removeIf(candidate -> candidate.id.equals(v.id));
        Collections.shuffle(l);
        for (int i = 0; i < 2 && i < l.size(); i++) out.add(voice(l.get(i)));
        return out;
    }

    /** Tạo một đoạn giọng đọc, nén MP3 (24 kHz, 40 kbps, một kênh). */
    static Prefs.Voice synth(Context c, File audio, Prefs.Voice v, String text, AtomicBoolean stop) {
        File target = new File(audio, audioName(v, text));
        if (target.isFile()) return v;
        File raw = new File(audio, target.getName() + ".pcm"), part = new File(audio, target.getName() + ".part");
        try {
            if (stop.get() || !ReaderAccess.enabled(c) || !new Prefs(c).dailyOnline()) return null;
            Online.init(c);
            File wav = Online.speak(c.getCacheDir(), v.service, v.id, text, new Online.Call());
            byte[] pcm = WavAudio.normalize(Files.readAllBytes(wav.toPath()));
            try (OutputStream o = new FileOutputStream(raw)) { o.write(pcm); }
            Mp3Audio.encode(raw, part, 24000, 40);
            if (part.length() < 200 || !part.renameTo(target)) return null;
            //noinspection ResultOfMethodCallIgnored
            wav.delete();
            return v;
        } catch (Exception e) {
            return null;
        } finally {
            //noinspection ResultOfMethodCallIgnored
            raw.delete();
            //noinspection ResultOfMethodCallIgnored
            part.delete();
        }
    }

    // ------------------------------------------------------------------ xuất bản tin thành một tệp MP3

    /** Hiệu ứng của bộ có sẵn, nén MP3 (để ghép vào tệp bản tin). */
    private static File sfxMp3(Context c, Sfx.Theme t, Sfx.Kind k) throws IOException {
        File dir = new File(root(c), "sfx");
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("Không tạo được thư mục hiệu ứng.");
        int vol = new Prefs(c).sfxVolume();
        File out = new File(dir, t.name() + "-" + k.name() + "-" + vol + ".mp3");
        if (out.isFile() && out.length() > 200) return out;
        File raw = new File(dir, out.getName() + ".pcm");
        try {
            byte[] pcm = Sfx.pcm24(t, k);
            if (vol != 100) for (int i = 0; i + 1 < pcm.length; i += 2) {
                int v = (short) ((pcm[i] & 0xff) | (pcm[i + 1] << 8)) * vol / 100;
                pcm[i] = (byte) v; pcm[i + 1] = (byte) (v >> 8);
            }
            try (OutputStream o = new FileOutputStream(raw)) { o.write(pcm); }
            Mp3Audio.encode(raw, out, 24000, 40);
        } finally { //noinspection ResultOfMethodCallIgnored
            raw.delete(); }
        return out;
    }

    /** Bộ hiệu ứng dùng khi xuất tệp (âm thanh trên máy thì dùng bộ có sẵn tương ứng). */
    static Sfx.Theme exportTheme(Bulletin b, String ref) {
        if (ref != null && ref.startsWith("theme:")) return Sfx.Theme.of(ref.substring(6));
        return b.themeOf();
    }

    interface Speaker { File english(String text) throws Exception; }

    /**
     * Ghép bản tin thành một tệp MP3: nhạc mở đầu, lời chào, các tin (có tiếng chuyển tin), lời kết, nhạc kết.
     * Đoạn nào chưa có giọng đọc sẵn thì tạo ngay. Tin tiếng Anh đọc bằng giọng hệ thống (speaker).
     */
    static File export(Context c, Bulletin b, Prefs prefs, Speaker speaker, Progress progress, AtomicBoolean stop) throws Exception {
        File audio = audioDir(c, b.date);
        if (!audio.isDirectory() && !audio.mkdirs()) throw new IOException("Không tạo được thư mục âm thanh.");
        List<File> parts = new ArrayList<>();
        if (prefs.dailyOnline()) b.useChosenVoices(prefs);
        int total = b.scripts.size(), done = 0;
        if (prefs.effectiveReadMode() != Prefs.READ_ORIGINAL && missingTranslation(b)) {
            progress.on("Đang dịch các tin báo nước ngoài…");
            translate(b);
            try { resave(c, b); } catch (Exception ignored) { }
        }
        if (prefs.briefMusic()) parts.add(sfxMp3(c, exportTheme(b, b.intro), Sfx.Kind.INTRO));
        for (int i = 0; i < b.scripts.size(); i++) {
            if (stop.get() || Thread.currentThread().isInterrupted()) throw new java.io.InterruptedIOException();
            progress.on("Đang chuẩn bị đoạn " + (++done) + "/" + total + "…");
            boolean last = i == b.scripts.size() - 1;
            if ((i > 1 || last) && prefs.briefTransition()) parts.add(sfxMp3(c, exportTheme(b, b.chime), Sfx.Kind.CHIME));
            String text = b.scripts.get(i);
            if (i == 0 && !prefs.briefGreeting()) text = b.title + ".";
            if (last && !prefs.briefEnding()) text = "Hết bản tin.";
            Prefs.Voice v = prefs.dailyOnline() && i < b.voices.size() ? b.voices.get(i) : null;
            String tr = b.english(i) ? b.viText(i) : null;
            int mode = tr == null ? Prefs.READ_ORIGINAL : prefs.effectiveReadMode();
            if (mode == Prefs.READ_BOTH) {
                // Song ngữ chồng tiếng: giọng gốc chạy trước, sau khoảng cách đã chọn giọng dịch đọc cùng lúc đè lên.
                List<File> a = new ArrayList<>(), t = new ArrayList<>();
                for (String piece : pieces(text)) addPiece(c, audio, a, piece, null, speaker, stop);
                for (String piece : pieces(tr)) addPiece(c, audio, t, piece, v, speaker, stop);
                parts.add(overlay(audio, a, t, prefs.trGap() * 1000, prefs.volOriginal() / 100f, prefs.volTranslated() / 100f));
                continue;
            }
            if (mode != Prefs.READ_TRANSLATED) for (String piece : pieces(text)) addPiece(c, audio, parts, piece, b.english(i) ? null : v, speaker, stop);
            if (tr != null && mode != Prefs.READ_ORIGINAL) for (String piece : pieces(tr)) addPiece(c, audio, parts, piece, v, speaker, stop);
        }
        if (prefs.briefEnding()) parts.add(sfxMp3(c, exportTheme(b, b.outro), Sfx.Kind.OUTRO));
        File dir = new File(c.getCacheDir(), "share");
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("Không tạo được thư mục chia sẻ.");
        File[] old = dir.listFiles();
        if (old != null) for (File f : old) //noinspection ResultOfMethodCallIgnored
            f.delete();
        File out = new File(dir, fileName(b) + ".mp3");
        progress.on("Đang ghép tệp MP3…");
        try (OutputStream o = new FileOutputStream(out)) {
            byte[] buf = new byte[32768];
            for (File f : parts) {
                try (InputStream in = new FileInputStream(f)) { int n; while ((n = in.read(buf)) > 0) o.write(buf, 0, n); }
            }
        }
        return out;
    }

    /** Thêm một đoạn lời vào tệp xuất: giọng online (tạo ngay nếu chưa có) hoặc giọng hệ thống (voice null). */
    private static void addPiece(Context c, File audio, List<File> parts, String piece, Prefs.Voice v, Speaker speaker, AtomicBoolean stop) throws Exception {
        if (v == null) {
            File mp3 = new File(audio, Online.digest("system|" + piece) + ".mp3");
            if (!mp3.isFile()) {
                File wav = speaker.english(piece);
                File raw = new File(audio, mp3.getName() + ".pcm");
                try {
                    try (OutputStream o = new FileOutputStream(raw)) { o.write(WavAudio.normalize(Files.readAllBytes(wav.toPath()))); }
                    Mp3Audio.encode(raw, mp3, 24000, 40);
                } finally { //noinspection ResultOfMethodCallIgnored
                    raw.delete(); //noinspection ResultOfMethodCallIgnored
                    wav.delete(); }
            }
            parts.add(mp3);
            return;
        }
        File f = new File(audio, audioName(v, piece));
        if (!f.isFile()) {
            Prefs.Voice used = synth(c, audio, v, piece, stop);
            if (used == null) for (Prefs.Voice alt : alternatives(v)) { used = synth(c, audio, alt, piece, stop); if (used != null) break; }
            if (used == null) throw new IOException("Trang giọng online đang lỗi, chưa tạo được giọng đọc. Hãy thử lại sau.");
            f = new File(audio, audioName(used, piece));
        }
        parts.add(f);
    }

    /** Tệp MP3 đọc chồng tiếng của một tin (nhớ lại theo các đoạn, khoảng cách và âm lượng). */
    static File overlay(File audio, List<File> original, List<File> translated, int gapMs, float va, float vt) throws IOException {
        StringBuilder key = new StringBuilder("chong|" + gapMs + "|" + va + "|" + vt);
        for (File f : original) key.append("|a").append(f.getName());
        for (File f : translated) key.append("|b").append(f.getName());
        File mp3 = new File(audio, Online.digest(key.toString()) + "-chong.mp3");
        if (mp3.isFile() && mp3.length() > 200) return mp3;
        File tmp = new File(audio, mp3.getName() + ".tam");
        Mix.overlayMp3(original, translated, gapMs, va, vt, tmp);
        if (!tmp.renameTo(mp3)) throw new IOException("Không lưu được tệp đọc chồng tiếng.");
        return mp3;
    }

    static String fileName(Bulletin b) {
        String base = b.title + " " + b.date + " " + clockOf(b.created).replace(':', 'h');
        return base.replaceAll("[\\\\/:*?\"<>|]", " ").replaceAll("\\s+", " ").trim();
    }

    // ------------------------------------------------------------------ hẹn giờ, việc nền, thông báo

    /** Giờ báo thức tổng hợp kế tiếp (để hiện cho người dùng). */
    static volatile long nextAlarm;

    static synchronized void schedule(Context c) {
        Prefs prefs = new Prefs(c);
        migrate(prefs);
        long now = System.currentTimeMillis();
        if (!scheduledWork(prefs, now)) {
            JobScheduler js = (JobScheduler) c.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (js != null) for (JobInfo job : js.getAllPendingJobs()) {
                int id = job.getId();
                if ((id == JOB || id == JOB + 2)
                        && DocBaoHost.PLUGIN_ID.equals(job.getExtras().getString(DocBaoHost.EXTRA_PLUGIN_ID))
                        && DailyJob.class.getName().equals(job.getExtras().getString(DocBaoHost.EXTRA_TARGET_CLASS))) js.cancel(id);
            }
        }
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        DocBaoHost.ensureBootReceiverRegistered(c);
        PendingIntent pi = PendingIntent.getBroadcast(c, 16041, DocBaoHost.receiverIntent(c, DailyReceiver.ALARM),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        am.cancel(pi);
        Set<Slot> slots = prefs.dailyAuto() ? enabledSlots(prefs) : new HashSet<Slot>();
        long at = next(now, slots, customs(prefs), prefs.weekOn());
        nextAlarm = Math.max(0L, at);
        if (at < 0) { pi.cancel(); return; }
        try {
            if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
        } catch (SecurityException e) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
        }
    }

    /** Chạy việc nền ngay: ưu tiên dịch vụ chạy nền (đúng giờ); nếu máy không cho thì dùng việc chờ mạng. */
    static void kick(Context c) {
        if (!allowed(c, false) || DailyService.start(c)) return;
        log(c, "Máy không cho chạy dịch vụ nền, chuyển sang việc nền khẩn");
        if (!expedited(c)) later(c, false);
    }

    // Không đưa thao tác Tạo sẵn âm thanh / nghe bản tin có sẵn qua bộ tổng hợp theo lịch.
    static void requestAudio(Context c) {
        if (allowed(c, true) && !DailyService.start(c, false, true)) later(c, true);
    }

    static boolean allowed(Context c, boolean audioOnly) {
        if (!ReaderAccess.enabled(c)) return false;
        Prefs prefs = new Prefs(c);
        return audioOnly ? prefs.dailyOnline() && prefs.dailyPrepare() : scheduledWork(prefs, System.currentTimeMillis());
    }

    /** Việc nền chạy ngay (Android 12 trở lên), dùng khi máy không cho mở dịch vụ nền. */
    static boolean expedited(Context c) {
        if (Build.VERSION.SDK_INT < 31 || !allowed(c, false)) return false;
        JobScheduler js = (JobScheduler) c.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        if (js == null) return false;
        try {
            return js.schedule(DocBaoHost.jobBuilder(c, JOB + 2, DailyJob.class)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setExpedited(true)
                    .build()) == JobScheduler.RESULT_SUCCESS;
        } catch (RuntimeException e) { return false; }
    }

    /** Việc nền chờ có mạng (thử lại sau). */
    static void later(Context c, boolean audioOnly) {
        if (!allowed(c, audioOnly)) return;
        int id = audioOnly ? AUDIO_JOB : JOB;
        JobScheduler js = (JobScheduler) c.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        if (js == null) return;
        for (JobInfo pending : js.getAllPendingJobs()) if (pending.getId() == id) return;
        js.schedule(DocBaoHost.jobBuilder(c, id, DailyJob.class)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setBackoffCriteria(120_000, JobInfo.BACKOFF_POLICY_EXPONENTIAL)
                .build());
    }

    static final String EXTRA_SLOT = "vn.docbao.DAILY_SLOT";

    private static String channelId(NotificationManager nm) {
        if (Build.VERSION.SDK_INT < 26) return CHANNEL;
        // Keep existing user choices (including blocked or silent notifications).
        if (nm.getNotificationChannel(CHANNEL) != null) return CHANNEL;
        if (nm.getNotificationChannel(LEGACY_CHANNEL) != null) return LEGACY_CHANNEL;
        return nm.getNotificationChannel(OLD_CHANNEL) != null ? OLD_CHANNEL : CHANNEL;
    }

    static void channel(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm == null || Build.VERSION.SDK_INT < 26) return;
        NotificationChannel ch = new NotificationChannel(channelId(nm), "Bản tin mới", NotificationManager.IMPORTANCE_DEFAULT);
        ch.setDescription("Báo khi bản tin đã tổng hợp xong, có âm thanh thông báo của hệ thống.");
        ch.setShowBadge(false);
        nm.createNotificationChannel(ch);
        Hot.channel(c);
    }

    private static void notifyReady(Context c, int id, String title, List<Bulletin> made, String extra) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm == null) return;
        channel(c);
        int stories = 0;
        for (Bulletin b : made) stories += b.count();
        int noteId = 16200 + Math.abs(id % 100);
        Intent open = DocBaoHost.activityIntent(c, DocBaoActivity.class).putExtra(EXTRA_SLOT, extra).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pi = PendingIntent.getActivity(c, noteId, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, channelId(nm)) : new Notification.Builder(c);
        b.setSmallIcon(android.R.drawable.ic_lock_silent_mode_off)
                .setContentTitle("Bản tin đã sẵn sàng: " + title)
                .setContentText((made.size() > 1 ? made.size() + " bản tin, " : "") + stories + " tin. Chạm để nghe.")
                .setContentIntent(pi)
                .setAutoCancel(true);
        if (Build.VERSION.SDK_INT >= 26) b.setBadgeIconType(Notification.BADGE_ICON_NONE);
        if (Build.VERSION.SDK_INT < 26) b.setDefaults(Notification.DEFAULT_SOUND);
        try { nm.notify(noteId, b.build()); } catch (SecurityException ignored) { }
    }
}
