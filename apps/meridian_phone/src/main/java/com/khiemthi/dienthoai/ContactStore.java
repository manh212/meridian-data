package com.khiemthi.dienthoai;

import android.accounts.Account;
import android.annotation.SuppressLint;
import android.content.ContentProviderOperation;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.ContactsContract;
import android.telephony.SubscriptionInfo;
import android.telephony.SubscriptionManager;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Where a contact is stored (Điện thoại, SIM, Google…): add to one place, delete from one place only,
 * and ask every account to sync again ("Đồng bộ danh bạ").
 */
final class ContactStore {
    private ContactStore() {}

    /** One storage place. type/name null = the phone itself. */
    static final class Place {
        final String type, name; final int simSlot, simSubId;   // simSlot >= 0 for a SIM card
        Place(String type, String name, int simSlot, int simSubId) { this.type = type; this.name = name; this.simSlot = simSlot; this.simSubId = simSubId; }
        boolean isSim() { return simSlot >= 0 || isSimType(type); }
    }

    /** One copy of a contact in one place. */
    static final class Copy {
        final long rawId; final String type, name, label;
        Copy(long rawId, String type, String name, String label) { this.rawId = rawId; this.type = type; this.name = name; this.label = label; }
    }

    static boolean isSimType(String type) {
        if (type == null) return false;
        String t = type.toLowerCase(Locale.ROOT);
        return t.contains("sim") || t.contains("icc") || t.contains("usim");
    }

    static boolean isPhoneType(String type) {
        if (type == null || type.isEmpty()) return true;
        String t = type.toLowerCase(Locale.ROOT);
        return t.contains("phone") || t.contains("local") || t.equals("com.android.contacts.default");
    }

    /** Spoken name of a storage place: "Điện thoại", "SIM", "Google (ten@gmail.com)", "Zalo"… */
    static String label(String type, String name) {
        if (isSimType(type)) return "SIM" + (name != null && name.matches(".*\\d.*") ? " " + name.replaceAll("\\D+", " ").trim() : "");
        if (isPhoneType(type)) return "Điện thoại";
        if ("com.google".equals(type)) return "Google" + (name == null || name.isEmpty() ? "" : " (" + name + ")");
        String t = type.toLowerCase(Locale.ROOT);
        if (t.contains("zing") || t.contains("zalo")) return "Zalo";
        if (t.contains("telegram")) return "Telegram";
        if (t.contains("whatsapp")) return "WhatsApp";
        if (t.contains("viber")) return "Viber";
        if (t.contains("samsung")) return "Tài khoản Samsung";
        if (t.contains("exchange")) return "Exchange" + (name == null ? "" : " (" + name + ")");
        return name == null || name.isEmpty() ? type : name;
    }

    /** Every account that keeps contacts on this phone (type, name), found from the stored contacts themselves. */
    static List<Account> accounts(Context c) {
        Map<String, Account> out = new LinkedHashMap<>();
        String[] cols = {ContactsContract.RawContacts.ACCOUNT_TYPE, ContactsContract.RawContacts.ACCOUNT_NAME};
        try (Cursor cur = c.getContentResolver().query(ContactsContract.RawContacts.CONTENT_URI, cols,
                ContactsContract.RawContacts.DELETED + "=0", null, null)) {
            while (cur != null && cur.moveToNext()) {
                String type = cur.getString(0), name = cur.getString(1);
                if (type == null || name == null || type.isEmpty() || name.isEmpty()) continue;
                out.put(type + "\n" + name, new Account(name, type));
            }
        } catch (Exception ignored) {}
        return new ArrayList<>(out.values());
    }

    /** Asks every contact account to sync now. Returns how many were asked. */
    static int sync(Context c) {
        int n = 0;
        for (Account a : accounts(c)) {
            if (isSimType(a.type) || isPhoneType(a.type)) continue;
            Bundle b = new Bundle();
            b.putBoolean(ContentResolver.SYNC_EXTRAS_MANUAL, true);
            b.putBoolean(ContentResolver.SYNC_EXTRAS_EXPEDITED, true);
            try { ContentResolver.requestSync(a, ContactsContract.AUTHORITY, b); n++; } catch (Exception ignored) {}
        }
        return n;
    }

    /** Places a new contact can be saved to: Điện thoại, each SIM, each Google account. */
    @SuppressLint("MissingPermission")
    static List<Place> places(Context c) {
        List<Place> out = new ArrayList<>();
        out.add(new Place(null, null, -1, -1));
        try {
            SubscriptionManager subs = (SubscriptionManager) c.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE);
            List<SubscriptionInfo> infos = SimCards.allowed(c) && subs != null ? subs.getActiveSubscriptionInfoList() : null;
            if (infos != null) for (SubscriptionInfo s : infos) out.add(new Place(null, null, s.getSimSlotIndex(), s.getSubscriptionId()));
        } catch (Exception ignored) {}
        for (Account a : accounts(c)) if ("com.google".equals(a.type)) out.add(new Place(a.type, a.name, -1, -1));
        return out;
    }

    static String placeLabel(Place p, int simCount) {
        if (p.simSlot >= 0) return simCount > 1 ? "SIM " + (p.simSlot + 1) : "SIM";
        return label(p.type, p.name);
    }

    /** Saves a contact. Returns true when the phone accepted it. */
    static boolean add(Context c, Place p, String name, String number) {
        if (p.simSlot >= 0) return addToSim(c, p.simSubId, name, number);
        ArrayList<ContentProviderOperation> ops = new ArrayList<>();
        ops.add(ContentProviderOperation.newInsert(ContactsContract.RawContacts.CONTENT_URI)
                .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, p.type)
                .withValue(ContactsContract.RawContacts.ACCOUNT_NAME, p.name).build());
        ops.add(ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE)
                .withValue(ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, name).build());
        if (number != null && !number.isEmpty()) {
            ops.add(ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                    .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                    .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE)
                    .withValue(ContactsContract.CommonDataKinds.Phone.NUMBER, number)
                    .withValue(ContactsContract.CommonDataKinds.Phone.TYPE, ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE).build());
        }
        try { c.getContentResolver().applyBatch(ContactsContract.AUTHORITY, ops); return true; }
        catch (Exception e) { return false; }
    }

    /** The SIM phone book (ADN). Names longer than the SIM allows are cut by the phone. */
    static boolean addToSim(Context c, int subId, String name, String number) {
        ContentValues v = new ContentValues();
        v.put("tag", name);
        v.put("number", number);
        Uri[] tries = subId >= 0
                ? new Uri[]{Uri.parse("content://icc/adn/subId/" + subId), Uri.parse("content://icc/adn")}
                : new Uri[]{Uri.parse("content://icc/adn")};
        for (Uri u : tries) {
            try { if (c.getContentResolver().insert(u, v) != null) return true; } catch (Exception ignored) {}
        }
        return false;
    }

    /** Each stored copy (raw contact) of these merged contacts, with where it is stored. */
    static List<Copy> copies(Context c, List<Long> contactIds) {
        List<Copy> out = new ArrayList<>();
        String[] cols = {ContactsContract.RawContacts._ID, ContactsContract.RawContacts.ACCOUNT_TYPE, ContactsContract.RawContacts.ACCOUNT_NAME};
        for (Long id : contactIds) {
            try (Cursor cur = c.getContentResolver().query(ContactsContract.RawContacts.CONTENT_URI, cols,
                    ContactsContract.RawContacts.CONTACT_ID + "=? AND " + ContactsContract.RawContacts.DELETED + "=0",
                    new String[]{String.valueOf(id)}, null)) {
                while (cur != null && cur.moveToNext()) out.add(new Copy(cur.getLong(0), cur.getString(1), cur.getString(2), label(cur.getString(1), cur.getString(2))));
            } catch (Exception ignored) {}
        }
        return out;
    }

    /** Deletes one copy only: the same person saved elsewhere (another account, the SIM…) stays. */
    static boolean delete(Context c, Copy copy, String name, List<String> numbers) {
        int n = 0;
        try { n = c.getContentResolver().delete(ContentUrisCompat.raw(copy.rawId), null, null); } catch (Exception ignored) {}
        if (isSimType(copy.type)) {
            for (String number : numbers) {
                try {
                    String where = "tag='" + name.replace("'", "") + "' AND number='" + number + "'";
                    n += c.getContentResolver().delete(Uri.parse("content://icc/adn"), where, null);
                } catch (Exception ignored) {}
            }
        }
        return n > 0;
    }

    private static final class ContentUrisCompat {
        static Uri raw(long id) { return android.content.ContentUris.withAppendedId(ContactsContract.RawContacts.CONTENT_URI, id); }
    }
}
