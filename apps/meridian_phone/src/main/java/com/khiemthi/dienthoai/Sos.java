package com.khiemthi.dienthoai;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * SOS khẩn cấp: the people to call, how, and the message with your position. The settings live here; the calling
 * runs in SosService, the shortcuts in SosKeys. The parts that decide (the order of calls, three presses of the
 * power key, the message, the missed-call rule) are plain Java so they are checked without a phone.
 */
final class Sos {
    private Sos() {}

    static final class Person {
        String name = "", number = "";
        Person() {}
        Person(String name, String number) { this.name = name; this.number = number; }
        String label() { return (name.isEmpty() ? PhoneNumbers.pretty(number) : name + ", " + PhoneNumbers.pretty(number)); }
    }

    /** Settings of SOS khẩn cấp. */
    static final class Setup {
        final List<Person> people = new ArrayList<>();
        int tries = 3;                 // calls to one person before the next
        int countdown = 5;             // seconds to cancel before the first call
        int sms = SMS_EVERY_CALL;
        String me = "";                // your name in the message
        boolean missed = true;         // a person of the list calls you again and again: send them your position
        int missedCount = 3, missedMinutes = 10;

        JSONObject json() throws Exception {
            JSONArray a = new JSONArray();
            for (Person p : people) a.put(new JSONObject().put("name", p.name).put("number", p.number));
            return new JSONObject().put("people", a).put("tries", tries).put("countdown", countdown)
                    .put("sms", sms).put("me", me).put("missed", missed).put("missedCount", missedCount).put("missedMinutes", missedMinutes);
        }

        static Setup of(JSONObject o) {
            Setup s = new Setup();
            JSONArray a = o.optJSONArray("people");
            if (a != null) for (int i = 0; i < a.length(); i++) {
                JSONObject p = a.optJSONObject(i);
                if (p != null && !p.optString("number").isEmpty()) s.people.add(new Person(p.optString("name"), p.optString("number")));
            }
            s.tries = Math.max(1, Math.min(5, o.optInt("tries", 3)));
            s.countdown = Math.max(0, o.optInt("countdown", 5));
            s.sms = o.optInt("sms", SMS_EVERY_CALL); s.me = o.optString("me");
            s.missed = o.optBoolean("missed", true);
            s.missedCount = Math.max(2, o.optInt("missedCount", 3)); s.missedMinutes = Math.max(1, o.optInt("missedMinutes", 10));
            return s;
        }
    }

    static final int SMS_EVERY_CALL = 0, SMS_ONCE = 1, SMS_NEVER = 2;
    static final String[] SMS_NAMES = {"Sau mỗi cuộc gọi", "Một lần cho mỗi người", "Không gửi"};
    static final int[] TRIES = {1, 2, 3, 4, 5};
    static final int[] COUNTDOWNS = {0, 3, 5, 10};
    static final int[] MISSED_COUNTS = {2, 3, 4, 5};
    static final int[] MISSED_MINUTES = {5, 10, 15, 30, 60};

    private static final String PREFS = "sos";

    static Setup setup(Context c) {
        try { return Setup.of(new JSONObject(c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("setup", "{}"))); }
        catch (Exception e) { return new Setup(); }
    }

    static void save(Context c, Setup s) {
        try { c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("setup", s.json().toString()).apply(); } catch (Exception ignored) {}
    }

    static SharedPreferences state(Context c) { return c.getSharedPreferences(PREFS + "_state", Context.MODE_PRIVATE); }

    // ---------- the order of calls ----------

    /** One call of the plan: who, and which try for that person (1-based). */
    static final class Step {
        final int person, attempt;
        Step(int person, int attempt) { this.person = person; this.attempt = attempt; }
    }

    /** Everyone in turn, each up to `tries` times, until someone answers. */
    static List<Step> plan(int people, int tries) {
        List<Step> s = new ArrayList<>();
        for (int p = 0; p < people; p++) for (int a = 1; a <= tries; a++) s.add(new Step(p, a));
        return s;
    }

    // ---------- three presses of the power key ----------

    /** Each press of the power key turns the screen on or off; three such changes close together are the shortcut. */
    static final class Presses {
        static final long WINDOW = 3000;
        private final long[] at = new long[3];
        private int n;

        /** A screen change at time t (ms). True when it makes three within the window. */
        boolean add(long t) {
            if (n == 3) { System.arraycopy(at, 1, at, 0, 2); n = 2; }
            at[n++] = t;
            if (n == 3 && at[2] - at[0] <= WINDOW) { n = 0; return true; }
            return false;
        }
    }

    // ---------- the message ----------

    /** A known position: where, how exact, and when it was taken. */
    static final class Fix {
        final double lat, lon; final float accuracy; final long time; final boolean fresh;
        Fix(double lat, double lon, float accuracy, long time, boolean fresh) {
            this.lat = lat; this.lon = lon; this.accuracy = accuracy; this.time = time; this.fresh = fresh;
        }
    }

    static String when(long t) { return new SimpleDateFormat("HH:mm 'ngày' dd/MM/yyyy", new Locale("vi", "VN")).format(new Date(t)); }

    static String map(Fix f) { return String.format(Locale.US, "https://maps.google.com/?q=%.6f,%.6f", f.lat, f.lon); }

    /**
     * The SOS message. With a fresh position: where you are now. Without one: the last place the phone knew,
     * and when; and if there is none, at least the time.
     */
    static String message(String me, Fix fix, String address, int battery, long now) {
        StringBuilder b = new StringBuilder("SOS khẩn cấp! ");
        b.append(me == null || me.trim().isEmpty() ? "Tôi" : me.trim()).append(" cần giúp đỡ. ");
        b.append("Thời gian: ").append(when(now)).append(". ");
        if (fix == null) b.append("Không xác định được vị trí. ");
        else {
            b.append(fix.fresh ? "Vị trí hiện tại: " : "Không lấy được vị trí hiện tại. Vị trí gần nhất lúc " + when(fix.time) + ": ");
            b.append(map(fix));
            if (fix.accuracy > 0) b.append(" (sai số khoảng ").append(Math.round(fix.accuracy)).append(" m)");
            b.append(". ");
            if (address != null && !address.isEmpty()) b.append("Gần: ").append(address).append(". ");
        }
        if (battery >= 0) b.append("Pin còn ").append(battery).append("%.");
        return b.toString().trim();
    }

    /** The message to a relative who keeps calling while you cannot answer, so they do not worry. */
    static String reassure(String me, Fix fix, String address, int battery, long now) {
        StringBuilder b = new StringBuilder("Tin nhắn tự động: ");
        b.append(me == null || me.trim().isEmpty() ? "Tôi" : me.trim()).append(" chưa nghe máy được, sẽ gọi lại sau. ");
        if (fix != null) {
            b.append(fix.fresh ? "Vị trí lúc " + when(now) + ": " : "Vị trí gần nhất lúc " + when(fix.time) + ": ").append(map(fix));
            if (fix.accuracy > 0) b.append(" (sai số khoảng ").append(Math.round(fix.accuracy)).append(" m)");
            b.append(". ");
            if (address != null && !address.isEmpty()) b.append("Gần: ").append(address).append(". ");
        } else b.append("Lúc ").append(when(now)).append(". ");
        if (battery >= 0) b.append("Pin còn ").append(battery).append("%.");
        return b.toString().trim();
    }

    // ---------- missed calls of a relative ----------

    /** Times (ms) of missed calls from one person: true when `count` of them fall within the last `minutes`. */
    static boolean missedEnough(List<Long> times, long now, int count, int minutes) {
        int n = 0;
        for (long t : times) if (t >= now - minutes * 60_000L && t <= now + 60_000) n++;
        return n >= count;
    }

    /** The person of the list with this number, or -1. */
    static int find(Setup s, String number) {
        String key = PhoneNumbers.key(number == null ? "" : number);
        if (key.isEmpty()) return -1;
        for (int i = 0; i < s.people.size(); i++) if (key.equals(PhoneNumbers.key(s.people.get(i).number))) return i;
        return -1;
    }
}
