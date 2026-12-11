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
 * XOÁ AN TOÀN
 *  - Thùng rác: tin bị xoá được cất 30 ngày, khôi phục được.
 *  - Hoàn tác: mỗi lần xoá là một "đợt", khôi phục cả đợt trong vài giây sau khi xoá.
 *  - Tin quan trọng: không bao giờ bị xoá hàng loạt hay tự dọn.
 *  - Tự dọn: mã OTP cũ, tin khuyến mãi cũ (vẫn vào thùng rác).
 */
public class TnTrash {

    public static final long KEEP_MS = 30L * 86400000L;

    public static class Entry {
        public long tid, batch, date, deleted;
        public String address, body;
        public int type;
        public boolean auto;
        public String why; // tin bị chặn: lý do
    }

    /** Kết quả một lần xoá. */
    public static class Result {
        public long batch;
        public int deleted, keptImportant;
        public final Set<String> senders = new HashSet<>();
    }

    // ----- Tin quan trọng -----

    public static String key(String address, long date) {
        return Tn.norm(address) + "|" + date;
    }

    public static boolean important(Context c, String address, long date) {
        return Tn.prefs(c).getStringSet("important", new HashSet<String>()).contains(key(address, date));
    }

    public static void setImportant(Context c, String address, long date, boolean on) {
        Set<String> s = new HashSet<>(Tn.prefs(c).getStringSet("important", new HashSet<String>()));
        if (on) s.add(key(address, date));
        else s.remove(key(address, date));
        Tn.prefs(c).edit().putStringSet("important", s).apply();
    }

    /** Mọi tin quan trọng, mới nhất trước. */
    public static List<TnSms.Msg> importantMessages(Context c) {
        Set<String> s = Tn.prefs(c).getStringSet("important", new HashSet<String>());
        List<TnSms.Msg> out = new ArrayList<>();
        if (s.isEmpty()) return out;
        for (TnSms.Msg m : TnSms.all(c)) if (s.contains(key(m.address, m.date))) out.add(m);
        java.util.Collections.reverse(out);
        return out;
    }

    // ----- Tệp thùng rác -----

    private static File file(Context c) {
        return new File(c.getFilesDir(), "thung_rac.json");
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
            File tmp = new File(c.getFilesDir(), "thung_rac.tmp");
            try (FileOutputStream os = new FileOutputStream(tmp)) {
                os.write(a.toString().getBytes("UTF-8"));
            }
            tmp.renameTo(file(c));
        } catch (Exception e) {
            TnInit.log(c, "Lưu thùng rác", TnInit.stack(e), false);
        }
    }

    private static Entry entry(JSONObject o) {
        Entry e = new Entry();
        e.tid = o.optLong("tid");
        e.batch = o.optLong("batch");
        e.address = o.optString("address");
        e.body = o.optString("body");
        e.date = o.optLong("date");
        e.type = o.optInt("type", TnSms.TYPE_IN);
        e.deleted = o.optLong("deleted");
        e.auto = o.optBoolean("auto");
        return e;
    }

    /** Tin trong thùng rác, mới xoá trước. */
    public static List<Entry> list(Context c) {
        JSONArray a = load(c);
        List<Entry> out = new ArrayList<>();
        for (int i = a.length() - 1; i >= 0; i--) {
            JSONObject o = a.optJSONObject(i);
            if (o != null) out.add(entry(o));
        }
        return out;
    }

    public static int count(Context c) {
        return load(c).length();
    }

    private static long seq = System.currentTimeMillis() * 10;

    private static synchronized long nextId() {
        return ++seq;
    }

    // ----- Xoá vào thùng rác -----

    /** Chuyển các tin vào thùng rác. Tin quan trọng được giữ lại. */
    public static Result trash(Context c, List<TnSms.Msg> msgs, boolean auto) {
        Result r = new Result();
        r.batch = nextId();
        JSONArray a = load(c);
        Set<Long> threads = new HashSet<>();
        long now = System.currentTimeMillis();
        for (TnSms.Msg m : msgs) {
            if (important(c, m.address, m.date)) {
                r.keptImportant++;
                continue;
            }
            if (!TnSms.deleteMessage(c, m.id)) continue;
            try {
                JSONObject o = new JSONObject();
                o.put("tid", nextId());
                o.put("batch", r.batch);
                o.put("address", m.address);
                o.put("body", m.body);
                o.put("date", m.date);
                o.put("type", m.type);
                o.put("deleted", now);
                o.put("auto", auto);
                a.put(o);
            } catch (Exception ignored) {
            }
            r.deleted++;
            r.senders.add(Tn.norm(m.address));
            threads.add(m.thread);
        }
        save(c, a);
        for (long t : threads) TnNotify.cancel(c, t);
        TnNotify.updateBadge(c);
        return r;
    }

    // ----- Khôi phục -----

    private static boolean insert(Context c, Entry e) {
        try {
            ContentValues v = new ContentValues();
            v.put("address", e.address);
            v.put("body", e.body);
            v.put("date", e.date);
            int type = e.type == TnSms.TYPE_OUTBOX || e.type == TnSms.TYPE_QUEUED ? TnSms.TYPE_FAILED : e.type;
            v.put("type", type);
            v.put("read", 1);
            v.put("seen", 1);
            return c.getContentResolver().insert(TnSms.SMS, v) != null;
        } catch (Exception ex) {
            return false;
        }
    }

    public interface Pick {
        boolean ok(Entry e);
    }

    /** Khôi phục các tin khớp điều kiện. Trả về số tin đã khôi phục. */
    public static int restore(Context c, Pick p) {
        JSONArray a = load(c), keep = new JSONArray();
        int n = 0;
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            Entry e = entry(o);
            if (p.ok(e) && insert(c, e)) n++;
            else keep.put(o);
        }
        save(c, keep);
        return n;
    }

    public static synchronized int restoreBatch(Context c, final long batch) {
        return restore(c, new Pick() {
            public boolean ok(Entry e) { return e.batch == batch; }
        });
    }

    /** Xoá hẳn các tin khớp điều kiện. */
    public static int forget(Context c, Pick p) {
        JSONArray a = load(c), keep = new JSONArray();
        int n = 0;
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            if (p.ok(entry(o))) n++;
            else keep.put(o);
        }
        save(c, keep);
        return n;
    }

    /** Bỏ tin đã ở thùng rác quá 30 ngày. */
    public static synchronized void purgeOld(Context c) {
        final long limit = System.currentTimeMillis() - KEEP_MS;
        forget(c, new Pick() {
            public boolean ok(Entry e) { return e.deleted < limit; }
        });
    }

    // ----- Tự dọn -----

    /** Chạy tối đa 6 giờ một lần: mã OTP cũ, tin khuyến mãi cũ vào thùng rác. */
    public static void autoClean(Context c) {
        if (!Tn.isDefault(c)) return;
        long now = System.currentTimeMillis();
        long last = Tn.prefs(c).getLong("clean_last", 0);
        if (now - last < 6L * 3600000L) return;
        Tn.prefs(c).edit().putLong("clean_last", now).apply();
        purgeOld(c);
        int otpDays = Tn.prefs(c).getInt("clean_otp_days", 0), promoDays = Tn.prefs(c).getInt("clean_promo_days", 0);
        if (otpDays <= 0 && promoDays <= 0) return;
        List<TnSms.Msg> del = new ArrayList<>();
        for (TnSms.Msg m : TnSms.all(c)) {
            if (!m.incoming()) continue;
            long age = now - m.date;
            if (otpDays > 0 && age > otpDays * 86400000L && isOtpMessage(m)) del.add(m);
            else if (promoDays > 0 && age > promoDays * 86400000L
                    && TnSmart.category(m.address, m.body) == TnSmart.CAT_PROMO) del.add(m);
        }
        if (!del.isEmpty()) trash(c, del, true);
    }

    public static boolean isOtpMessage(TnSms.Msg m) {
        return TnSmart.otp(m.body) != null && TnSmart.bankSummary(m.address, m.body) == null;
    }
}
