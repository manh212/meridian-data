package com.khiemthi.dienthoai;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.database.Cursor;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.provider.CallLog;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Cuộc gọi nhỡ: a notification that stays until seen (with the count on the app icon where the launcher
 * shows it), "Gọi lại" / "Nhắn tin" buttons, and the speed dial shortcut on the icon.
 */
final class MissedCalls {
    private MissedCalls() {}
    private static volatile boolean retiredVoiceShortcut;

    static final int ID = 2, BLOCKED_ID = 3;
    static final String CHANNEL = "missed", BLOCKED_CHANNEL = "blocked";
    static final String ACTION_SHOW = "com.khiemthi.dienthoai.MISSED";
    static final String ACTION_SPEED = "com.khiemthi.dienthoai.SPEED_DIAL";
    static final String ACTION_CALL_BACK = "com.khiemthi.dienthoai.CALL_BACK";
    static final String ACTION_SMS = "com.khiemthi.dienthoai.SMS_BACK";
    static final String ACTION_CLEAR = "com.khiemthi.dienthoai.MISSED_CLEAR";
    static final String EXTRA_NUMBER = "number";

    static final class Entry {
        final String number, name; final long date;
        Entry(String number, String name, long date) { this.number = number == null ? "" : number; this.name = name == null ? "" : name; this.date = date; }
        String who() { return !name.isEmpty() ? name : number.isEmpty() ? "Số ẩn" : PhoneNumbers.pretty(number); }
    }

    private static boolean canRead(Context c) {
        return c.checkSelfPermission(android.Manifest.permission.READ_CALL_LOG) == PackageManager.PERMISSION_GRANTED;
    }

    /** Missed calls, newest first. onlyNew: those not yet seen. */
    static List<Entry> list(Context c, boolean onlyNew, int max) {
        List<Entry> out = new ArrayList<>();
        if (!canRead(c)) return out;
        String where = CallLog.Calls.TYPE + "=" + CallLog.Calls.MISSED_TYPE + (onlyNew ? " AND " + CallLog.Calls.NEW + "=1" : "");
        String[] cols = {CallLog.Calls.NUMBER, CallLog.Calls.CACHED_NAME, CallLog.Calls.DATE};
        try (Cursor cur = c.getContentResolver().query(CallLog.Calls.CONTENT_URI, cols, where, null, CallLog.Calls.DATE + " DESC")) {
            while (cur != null && cur.moveToNext() && out.size() < max) {
                String number = cur.getString(0), name = cur.getString(1);
                if (name == null || name.isEmpty()) name = number == null ? "" : CallManager.lookupName(c, number);
                if ((name == null || name.isEmpty()) && number != null) name = CallerNotes.get(c, number);
                out.add(new Entry(number, name, cur.getLong(2)));
            }
        } catch (Exception ignored) {}
        return out;
    }

    static String when(long date) {
        Calendar now = Calendar.getInstance(), then = Calendar.getInstance();
        then.setTimeInMillis(date);
        String time = new SimpleDateFormat("HH:mm", Locale.US).format(new Date(date));
        if (now.get(Calendar.YEAR) == then.get(Calendar.YEAR) && now.get(Calendar.DAY_OF_YEAR) == then.get(Calendar.DAY_OF_YEAR)) return time + " hôm nay";
        now.add(Calendar.DAY_OF_YEAR, -1);
        if (now.get(Calendar.YEAR) == then.get(Calendar.YEAR) && now.get(Calendar.DAY_OF_YEAR) == then.get(Calendar.DAY_OF_YEAR)) return time + " hôm qua";
        return time + " ngày " + new SimpleDateFormat("dd/MM", Locale.US).format(new Date(date));
    }

    static void channels(Context c) {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm.getNotificationChannel(CHANNEL) == null) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "Cuộc gọi nhỡ", NotificationManager.IMPORTANCE_DEFAULT);
            ch.setShowBadge(true);
            nm.createNotificationChannel(ch);
        }
        if (nm.getNotificationChannel(BLOCKED_CHANNEL) == null) {
            NotificationChannel ch = new NotificationChannel(BLOCKED_CHANNEL, "Cuộc gọi đã chặn", NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        }
    }

    /** Shows (or removes) the missed-call notification from the call log, and refreshes the icon shortcuts. */
    @SuppressWarnings("deprecation")
    static void update(Context c) {
        List<Entry> fresh = list(c, true, 20);
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        shortcuts(c, fresh.size());
        if (nm == null) return;
        if (fresh.isEmpty()) { try { nm.cancel(ID); } catch (Throwable ignored) {} return; }
        channels(c);
        Entry last = fresh.get(0);
        String title = fresh.size() == 1 ? "Cuộc gọi nhỡ từ " + last.who() : fresh.size() + " cuộc gọi nhỡ";
        String text = fresh.size() == 1 ? (last.name.isEmpty() ? "" : PhoneNumbers.pretty(last.number) + ", ") + when(last.date)
                : "Mới nhất: " + last.who() + ", " + when(last.date);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, CHANNEL) : new Notification.Builder(c);
        b.setSmallIcon(android.R.drawable.stat_sys_phone_call).setContentTitle(title).setContentText(text).setNumber(fresh.size())
                .setCategory(Notification.CATEGORY_MISSED_CALL).setAutoCancel(true).setWhen(last.date).setShowWhen(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(activity(c, ACTION_SHOW, null, 10))
                .setDeleteIntent(PendingIntent.getBroadcast(c, 11, new Intent(c, Receiver.class).setAction(ACTION_CLEAR),
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        if (fresh.size() > 1) {
            Notification.InboxStyle inbox = new Notification.InboxStyle();
            for (Entry e : fresh) inbox.addLine(e.who() + ", " + when(e.date));
            b.setStyle(inbox);
        }
        if (!last.number.isEmpty()) {
            b.addAction(android.R.drawable.stat_sys_phone_call, "Gọi lại " + last.who(), activity(c, ACTION_CALL_BACK, last.number, 12));
            b.addAction(android.R.drawable.stat_sys_phone_call, "Nhắn tin", activity(c, ACTION_SMS, last.number, 13));
        }
        try { nm.notify(ID, b.build()); } catch (Exception ignored) {}
    }

    /** Marks every missed call as seen and removes the notification. */
    static void clear(Context c) {
        try {
            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.cancel(ID);
        } catch (Throwable ignored) {}
        shortcuts(c, 0);
        new Thread(() -> {
            try {
                ContentValues v = new ContentValues();
                v.put(CallLog.Calls.NEW, 0);
                c.getContentResolver().update(CallLog.Calls.CONTENT_URI, v,
                        CallLog.Calls.TYPE + "=" + CallLog.Calls.MISSED_TYPE + " AND " + CallLog.Calls.NEW + "=1", null);
            } catch (Exception ignored) {}
        }).start();
    }

    static void blocked(Context c, String text) {
        if (!Prefs.bool(c, Prefs.BLOCK_NOTIFY)) return;
        channels(c);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, BLOCKED_CHANNEL) : new Notification.Builder(c);
        b.setSmallIcon(android.R.drawable.stat_sys_phone_call).setContentTitle("Đã chặn cuộc gọi").setContentText(text).setAutoCancel(true)
                .setContentIntent(PendingIntent.getActivity(c, 14, new Intent(c, SettingsActivity.class).putExtra(SettingsActivity.PAGE, SettingsActivity.BLOCKS)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        try { ((NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE)).notify(BLOCKED_ID, b.build()); } catch (Exception ignored) {}
    }

    private static PendingIntent activity(Context c, String action, String number, int code) {
        Intent i = new Intent(c, MainActivity.class).setAction(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (number != null) i.putExtra(EXTRA_NUMBER, number);
        return PendingIntent.getActivity(c, code, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    /** Keep speed dial available across upgrades without replacing other Meridian shortcuts. */
    static void shortcuts(Context c, int missed) {
        if (Build.VERSION.SDK_INT < 25) return;
        try {
            ShortcutManager sm = c.getSystemService(ShortcutManager.class);
            if (sm == null) return;
            // Retire the old shortcut once per process, retrying if the user was locked.
            if (!retiredVoiceShortcut) {
                List<String> legacy = Collections.singletonList("voice");
                try {
                    sm.removeDynamicShortcuts(legacy);
                    sm.disableShortcuts(legacy, "Hãy dùng Trợ lý Meridian để gọi điện bằng giọng nói.");
                    retiredVoiceShortcut = true;
                } catch (RuntimeException ignored) { /* Keep speed dial independent of migration. */ }
            }
            Icon icon = Icon.createWithResource("android", android.R.drawable.stat_sys_phone_call);
            ShortcutInfo speed = new ShortcutInfo.Builder(c, "speed").setShortLabel("Quay số nhanh").setLongLabel("Quay số nhanh")
                    .setIcon(icon).setIntent(new Intent(c, MainActivity.class).setAction(ACTION_SPEED)).setRank(0).build();
            sm.addDynamicShortcuts(Collections.singletonList(speed));
        } catch (Throwable ignored) {}
    }

    /** Telecom asks the default phone app to show missed calls (after a call is missed, and after a restart). */
    public static class Receiver extends BroadcastReceiver {
        @Override public void onReceive(Context context, Intent intent) {
            String a = intent.getAction();
            if (ACTION_CLEAR.equals(a)) { clear(context); return; }
            PendingResult r = goAsync();
            new Thread(() -> {
                try { update(context); } finally { r.finish(); }
            }).start();
        }
    }
}
