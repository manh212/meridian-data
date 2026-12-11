package com.khiemthi.dienthoai;

import android.content.ContentProviderOperation;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.CallLog;
import android.provider.ContactsContract;
import android.provider.MediaStore;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Backups go to the app's data folder (Android/data/com.khiemthi.dienthoai/files/SaoLuu),
 * plus a copy in Download/Dien thoai Meridian, because Android deletes the data folder when the app is uninstalled.
 * Runs on a background thread.
 */
final class BackupStore {
    private BackupStore() {}

    static final String CALLS_PREFIX = "cuoc-goi-", CONTACTS_PREFIX = "danh-ba-";
    static final String DOWNLOAD_FOLDER = "Dien thoai Meridian";

    static File dir(Context c) {
        File d = new File(c.getExternalFilesDir(null), "SaoLuu");
        if (!d.isDirectory()) d.mkdirs();
        return d;
    }

    static String dirLabel() { return "Thư mục SaoLuu trong dữ liệu ứng dụng Meridian"; }

    private static String stamp() { return new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date()); }

    /** Every file of one kind, newest first. */
    static List<File> files(Context c, String prefix) {
        File[] all = dir(c).listFiles((d, name) -> name.startsWith(prefix));
        List<File> out = new ArrayList<>(all == null ? new ArrayList<>() : Arrays.asList(all));
        out.sort((a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        return out;
    }

    // ---------- backup ----------

    static String backupCalls(Context c) throws Exception {
        List<Backup.CallRow> rows = new ArrayList<>();
        String[] cols = {CallLog.Calls.NUMBER, CallLog.Calls.CACHED_NAME, CallLog.Calls.TYPE, CallLog.Calls.DATE, CallLog.Calls.DURATION};
        try (Cursor cur = c.getContentResolver().query(CallLog.Calls.CONTENT_URI, cols, null, null, CallLog.Calls.DATE + " DESC")) {
            while (cur != null && cur.moveToNext()) {
                Backup.CallRow r = new Backup.CallRow();
                r.number = cur.getString(0) == null ? "" : cur.getString(0);
                r.name = cur.getString(1) == null ? "" : cur.getString(1);
                r.type = cur.getInt(2); r.date = cur.getLong(3); r.duration = cur.getLong(4);
                rows.add(r);
            }
        }
        String name = CALLS_PREFIX + stamp() + ".csv";
        // the BOM lets Excel show Vietnamese names correctly
        save(c, name, "﻿" + Backup.callsCsv(rows), "text/csv");
        return "Đã sao lưu " + rows.size() + " cuộc gọi vào tệp " + name + ".";
    }

    static String backupContacts(Context c, List<Backup.Card> cards) throws Exception {
        String name = CONTACTS_PREFIX + stamp() + ".vcf";
        save(c, name, Backup.contactsVcf(cards), "text/x-vcard");
        return "Đã sao lưu " + cards.size() + " liên hệ vào tệp " + name + ".";
    }

    private static void save(Context c, String name, String text, String mime) throws Exception {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        try (OutputStream out = new FileOutputStream(new File(dir(c), name))) { out.write(bytes); }
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                ContentValues v = new ContentValues();
                v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
                v.put(MediaStore.MediaColumns.MIME_TYPE, mime);
                v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/" + DOWNLOAD_FOLDER);
                Uri item = c.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                if (item != null) try (OutputStream out = c.getContentResolver().openOutputStream(item)) { if (out != null) out.write(bytes); }
            } catch (Exception ignored) {
                // the copy in the data folder is already saved
            }
        }
    }

    static String read(Context c, Uri uri) throws Exception {
        try (InputStream in = c.getContentResolver().openInputStream(uri)) {
            if (in == null) throw new IllegalStateException("Không mở được tệp");
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            byte[] chunk = new byte[16384];
            int n;
            while ((n = in.read(chunk)) > 0) {
                buf.write(chunk, 0, n);
                if (buf.size() > 50 * 1024 * 1024) throw new IllegalStateException("Tệp quá lớn");
            }
            return new String(buf.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    // ---------- restore ----------

    /** Adds the calls that are not in the call log yet (same number at the same moment counts as present). */
    static String restoreCalls(Context c, String text) {
        List<Backup.CallRow> rows = Backup.parseCallsCsv(text);
        if (rows.isEmpty()) return "Tệp không có cuộc gọi nào, hoặc không phải tệp sao lưu cuộc gọi.";
        Set<String> present = new HashSet<>();
        try (Cursor cur = c.getContentResolver().query(CallLog.Calls.CONTENT_URI, new String[]{CallLog.Calls.NUMBER, CallLog.Calls.DATE}, null, null, null)) {
            while (cur != null && cur.moveToNext()) present.add(PhoneNumbers.key(cur.getString(0)) + "@" + cur.getLong(1) / 1000);
        }
        int added = 0, skipped = 0;
        for (Backup.CallRow r : rows) {
            String k = PhoneNumbers.key(r.number) + "@" + r.date / 1000;
            if (!present.add(k)) { skipped++; continue; }
            ContentValues v = new ContentValues();
            v.put(CallLog.Calls.NUMBER, r.number);
            if (!r.name.isEmpty()) v.put(CallLog.Calls.CACHED_NAME, r.name);
            v.put(CallLog.Calls.TYPE, r.type);
            v.put(CallLog.Calls.DATE, r.date);
            v.put(CallLog.Calls.DURATION, r.duration);
            v.put(CallLog.Calls.NEW, 0);
            try { if (c.getContentResolver().insert(CallLog.Calls.CONTENT_URI, v) != null) added++; } catch (Exception e) { skipped++; }
        }
        return "Đã khôi phục " + added + " cuộc gọi" + (skipped > 0 ? ", bỏ qua " + skipped + " cuộc gọi đã có" : "") + ".";
    }

    /** Adds the contacts whose numbers are not in the phone yet: one number stays one contact. */
    static String restoreContacts(Context c, String text, Set<String> numberKeys, Set<String> names) throws Exception {
        List<Backup.Card> cards = Backup.parseVcf(text);
        if (cards.isEmpty()) return "Tệp không có liên hệ nào, hoặc không phải tệp danh bạ (.vcf).";
        ArrayList<ContentProviderOperation> ops = new ArrayList<>();
        int added = 0, skipped = 0;
        for (Backup.Card card : cards) {
            boolean known = card.numbers.isEmpty() ? names.contains(MainActivity.fold(card.name)) : true;
            for (String n : card.numbers) if (!numberKeys.contains(PhoneNumbers.key(n))) known = false;
            if (known) { skipped++; continue; }
            for (String n : card.numbers) numberKeys.add(PhoneNumbers.key(n));
            names.add(MainActivity.fold(card.name));
            int back = ops.size();
            ops.add(ContentProviderOperation.newInsert(ContactsContract.RawContacts.CONTENT_URI)
                    .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, null)
                    .withValue(ContactsContract.RawContacts.ACCOUNT_NAME, null).build());
            ops.add(ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                    .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, back)
                    .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE)
                    .withValue(ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, card.name.isEmpty() ? PhoneNumbers.pretty(card.numbers.get(0)) : card.name).build());
            for (String n : card.numbers) {
                ops.add(ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                        .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, back)
                        .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE)
                        .withValue(ContactsContract.CommonDataKinds.Phone.NUMBER, n)
                        .withValue(ContactsContract.CommonDataKinds.Phone.TYPE, ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE).build());
            }
            added++;
            if (ops.size() > 300) { c.getContentResolver().applyBatch(ContactsContract.AUTHORITY, ops); ops.clear(); }
        }
        if (!ops.isEmpty()) c.getContentResolver().applyBatch(ContactsContract.AUTHORITY, ops);
        return "Đã khôi phục " + added + " liên hệ" + (skipped > 0 ? ", bỏ qua " + skipped + " liên hệ đã có trong máy" : "") + ".";
    }
}
