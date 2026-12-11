package com.ngocnhi.tinnhan;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.provider.Telephony;
import android.telephony.SmsManager;
import android.telephony.SubscriptionInfo;
import android.telephony.SubscriptionManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Đọc, ghi, gửi tin nhắn SMS. */
public class TnSms {

    public static final Uri SMS = Uri.parse("content://sms");
    public static final int TYPE_IN = 1, TYPE_SENT = 2, TYPE_DRAFT = 3, TYPE_OUTBOX = 4, TYPE_FAILED = 5, TYPE_QUEUED = 6;

    public static class Msg {
        public long id, thread, date;
        public String address, body;
        public int type, sub = -1;
        public boolean read;

        public boolean incoming() { return type == TYPE_IN; }
    }

    public static class Conv {
        public long thread;
        public String address, name, snippet;
        public long date;
        public int unread, count, category;
        public boolean pinned, lastOut, lastFailed;
    }

    // =====================================================================
    //  ĐỌC
    // =====================================================================

    private static Msg read(Cursor c) {
        Msg m = new Msg();
        m.id = c.getLong(0);
        m.thread = c.getLong(1);
        m.address = c.getString(2);
        m.body = c.getString(3);
        m.date = c.getLong(4);
        m.type = c.getInt(5);
        m.read = c.getInt(6) != 0;
        if (m.body == null) m.body = "";
        return m;
    }

    private static final String[] COLS = {"_id", "thread_id", "address", "body", "date", "type", "read"};

    /** Danh sách cuộc trò chuyện, mới nhất trước; cuộc đã ghim lên đầu. */
    public static List<Conv> conversations(Context c) {
        Map<Long, Conv> map = new HashMap<>();
        List<Conv> out = new ArrayList<>();
        Cursor cu = null;
        try {
            cu = c.getContentResolver().query(SMS, COLS, "type != " + TYPE_DRAFT, null, "date DESC");
            while (cu != null && cu.moveToNext()) {
                long t = cu.getLong(1);
                Conv v = map.get(t);
                if (v == null) {
                    Msg m = read(cu);
                    v = new Conv();
                    v.thread = t;
                    v.address = m.address;
                    v.snippet = m.body;
                    v.date = m.date;
                    v.lastOut = !m.incoming();
                    v.lastFailed = m.type == TYPE_FAILED;
                    map.put(t, v);
                    out.add(v);
                }
                v.count++;
                if (cu.getInt(5) == TYPE_IN && cu.getInt(6) == 0) v.unread++;
                if ((v.address == null || v.address.length() == 0) && cu.getString(2) != null) v.address = cu.getString(2);
            }
        } catch (Exception e) {
            TnInit.log(c, "Đọc danh sách tin nhắn", TnInit.stack(e), false);
        } finally {
            if (cu != null) cu.close();
        }
        for (Conv v : out) {
            v.name = Tn.display(c, v.address);
            v.pinned = Tn.pinned(c, v.address);
            v.category = TnSmart.category(v.address, v.snippet);
        }
        List<Conv> sorted = new ArrayList<>();
        for (Conv v : out) if (v.pinned) sorted.add(v);
        for (Conv v : out) if (!v.pinned) sorted.add(v);
        return sorted;
    }

    public static List<Msg> messages(Context c, long thread) {
        List<Msg> out = new ArrayList<>();
        Cursor cu = null;
        try {
            cu = c.getContentResolver().query(SMS, COLS, "thread_id = ? AND type != " + TYPE_DRAFT,
                    new String[]{String.valueOf(thread)}, "date ASC");
            while (cu != null && cu.moveToNext()) out.add(read(cu));
        } catch (Exception e) {
            TnInit.log(c, "Đọc tin nhắn", TnInit.stack(e), false);
        } finally {
            if (cu != null) cu.close();
        }
        return out;
    }

    /** Mọi tin nhắn, cũ nhất trước. */
    public static List<Msg> all(Context c) {
        List<Msg> out = new ArrayList<>();
        Cursor cu = null;
        try {
            cu = c.getContentResolver().query(SMS, COLS, "type != " + TYPE_DRAFT, null, "date ASC");
            while (cu != null && cu.moveToNext()) out.add(read(cu));
        } catch (Exception ignored) {
        } finally {
            if (cu != null) cu.close();
        }
        return out;
    }

    /** Đọc các tin nhắn gần đây nhất theo thứ tự mới nhất trước (date DESC). */
    public static List<Msg> recent(Context c, int maxRows) {
        List<Msg> out = new ArrayList<>();
        Cursor cu = null;
        try {
            cu = c.getContentResolver().query(SMS, COLS, "type != " + TYPE_DRAFT, null, "date DESC");
            while (cu != null && cu.moveToNext()) {
                out.add(read(cu));
                if (maxRows > 0 && out.size() >= maxRows) break;
            }
        } catch (Exception ignored) {
        } finally {
            if (cu != null) cu.close();
        }
        return out;
    }

    /** Tìm trong toàn bộ tin nhắn (gõ không dấu vẫn ra). */
    public static List<Msg> search(Context c, String q, int limit) {
        List<Msg> out = new ArrayList<>();
        String f = Tn.fold(q);
        Cursor cu = null;
        try {
            cu = c.getContentResolver().query(SMS, COLS, "type != " + TYPE_DRAFT, null, "date DESC");
            while (cu != null && cu.moveToNext() && out.size() < limit) {
                String body = cu.getString(3), addr = cu.getString(2);
                if (Tn.fold(body).contains(f) || Tn.fold(Tn.display(c, addr)).contains(f)) out.add(read(cu));
            }
        } catch (Exception ignored) {
        } finally {
            if (cu != null) cu.close();
        }
        return out;
    }

    public static int unreadTotal(Context c) {
        Cursor cu = null;
        try {
            cu = c.getContentResolver().query(SMS, new String[]{"_id"}, "type = 1 AND read = 0", null, null);
            return cu == null ? 0 : cu.getCount();
        } catch (Exception e) {
            return 0;
        } finally {
            if (cu != null) cu.close();
        }
    }

    public static long threadFor(Context c, String address) {
        try {
            return Telephony.Threads.getOrCreateThreadId(c, address);
        } catch (Exception e) {
            return -1;
        }
    }

    /** Địa chỉ của một cuộc trò chuyện. */
    public static String addressOf(Context c, long thread) {
        Cursor cu = null;
        try {
            cu = c.getContentResolver().query(SMS, new String[]{"address"}, "thread_id = ?",
                    new String[]{String.valueOf(thread)}, "date DESC");
            while (cu != null && cu.moveToNext()) {
                String a = cu.getString(0);
                if (a != null && a.length() > 0) return a;
            }
        } catch (Exception ignored) {
        } finally {
            if (cu != null) cu.close();
        }
        return null;
    }

    // =====================================================================
    //  GHI
    // =====================================================================

    public static void markRead(Context c, long thread) {
        try {
            ContentValues v = new ContentValues();
            v.put("read", 1);
            v.put("seen", 1);
            c.getContentResolver().update(SMS, v, "thread_id = ? AND read = 0", new String[]{String.valueOf(thread)});
        } catch (Exception ignored) {
        }
        TnNotify.cancel(c, thread);
        TnNotify.updateBadge(c);
    }

    public static void markAllRead(Context c) {
        try {
            ContentValues v = new ContentValues();
            v.put("read", 1);
            v.put("seen", 1);
            c.getContentResolver().update(SMS, v, "read = 0", null);
        } catch (Exception ignored) {
        }
        TnNotify.cancelAll(c);
        TnNotify.updateBadge(c);
    }

    public static void markUnread(Context c, long thread) {
        Cursor cu = null;
        try {
            cu = c.getContentResolver().query(SMS, new String[]{"_id"}, "thread_id = ? AND type = 1",
                    new String[]{String.valueOf(thread)}, "date DESC");
            if (cu != null && cu.moveToFirst()) {
                ContentValues v = new ContentValues();
                v.put("read", 0);
                c.getContentResolver().update(Uri.withAppendedPath(SMS, cu.getString(0)), v, null, null);
            }
        } catch (Exception ignored) {
        } finally {
            if (cu != null) cu.close();
        }
        TnNotify.updateBadge(c);
    }

    public static boolean deleteThread(Context c, long thread) {
        try {
            c.getContentResolver().delete(Uri.parse("content://sms/conversations/" + thread), null, null);
            TnNotify.cancel(c, thread);
            TnNotify.updateBadge(c);
            return true;
        } catch (Exception e) {
            TnInit.log(c, "Xoá cuộc trò chuyện", TnInit.stack(e), false);
            return false;
        }
    }

    public static boolean deleteMessage(Context c, long id) {
        try {
            return c.getContentResolver().delete(Uri.withAppendedPath(SMS, String.valueOf(id)), null, null) > 0;
        } catch (Exception e) {
            return false;
        }
    }

    /** Lưu tin vừa nhận. Trả về số cuộc trò chuyện. */
    public static long insertIncoming(Context c, String address, String body, long sentAt, int sub) {
        ContentValues v = new ContentValues();
        v.put("address", address);
        v.put("body", body);
        v.put("date", System.currentTimeMillis());
        v.put("date_sent", sentAt);
        v.put("read", 0);
        v.put("seen", 0);
        v.put("type", TYPE_IN);
        if (sub >= 0) v.put("sub_id", sub);
        try {
            Uri u = c.getContentResolver().insert(Uri.parse("content://sms/inbox"), v);
            return threadOfUri(c, u);
        } catch (Exception e) {
            TnInit.log(c, "Lưu tin nhận", TnInit.stack(e), false);
            return -1;
        }
    }

    private static long threadOfUri(Context c, Uri u) {
        if (u == null) return -1;
        Cursor cu = null;
        try {
            cu = c.getContentResolver().query(u, new String[]{"thread_id"}, null, null, null);
            if (cu != null && cu.moveToFirst()) return cu.getLong(0);
        } catch (Exception ignored) {
        } finally {
            if (cu != null) cu.close();
        }
        return -1;
    }

    // =====================================================================
    //  GỬI
    // =====================================================================

    /** SIM dùng để gửi: -1 theo máy. */
    public static int simSetting(Context c) {
        if (!Tn.prefs(c).getBoolean("sim_remember", false)) return -1;
        return Tn.prefs(c).getInt("send_sim", -1);
    }

    /** Danh sách SIM: {subId, tên đọc}. Cần quyền đọc trạng thái điện thoại. */
    public static List<Object[]> sims(Context c) {
        List<Object[]> out = new ArrayList<>();
        if (Build.VERSION.SDK_INT < 22) return out;
        try {
            SubscriptionManager sm = (SubscriptionManager) c.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE);
            List<SubscriptionInfo> l = sm.getActiveSubscriptionInfoList();
            if (l != null) {
                for (SubscriptionInfo i : l) {
                    out.add(new Object[]{i.getSubscriptionId(),
                            "SIM " + (i.getSimSlotIndex() + 1) + ", " + i.getCarrierName()});
                }
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    /** Số phần tin (tin dài bị chia thành nhiều tin, mỗi tin tính tiền riêng). */
    private static SmsManager smsManager(Context c, int sub) {
        if (Build.VERSION.SDK_INT >= 31 && c != null) {
            SmsManager base = c.getSystemService(SmsManager.class);
            if (base != null) {
                return sub >= 0 ? base.createForSubscriptionId(sub) : base;
            }
        }
        return (sub >= 0 && Build.VERSION.SDK_INT >= 22)
                ? SmsManager.getSmsManagerForSubscriptionId(sub) : SmsManager.getDefault();
    }

    public static int parts(String body) {
        if (body == null || body.isEmpty()) return 0;
        try {
            ArrayList<String> divided = SmsManager.getDefault().divideMessage(body);
            return divided == null || divided.isEmpty() ? 1 : divided.size();
        } catch (Exception e) {
            return 1;
        }
    }

    private static int reqCode = (int) (System.currentTimeMillis() & 0xffff);

    private static synchronized int nextCode() {
        return ++reqCode;
    }

    /** Gửi ngay. Lưu vào hộp thư đi rồi cập nhật khi có kết quả. Trả về null nếu đã gửi đi, hoặc lỗi. */
    public static String send(Context c, String address, String body, int sub) {
        if (address == null || address.trim().length() == 0) return "Chưa có người nhận";
        if (body == null || body.trim().length() == 0) return "Tin nhắn trống";
        if (sub < 0) sub = simSetting(c);
        Uri row = null;
        try {
            ContentValues v = new ContentValues();
            v.put("address", address);
            v.put("body", body);
            v.put("date", System.currentTimeMillis());
            v.put("read", 1);
            v.put("seen", 1);
            v.put("type", TYPE_OUTBOX);
            if (sub >= 0) v.put("sub_id", sub);
            row = c.getContentResolver().insert(SMS, v);
        } catch (Exception e) {
            TnInit.log(c, "Lưu tin gửi", TnInit.stack(e), false);
        }
        try {
            SmsManager sm = smsManager(c, sub);
            ArrayList<String> parts = sm.divideMessage(body);
            ArrayList<PendingIntent> sent = new ArrayList<>();
            int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? 0x02000000 : 0);
            for (int i = 0; i < parts.size(); i++) {
                Intent in = TnComponents.actionReceiverIntent(c).setAction(TnActionReceiver.ACTION_SENT)
                        .putExtra("uri", row == null ? null : row.toString())
                        .putExtra("address", address)
                        .putExtra("last", i == parts.size() - 1);
                sent.add(PendingIntent.getBroadcast(c, nextCode(), in, flags));
            }
            if (parts.size() > 1) sm.sendMultipartTextMessage(address, null, parts, sent, null);
            else sm.sendTextMessage(address, null, body, sent.get(0), null);
            return null;
        } catch (Exception e) {
            setType(c, row == null ? null : row.toString(), TYPE_FAILED);
            TnInit.log(c, "Gửi tin", TnInit.stack(e), false);
            return "Không gửi được: " + e.getMessage();
        }
    }

    public static void setType(Context c, String uri, int type) {
        if (uri == null) return;
        try {
            Uri u = Uri.parse(uri);
            if (type == TYPE_SENT) {
                // Một phần đã lỗi thì giữ trạng thái lỗi
                Cursor cu = c.getContentResolver().query(u, new String[]{"type"}, null, null, null);
                try {
                    if (cu != null && cu.moveToFirst() && cu.getInt(0) == TYPE_FAILED) return;
                } finally {
                    if (cu != null) cu.close();
                }
            }
            ContentValues v = new ContentValues();
            v.put("type", type);
            c.getContentResolver().update(u, v, null, null);
        } catch (Exception ignored) {
        }
    }

    // =====================================================================
    //  HẸN GIỜ GỬI
    // =====================================================================

    private static final Object SCHED_LOCK = new Object();
    private static long lastSchedId = 0;

    /** Mã riêng cho mỗi tin hẹn giờ (hẹn cho nhiều người cùng lúc không bị trùng). */
    private static synchronized long nextScheduleId() {
        long id = System.currentTimeMillis();
        if (id <= lastSchedId) id = lastSchedId + 1;
        lastSchedId = id;
        return id;
    }

    public static void schedule(Context c, String address, String body, long at) {
        synchronized (SCHED_LOCK) {
            JSONArray a = Tn.jsonArray(c, "scheduled");
            try {
                JSONObject o = new JSONObject();
                long id = nextScheduleId();
                o.put("id", id);
                o.put("address", address);
                o.put("body", body);
                o.put("at", at);
                a.put(o);
                Tn.saveJson(c, "scheduled", a);
                arm(c, id, at);
            } catch (Exception e) {
                TnInit.log(c, "Hẹn giờ gửi", TnInit.stack(e), false);
            }
        }
    }

    private static PendingIntent alarmIntent(Context c, long id) {
        Intent in = TnComponents.actionReceiverIntent(c).setAction(TnActionReceiver.ACTION_SCHEDULED).putExtra("id", id);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? 0x04000000 : 0);
        return PendingIntent.getBroadcast(c, (int) (id & 0x7fffffff), in, flags);
    }

    static void arm(Context c, long id, long at) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        PendingIntent p = alarmIntent(c, id);
        try {
            boolean exact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms();
            if (Build.VERSION.SDK_INT >= 23) {
                if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, p);
                else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, p);
            } else {
                am.setExact(AlarmManager.RTC_WAKEUP, at, p);
            }
        } catch (Exception e) {
            am.set(AlarmManager.RTC_WAKEUP, at, p);
        }
    }

    public static void cancelScheduled(Context c, long id) {
        synchronized (SCHED_LOCK) {
            JSONArray a = Tn.jsonArray(c, "scheduled"), keep = new JSONArray();
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.optJSONObject(i);
                if (o != null && o.optLong("id") != id) keep.put(o);
            }
            Tn.saveJson(c, "scheduled", keep);
            try {
                AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
                if (am != null) am.cancel(alarmIntent(c, id));
            } catch (Exception ignored) {
            }
        }
    }

    /** Đến giờ: gửi tin đã hẹn. */
    static void fireScheduled(Context c, long id) {
        String address = null, body = null;
        synchronized (SCHED_LOCK) {
            JSONArray a = Tn.jsonArray(c, "scheduled");
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.optJSONObject(i);
                if (o != null && o.optLong("id") == id) {
                    address = o.optString("address");
                    body = o.optString("body");
                    cancelScheduled(c, id);
                    break;
                }
            }
        }
        if (address != null) {
            String err = send(c, address, body, -1);
            TnNotify.info(c, err == null ? "Đã gửi tin hẹn giờ tới " + Tn.display(c, address)
                    : "Tin hẹn giờ tới " + Tn.display(c, address) + " chưa gửi được. " + err);
        }
    }

    /** Sau khi khởi động lại máy: đặt lại các tin hẹn giờ; tin đã quá giờ thì gửi luôn. */
    static void rearmAll(Context c) {
        JSONArray a = Tn.jsonArray(c, "scheduled");
        long now = System.currentTimeMillis();
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            arm(c, o.optLong("id"), Math.max(now + 5000, o.optLong("at")));
        }
    }

    // =====================================================================
    //  SAO LƯU, KHÔI PHỤC
    // =====================================================================

    public static String backupJson(Context c) throws Exception {
        JSONArray a = new JSONArray();
        Cursor cu = c.getContentResolver().query(SMS, COLS, "type != " + TYPE_DRAFT, null, "date ASC");
        try {
            while (cu != null && cu.moveToNext()) {
                JSONObject o = new JSONObject();
                o.put("address", cu.getString(2));
                o.put("body", cu.getString(3));
                o.put("date", cu.getLong(4));
                o.put("type", cu.getInt(5));
                o.put("read", cu.getInt(6));
                a.put(o);
            }
        } finally {
            if (cu != null) cu.close();
        }
        JSONObject root = new JSONObject();
        root.put("app", "Tin nhắn");
        root.put("version", 1);
        root.put("messages", a);
        return root.toString();
    }

    /** Trả về {đã thêm, bỏ qua vì đã có}. */
    public static int[] restore(Context c, String json) throws Exception {
        JSONArray a = new JSONObject(json).getJSONArray("messages");
        Set<String> have = new HashSet<>();
        Cursor cu = c.getContentResolver().query(SMS, new String[]{"address", "date", "body"}, null, null, null);
        try {
            while (cu != null && cu.moveToNext()) {
                have.add(Tn.norm(cu.getString(0)) + "|" + cu.getLong(1) + "|" + cu.getString(2));
            }
        } finally {
            if (cu != null) cu.close();
        }
        int added = 0, skipped = 0;
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.getJSONObject(i);
            String key = Tn.norm(o.optString("address")) + "|" + o.optLong("date") + "|" + o.optString("body");
            if (have.contains(key)) {
                skipped++;
                continue;
            }
            ContentValues v = new ContentValues();
            v.put("address", o.optString("address"));
            v.put("body", o.optString("body"));
            v.put("date", o.optLong("date"));
            int type = o.optInt("type", TYPE_IN);
            v.put("type", type == TYPE_OUTBOX || type == TYPE_QUEUED ? TYPE_FAILED : type);
            v.put("read", 1);
            v.put("seen", 1);
            c.getContentResolver().insert(SMS, v);
            have.add(key);
            added++;
        }
        return new int[]{added, skipped};
    }
}
