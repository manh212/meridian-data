package com.khiemthi.dienthoai;

import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.provider.ContactsContract;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Zalo and Telegram.
 * "Tìm" opens the person by phone number (zalo.me/0912…, t.me/+84912…).
 * When the app has synced its friends into the phone's contacts, those contacts carry its own rows
 * ("Gọi thoại", "Nhắn tin"…): opening such a row calls or messages the person in that app directly.
 */
final class Messengers {
    private Messengers() {}

    static final String ZALO = "com.zing.zalo", TELEGRAM = "org.telegram.messenger";

    static final class Link {
        final String label; final long dataId; final String mimeType;
        Link(String label, long dataId, String mimeType) { this.label = label; this.dataId = dataId; this.mimeType = mimeType; }
    }

    /** Chỉ hiển thị Zalo / Telegram cho số điện thoại hợp lệ (từ 7 chữ số trở lên, bỏ tổng đài ngắn / số ẩn). */
    static boolean isValidForMessenger(String number) {
        if (number == null) return false;
        String digits = PhoneNumbers.national(number).replaceAll("[^0-9]", "");
        return digits.length() >= 7;
    }

    /** What a messenger's contact row does, from its type: "Gọi qua Telegram", "Gọi video qua Zalo", "Nhắn tin qua Telegram". */
    static String label(String mimeType, String accountType) {
        String m = mimeType == null ? "" : mimeType.toLowerCase(), a = accountType == null ? "" : accountType.toLowerCase();
        String app = m.contains("telegram") || a.startsWith("org.telegram") ? "Telegram" : m.contains("zalo") || a.startsWith("com.zing.zalo") ? "Zalo" : null;
        if (app == null) return null;
        if (m.contains("video")) return "Gọi video qua " + app;
        if (m.contains("call") || m.contains("voip") || m.contains("audio")) return "Gọi qua " + app;
        return "Nhắn tin qua " + app;
    }

    /** contact id → the Zalo/Telegram actions on it, one per kind. Needs READ_CONTACTS; runs on a background thread. */
    static Map<Long, List<Link>> load(Context c) {
        Map<Long, Map<String, Link>> byContact = new HashMap<>();
        String[] cols = {ContactsContract.Data._ID, ContactsContract.Data.CONTACT_ID, ContactsContract.Data.MIMETYPE, ContactsContract.RawContacts.ACCOUNT_TYPE};
        String where = ContactsContract.Data.MIMETYPE + " LIKE '%telegram%' OR " + ContactsContract.Data.MIMETYPE + " LIKE '%zalo%' OR "
                + ContactsContract.RawContacts.ACCOUNT_TYPE + " LIKE 'org.telegram%' OR " + ContactsContract.RawContacts.ACCOUNT_TYPE + " LIKE 'com.zing.zalo%'";
        try (Cursor cur = c.getContentResolver().query(ContactsContract.Data.CONTENT_URI, cols, where, null, null)) {
            while (cur != null && cur.moveToNext()) {
                String mime = cur.getString(2);
                if (mime == null || mime.startsWith("vnd.android.cursor.item/name") || mime.contains("phone_v2") || mime.contains("photo")) continue;
                String label = label(mime, cur.getString(3));
                if (label == null) continue;
                Map<String, Link> links = byContact.get(cur.getLong(1));
                if (links == null) { links = new LinkedHashMap<>(); byContact.put(cur.getLong(1), links); }
                if (!links.containsKey(label)) links.put(label, new Link(label, cur.getLong(0), mime));
            }
        } catch (Exception ignored) {
            // contacts provider refused: only the search actions remain
        }
        Map<Long, List<Link>> out = new HashMap<>();
        for (Map.Entry<Long, Map<String, Link>> e : byContact.entrySet()) out.put(e.getKey(), new ArrayList<>(e.getValue().values()));
        return out;
    }

    static boolean open(Context c, Link link) {
        if (c == null || link == null) return false;
        try {
            Uri uri = ContentUris.withAppendedId(ContactsContract.Data.CONTENT_URI, link.dataId);
            c.startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(uri, link.mimeType).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** 0912345678 → 84912345678. */
    static String international(String number) {
        String n = PhoneNumbers.national(number).replaceAll("[^0-9]", "");
        if (PhoneNumbers.clean(number).startsWith("+")) return PhoneNumbers.clean(number).substring(1).replaceAll("[^0-9]", "");
        if (n.startsWith("0") && !n.startsWith("00")) return "84" + n.substring(1);
        return n;
    }

    static String zaloUrl(String number) { return "https://zalo.me/" + PhoneNumbers.national(number).replaceAll("[^0-9]", ""); }

    static String telegramUrl(String number) { return "https://t.me/+" + international(number); }

    static boolean findInZalo(Context c, String number) {
        if (!isValidForMessenger(number)) return false;
        return openUrl(c, zaloUrl(number), ZALO);
    }

    static boolean findInTelegram(Context c, String number) {
        if (!isValidForMessenger(number)) return false;
        return openUrl(c, telegramUrl(number), TELEGRAM);
    }

    private static boolean openUrl(Context c, String url, String pkg) {
        if (c == null || url == null || url.isEmpty()) return false;
        Intent base = new Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        // Ưu tiên mở trực tiếp bằng ứng dụng nếu ứng dụng đó nhận intent URL; nếu không, mở qua trình duyệt/bộ xử lý mặc định.
        try {
            Intent direct = new Intent(base).setPackage(pkg);
            if (c.getPackageManager().resolveActivity(direct, 0) != null) {
                c.startActivity(direct);
                return true;
            }
        } catch (Throwable ignored) {}
        try {
            c.startActivity(base);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }
}
