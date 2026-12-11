package com.ngocnhi.tinnhan;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.provider.ContactsContract;
import android.provider.Telephony;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.Normalizer;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Các hàm dùng chung: cài đặt, tên danh bạ, cách đọc số điện thoại và thời gian. */
public class Tn {

    public static final String PREFS = "tin_nhan";

    /** Báo cho màn hình đang mở khi có tin mới hoặc trạng thái gửi đổi. */
    public interface Listener {
        /** Trả về true nếu màn hình đã xử lý (đang mở đúng cuộc trò chuyện): không cần hiện thông báo. */
        boolean onNewMessage(long threadId, String address, String body);

        void onChanged();
    }

    public static volatile Listener threadListener, listListener;

    public static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** Đã là ứng dụng tin nhắn mặc định chưa. Android 10 trở lên hỏi theo vai trò (chính xác hơn trên một số máy). */
    public static boolean isDefault(Context c) {
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                android.app.role.RoleManager rm = c.getSystemService(android.app.role.RoleManager.class);
                if (rm != null && rm.isRoleHeld(android.app.role.RoleManager.ROLE_SMS)) return true;
            } catch (Exception ignored) {
            }
        }
        try {
            return c.getPackageName().equals(Telephony.Sms.getDefaultSmsPackage(c));
        } catch (Exception e) {
            return false;
        }
    }

    // ----- Chữ -----

    public static String fold(String s) {
        if (s == null) return "";
        String n = Normalizer.normalize(s.toLowerCase(Locale.ROOT), Normalizer.Form.NFD);
        n = n.replaceAll("\\p{M}+", "");
        return n.replace('đ', 'd');
    }

    // ----- Số điện thoại -----

    /** Bỏ ký tự định dạng ẩn (LTR/RTL/NBSP), dấu cách, gạch nối, ngoặc để lấy chuỗi số gửi SMS. */
    public static String cleanDialable(String a) {
        if (a == null) return "";
        String s = a.replaceAll("[\\u200E\\u200F\\u202A-\\u202E\\u2066-\\u2069\\uFEFF\\u00A0]", "").trim();
        return s.replaceAll("[\\s\\-().]", "");
    }

    /** Chuẩn hoá để so sánh: bỏ dấu cách, ký tự ẩn, +84 thành 0. */
    public static String norm(String a) {
        if (a == null) return "";
        String s = a.replaceAll("[\\u200E\\u200F\\u202A-\\u202E\\u2066-\\u2069\\uFEFF\\u00A0]", "").trim();
        boolean digits = s.replaceAll("[\\s\\-().+]", "").matches("\\d+");
        if (!digits) return s;
        s = s.replaceAll("[\\s\\-().]", "");
        if (s.startsWith("+84")) s = "0" + s.substring(3);
        else if (s.startsWith("84") && s.length() >= 11) s = "0" + s.substring(2);
        return s;
    }

    public static boolean isPhone(String a) {
        String n = norm(a);
        return n.matches("\\+?\\d{8,15}");
    }

    /** Chấp nhận cả số di động, số quốc tế (+...) lẫn đầu số tổng đài ngắn (3–15 chữ số) để gửi SMS trực tiếp. */
    public static boolean isSmsRecipient(String a) {
        String c = cleanDialable(a);
        return c.matches("\\+?\\d{3,15}");
    }

    /** Cách đọc số: chia nhóm để trình đọc không đọc thành một con số lớn. 0912345678 thành 0912 345 678. */
    public static String spokenNumber(String a) {
        String n = norm(a);
        if (!n.matches("\\d{7,15}")) return a;
        if (n.length() == 10) return n.substring(0, 4) + " " + n.substring(4, 7) + " " + n.substring(7);
        if (n.length() == 11) return n.substring(0, 4) + " " + n.substring(4, 7) + " " + n.substring(7);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n.length(); i++) {
            if (i > 0 && i % 3 == 0) sb.append(' ');
            sb.append(n.charAt(i));
        }
        return sb.toString();
    }

    private static final Map<String, String> nameCache = new HashMap<>();

    public static void clearNames() {
        synchronized (nameCache) {
            nameCache.clear();
        }
    }

    /** Tên trong danh bạ, hoặc null. */
    public static String contactName(Context c, String address) {
        if (address == null || address.length() == 0) return null;
        String key = norm(address);
        synchronized (nameCache) {
            if (nameCache.containsKey(key)) return nameCache.get(key);
        }
        String name = null;
        if (isPhone(address)) {
            Cursor cu = null;
            try {
                Uri u = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(address));
                cu = c.getContentResolver().query(u, new String[]{ContactsContract.PhoneLookup.DISPLAY_NAME}, null, null, null);
                if (cu != null && cu.moveToFirst()) name = cu.getString(0);
            } catch (Exception ignored) {
            } finally {
                if (cu != null) cu.close();
            }
        }
        synchronized (nameCache) {
            nameCache.put(key, name);
        }
        return name;
    }

    private static final String ALIAS_PREFIX = "alias_";

    /** Biệt danh / tên đọc riêng cho một số điện thoại hoặc tổng đài (C6), hoặc null nếu chưa đặt. */
    public static String alias(Context c, String address) {
        if (c == null || address == null || address.trim().isEmpty()) return null;
        String key = ALIAS_PREFIX + norm(address).toLowerCase(Locale.ROOT);
        String v = prefs(c).getString(key, null);
        return (v != null && !v.trim().isEmpty()) ? v.trim() : null;
    }

    /** Lưu hoặc xoá biệt danh đọc riêng cho một số điện thoại hoặc tổng đài (để trống để xoá). */
    public static void setAlias(Context c, String address, String name) {
        if (c == null || address == null || address.trim().isEmpty()) return;
        String key = ALIAS_PREFIX + norm(address).toLowerCase(Locale.ROOT);
        SharedPreferences.Editor ed = prefs(c).edit();
        if (name == null || name.trim().isEmpty()) {
            ed.remove(key);
        } else {
            ed.putString(key, name.trim());
        }
        ed.apply();
        clearNames();
    }

    /** Danh sách toàn bộ biệt danh đọc riêng đã lưu: mỗi phần tử là {đầu số/số, biệt danh}. */
    public static List<String[]> allAliases(Context c) {
        List<String[]> out = new ArrayList<>();
        if (c == null) return out;
        Map<String, ?> all = prefs(c).getAll();
        for (Map.Entry<String, ?> e : all.entrySet()) {
            if (!e.getKey().startsWith(ALIAS_PREFIX)) continue;
            Object val = e.getValue();
            if (!(val instanceof String)) continue;
            String name = ((String) val).trim();
            if (name.isEmpty()) continue;
            out.add(new String[]{e.getKey().substring(ALIAS_PREFIX.length()), name});
        }
        return out;
    }

    /** Tên hiển thị và đọc: ưu tiên biệt danh riêng, rồi tên danh bạ, rồi số chia nhóm hoặc tên tổng đài. */
    public static String display(Context c, String address) {
        if (address == null || address.length() == 0) return "Không rõ người gửi";
        String a = alias(c, address);
        if (a != null) return a;
        String n = contactName(c, address);
        return n != null ? n : spokenNumber(address);
    }

    // ----- Thời gian -----

    private static final String[] THU = {"Chủ nhật", "thứ Hai", "thứ Ba", "thứ Tư", "thứ Năm", "thứ Sáu", "thứ Bảy"};

    /** Thời gian ngắn gọn: 10:05, hôm qua 10:05, thứ Hai 10:05, 5/12 10:05, 5/12/2025. */
    public static String time(long ms) {
        Calendar now = Calendar.getInstance(), t = Calendar.getInstance();
        t.setTimeInMillis(ms);
        String hm = new SimpleDateFormat("HH:mm", Locale.US).format(new Date(ms));
        long dayNow = startOfDay(now.getTimeInMillis()), dayT = startOfDay(ms);
        long days = (dayNow - dayT) / 86400000L;
        if (days == 0) return hm;
        if (days == 1) return "hôm qua " + hm;
        if (days > 1 && days < 7) return THU[t.get(Calendar.DAY_OF_WEEK) - 1] + " " + hm;
        if (t.get(Calendar.YEAR) == now.get(Calendar.YEAR)) {
            return t.get(Calendar.DAY_OF_MONTH) + "/" + (t.get(Calendar.MONTH) + 1) + " " + hm;
        }
        return t.get(Calendar.DAY_OF_MONTH) + "/" + (t.get(Calendar.MONTH) + 1) + "/" + t.get(Calendar.YEAR);
    }

    /** Giờ dễ nghe: "14 giờ 30 chiều". */
    public static String clockSpoken(Calendar c) {
        int h = c.get(Calendar.HOUR_OF_DAY), m = c.get(Calendar.MINUTE);
        String buoi = h < 11 ? "sáng" : h < 13 ? "trưa" : h < 18 ? "chiều" : "tối";
        return h + " giờ" + (m > 0 ? " " + m : "") + " " + buoi;
    }

    /** Ngày dễ nghe: "hôm nay", "ngày mai, thứ Năm 10/12", "thứ Hai 14/12". */
    public static String daySpoken(Calendar c) {
        long days = (startOfDay(c.getTimeInMillis()) - startOfDay(System.currentTimeMillis())) / 86400000L;
        String d = THU[c.get(Calendar.DAY_OF_WEEK) - 1] + " " + c.get(Calendar.DAY_OF_MONTH) + "/" + (c.get(Calendar.MONTH) + 1);
        if (days == 0) return "hôm nay, " + d;
        if (days == 1) return "ngày mai, " + d;
        if (days == 2) return "ngày kia, " + d;
        return d;
    }

    /** "14 giờ 30 chiều, ngày mai, thứ Năm 10/12". */
    public static String whenSpoken(long ms) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(ms);
        return clockSpoken(c) + ", " + daySpoken(c);
    }

    public static String timeFull(long ms) {
        return new SimpleDateFormat("HH:mm, dd/MM/yyyy", Locale.US).format(new Date(ms));
    }

    private static long startOfDay(long ms) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(ms);
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    // ----- Danh sách lưu trong cài đặt (tin mẫu, mã nhà mạng...) -----

    public static List<String> list(Context c, String key, String[] defaults) {
        List<String> out = new ArrayList<>();
        String raw = prefs(c).getString(key, null);
        if (raw == null) {
            for (String d : defaults) out.add(d);
            return out;
        }
        try {
            JSONArray a = new JSONArray(raw);
            for (int i = 0; i < a.length(); i++) out.add(a.getString(i));
        } catch (Exception ignored) {
        }
        return out;
    }

    public static void saveList(Context c, String key, List<String> items) {
        JSONArray a = new JSONArray();
        for (String s : items) a.put(s);
        prefs(c).edit().putString(key, a.toString()).apply();
    }

    public static JSONArray jsonArray(Context c, String key) {
        try {
            return new JSONArray(prefs(c).getString(key, "[]"));
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    public static void saveJson(Context c, String key, JSONArray a) {
        prefs(c).edit().putString(key, a.toString()).commit();
    }

    /** Âm báo riêng của một người: -1 là âm báo mặc định. */
    public static int toneOf(Context c, String address) {
        return prefs(c).getInt("tone_" + norm(address), -1);
    }

    public static boolean pinned(Context c, String address) {
        return prefs(c).getBoolean("pin_" + norm(address), false);
    }

    public static int apiLevel() {
        return Build.VERSION.SDK_INT;
    }

    static JSONObject obj() {
        return new JSONObject();
    }
}
