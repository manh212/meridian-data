package com.apk.radio;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import com.apk.radio.core.ChannelCatalog;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Báo thức & kịch bản tự mở Radio theo giờ (ví dụ 06:00 sáng mở VOV1 tăng âm dần 30 giây,
 * hoặc 22:00 tối tự bật Đọc truyện đêm khuya kèm hẹn giờ tắt 45 phút).
 */
final class RadioAlarms {
    private static final String KEY = "radio_alarms_v1";

    static final class Alarm {
        final String id;
        final int hour;
        final int minute;
        final boolean repeatDaily;
        final boolean enabled;
        final int fadeInSeconds;
        final int autoStopMinutes;
        final String label;
        final ChannelCatalog.Channel channel;

        Alarm(String id, int hour, int minute, boolean repeatDaily, boolean enabled,
              int fadeInSeconds, int autoStopMinutes, String label, ChannelCatalog.Channel channel) {
            this.id = id;
            this.hour = hour;
            this.minute = minute;
            this.repeatDaily = repeatDaily;
            this.enabled = enabled;
            this.fadeInSeconds = fadeInSeconds;
            this.autoStopMinutes = autoStopMinutes;
            this.label = label == null ? "" : label;
            this.channel = channel;
        }

        String summary() {
            String time = String.format(Locale.US, "%02d:%02d", hour, minute);
            StringBuilder sb = new StringBuilder();
            sb.append(enabled ? "Đang bật: " : "Đang tắt: ")
                    .append(time).append(" - ").append(channel.name);
            if (!label.isEmpty()) sb.append(" (").append(label).append(")");
            sb.append(repeatDaily ? ", lặp hằng ngày" : ", một lần");
            if (fadeInSeconds > 0) sb.append(", tăng âm ").append(fadeInSeconds).append(" giây");
            if (autoStopMinutes > 0) sb.append(", tự tắt sau ").append(autoStopMinutes).append(" phút");
            return sb.toString();
        }
    }

    private RadioAlarms() {}

    static synchronized Alarm add(Context context, int hour, int minute, boolean repeatDaily,
                                  int fadeInSeconds, int autoStopMinutes, String label,
                                  ChannelCatalog.Channel channel) {
        String id = UUID.randomUUID().toString();
        Alarm a = new Alarm(id, hour, minute, repeatDaily, true,
                Math.max(0, fadeInSeconds), Math.max(0, autoStopMinutes), label, channel);
        List<Alarm> all = list(context);
        all.add(a);
        save(context, all);
        arm(context, a);
        RadioDiagnostics.log("RadioAlarm", "Added " + a.summary());
        return a;
    }

    static synchronized List<Alarm> list(Context context) {
        List<Alarm> out = new ArrayList<>();
        if (context == null) return out;
        SharedPreferences prefs = context.getSharedPreferences(RecordPlans.PREFS, Context.MODE_PRIVATE);
        try {
            JSONArray arr = new JSONArray(prefs.getString(KEY, "[]"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                ChannelCatalog.Channel ch = RecentChannels.fromJson(o.optJSONObject("channel"));
                if (ch == null) continue;
                out.add(new Alarm(
                        o.optString("id", ""),
                        o.optInt("hour", 6),
                        o.optInt("minute", 0),
                        o.optBoolean("repeatDaily", true),
                        o.optBoolean("enabled", true),
                        o.optInt("fadeInSeconds", 30),
                        o.optInt("autoStopMinutes", 0),
                        o.optString("label", ""),
                        ch));
            }
        } catch (Throwable ignored) {}
        Collections.sort(out, Comparator.comparingInt(a -> a.hour * 60 + a.minute));
        return out;
    }

    static synchronized Alarm find(Context context, String id) {
        if (id == null) return null;
        for (Alarm a : list(context)) {
            if (id.equals(a.id)) return a;
        }
        return null;
    }

    static synchronized void setEnabled(Context context, String id, boolean enabled) {
        List<Alarm> all = list(context);
        List<Alarm> next = new ArrayList<>();
        for (Alarm a : all) {
            if (a.id.equals(id)) {
                Alarm updated = new Alarm(a.id, a.hour, a.minute, a.repeatDaily, enabled,
                        a.fadeInSeconds, a.autoStopMinutes, a.label, a.channel);
                next.add(updated);
                if (enabled) arm(context, updated);
                else disarm(context, updated.id);
            } else {
                next.add(a);
            }
        }
        save(context, next);
    }

    static synchronized void remove(Context context, String id) {
        List<Alarm> all = list(context);
        List<Alarm> kept = new ArrayList<>();
        for (Alarm a : all) {
            if (a.id.equals(id)) disarm(context, a.id);
            else kept.add(a);
        }
        save(context, kept);
    }

    static synchronized void onTriggered(Context context, String id) {
        Alarm a = find(context, id);
        if (a == null) return;
        if (a.repeatDaily && a.enabled) {
            arm(context, a);
        } else {
            setEnabled(context, id, false);
        }
    }

    static synchronized void armRepeating(Context context) {
        for (Alarm a : list(context)) if (a.repeatDaily && a.enabled) arm(context, a);
    }

    static synchronized void armAll(Context context) {
        for (Alarm a : list(context)) {
            if (a.enabled) arm(context, a);
        }
    }

    static synchronized void disarmAll(Context context) {
        for (Alarm a : list(context)) disarm(context, a.id);
    }

    static long nextTriggerMillis(int hour, int minute) {
        Calendar cal = Calendar.getInstance();
        cal.set(Calendar.HOUR_OF_DAY, hour);
        cal.set(Calendar.MINUTE, minute);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        if (cal.getTimeInMillis() <= System.currentTimeMillis() + 5_000L) {
            cal.add(Calendar.DAY_OF_YEAR, 1);
        }
        return cal.getTimeInMillis();
    }

    private static void arm(Context context, Alarm a) {
        AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        long triggerAt = nextTriggerMillis(a.hour, a.minute);
        PendingIntent pi = pending(context, a.id);
        try {
            if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi);
            } else if (Build.VERSION.SDK_INT >= 23) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi);
            } else {
                am.setExact(AlarmManager.RTC_WAKEUP, triggerAt, pi);
            }
        } catch (SecurityException e) {
            am.set(AlarmManager.RTC_WAKEUP, triggerAt, pi);
        }
    }

    private static void disarm(Context context, String id) {
        AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (am != null) am.cancel(pending(context, id));
    }

    private static PendingIntent pending(Context context, String id) {
        Intent i = RadioHost.receiverIntent(context, RecordAlarmReceiver.ACTION_WAKE_UP)
                .putExtra("id", id);
        int code = ("wake_" + id).hashCode();
        return PendingIntent.getBroadcast(context, code, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static void save(Context context, List<Alarm> list) {
        JSONArray arr = new JSONArray();
        for (Alarm a : list) {
            try {
                JSONObject o = new JSONObject();
                o.put("id", a.id);
                o.put("hour", a.hour);
                o.put("minute", a.minute);
                o.put("repeatDaily", a.repeatDaily);
                o.put("enabled", a.enabled);
                o.put("fadeInSeconds", a.fadeInSeconds);
                o.put("autoStopMinutes", a.autoStopMinutes);
                o.put("label", a.label);
                o.put("channel", RecentChannels.toJson(a.channel));
                arr.put(o);
            } catch (Throwable ignored) {}
        }
        context.getSharedPreferences(RecordPlans.PREFS, Context.MODE_PRIVATE)
                .edit().putString(KEY, arr.toString()).apply();
    }
}
