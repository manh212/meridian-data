package com.khiemthi.dienthoai;

import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.os.Build;
import android.provider.BlockedNumberContract;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Chặn số: a blocked number can neither call in nor be called. Kept by the app and, while it is the
 * default phone app, copied to the phone's own block list so the network call is refused before it rings.
 * Also "lọc cuộc gọi": hidden numbers, foreign numbers, numbers not in the contacts, chosen prefixes.
 */
final class BlockList {
    private BlockList() {}

    static final class Entry {
        final String number, name;
        Entry(String number, String name) { this.number = number; this.name = name == null ? "" : name; }
        String label() { return name.isEmpty() ? PhoneNumbers.pretty(number) : name + ", " + PhoneNumbers.pretty(number); }
    }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("blocked", Context.MODE_PRIVATE); }

    static boolean isEmergency(String number) {
        String n = PhoneNumbers.clean(number);
        for (String[] e : Emergency.NUMBERS) if (e[0].equals(n)) return true;
        return n.equals("112") || n.equals("113") || n.equals("114") || n.equals("115") || n.equals("911");
    }

    static boolean isBlocked(Context c, String number) {
        if (number == null || PhoneNumbers.clean(number).isEmpty() || isEmergency(number)) return false;
        return prefs(c).contains(PhoneNumbers.key(number));
    }

    static void add(Context c, String number, String name) {
        String n = PhoneNumbers.clean(number);
        if (n.isEmpty() || isEmergency(n)) return;
        prefs(c).edit().putString(PhoneNumbers.key(n), n + "\t" + (name == null ? "" : name)).apply();
        if (systemAllowed(c)) {
            try {
                ContentValues v = new ContentValues();
                v.put(BlockedNumberContract.BlockedNumbers.COLUMN_ORIGINAL_NUMBER, n);
                c.getContentResolver().insert(BlockedNumberContract.BlockedNumbers.CONTENT_URI, v);
            } catch (Exception ignored) {}
        }
    }

    static void remove(Context c, String number) {
        prefs(c).edit().remove(PhoneNumbers.key(number)).apply();
        if (systemAllowed(c)) {
            try { BlockedNumberContract.unblock(c, PhoneNumbers.clean(number)); } catch (Exception ignored) {}
            try { BlockedNumberContract.unblock(c, PhoneNumbers.national(number)); } catch (Exception ignored) {}
        }
    }

    /** The app's list plus numbers blocked in the phone's own settings, one entry per number. */
    static List<Entry> all(Context c) {
        Map<String, Entry> out = new LinkedHashMap<>();
        for (Object v : prefs(c).getAll().values()) {
            String[] p = String.valueOf(v).split("\t", 2);
            out.put(PhoneNumbers.key(p[0]), new Entry(p[0], p.length > 1 ? p[1] : ""));
        }
        if (systemAllowed(c)) {
            try (Cursor cur = c.getContentResolver().query(BlockedNumberContract.BlockedNumbers.CONTENT_URI,
                    new String[]{BlockedNumberContract.BlockedNumbers.COLUMN_ORIGINAL_NUMBER}, null, null, null)) {
                while (cur != null && cur.moveToNext()) {
                    String n = cur.getString(0);
                    if (n == null || n.isEmpty()) continue;
                    String k = PhoneNumbers.key(n);
                    if (!out.containsKey(k)) {
                        out.put(k, new Entry(n, ""));
                        prefs(c).edit().putString(k, PhoneNumbers.clean(n) + "\t").apply();
                    }
                }
            } catch (Exception ignored) {}
        }
        return new ArrayList<>(out.values());
    }

    private static boolean systemAllowed(Context c) {
        if (Build.VERSION.SDK_INT < 24) return false;
        try { return BlockedNumberContract.canCurrentUserBlockNumbers(c) && SettingsActivity.isDefaultDialer(c); }
        catch (Exception e) { return false; }
    }

    static List<String> prefixes(String saved) {
        List<String> out = new ArrayList<>();
        if (saved == null) return out;
        for (String p : saved.split("[,;\\s]+")) {
            String n = PhoneNumbers.clean(p);
            if (!n.isEmpty() && !out.contains(n)) out.add(n);
        }
        return out;
    }

    /**
     * Why this incoming call is blocked, or null to let it ring. Pure, so it is checked without a phone.
     * @param inContacts whether the number is saved in the contacts
     */
    static String reason(String number, boolean blocked, boolean inContacts, boolean hidden, boolean foreign,
                         boolean unknown, boolean prefixOn, List<String> prefixes) {
        String n = PhoneNumbers.clean(number);
        if (!n.isEmpty() && isEmergency(n)) return null;
        if (n.isEmpty()) return hidden ? "số ẩn" : null;
        if (blocked) return "số trong danh sách chặn";
        if (inContacts) return null;
        if (foreign && isForeign(n)) return "số nước ngoài";
        if (prefixOn) {
            String nat = PhoneNumbers.national(n);
            for (String p : prefixes) {
                String pn = PhoneNumbers.national(p);
                if (n.startsWith(p) || nat.startsWith(pn)) return "đầu số " + p;
            }
        }
        if (unknown) return "số không có trong danh bạ";
        return null;
    }

    static boolean isForeign(String number) {
        String n = PhoneNumbers.clean(number);
        if (n.startsWith("+")) return !n.startsWith("+84");
        if (n.startsWith("00")) return !n.startsWith("0084");
        return false;
    }

    /** reason(...) with the saved settings. */
    static String reason(Context c, String number, boolean hidden) {
        String n = hidden ? "" : number == null ? "" : number;
        boolean inContacts = !n.isEmpty() && !CallManager.lookupName(c, n).isEmpty();
        return reason(n, isBlocked(c, n), inContacts, Prefs.bool(c, Prefs.BLOCK_HIDDEN), Prefs.bool(c, Prefs.BLOCK_FOREIGN),
                Prefs.bool(c, Prefs.BLOCK_UNKNOWN)   // without the contacts permission every number would look unknown
                        && c.checkSelfPermission(android.Manifest.permission.READ_CONTACTS) == android.content.pm.PackageManager.PERMISSION_GRANTED,
                Prefs.bool(c, Prefs.BLOCK_PREFIX_ON), prefixes(Prefs.text(c, Prefs.BLOCK_PREFIXES)));
    }

    static String describe(String number, String reason) {
        String who = number == null || PhoneNumbers.clean(number).isEmpty() ? "số ẩn" : PhoneNumbers.pretty(number);
        return "Đã chặn cuộc gọi từ " + who + (reason == null ? "" : " (" + reason.toLowerCase(Locale.ROOT) + ")");
    }
}
