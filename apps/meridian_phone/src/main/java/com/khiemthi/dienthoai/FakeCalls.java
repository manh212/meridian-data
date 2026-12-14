package com.khiemthi.dienthoai;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Build;
import android.provider.CallLog;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Trợ lý gọi: the saved fake calls, the shared store of sentences (kho câu), their alarms,
 * and the call-log lines they write.
 */
final class FakeCalls {
    private FakeCalls() {}

    static final int TTS = 0, UPLOAD = 1, RECORDED = 2;
    static final String[] KIND_NAMES = {"Giọng đọc", "Tải lên", "Ghi âm"};
    static final String[] CARRIERS = {"Tự đoán theo đầu số", "Viettel", "Vinaphone", "Mobifone", "Vietnamobile", "Gmobile", "Itelecom",
            "Cố định", "Số quốc tế", "Không hiển thị"};
    static final int[] WAITS = {0, 1, 2, 3, 5, 10};
    static final int[] GAPS = {0, 1, 2, 3, 5, 10, 15, 30};
    static final int[] LENGTHS = {0, 30, 60, 120, 180, 300, 600};
    static final int[] REDIALS = {0, 1, 2, 5, 10, 15, 30};
    static final int[] REDIAL_MAX = {1, 2, 3, 5, 0};

    /** One sentence in the store. */
    static final class Line {
        int id, kind; String text = "", file = ""; long ms;
        String engine = "", voice = ""; float rate = 1f, pitch = 1f, volume = 1f;
        String label() {
            String t = text.trim();
            if (kind == TTS) return "“" + t + "”";
            return t.isEmpty() ? KIND_NAMES[kind] : t;
        }
        String detail() { return KIND_NAMES[kind] + " · " + Math.max(1, Math.round(ms / 1000f)) + " giây"; }
        JSONObject json() throws Exception {
            return new JSONObject().put("id", id).put("kind", kind).put("text", text).put("file", file).put("ms", ms)
                    .put("engine", engine).put("voice", voice).put("rate", rate).put("pitch", pitch).put("volume", volume);
        }
        static Line of(JSONObject o) {
            Line l = new Line();
            l.id = o.optInt("id"); l.kind = o.optInt("kind"); l.text = o.optString("text"); l.file = o.optString("file"); l.ms = o.optLong("ms");
            l.engine = o.optString("engine"); l.voice = o.optString("voice");
            l.rate = (float) o.optDouble("rate", 1); l.pitch = (float) o.optDouble("pitch", 1); l.volume = (float) o.optDouble("volume", 1);
            return l;
        }
    }

    /** A sentence in a call, with the silence after it. */
    static final class Ref { int line, gap; Ref(int line, int gap) { this.line = line; this.gap = gap; } }

    static final class Call {
        int id; boolean on = true;
        String name = "", number = "", carrier = "";   // carrier "" = guess from the number, "-" = hide
        int sim = -1;                                  // -1 not shown, 0 SIM 1, 1 SIM 2
        int type = FakeSchedule.AFTER, after = 5, hour = 7, minute = 0, date, week; long month;
        long at;                                       // ring time for "sau … phút"
        int wait = 3; final List<Ref> lines = new ArrayList<>(); boolean loop;
        int length = 60;                               // seconds, 0 = when the last sentence ends
        int redial, redialMax = 3, attempts;
        boolean log = true, missedNotice = true; String contact = ""; boolean contactSaved;
        final List<Long> logIds = new ArrayList<>();
        // đàm thoại
        int talk = FakeScript.SCRIPT;
        String opening = "";
        final List<FakeScript.Pair> pairs = new ArrayList<>();
        String notUnderstood = "", silencePrompt = "Alo, bạn vẫn đang nghe máy chứ?";
        int silence = 8;                                // seconds of silence before silencePrompt
        String persona = "";
        // giọng đọc của người gọi khi trả lời (kịch bản và trí tuệ nhân tạo)
        String engine = "", voice = ""; float rate = 1f, pitch = 1f, volume = 1f;
        // âm thanh đường truyền: giọng bên kia nghe như qua mạng điện thoại (PhoneLineDsp)
        int sound = PhoneLineDsp.HD;
        // gọi đi số này từ ứng dụng thì người gọi giả nghe máy (thay vì gọi thật)
        boolean answerOut = true;
        // chế độ nhắc việc tương tác có xác nhận (tự gọi lại nếu chưa hoàn thành)
        boolean reminderMode = false;
        int reminderSnoozeMin = 10;
        long lastConfirmedAt = 0;

        String who() { return !name.isEmpty() ? name : number.isEmpty() ? "Số ẩn" : PhoneNumbers.pretty(number); }

        /** The network shown under the number. */
        String network() {
            if ("-".equals(carrier)) return "";
            if (!carrier.isEmpty()) return carrier;
            return number.isEmpty() ? "" : PhoneNumbers.origin(number);
        }

        String schedule() { return FakeSchedule.describe(type, after, hour, minute, date, week, month); }

        long nextRing(long now) {
            if (type == FakeSchedule.AFTER) return at > now ? at : 0;
            return FakeSchedule.next(type, hour, minute, date, week, month, now);
        }

        JSONObject json() throws Exception {
            JSONArray l = new JSONArray();
            for (Ref r : lines) l.put(new JSONObject().put("line", r.line).put("gap", r.gap));
            JSONArray ids = new JSONArray();
            for (Long x : logIds) ids.put(x);
            return new JSONObject().put("id", id).put("on", on).put("name", name).put("number", number).put("carrier", carrier).put("sim", sim)
                    .put("type", type).put("after", after).put("hour", hour).put("minute", minute).put("date", date).put("week", week).put("month", month)
                    .put("at", at).put("wait", wait).put("lines", l).put("loop", loop).put("length", length)
                    .put("redial", redial).put("redialMax", redialMax).put("attempts", attempts)
                    .put("log", log).put("missedNotice", missedNotice).put("contact", contact).put("contactSaved", contactSaved).put("logIds", ids)
                    .put("talk", talk).put("opening", opening).put("pairs", pairsJson()).put("notUnderstood", notUnderstood).put("silencePrompt", silencePrompt)
                    .put("silence", silence).put("persona", persona)
                    .put("engine", engine).put("voice", voice).put("rate", rate).put("pitch", pitch).put("volume", volume)
                    .put("sound", sound).put("answerOut", answerOut)
                    .put("reminderMode", reminderMode).put("reminderSnoozeMin", reminderSnoozeMin)
                    .put("lastConfirmedAt", lastConfirmedAt);
        }

        private JSONArray pairsJson() throws Exception {
            JSONArray a = new JSONArray();
            for (FakeScript.Pair p : pairs) a.put(new JSONObject().put("heard", p.heard).put("reply", p.reply).put("line", p.line).put("hangUp", p.hangUp));
            return a;
        }

        static Call of(JSONObject o) {
            Call c = new Call();
            c.id = o.optInt("id"); c.on = o.optBoolean("on", true); c.name = o.optString("name"); c.number = o.optString("number");
            c.carrier = o.optString("carrier"); c.sim = o.optInt("sim", -1);
            c.type = o.optInt("type"); c.after = o.optInt("after", 5); c.hour = o.optInt("hour", 7); c.minute = o.optInt("minute");
            c.date = o.optInt("date"); c.week = o.optInt("week"); c.month = o.optLong("month"); c.at = o.optLong("at");
            c.wait = o.optInt("wait", 3); c.loop = o.optBoolean("loop"); c.length = o.optInt("length", 60);
            c.redial = o.optInt("redial"); c.redialMax = o.optInt("redialMax", 3); c.attempts = o.optInt("attempts");
            c.log = o.optBoolean("log", true); c.missedNotice = o.optBoolean("missedNotice", true);
            c.contact = o.optString("contact"); c.contactSaved = o.optBoolean("contactSaved");
            JSONArray l = o.optJSONArray("lines");
            if (l != null) for (int i = 0; i < l.length(); i++) { JSONObject r = l.optJSONObject(i); if (r != null) c.lines.add(new Ref(r.optInt("line"), r.optInt("gap"))); }
            c.talk = FakeScript.SCRIPT;
            c.opening = o.optString("opening", "");
            c.notUnderstood = o.optString("notUnderstood", c.notUnderstood);
            if ("Hả? Em nói gì cơ?".equals(c.notUnderstood)) c.notUnderstood = "";
            c.silencePrompt = o.optString("silencePrompt", c.silencePrompt); c.silence = o.optInt("silence", 8); c.persona = o.optString("persona");
            c.engine = o.optString("engine"); c.voice = o.optString("voice");
            c.rate = (float) o.optDouble("rate", 1); c.pitch = (float) o.optDouble("pitch", 1); c.volume = (float) o.optDouble("volume", 1);
            c.sound = o.optInt("sound", PhoneLineDsp.HD);
            c.answerOut = o.optBoolean("answerOut", true);
            c.reminderMode = o.optBoolean("reminderMode", false);
            c.reminderSnoozeMin = Math.max(1, o.optInt("reminderSnoozeMin", 10));
            c.lastConfirmedAt = o.optLong("lastConfirmedAt", 0L);
            if (c.sound < 0 || c.sound >= PhoneLineDsp.NAMES.length) c.sound = PhoneLineDsp.HD;
            JSONArray pa = o.optJSONArray("pairs");
            if (pa != null) for (int i = 0; i < pa.length(); i++) {
                JSONObject x = pa.optJSONObject(i);
                if (x == null) continue;
                FakeScript.Pair p = new FakeScript.Pair(x.optString("heard"), x.optString("reply"), x.optBoolean("hangUp"));
                p.line = x.optInt("line");
                c.pairs.add(p);
            }
            JSONArray ids = o.optJSONArray("logIds");
            if (ids != null) for (int i = 0; i < ids.length(); i++) c.logIds.add(ids.optLong(i));
            return c;
        }

        Call copy() { try { return of(json()); } catch (Exception e) { return this; } }
    }

    // ---------- storage ----------


    /** Công tắc bật/tắt tổng của tính năng Cuộc gọi giả. */
    static boolean isFeatureEnabled(Context c) {
        if (c == null) return false;
        SharedPreferences p = prefs(c);
        if (!p.contains("feature_enabled")) return FakeConnectionService.enabled(c);
        return p.getBoolean("feature_enabled", false);
    }

    static void setFeatureEnabled(Context c, boolean enabled) {
        if (enabled && !ReaderAccess.allow(c)) return;
        if (c == null) return;
        prefs(c).edit().putBoolean("feature_enabled", enabled).apply();
        if (!enabled) {
            for (Call x : saved(c)) cancel(c, x.id);
        } else {
            FakeConnectionService.register(c);
            if (FakeConnectionService.enabled(c)) rescheduleAll(c);
        }
    }

    /** Cuộc gọi giả chỉ hoạt động khi vừa bật công tắc tổng VỪA đã kết nối tài khoản gọi Telecom. */
    static boolean isReady(Context c) {
        return isFeatureEnabled(c) && FakeConnectionService.enabled(c);
    }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("fake_calls", Context.MODE_PRIVATE); }

    static synchronized List<Call> calls(Context c) {
        List<Call> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs(c).getString("calls", "[]"));
            for (int i = 0; i < a.length(); i++) out.add(Call.of(a.getJSONObject(i)));
        } catch (Exception ignored) {}
        return out;
    }

    /** The fake caller who answers when this number is called from the app, or null for a real call. */
    static Call answering(Context ctx, String number) {
        if (!isReady(ctx)) return null;
        String key = PhoneNumbers.key(number == null ? "" : number);
        if (key.length() < 6) return null;   // short numbers (emergency, services) are always real calls
        for (Call c : saved(ctx)) if (c.answerOut && !c.number.isEmpty() && key.equals(PhoneNumbers.key(c.number))) return c;
        return null;
    }

    /** The user's calls, without the trial copy (id -1) that "Gọi thử ngay" rings. */
    static List<Call> saved(Context c) {
        List<Call> out = calls(c);
        for (int i = out.size() - 1; i >= 0; i--) if (out.get(i).id < 0) out.remove(i);
        return out;
    }

    static Call call(Context c, int id) {
        for (Call x : calls(c)) if (x.id == id) return x;
        return null;
    }

    static synchronized void put(Context c, Call call) {
        List<Call> all = calls(c);
        if (call.id == 0) call.id = nextId(c);
        boolean found = false;
        for (int i = 0; i < all.size(); i++) if (all.get(i).id == call.id) { all.set(i, call); found = true; }
        if (!found) all.add(call);
        saveCalls(c, all);
    }

    static synchronized void remove(Context c, int id) {
        List<Call> all = calls(c);
        for (int i = all.size() - 1; i >= 0; i--) if (all.get(i).id == id) all.remove(i);
        saveCalls(c, all);
    }

    private static void saveCalls(Context c, List<Call> all) {
        JSONArray a = new JSONArray();
        try { for (Call x : all) a.put(x.json()); } catch (Exception ignored) {}
        prefs(c).edit().putString("calls", a.toString()).apply();
    }

    static synchronized int nextId(Context c) {
        int id = prefs(c).getInt("next_id", 1);
        prefs(c).edit().putInt("next_id", id + 1).apply();
        return id;
    }

    static synchronized List<Line> lines(Context c) {
        List<Line> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs(c).getString("lines", "[]"));
            for (int i = 0; i < a.length(); i++) out.add(Line.of(a.getJSONObject(i)));
        } catch (Exception ignored) {}
        return out;
    }

    static Line line(Context c, int id) {
        for (Line l : lines(c)) if (l.id == id) return l;
        return null;
    }

    static synchronized void putLine(Context c, Line line) {
        List<Line> all = lines(c);
        if (line.id == 0) line.id = nextId(c);
        boolean found = false;
        for (int i = 0; i < all.size(); i++) if (all.get(i).id == line.id) { all.set(i, line); found = true; }
        if (!found) all.add(line);
        saveLines(c, all);
    }

    static synchronized void removeLine(Context c, int id) {
        List<Line> all = lines(c);
        for (int i = all.size() - 1; i >= 0; i--) {
            if (all.get(i).id != id) continue;
            if (!all.get(i).file.isEmpty()) //noinspection ResultOfMethodCallIgnored
                new File(all.get(i).file).delete();
            all.remove(i);
        }
        saveLines(c, all);
    }

    private static void saveLines(Context c, List<Line> all) {
        JSONArray a = new JSONArray();
        try { for (Line x : all) a.put(x.json()); } catch (Exception ignored) {}
        prefs(c).edit().putString("lines", a.toString()).apply();
    }

    /** Whether any saved call other than exceptId uses this sentence. */
    static boolean lineUsed(Context c, int lineId, int exceptId) {
        for (Call x : saved(c)) {
            if (x.id == exceptId) continue;
            for (Ref r : x.lines) if (r.line == lineId) return true;
            for (FakeScript.Pair p : x.pairs) if (p.line == lineId) return true;
        }
        return false;
    }

    static File lineDir(Context c) {
        File d = new File(c.getFilesDir(), "tro_ly_goi");
        //noinspection ResultOfMethodCallIgnored
        d.mkdirs();
        return d;
    }

    static long durationMs(String path) {
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(path);
            String d = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            return d == null ? 0 : Long.parseLong(d);
        } catch (Exception e) {
            return 0;
        } finally {
            try { r.release(); } catch (Exception ignored) {}
        }
    }

    /** Deletes a call; recordings and uploads only it used go too. */
    static void delete(Context c, Call call, boolean alsoLog) {
        cancel(c, call.id);
        for (Ref r : call.lines) {
            Line l = line(c, r.line);
            if (l != null && l.kind != TTS && !lineUsed(c, l.id, call.id)) removeLine(c, l.id);
        }
        if (alsoLog) {
            for (Long id : call.logIds) {
                try { c.getContentResolver().delete(ContentUris.withAppendedId(CallLog.Calls.CONTENT_URI, id), null, null); } catch (Exception ignored) {}
            }
        }
        remove(c, call.id);
    }

    // ---------- alarms ----------

    static final String ACTION_RING = "com.khiemthi.dienthoai.FAKE_RING", ACTION_REDIAL = "com.khiemthi.dienthoai.FAKE_REDIAL";
    static final String EXTRA_ID = "fake_id";

    private static PendingIntent alarmIntent(Context c, int id, boolean redial, int flags) {
        Intent i = new Intent(c, FakeCallReceiver.class).setAction(redial ? ACTION_REDIAL : ACTION_RING).putExtra(EXTRA_ID, id);
        return PendingIntent.getBroadcast(c, id * 2 + (redial ? 1 : 0), i, flags | PendingIntent.FLAG_IMMUTABLE);
    }

    static boolean exactAllowed(Context c) {
        if (Build.VERSION.SDK_INT < 31) return true;
        AlarmManager am = c.getSystemService(AlarmManager.class);
        return am != null && am.canScheduleExactAlarms();
    }

    private static void setAlarm(Context c, long at, PendingIntent p) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        try {
            PendingIntent show = PendingIntent.getActivity(c, 900, new Intent(c, SettingsActivity.class).putExtra(SettingsActivity.PAGE, SettingsActivity.FAKE),
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            am.setAlarmClock(new AlarmManager.AlarmClockInfo(at, show), p);
        } catch (SecurityException e) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, p);
        }
    }

    /** Sets (or clears) the alarm for this call's next ring. Returns the ring time, 0 for none. */
    static long schedule(Context c, Call call) {
        PendingIntent p = alarmIntent(c, call.id, false, PendingIntent.FLAG_UPDATE_CURRENT);
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        long at = (isReady(c) && call.on) ? call.nextRing(System.currentTimeMillis()) : 0;
        if (at <= 0) { if (am != null) am.cancel(p); return 0; }
        setAlarm(c, at, p);
        return at;
    }

    static void scheduleRedial(Context c, Call call, long at) { setAlarm(c, at, alarmIntent(c, call.id, true, PendingIntent.FLAG_UPDATE_CURRENT)); }

    static void cancelRedial(Context c, int id) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am != null) am.cancel(alarmIntent(c, id, true, PendingIntent.FLAG_UPDATE_CURRENT));
        android.app.NotificationManager nm = (android.app.NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        nm.cancel(FakeCallService.REDIAL_NOTICE_BASE + id);
    }

    static void cancel(Context c, int id) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am != null) am.cancel(alarmIntent(c, id, false, PendingIntent.FLAG_UPDATE_CURRENT));
        cancelRedial(c, id);
    }

    /** One-off delay for a call that could not ring now (a real call, or another fake call). */
    static void postpone(Context c, int id, boolean redial, long delayMs) {
        setAlarm(c, System.currentTimeMillis() + delayMs, alarmIntent(c, id, redial, PendingIntent.FLAG_UPDATE_CURRENT));
    }

    static void rescheduleAll(Context c) {
        remove(c, -1);
        for (Call x : saved(c)) {
            if (x.type == FakeSchedule.AFTER && x.on && x.at <= System.currentTimeMillis()) { x.on = false; put(c, x); }
            schedule(c, x);
        }
    }


    /** Tạo nhanh một cuộc gọi giả từ 1 trong 10 kịch bản mẫu (index 0..9). */
    static Call createFromTemplate(int templateIndex) {
        int idx = Math.max(0, Math.min(FakeScript.TEMPLATE_NAMES.length - 1, templateIndex));
        FakeScript.Template tpl = FakeScript.templateFull(idx);
        Call c = new Call();
        c.name = tpl.callerName;
        c.talk = FakeScript.SCRIPT;
        c.opening = tpl.opening;
        c.silencePrompt = tpl.silencePrompt;
        c.notUnderstood = tpl.fallbackPrompt;
        c.pairs.clear();
        c.pairs.addAll(tpl.pairs);
        c.wait = 1;
        c.length = 0;
        if (idx == 5) { // Nhắc uống thuốc (có hỏi xác nhận)
            c.reminderMode = true;
            c.reminderSnoozeMin = 10;
            c.redial = 10;
            c.redialMax = 3;
        }
        return c;
    }

    /** Hẹn đổ chuông một lần sau delaySeconds giây (tối thiểu 2 giây) và dựng sẵn giọng Kokoro. */
    static void scheduleInSeconds(Context c, Call call, int delaySeconds) {
        if (!ReaderAccess.enabled(c)) return;
        if (c == null || call == null || !isReady(c)) return;
        int sec = Math.max(2, delaySeconds);
        call.type = FakeSchedule.AFTER;
        call.after = Math.max(1, (sec + 59) / 60);
        call.at = System.currentTimeMillis() + sec * 1000L;
        call.on = true;
        call.attempts = 0;
        put(c, call);
        FakeTalk.prewarm(c, call);
        setAlarm(c, call.at, alarmIntent(c, call.id, false, PendingIntent.FLAG_UPDATE_CURRENT));
    }

    /** Hẹn gọi nhắc lại cho chế độ nhắc việc tương tác sau số phút chỉ định. */
    static long scheduleReminderSnooze(Context c, Call call, int minutes) {
        if (!ReaderAccess.enabled(c)) return 0;
        if (c == null || call == null) return 0;
        int mins = Math.max(1, minutes);
        long at = System.currentTimeMillis() + mins * 60_000L;
        scheduleRedial(c, call, at);
        return at;
    }

    // ---------- nhật ký cuộc gọi ----------

    /** Writes a line in the phone's call log, like a real call. type: CallLog.Calls.INCOMING_TYPE / MISSED_TYPE / REJECTED_TYPE. */
    static void writeLog(Context c, Call call, int type, long date, long seconds) {
        if (!call.log) return;
        try {
            ContentValues v = new ContentValues();
            v.put(CallLog.Calls.NUMBER, call.number);
            v.put(CallLog.Calls.NUMBER_PRESENTATION, call.number.isEmpty() ? CallLog.Calls.PRESENTATION_RESTRICTED : CallLog.Calls.PRESENTATION_ALLOWED);
            v.put(CallLog.Calls.TYPE, type);
            v.put(CallLog.Calls.DATE, date);
            v.put(CallLog.Calls.DURATION, seconds);
            v.put(CallLog.Calls.NEW, type == CallLog.Calls.MISSED_TYPE ? 1 : 0);
            if (!call.name.isEmpty()) v.put(CallLog.Calls.CACHED_NAME, call.name);
            Uri u = c.getContentResolver().insert(CallLog.Calls.CONTENT_URI, v);
            if (u != null) {
                Call saved = call(c, call.id);
                if (saved != null) { saved.logIds.add(ContentUris.parseId(u)); put(c, saved); }
            }
        } catch (Exception ignored) {}
    }
}
