package com.khiemthi.dienthoai;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

/**
 * Hẹn nhắc gọi lại đơn giản:
 * - Lưu nhẹ trong SharedPreferences, hẹn bằng AlarmManager qua CallNotifications.Receiver đã đăng ký sẵn trong host.
 * - Khi đến giờ sẽ hiện thông báo với 2 nút: Gọi ngay và Hoãn 15 phút.
 */
final class CallbackAlarm {
    private CallbackAlarm() {}

    static final String CHANNEL = "callback_reminders";
    static final String ACTION_FIRE = "com.khiemthi.dienthoai.CALLBACK_FIRE";
    static final String ACTION_SNOOZE = "com.khiemthi.dienthoai.CALLBACK_SNOOZE";
    static final String ACTION_DISMISS = "com.khiemthi.dienthoai.CALLBACK_DISMISS";
    static final String ACTION_CALL = "com.khiemthi.dienthoai.CALLBACK_CALL";
    static final String EXTRA_ID = "callback_id";
    static final String EXTRA_NUMBER = "callback_number";
    static final String EXTRA_NAME = "callback_name";

    static final int[] PRESET_MINUTES = {15, 30, 60, 120};
    static final String[] PRESET_LABELS = {"Sau 15 phút", "Sau 30 phút", "Sau 1 giờ", "Sau 2 giờ"};
    static final int SNOOZE_MINUTES = 15;

    private static final String PREFS = "callback_reminders";
    private static final String KEY_LIST = "items";
    private static final int NOTIFY_BASE = 4100;
    private static final String EXTRA_TICKET = "callback_ticket";

    // Activity and reminder receiver live in different processes. A private, one-use
    // marker binds the immutable notification action to the exact number we issued.
    private static File marker(File directory, int id, String number, String ticket) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(
                    (ticket + ":" + number).getBytes(StandardCharsets.UTF_8));
            String key = Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
            return new File(directory, "phone-callback-" + id + "-" + key);
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }

    private static void revoke(Context app, int id) {
        String prefix = "phone-callback-" + id + "-";
        File[] files = app.getNoBackupFilesDir().listFiles((dir, name) -> name.startsWith(prefix));
        if (files != null) for (File file : files) file.delete();
    }

    static String takeCall(Context app, Intent intent) {
        String ticket = intent.getStringExtra(EXTRA_TICKET);
        intent.removeExtra(EXTRA_TICKET);
        String number = intent.getStringExtra(EXTRA_NUMBER);
        return consumeTicket(app.getNoBackupFilesDir(), intent.getIntExtra(EXTRA_ID, -1), number, ticket)
                ? number : null;
    }

    static boolean authorizeTicket(File directory, int id, String number, String ticket) throws IOException {
        return marker(directory, id, number, ticket).createNewFile();
    }

    static boolean consumeTicket(File directory, int id, String number, String ticket) {
        if (ticket == null || ticket.length() != 36 || number == null || number.isEmpty()) return false;
        if (idFor(number) != id) return false;
        return marker(directory, id, number, ticket).delete();
    }

    static final class Reminder {
        final int id;
        final String number;
        final String name;
        final long dueAt;

        Reminder(int id, String number, String name, long dueAt) {
            this.id = id;
            this.number = number == null ? "" : number;
            this.name = name == null ? "" : name;
            this.dueAt = dueAt;
        }

        String display() {
            return !name.isEmpty() ? name : PhoneNumbers.pretty(number);
        }
    }

    static List<Reminder> list(Context c) {
        List<Reminder> out = new ArrayList<>();
        SharedPreferences p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String raw = p.getString(KEY_LIST, "");
        if (raw.isEmpty()) return out;
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                String num = o.optString("number", "");
                if (num.isEmpty()) continue;
                out.add(new Reminder(
                        o.optInt("id", idFor(num)),
                        num,
                        o.optString("name", ""),
                        o.optLong("dueAt", 0L)));
            }
        } catch (Exception ignored) {}
        return out;
    }

    private static void save(Context c, List<Reminder> items) {
        JSONArray arr = new JSONArray();
        for (Reminder r : items) {
            try {
                JSONObject o = new JSONObject();
                o.put("id", r.id);
                o.put("number", r.number);
                o.put("name", r.name);
                o.put("dueAt", r.dueAt);
                arr.put(o);
            } catch (Exception ignored) {}
        }
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_LIST, arr.toString()).apply();
    }

    static Reminder findForNumber(Context c, String number) {
        String key = PhoneNumbers.key(number);
        if (key.isEmpty()) return null;
        for (Reminder r : list(c)) {
            if (key.equals(PhoneNumbers.key(r.number))) return r;
        }
        return null;
    }

    static void schedule(Context c, String number, String name, long dueAt) {
        if (c == null || number == null || number.trim().isEmpty()) return;
        Context app = c.getApplicationContext();
        int id = idFor(number);
        String key = PhoneNumbers.key(number);
        List<Reminder> items = list(app);
        items.removeIf(r -> key.equals(PhoneNumbers.key(r.number)));
        Reminder next = new Reminder(id, PhoneNumbers.clean(number), name == null ? "" : name.trim(), dueAt);
        revoke(app, id);
        items.add(next);
        save(app, items);
        arm(app, next);
    }

    static void cancel(Context c, String number) {
        if (c == null || number == null || number.isEmpty()) return;
        Context app = c.getApplicationContext();
        String key = PhoneNumbers.key(number);
        List<Reminder> items = list(app);
        Reminder removed = null;
        for (int i = items.size() - 1; i >= 0; i--) {
            if (key.equals(PhoneNumbers.key(items.get(i).number))) {
                removed = items.remove(i);
            }
        }
        save(app, items);
        int id = removed != null ? removed.id : idFor(number);
        revoke(app, id);
        AlarmManager am = (AlarmManager) app.getSystemService(Context.ALARM_SERVICE);
        if (am != null) am.cancel(firePendingIntent(app, id, number, ""));
        NotificationManager nm = (NotificationManager) app.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) nm.cancel(NOTIFY_BASE + id);
    }

    static void rescheduleAll(Context c) {
        if (c == null) return;
        Context app = c.getApplicationContext();
        long now = System.currentTimeMillis();
        for (Reminder r : list(app)) {
            if (r.dueAt <= now) showNotification(app, r);
            else arm(app, r);
        }
    }

    static boolean handleAction(Context context, Intent intent) {
        if (context == null || intent == null) return false;
        String action = intent.getAction();
        if (!ACTION_FIRE.equals(action) && !ACTION_SNOOZE.equals(action) && !ACTION_DISMISS.equals(action)) {
            return false;
        }
        Context app = context.getApplicationContext();
        String number = intent.getStringExtra(EXTRA_NUMBER);
        String name = intent.getStringExtra(EXTRA_NAME);
        int id = intent.getIntExtra(EXTRA_ID, idFor(number));
        if (ACTION_FIRE.equals(action)) {
            if (number != null && !number.isEmpty()) {
                showNotification(app, new Reminder(id, number, name, System.currentTimeMillis()));
            }
            return true;
        }
        if (ACTION_SNOOZE.equals(action)) {
            NotificationManager nm = (NotificationManager) app.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.cancel(NOTIFY_BASE + id);
            if (number != null && !number.isEmpty()) {
                schedule(app, number, name, System.currentTimeMillis() + SNOOZE_MINUTES * 60_000L);
            }
            return true;
        }
        if (ACTION_DISMISS.equals(action)) {
            cancel(app, number);
            return true;
        }
        return false;
    }

    private static void arm(Context app, Reminder r) {
        AlarmManager am = (AlarmManager) app.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        PendingIntent pi = firePendingIntent(app, r.id, r.number, r.name);
        try {
            if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, r.dueAt, pi);
            } else if (Build.VERSION.SDK_INT >= 23) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, r.dueAt, pi);
            } else {
                am.setExact(AlarmManager.RTC_WAKEUP, r.dueAt, pi);
            }
        } catch (SecurityException e) {
            am.set(AlarmManager.RTC_WAKEUP, r.dueAt, pi);
        }
    }

    private static PendingIntent firePendingIntent(Context app, int id, String number, String name) {
        Intent i = new Intent(app, CallNotifications.Receiver.class)
                .setAction(ACTION_FIRE)
                .putExtra(EXTRA_ID, id)
                .putExtra(EXTRA_NUMBER, number)
                .putExtra(EXTRA_NAME, name);
        return PendingIntent.getBroadcast(app, NOTIFY_BASE + id, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static void showNotification(Context app, Reminder r) {
        NotificationManager nm = (NotificationManager) app.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL) == null) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "Nhắc gọi lại", NotificationManager.IMPORTANCE_HIGH);
            ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
            nm.createNotificationChannel(ch);
        }
        revoke(app, r.id);
        String ticket = UUID.randomUUID().toString();
        try {
            if (!authorizeTicket(app.getNoBackupFilesDir(), r.id, r.number, ticket)) return;
        } catch (IOException unavailable) {
            return;
        }
        Intent callIntent = new Intent(app, MainActivity.class)
                .setAction(ACTION_CALL)
                .putExtra(EXTRA_TICKET, ticket)
                .putExtra(EXTRA_NUMBER, r.number)
                .putExtra(EXTRA_NAME, r.name)
                .putExtra(EXTRA_ID, r.id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent callPi = PendingIntent.getActivity(app, NOTIFY_BASE + 1000 + r.id, callIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Intent snoozeIntent = new Intent(app, CallNotifications.Receiver.class)
                .setAction(ACTION_SNOOZE)
                .putExtra(EXTRA_ID, r.id)
                .putExtra(EXTRA_NUMBER, r.number)
                .putExtra(EXTRA_NAME, r.name);
        PendingIntent snoozePi = PendingIntent.getBroadcast(app, NOTIFY_BASE + 2000 + r.id, snoozeIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(app, CHANNEL)
                : new Notification.Builder(app);
        b.setSmallIcon(android.R.drawable.stat_sys_phone_call)
                .setContentTitle("Nhắc gọi lại")
                .setContentText(r.display())
                .setAutoCancel(true)
                .setContentIntent(callPi)
                .addAction(android.R.drawable.stat_sys_phone_call, "Gọi ngay", callPi)
                .addAction(android.R.drawable.ic_menu_recent_history, "Hoãn " + SNOOZE_MINUTES + " phút", snoozePi);
        try {
            nm.notify(NOTIFY_BASE + r.id, b.build());
        } catch (Exception ignored) {}
    }

    static int idFor(String number) {
        String k = PhoneNumbers.key(number);
        return Math.abs(k.hashCode() % 900);
    }
}
