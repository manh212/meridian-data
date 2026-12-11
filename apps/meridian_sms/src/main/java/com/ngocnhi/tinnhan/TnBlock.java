package com.ngocnhi.tinnhan;

import android.content.ContentValues;
import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * CHẶN TIN NHẮN
 *  - Chặn theo người gửi: số điện thoại hoặc tên tổng đài (ví dụ Shopee).
 *  - Chặn theo từ khoá trong nội dung (ví dụ "vay tiền"), gõ không dấu cũng khớp.
 *  - Tin bị chặn không vào hộp thư, không thông báo; được cất riêng 30 ngày để xem lại hoặc đưa trở lại.
 */
public class TnBlock {

    public static final long KEEP_MS = 30L * 86400000L;

    // ----- Người gửi -----

    private static String senderKey(String address) {
        String n = Tn.norm(address);
        return Tn.isPhone(address) ? n : Tn.fold(n).replaceAll("\\s+", "");
    }

    public static Set<String> senders(Context c) {
        return new HashSet<>(Tn.prefs(c).getStringSet("blocked", new HashSet<String>()));
    }

    public static boolean isBlockedSender(Context c, String address) {
        return address != null && senders(c).contains(senderKey(address));
    }

    public static void setBlocked(Context c, String address, boolean on) {
        Set<String> s = senders(c);
        if (on) s.add(senderKey(address));
        else s.remove(senderKey(address));
        Tn.prefs(c).edit().putStringSet("blocked", s).apply();
    }

    /** Danh sách người gửi đã chặn, dạng gốc để hiển thị. */
    public static List<String> senderList(Context c) {
        List<String> out = new ArrayList<>(senders(c));
        java.util.Collections.sort(out);
        return out;
    }

    // ----- Từ khoá -----

    public static List<String> keywords(Context c) {
        return Tn.list(c, "block_words", new String[0]);
    }

    public static void saveKeywords(Context c, List<String> w) {
        Tn.saveList(c, "block_words", w);
    }

    /** Từ khoá khớp với nội dung, hoặc null. */
    public static String matchKeyword(Context c, String body) {
        String f = Tn.fold(body);
        for (String w : keywords(c)) {
            String k = Tn.fold(w).trim();
            if (k.length() > 0 && f.contains(k)) return w;
        }
        return null;
    }

    /**
     * Lý do chặn tin này, hoặc null nếu không chặn.
     * Người trong danh bạ chỉ bị chặn khi chính họ bị chặn; không bị lọc tin rác hay từ khoá.
     */
    public static String reason(Context c, String address, String body) {
        if (isBlockedSender(c, address)) return "người gửi đã chặn";
        if (Tn.contactName(c, address) != null) return null;
        String w = matchKeyword(c, body);
        if (w != null) return "có từ " + w;
        android.content.SharedPreferences p = Tn.prefs(c);
        if (p.getBoolean("spam_scam", true) && TnSmart.scam(address, body) != null) return "tin rác, có thể lừa đảo";
        if (p.getBoolean("spam_link", false) && Tn.isPhone(address) && !TnSmart.links(body).isEmpty()) {
            return "tin rác, số lạ gửi liên kết";
        }
        if (p.getBoolean("spam_promo", false) && TnSmart.category(address, body) == TnSmart.CAT_PROMO
                && TnSmart.otp(body) == null) return "tin rác, quảng cáo";
        return null;
    }

    // ----- Tin bị chặn (cất riêng) -----

    private static File file(Context c) {
        return new File(c.getFilesDir(), "tin_bi_chan.json");
    }

    private static synchronized JSONArray load(Context c) {
        File f = file(c);
        if (!f.exists()) return new JSONArray();
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] b = new byte[(int) f.length()];
            int got = 0;
            while (got < b.length) {
                int n = in.read(b, got, b.length - got);
                if (n < 0) break;
                got += n;
            }
            return new JSONArray(new String(b, 0, got, "UTF-8"));
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    private static synchronized void save(Context c, JSONArray a) {
        try {
            File tmp = new File(c.getFilesDir(), "tin_bi_chan.tmp");
            try (FileOutputStream os = new FileOutputStream(tmp)) {
                os.write(a.toString().getBytes("UTF-8"));
            }
            tmp.renameTo(file(c));
        } catch (Exception e) {
            TnInit.log(c, "Lưu tin bị chặn", TnInit.stack(e), false);
        }
    }

    private static long seq = System.currentTimeMillis() * 10 + 5;

    private static synchronized long nextId() {
        return ++seq;
    }

    /** Cất một tin bị chặn. */
    public static synchronized void keep(Context c, String address, String body, String why) {
        JSONArray a = load(c);
        long now = System.currentTimeMillis();
        try {
            JSONObject o = new JSONObject();
            o.put("tid", nextId());
            o.put("address", address);
            o.put("body", body);
            o.put("date", now);
            o.put("deleted", now);
            o.put("type", TnSms.TYPE_IN);
            o.put("why", why);
            a.put(o);
        } catch (Exception ignored) {
        }
        // Bỏ tin quá 30 ngày
        JSONArray keep = new JSONArray();
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o != null && now - o.optLong("date") < KEEP_MS) keep.put(o);
        }
        save(c, keep);
    }

    public static List<TnTrash.Entry> list(Context c) {
        JSONArray a = load(c);
        List<TnTrash.Entry> out = new ArrayList<>();
        long now = System.currentTimeMillis();
        for (int i = a.length() - 1; i >= 0; i--) {
            JSONObject o = a.optJSONObject(i);
            if (o == null || now - o.optLong("date") >= KEEP_MS) continue;
            TnTrash.Entry e = new TnTrash.Entry();
            e.tid = o.optLong("tid");
            e.address = o.optString("address");
            e.body = o.optString("body");
            e.date = o.optLong("date");
            e.deleted = e.date;
            e.type = TnSms.TYPE_IN;
            e.why = o.optString("why");
            out.add(e);
        }
        return out;
    }

    public static int count(Context c) {
        return list(c).size();
    }

    /** Đưa tin bị chặn trở lại hộp thư (chưa đọc). Trả về số tin. */
    public static int restore(Context c, TnTrash.Pick p) {
        JSONArray a = load(c), keep = new JSONArray();
        int n = 0;
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            TnTrash.Entry e = new TnTrash.Entry();
            e.tid = o.optLong("tid");
            e.address = o.optString("address");
            e.body = o.optString("body");
            e.date = o.optLong("date");
            if (p.ok(e) && insert(c, e)) n++;
            else keep.put(o);
        }
        save(c, keep);
        TnNotify.updateBadge(c);
        return n;
    }

    private static boolean insert(Context c, TnTrash.Entry e) {
        try {
            ContentValues v = new ContentValues();
            v.put("address", e.address);
            v.put("body", e.body);
            v.put("date", e.date);
            v.put("type", TnSms.TYPE_IN);
            v.put("read", 0);
            v.put("seen", 1);
            return c.getContentResolver().insert(TnSms.SMS, v) != null;
        } catch (Exception ex) {
            return false;
        }
    }

    public static int forget(Context c, TnTrash.Pick p) {
        JSONArray a = load(c), keep = new JSONArray();
        int n = 0;
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            TnTrash.Entry e = new TnTrash.Entry();
            e.tid = o.optLong("tid");
            e.address = o.optString("address");
            if (p.ok(e)) n++;
            else keep.put(o);
        }
        save(c, keep);
        return n;
    }
}
