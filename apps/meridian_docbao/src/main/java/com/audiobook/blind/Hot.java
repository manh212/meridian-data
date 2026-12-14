package com.audiobook.blind;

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

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Tin nóng (bản 2.3): cứ khoảng 30 phút xem tin mới nhất của các báo lớn; một sự việc được từ 3 báo trở lên
 * cùng đưa trong 3 giờ là tin nóng. Thông báo có âm thanh hệ thống, giới hạn số tin mỗi ngày và khoảng cách giữa hai lần báo.
 * Mọi tin nóng (kể cả không thông báo) được ghi lại để làm bản tin "Tuần qua có gì".
 */
final class Hot {
    private Hot() {}

    static final int JOB = DocBaoHost.JOB_HOT;
    static final String CHANNEL = "doc_bao_tin_nong";
    static final String EXTRA = "vn.docbao.HOT_STORY";
    static final int MIN_SOURCES = 3;
    static final long WINDOW = 3 * 3600_000L;

    static final String[][] FEEDS = {
            {"VnExpress", "https://vnexpress.net/rss/tin-moi-nhat.rss"}, {"Dân trí", "https://dantri.com.vn/rss/home.rss"},
            {"Tuổi Trẻ", "https://tuoitre.vn/rss/tin-moi-nhat.rss"}, {"Thanh Niên", "https://thanhnien.vn/rss/home.rss"},
            {"VietnamNet", "https://vietnamnet.vn/rss/thoi-su.rss"},
            {"Tiền Phong", "https://tienphong.vn/rss/home.rss"}, {"Nhân Dân", "https://nhandan.vn/rss/home.rss"},
            {"VietnamPlus", "https://www.vietnamplus.vn/rss/home.rss"}, {"Báo Tin tức (TTXVN)", "https://baotintuc.vn/rss/home.rss"},
            {"VTV", "https://vtv.vn/rss/home.rss"}, {"Sài Gòn Giải Phóng", "https://www.sggp.org.vn/rss/home.rss"},
            {"Báo Chính phủ", "https://baochinhphu.vn/rss"},
    };

    // ------------------------------------------------------------------ gom nhóm (không cần Context, kiểm tra được trên máy tính)

    static final class Cluster {
        final List<Feed.Story> items = new ArrayList<>();
        final List<Set<String>> pairs = new ArrayList<>();
        final Set<String> sources = new HashSet<>();
        long first = Long.MAX_VALUE;
        /** Bài đại diện: bài giống nhiều bài khác trong nhóm nhất (nói đúng trọng tâm sự việc), ngang nhau thì bài đưa sớm hơn. */
        Feed.Story lead() {
            int best = 0, score = -1;
            for (int i = 0; i < items.size(); i++) {
                int n = 0;
                for (int j = 0; j < items.size(); j++) if (i != j && similar(pairs.get(i), pairs.get(j))) n++;
                if (n > score) { score = n; best = i; }
            }
            return items.get(best);
        }
    }


    /** Tìm các bài báo từ đầu báo khác viết cùng một sự kiện với bài đang đọc. */
    static List<Feed.Story> related(Feed.Story target, List<Feed.Story> pool) {
        List<Feed.Story> out = new ArrayList<>();
        if (target == null || target.title == null || pool == null) return out;
        Set<String> targetPairs = Daily.Seen.pairs(target.title);
        if (targetPairs.size() < 3) return out;
        Set<String> seenUrls = new HashSet<>();
        if (target.url != null) seenUrls.add(target.url);
        for (Feed.Story cand : pool) {
            if (cand == null || cand.title == null || cand.url == null) continue;
            if (!seenUrls.add(cand.url)) continue;
            if (target.source != null && target.source.equalsIgnoreCase(cand.source)) continue;
            if (similar(targetPairs, Daily.Seen.pairs(cand.title))) {
                out.add(cand);
            }
        }
        Collections.sort(out, (a, b) -> Long.compare(b.time, a.time));
        return out;
    }

    /** Hai tiêu đề cùng nói một sự việc: chung ít nhất 3 cặp từ và chiếm từ 1/4 tiêu đề ngắn hơn. */
    static boolean similar(Set<String> a, Set<String> b) {
        if (a.size() < 3 || b.size() < 3) return false;
        int same = 0;
        for (String x : a) if (b.contains(x)) same++;
        return same >= 3 && same * 3 >= Math.min(a.size(), b.size());
    }

    static List<Cluster> clusters(Map<String, List<Feed.Story>> bySource, long now, long window) {
        List<Feed.Story> all = new ArrayList<>();
        for (List<Feed.Story> l : bySource.values())
            for (Feed.Story s : l) if (s.time > 0 && now - s.time <= window && s.time <= now + 3600_000L && s.title.length() >= 15) all.add(s);
        Collections.sort(all, (x, y) -> Long.compare(x.time, y.time));
        // Cặp từ quá phổ biến trong lượt này ("Việt Nam", "thủ tướng", "hợp tác"…) không dùng để so: tránh gộp nhầm các tin khác nhau.
        Map<String, Integer> df = new java.util.HashMap<>();
        List<Set<String>> sets = new ArrayList<>();
        for (Feed.Story s : all) { Set<String> p = Daily.Seen.pairs(s.title); sets.add(p); for (String x : p) df.put(x, df.getOrDefault(x, 0) + 1); }
        int common = Math.max(6, all.size() / 30);
        List<Cluster> out = new ArrayList<>();
        for (int i = 0; i < all.size(); i++) {
            Feed.Story s = all.get(i);
            Set<String> p = new HashSet<>();
            for (String x : sets.get(i)) if (df.get(x) <= common) p.add(x);
            // so với tin đầu nhóm và phải giống ít nhất nửa số tin trong nhóm (không nối chuỗi)
            Cluster into = null;
            int best = 0;
            for (Cluster c : out) {
                if (!similar(p, c.pairs.get(0))) continue;
                int like = 0;
                for (Set<String> q : c.pairs) if (similar(p, q)) like++;
                if (like * 2 >= c.pairs.size() && like > best) { best = like; into = c; }
            }
            if (into == null) { into = new Cluster(); out.add(into); }
            into.items.add(s); into.pairs.add(p); into.sources.add(s.source);
            into.first = Math.min(into.first, s.time);
        }
        Collections.sort(out, (x, y) -> y.sources.size() != x.sources.size() ? y.sources.size() - x.sources.size() : Long.compare(y.first, x.first));
        return out;
    }

    static Map<String, List<Feed.Story>> load(AtomicBoolean stop) {
        Map<String, List<Feed.Story>> out = Collections.synchronizedMap(new LinkedHashMap<String, List<Feed.Story>>());
        ExecutorService pool = Executors.newFixedThreadPool(7);
        try {
            List<Future<?>> tasks = new ArrayList<>();
            for (String[] f : FEEDS) tasks.add(pool.submit(() -> {
                if (stop.get()) return;
                try {
                    Net.Page page = Net.get(f[1]);
                    out.put(f[0], Feed.parse(page.body, f[0], false, page.url));
                } catch (Exception ignored) { }
            }));
            for (Future<?> t : tasks) { try { t.get(40, TimeUnit.SECONDS); } catch (Exception ignored) { } }
        } finally { pool.shutdownNow(); }
        return out;
    }

    // ------------------------------------------------------------------ nhật ký tin nóng (dùng cho bản tin tuần)

    static final class Entry {
        Feed.Story story;
        int sources;
        long seen;
        boolean sent;
        JSONObject json() throws Exception {
            return new JSONObject().put("t", story.title).put("u", story.url).put("s", story.summary).put("src", story.source)
                    .put("time", story.time).put("n", sources).put("seen", seen).put("sent", sent);
        }
        static Entry from(JSONObject o) throws Exception {
            Entry e = new Entry();
            e.story = new Feed.Story(o.getString("t"), o.getString("u"), o.optString("s"), o.optLong("time"), o.optString("src"), false);
            e.sources = o.optInt("n"); e.seen = o.optLong("seen"); e.sent = o.optBoolean("sent");
            return e;
        }
    }

    static File logFile(Context c) { return new File(c.getFilesDir(), "tin-nong.json"); }

    static List<Entry> entries(Context c) {
        List<Entry> entries = log(logFile(c));
        Collections.sort(entries, (a, b) -> Long.compare(a.story.time, b.story.time));
        return entries;
    }

    static List<Entry> log(File f) {
        List<Entry> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
            for (int i = 0; i < a.length(); i++) out.add(Entry.from(a.getJSONObject(i)));
        } catch (Exception ignored) { }
        return out;
    }

    static void saveLog(File f, List<Entry> list, long now) {
        try {
            JSONArray a = new JSONArray();
            for (Entry e : list) if (now - e.seen < 8 * 24 * 3600_000L) a.put(e.json());
            File part = new File(f.getPath() + ".part");
            try (OutputStream o = new FileOutputStream(part)) { o.write(a.toString().getBytes(StandardCharsets.UTF_8)); }
            //noinspection ResultOfMethodCallIgnored
            part.renameTo(f);
        } catch (Exception ignored) { }
    }

    /** Ghi các nhóm tin nóng vào nhật ký; trả các mục mới (chưa từng ghi). */
    static List<Entry> record(List<Entry> log, List<Cluster> clusters, long now) {
        List<Entry> fresh = new ArrayList<>();
        for (Cluster c : clusters) {
            if (c.sources.size() < MIN_SOURCES) continue;
            Entry match = null;
            for (Entry e : log) {
                if (now - e.seen > 2 * 24 * 3600_000L) continue;
                Set<String> p = Daily.Seen.pairs(e.story.title);
                for (Set<String> q : c.pairs) if (similar(p, q)) { match = e; break; }
                if (match == null) for (Feed.Story s : c.items) if (Daily.identity(s.url).equals(Daily.identity(e.story.url))) { match = e; break; }
                if (match != null) break;
            }
            if (match != null) { match.sources = Math.max(match.sources, c.sources.size()); continue; }
            Entry e = new Entry();
            e.story = c.lead(); e.sources = c.sources.size(); e.seen = now;
            log.add(e);
            fresh.add(e);
        }
        return fresh;
    }

    // ------------------------------------------------------------------ chạy trên máy

    private static final Object RUN = new Object();

    /** Một lượt kiểm tra tin nóng. */
    static void check(Context c, AtomicBoolean stop) {
        synchronized (RUN) {
            Prefs prefs = new Prefs(c);
            if (!prefs.hotOn() && !prefs.weekOn()) return;
            long now = System.currentTimeMillis();
            Map<String, List<Feed.Story>> loaded = load(stop);
            if (loaded.size() < 4 || stop.get()) return;
            File f = logFile(c);
            List<Entry> log = log(f);
            List<Entry> fresh = record(log, clusters(loaded, now, WINDOW), now);
            if (prefs.hotOn() && !fresh.isEmpty()) {
                Collections.sort(fresh, (x, y) -> y.sources - x.sources);
                Entry e = fresh.get(0);
                if (allowed(prefs, now)) { notifyHot(c, e); e.sent = true; mark(prefs, now); }
            }
            saveLog(f, log, now);
            if (prefs.hotOn() && !fresh.isEmpty()) LauncherBridge.publishSummary(c);
        }
    }

    private static boolean allowed(Prefs prefs, long now) {
        Calendar cal = Calendar.getInstance(Daily.ZONE);
        cal.setTimeInMillis(now);
        int h = cal.get(Calendar.HOUR_OF_DAY);
        if (prefs.hotQuiet() && (h >= 22 || h < 6)) return false;
        try {
            JSONObject st = new JSONObject(prefs.hotState());
            int count = Daily.today(now).equals(st.optString("day")) ? st.optInt("count") : 0;
            if (count >= prefs.hotMax()) return false;
            return now - st.optLong("last") >= prefs.hotGap() * 60_000L;
        } catch (Exception e) { return true; }
    }

    private static void mark(Prefs prefs, long now) {
        try {
            JSONObject st = new JSONObject(prefs.hotState());
            String day = Daily.today(now);
            int count = day.equals(st.optString("day")) ? st.optInt("count") : 0;
            prefs.hotState(new JSONObject().put("day", day).put("count", count + 1).put("last", now).toString());
        } catch (Exception ignored) { }
    }

    static void channel(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm == null || Build.VERSION.SDK_INT < 26) return;
        NotificationChannel ch = new NotificationChannel(CHANNEL, "Tin nóng", NotificationManager.IMPORTANCE_HIGH);
        ch.setDescription("Sự việc được nhiều báo cùng đưa tin. Có âm thanh thông báo của hệ thống.");
        nm.createNotificationChannel(ch);
    }

    private static void notifyHot(Context c, Entry e) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm == null) return;
        channel(c);
        String json;
        try { json = e.json().toString(); } catch (Exception x) { return; }
        int id = 16500 + Math.abs(e.story.url.hashCode() % 400);
        Intent open = DocBaoHost.activityIntent(c, DocBaoActivity.class).putExtra(EXTRA, json).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pi = PendingIntent.getActivity(c, id, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, CHANNEL) : new Notification.Builder(c);
        b.setSmallIcon(android.R.drawable.ic_dialog_alert)
                .setContentTitle("Tin nóng: " + e.story.title)
                .setContentText(e.sources + " báo cùng đưa tin. Chạm để nghe.")
                .setStyle(new Notification.BigTextStyle().bigText(e.story.title + "\n" + e.sources + " báo cùng đưa tin, theo " + e.story.source + ". Chạm để nghe."))
                .setCategory(Notification.CATEGORY_RECOMMENDATION)
                .setContentIntent(pi)
                .setAutoCancel(true);
        if (Build.VERSION.SDK_INT < 26) b.setDefaults(Notification.DEFAULT_SOUND).setPriority(Notification.PRIORITY_HIGH);
        try { nm.notify(id, b.build()); } catch (SecurityException ignored) { }
    }

    static final String ALARM = "vn.docbao.HOT_ALARM";
    /** Khoảng cách giữa hai lần kiểm tra tin nóng bằng báo thức. */
    static final long EVERY = 30 * 60_000L;

    /**
     * Hẹn kiểm tra định kỳ: báo thức chính xác mỗi 30 phút (chạy cả khi người dùng không mở ứng dụng, máy đang ngủ),
     * kèm việc nền định kỳ của hệ thống làm dự phòng; hủy cả hai khi tắt tin nóng, bản tin tuần và bản tin tự động.
     */
    static void schedule(Context c) {
        DocBaoHost.ensureBootReceiverRegistered(c);
        Prefs prefs = new Prefs(c);
        boolean need = prefs.hotOn() || prefs.weekOn() || prefs.dailyAuto();
        alarm(c, need, false);
        JobScheduler js = (JobScheduler) c.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        if (js == null) return;
        if (!need) { js.cancel(JOB); return; }
        if (js.getPendingJob(JOB) != null) return;
        try {
            js.schedule(DocBaoHost.jobBuilder(c, JOB, HotJob.class)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPeriodic(30 * 60_000L, 10 * 60_000L)
                    .setPersisted(true)
                    .build());
        } catch (RuntimeException ignored) { }
    }

    /** Kiểm tra tin nóng ngay bằng việc nền khẩn (Android 12+), khi máy không cho mở dịch vụ nền. */
    static void expedited(Context c) {
        if (Build.VERSION.SDK_INT < 31) return;
        JobScheduler js = (JobScheduler) c.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        if (js == null) return;
        try {
            js.schedule(DocBaoHost.jobBuilder(c, JOB + 10, HotJob.class)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setExpedited(true)
                    .build());
        } catch (RuntimeException ignored) { }
    }

    /** Thời điểm báo thức kiểm tra tin nóng kế tiếp (0 nếu chưa hẹn). */
    static long nextAlarm(Context c) { return c.getSharedPreferences("hot_alarm", Context.MODE_PRIVATE).getLong("at", 0); }

    /**
     * Đặt báo thức kiểm tra tin nóng. Nếu đã có báo thức còn hạn thì giữ nguyên (trừ khi again = true, tức vừa đổ chuông),
     * để mở ứng dụng nhiều lần không đẩy lùi giờ kiểm tra.
     */
    static void alarm(Context c, boolean on, boolean again) {
        android.app.AlarmManager am = (android.app.AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        android.content.SharedPreferences sp = c.getSharedPreferences("hot_alarm", Context.MODE_PRIVATE);
        Intent i = DocBaoHost.receiverIntent(c, ALARM);
        long now = System.currentTimeMillis();
        if (!on) {
            PendingIntent old = PendingIntent.getBroadcast(c, 16042, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_NO_CREATE);
            if (old != null) { am.cancel(old); old.cancel(); }
            sp.edit().remove("at").apply();
            return;
        }
        long at = sp.getLong("at", 0);
        boolean exists = PendingIntent.getBroadcast(c, 16042, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_NO_CREATE) != null;
        if (!again && exists && at > now && at <= now + EVERY + 60_000L) return;
        at = now + (again ? EVERY : 60_000L);   // chưa có báo thức (mới cài, khởi động máy, bị buộc dừng): kiểm tra sau 1 phút
        PendingIntent pi = PendingIntent.getBroadcast(c, 16042, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        try {
            if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(android.app.AlarmManager.RTC_WAKEUP, at, pi);
            else am.setAndAllowWhileIdle(android.app.AlarmManager.RTC_WAKEUP, at, pi);
        } catch (SecurityException e) {
            am.setAndAllowWhileIdle(android.app.AlarmManager.RTC_WAKEUP, at, pi);
        }
        sp.edit().putLong("at", at).apply();
    }
}
