package com.apk.radio;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

import com.apk.radio.core.ChannelCatalog;
import com.apk.radio.core.ExcludedRadioChannels;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** Scheduled recordings ("Lịch hẹn ghi âm"), kept in preferences and woken by AlarmManager. */
final class RecordPlans {
    static final String PREFS = "RadioAppPrefs";
    static final String KEY = "record_plans";
    /** Start this long before the programme so the source has time to connect. */
    static final long PRE_ROLL = 30_000;

    static final class Plan {
        String id; String title; long start; long stop; ChannelCatalog.Channel channel;

        String label() {
            SimpleDateFormat day = new SimpleDateFormat("HH:mm dd/MM", Locale.US);
            SimpleDateFormat hour = new SimpleDateFormat("HH:mm", Locale.US);
            return channel.name + (title.isEmpty() ? "" : ": " + title) + ", " + day.format(new Date(start)) + " đến " + hour.format(new Date(stop));
        }
    }

    // ---------- channel <-> JSON ----------

    static JSONObject toJson(ChannelCatalog.Channel c) throws Exception {
        JSONObject o = new JSONObject();
        o.put("key", c.key).put("name", c.name).put("radio", c.radio).put("group", c.group).put("epgId", c.epgId).put("origin", c.origin);
        JSONArray epg = new JSONArray();
        for (String u : c.epgUrls) epg.put(u);
        o.put("epgUrls", epg);
        JSONArray sources = new JSONArray();
        for (ChannelCatalog.Source s : c.sources) {
            JSONObject so = new JSONObject().put("url", s.url).put("server", s.server).put("resolveId", s.resolveId);
            JSONObject h = new JSONObject();
            for (Map.Entry<String, String> e : s.headers.entrySet()) h.put(e.getKey(), e.getValue());
            so.put("headers", h);
            sources.put(so);
        }
        o.put("sources", sources);
        return o;
    }

    static ChannelCatalog.Channel fromJson(JSONObject o) {
        List<ChannelCatalog.Source> sources = new ArrayList<>();
        JSONArray arr = o.optJSONArray("sources");
        if (arr != null) for (int i = 0; i < arr.length(); i++) {
            JSONObject so = arr.optJSONObject(i);
            if (so == null) continue;
            Map<String, String> headers = new HashMap<>();
            JSONObject h = so.optJSONObject("headers");
            if (h != null) for (Iterator<String> it = h.keys(); it.hasNext(); ) { String k = it.next(); headers.put(k, h.optString(k)); }
            sources.add(new ChannelCatalog.Source(so.optString("url"), so.optString("server"), headers, so.optString("resolveId")));
        }
        List<String> epg = new ArrayList<>();
        JSONArray e = o.optJSONArray("epgUrls");
        if (e != null) for (int i = 0; i < e.length(); i++) epg.add(e.optString(i));
        return ChannelCatalog.restoreIdentity(new ChannelCatalog.Channel(o.optString("key"), o.optString("name"), o.optBoolean("radio"), o.optString("group"),
                sources, o.optString("epgId"), epg, o.optString("origin", "catalog")));
    }

    // ---------- storage ----------

    static List<Plan> load(Context c) {
        List<Plan> out = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(prefs(c).getString(KEY, "[]"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                Plan p = new Plan();
                p.id = o.getString("id"); p.title = o.optString("title"); p.start = o.getLong("start"); p.stop = o.getLong("stop");
                p.channel = fromJson(o.getJSONObject("channel"));
                if (!ExcludedRadioChannels.contains(p.channel) && !p.channel.sources.isEmpty()) out.add(p);
            }
        } catch (Exception ignored) {}
        out.sort((a, b) -> Long.compare(a.start, b.start));
        return out;
    }

    static void save(Context c, List<Plan> plans) {
        JSONArray arr = new JSONArray();
        for (Plan p : plans) {
            try {
                arr.put(new JSONObject().put("id", p.id).put("title", p.title).put("start", p.start).put("stop", p.stop).put("channel", toJson(p.channel)));
            } catch (Exception ignored) {}
        }
        prefs(c).edit().putString(KEY, arr.toString()).apply();
    }

    static Plan find(Context c, String id) {
        for (Plan p : load(c)) if (p.id.equals(id)) return p;
        return null;
    }

    /** Returns a plan that overlaps the same channel, or null. */
    static Plan overlapping(Context c, ChannelCatalog.Channel channel, long start, long stop) {
        for (Plan p : load(c)) if (p.channel.key.equals(channel.key) && p.start < stop && start < p.stop) return p;
        return null;
    }

    /** Adds and arms a plan. Returns false when the time is already over. */
    static Plan add(Context c, ChannelCatalog.Channel channel, String title, long start, long stop) {
        if (channel == null || channel.sources.isEmpty() || stop <= System.currentTimeMillis() || stop <= start) return null;
        Plan p = new Plan();
        p.id = UUID.randomUUID().toString();
        p.title = title == null ? "" : title.trim();
        p.start = start; p.stop = stop; p.channel = channel;
        List<Plan> all = load(c);
        all.add(p);
        save(c, all);
        arm(c, p);
        return p;
    }

    static void remove(Context c, String id) {
        List<Plan> all = load(c);
        all.removeIf(p -> p.id.equals(id));
        save(c, all);
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am != null) am.cancel(alarmIntent(c, id));
    }

    /** Re-arm future starts; retain an in-progress plan for its existing owner. */
    static void armAll(Context c) {
        List<Plan> all = load(c);
        long now = System.currentTimeMillis();
        boolean changed = all.removeIf(p -> p.stop <= now);
        if (changed) save(c, all);
        // Reopening after reader-off must never start a missed capture.
        for (Plan p : all) if (p.start > now) arm(c, p);
    }

    static void disarmAll(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        for (Plan p : load(c)) am.cancel(alarmIntent(c, p.id));
    }

    static boolean exactAllowed(Context c) {
        if (Build.VERSION.SDK_INT < 31) return true;
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        return am != null && am.canScheduleExactAlarms();
    }

    private static void arm(Context c, Plan p) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        long at = Math.max(p.start - PRE_ROLL, System.currentTimeMillis() + 2_000);
        PendingIntent pi = alarmIntent(c, p.id);
        try {
            if (exactAllowed(c)) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
        } catch (SecurityException e) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
        }
    }

    private static PendingIntent alarmIntent(Context c, String id) {
        Intent i = RadioHost.receiverIntent(c, RecordAlarmReceiver.ACTION).putExtra("id", id);
        return PendingIntent.getBroadcast(c, id.hashCode(), i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }
}
