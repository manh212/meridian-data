package com.khiemthi.dienthoai;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.ContactsContract;
import android.provider.MediaStore;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Sao lưu tự động: every day or every week, at night, the call log and the contacts are saved to files like the
 * Sao lưu items do (the app's folder, and a copy in Download/Dien thoai Meridian). The newest copies are kept.
 */
public class AutoBackup extends BroadcastReceiver {
    static final int OFF = 0, DAILY = 1, WEEKLY = 2;
    static final String[] NAMES = {"Tắt", "Hằng ngày", "Hằng tuần"};
    static final int KEEP = 10;
    private static final String PREFS = "auto_backup";

    static int mode(Context c) { return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt("mode", OFF); }
    static long last(Context c) { return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong("last", 0); }

    static void setMode(Context c, int mode) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt("mode", mode).apply();
        schedule(c);
    }

    /** Checks twice a day whether a backup is due (inexact, so it costs no battery). */
    static void schedule(Context c) {
        AlarmManager am = c.getSystemService(AlarmManager.class);
        if (am == null) return;
        PendingIntent pi = PendingIntent.getBroadcast(c, 0, new Intent(c, AutoBackup.class), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        am.cancel(pi);
        if (mode(c) == OFF) return;
        am.setInexactRepeating(AlarmManager.RTC, System.currentTimeMillis() + AlarmManager.INTERVAL_HOUR, AlarmManager.INTERVAL_HALF_DAY, pi);
    }

    @Override public void onReceive(Context context, Intent intent) {
        Context c = context.getApplicationContext();
        if (intent != null && Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) {
            CallbackAlarm.rescheduleAll(c);
        }
        int mode = mode(c);
        if (mode == OFF) return;
        long every = mode == DAILY ? 24 * 3600_000L : 7 * 24 * 3600_000L;
        if (System.currentTimeMillis() - last(c) < every - 3600_000L) return;
        PendingResult r = goAsync();
        new Thread(() -> {
            try { run(c); } finally { r.finish(); }
        }).start();
    }

    /** Backs up now. Returns what was done, for the screen. */
    static String run(Context c) {
        StringBuilder out = new StringBuilder();
        boolean any = false;
        try {
            if (c.checkSelfPermission(android.Manifest.permission.READ_CALL_LOG) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                out.append(BackupStore.backupCalls(c)).append("\n");
                any = true;
            }
            if (c.checkSelfPermission(android.Manifest.permission.READ_CONTACTS) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                out.append(BackupStore.backupContacts(c, cards(c))).append("\n");
                any = true;
            }
        } catch (Exception e) {
            out.append("Lỗi khi sao lưu: ").append(e.getMessage());
        }
        if (any) c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putLong("last", System.currentTimeMillis()).apply();
        prune(c, BackupStore.CALLS_PREFIX);
        prune(c, BackupStore.CONTACTS_PREFIX);
        return out.toString().trim();
    }

    /** All contacts with their numbers. */
    static List<Backup.Card> cards(Context c) {
        Map<Long, Backup.Card> byId = new LinkedHashMap<>();
        try (Cursor cur = c.getContentResolver().query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                new String[]{ContactsContract.CommonDataKinds.Phone.CONTACT_ID, ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                        ContactsContract.CommonDataKinds.Phone.NUMBER}, null, null, ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " ASC")) {
            while (cur != null && cur.moveToNext()) {
                Backup.Card card = byId.get(cur.getLong(0));
                if (card == null) {
                    card = new Backup.Card();
                    card.name = cur.getString(1) == null ? "" : cur.getString(1);
                    byId.put(cur.getLong(0), card);
                }
                String n = cur.getString(2);
                if (n != null && !card.numbers.contains(n)) card.numbers.add(n);
            }
        }
        return new ArrayList<>(byId.values());
    }

    /** Keeps the newest copies of one kind, in the app's folder and in Download. */
    private static void prune(Context c, String prefix) {
        List<File> files = BackupStore.files(c, prefix);
        for (int i = KEEP; i < files.size(); i++) //noinspection ResultOfMethodCallIgnored
            files.get(i).delete();
        List<Uri> all = latest(c, prefix, 1000);
        for (int k = KEEP; k < all.size(); k++) try { c.getContentResolver().delete(all.get(k), null, null); } catch (Exception ignored) {}
    }

    /** The newest copies of one kind that the app put in Download (Android 10 and later). */
    static List<Uri> latest(Context c, String prefix, int max) {
        List<Uri> out = new ArrayList<>();
        if (Build.VERSION.SDK_INT < 29) return out;
        try (Cursor cur = c.getContentResolver().query(MediaStore.Downloads.EXTERNAL_CONTENT_URI, new String[]{MediaStore.MediaColumns._ID},
                MediaStore.MediaColumns.RELATIVE_PATH + " LIKE ? AND " + MediaStore.MediaColumns.DISPLAY_NAME + " LIKE ?",
                new String[]{Environment.DIRECTORY_DOWNLOADS + "/" + BackupStore.DOWNLOAD_FOLDER + "%", prefix + "%"},
                MediaStore.MediaColumns.DATE_ADDED + " DESC")) {
            while (cur != null && cur.moveToNext() && out.size() < max)
                out.add(ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cur.getLong(0)));
        } catch (Exception ignored) {}
        return out;
    }
}
