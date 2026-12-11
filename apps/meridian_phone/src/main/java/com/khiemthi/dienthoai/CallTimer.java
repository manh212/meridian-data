package com.khiemthi.dienthoai;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Hẹn giờ tắt cuộc gọi: the call ends by itself after a number of minutes of talk,
 * with a warning tone one minute before. One time for every call, or own times for chosen numbers only.
 */
final class CallTimer {
    private CallTimer() {}

    static final class Rule {
        final String number, name; final int minutes;
        Rule(String number, String name, int minutes) { this.number = number; this.name = name; this.minutes = minutes; }
        String label() { return name.isEmpty() ? PhoneNumbers.pretty(number) : name; }
    }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("call_timer", Context.MODE_PRIVATE); }

    static void put(Context c, String number, String name, int minutes) {
        prefs(c).edit().putString(PhoneNumbers.key(number), minutes + "\t" + PhoneNumbers.clean(number) + "\t" + (name == null ? "" : name)).apply();
    }

    static void remove(Context c, String number) { prefs(c).edit().remove(PhoneNumbers.key(number)).apply(); }

    static List<Rule> all(Context c) {
        List<Rule> out = new ArrayList<>();
        for (Map.Entry<String, ?> e : prefs(c).getAll().entrySet()) {
            Rule r = parse(String.valueOf(e.getValue()));
            if (r != null) out.add(r);
        }
        return out;
    }

    static Rule parse(String v) {
        String[] p = v.split("\t", 3);
        try { return new Rule(p.length > 1 ? p[1] : "", p.length > 2 ? p[2] : "", Integer.parseInt(p[0])); }
        catch (NumberFormatException e) { return null; }
    }

    /** Minutes for this call, or 0 for no timer. A number's own time wins over the time for every call. */
    static int minutesFor(boolean on, int scope, int general, String ruleValue) {
        if (!on) return 0;
        Rule r = ruleValue == null ? null : parse(ruleValue);
        if (r != null) return r.minutes;
        return scope == 0 ? general : 0;
    }

    static int minutesFor(Context c, String number) {
        return minutesFor(Prefs.bool(c, Prefs.TIMER_ON), Prefs.integer(c, Prefs.TIMER_SCOPE), Prefs.integer(c, Prefs.TIMER_MINUTES),
                number == null || number.isEmpty() ? null : prefs(c).getString(PhoneNumbers.key(number), null));
    }
}
