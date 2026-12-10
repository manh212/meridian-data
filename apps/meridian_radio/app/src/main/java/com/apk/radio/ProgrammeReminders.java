package com.apk.radio;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import com.apk.radio.core.ChannelCatalog;
import com.apk.radio.core.EpgGuide;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Nhắc lịch chương trình yêu thích (Programme Watchlist):
 * báo trước 5 phút bằng giọng nói Meridian + thông báo có nút "Bật nghe ngay" hoặc tự chuyển kênh.
 */
final class ProgrammeReminders {
    private static final String KEY = "programme_reminders_v1";
    static final long LEAD_MS = 5 * 60_000L;

    static final class Reminder {
        final String id;
        final String programmeTitle;
        final long startMs;
        final long remindAtMs;
        final boolean autoTune;
        final ChannelCatalog.Channel channel;

        Reminder(String id, String programmeTitle, long startMs, long remindAtMs,
                 boolean autoTune, ChannelCatalog.Channel channel) {
            this.id = id;
            this.programmeTitle = programmeTitle;
            this.startMs = startMs;
            this.remindAtMs = remindAtMs;
            this.autoTune = autoTune;
            this.channel = channel;
        }

        String label() {
            SimpleDateFormat fmt = new SimpleDateFormat("HH:mm dd/MM", Locale.US);
            return fmt.format(new Date(startMs)) + " - " + programmeTitle + " (" + channel.name + ")"
                    + (autoTune ? " [Tự bật]" : "");
        }
    }

    private ProgrammeReminders() {}

    static synchronized Reminder add(Context context, ChannelCatalog.Channel channel,
                                     EpgGuide.Programme programme, boolean autoTune) {
        long now = System.currentTimeMillis();
        long remindAt = Math.max(now + 10_000L, programme.getStart() - LEAD_MS);
        String id = UUID.randomUUID().toString();
        Reminder r = new Reminder(id, programme.getTitle(), programme.getStart(), remindAt, autoTune, channel);
        List<Reminder> all = list(context);
        all.add(r);
        save(context, all);
        arm(context, r);
        RadioDiagnostics.log("Reminder", "Added " + programme.getTitle() + " on " + channel.name);
        return r;
    }

    static synchronized List<Reminder> list(Context context) {
        List<Reminder> out = new ArrayList<>();
        if (context == null) return out;
        SharedPreferences prefs = context.getSharedPreferences(RecordPlans.PREFS, Context.MODE_PRIVATE);
        long now = System.currentTimeMillis();
        boolean pruned = false;
        try {
            JSONArray arr = new JSONArray(prefs.getString(KEY, "[]"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                long startMs = o.optLong("startMs", 0L);
                if (startMs + 10 * 60_000L < now) {
                    pruned = true;
                    continue;
                }
                ChannelCatalog.Channel ch = RecentChannels.fromJson(o.optJSONObject("channel"));
                if (ch == null) continue;
                out.add(new Reminder(
                        o.optString("id", ""),
                        o.optString("title", ""),
                        startMs,
                        o.optLong("remindAtMs", startMs - LEAD_MS),
                        o.optBoolean("autoTune", false),
                        ch));
            }
        } catch (Throwable ignored) {}
        Collections.sort(out, Comparator.comparingLong(r -> r.startMs));
        if (pruned) save(context, out);
        return out;
    }

    static synchronized Reminder find(Context context, String id) {
        if (id == null) return null;
        for (Reminder r : list(context)) {
            if (id.equals(r.id)) return r;
        }
        return null;
    }

    static synchronized void remove(Context context, String id) {
        List<Reminder> all = list(context);
        List<Reminder> kept = new ArrayList<>();
        for (Reminder r : all) {
            if (r.id.equals(id)) disarm(context, r.id);
            else kept.add(r);
        }
        save(context, kept);
    }

    static synchronized void armAll(Context context) {
        long now = System.currentTimeMillis();
        for (Reminder r : list(context)) {
            if (r.remindAtMs > now) arm(context, r);
        }
    }

    static synchronized void disarmAll(Context context) {
        for (Reminder r : list(context)) disarm(context, r.id);
    }

    private static void arm(Context context, Reminder r) {
        AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        PendingIntent pi = pending(context, r.id);
        try {
            if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, r.remindAtMs, pi);
            } else if (Build.VERSION.SDK_INT >= 23) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, r.remindAtMs, pi);
            } else {
                am.setExact(AlarmManager.RTC_WAKEUP, r.remindAtMs, pi);
            }
        } catch (SecurityException e) {
            am.set(AlarmManager.RTC_WAKEUP, r.remindAtMs, pi);
        }
    }

    private static void disarm(Context context, String id) {
        AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (am != null) am.cancel(pending(context, id));
    }

    private static PendingIntent pending(Context context, String id) {
        Intent i = RadioHost.receiverIntent(context, RecordAlarmReceiver.ACTION_REMIND_PROGRAMME)
                .putExtra("id", id);
        int code = ("rem_" + id).hashCode();
        return PendingIntent.getBroadcast(context, code, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static void save(Context context, List<Reminder> list) {
        JSONArray arr = new JSONArray();
        for (Reminder r : list) {
            try {
                JSONObject o = new JSONObject();
                o.put("id", r.id);
                o.put("title", r.programmeTitle);
                o.put("startMs", r.startMs);
                o.put("remindAtMs", r.remindAtMs);
                o.put("autoTune", r.autoTune);
                o.put("channel", RecentChannels.toJson(r.channel));
                arr.put(o);
            } catch (Throwable ignored) {}
        }
        context.getSharedPreferences(RecordPlans.PREFS, Context.MODE_PRIVATE)
                .edit().putString(KEY, arr.toString()).apply();
    }
}
