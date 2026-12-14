package com.ngocnhi.meridian;

import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Parcelable;
import android.service.notification.StatusBarNotification;
import android.util.Base64;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.Map;

/** Personal-profile Launcher counters only. Never cancel a notification or mark a chat read. */
final class LauncherBadgeSeen {
    static final String STORE = "meridian_launcher_badge_seen_v1";
    private final SharedPreferences prefs;
    private final Map<String, Mark> marks = new HashMap<>();

    LauncherBadgeSeen(SharedPreferences prefs) { this.prefs = prefs; }

    // Android notification keys can include arbitrary app-supplied tags. Never store them,
    // titles, senders, message bodies, or intents. This store is not part of layout backups.
    private static String id(String value) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return Base64.encodeToString(hash, Base64.NO_WRAP | Base64.NO_PADDING);
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }

    static final class Mark {
        long opened;
        int total, badge;
        boolean changed;
        final Map<String,Integer> keys = new HashMap<>();

        // A cumulative number is not a new batch. A different key or an updated single
        // notification may be new even if the whole package's total stayed the same.
        int unread(StatusBarNotification item, int count, Parcelable[] messages) {
            if (messages != null && messages.length > 0) {
                int timed = 0, newer = 0;
                for (Parcelable p : messages) {
                    if (!(p instanceof Bundle)) continue;
                    long when = ((Bundle)p).getLong("time",0L);
                    if (when > 0) timed++;
                    if (when > opened) newer++;
                }
                if (timed == messages.length) return newer;
            }
            if (item.getPostTime() <= opened) return 0;
            String key = id(item.getKey());
            int previous = keys.getOrDefault(key,0);
            if (previous == 0) return count;
            if (count == 1 || count < previous) {
                // Same key restarted with a smaller counter. A later 1 -> 2 must not
                // still be compared with the fifty messages acknowledged last time.
                if (count == 1) keys.remove(key);
                else keys.put(key,count);
                changed = true;
            }
            return count == 1 ? 1 : Math.max(0,count - previous);
        }
    }

    Mark get(String pkg) {
        if (!marks.containsKey(pkg)) {
            Mark mark = null;
            try {
                String value = prefs.getString(id(pkg),null);
                if (value != null) {
                    String[] fields = value.split(" ");
                    Mark parsed = new Mark();
                    parsed.opened = Long.parseLong(fields[0]);
                    parsed.total = Integer.parseInt(fields[1]);
                    parsed.badge = Integer.parseInt(fields[2]);
                    for (int i=3; i<fields.length; i+=2)
                        parsed.keys.put(fields[i],Integer.parseInt(fields[i+1]));
                    if (parsed.opened > 0 && parsed.total >= 0 && parsed.badge >= 0) mark = parsed;
                }
            } catch (RuntimeException invalid) {
                // Bad private state cannot make an app unavailable.
            }
            marks.put(pkg,mark);
        }
        return marks.get(pkg);
    }

    private void save(String pkg, Mark mark) {
        mark.changed = false;
        marks.put(pkg,mark);
        StringBuilder value = new StringBuilder().append(mark.opened).append(' ')
                .append(mark.total).append(' ').append(mark.badge);
        mark.keys.forEach((key,n) -> value.append(' ').append(key).append(' ').append(n));
        prefs.edit().putString(id(pkg),value.toString()).apply();
    }

    void opened(String pkg, long now, int total, int badge, Map<String,Integer> details) {
        Mark mark = new Mark();
        mark.opened = now;
        mark.total = total;
        mark.badge = badge;
        if (details != null) details.forEach((key,n) -> mark.keys.put(id(key),n));
        // If the listener has not connected, keep the race guard in memory only.
        // In particular do not write a launch history when access is disabled.
        if (total == Integer.MAX_VALUE) marks.put(pkg,mark);
        else save(pkg,mark);
    }

    // Counts-only snapshots and OEM badges carry no notification identity. Keep only
    // the remaining old portion as it shrinks; a reset to zero permits a new small count.
    void reconcile(Map<String,Integer> totals, Map<String,Integer> visible,
            Map<String,Integer> badges, Map<String,Long> times) {
        for (Map.Entry<String,Mark> entry : marks.entrySet()) {
            Mark mark = entry.getValue();
            if (mark == null) continue;
            String pkg = entry.getKey();
            int total = totals.getOrDefault(pkg,0);
            int count = visible.getOrDefault(pkg,0);
            if (mark.total == Integer.MAX_VALUE && total == 0 && !badges.containsKey(pkg)) {
                entry.setValue(null);
                continue;
            }
            int remaining = Math.min(mark.total,Math.max(0,total-count));
            int badge = mark.badge == Integer.MAX_VALUE ? Math.max(0,badges.getOrDefault(pkg,remaining)) : mark.badge;
            if (times.getOrDefault(pkg,0L) <= mark.opened) {
                badges.remove(pkg);
            } else if (badges.containsKey(pkg)) {
                int current = badges.get(pkg);
                if (current >= 0 && current <= 999999) {
                    badge = Math.min(badge,current);
                    // A repeated nonzero OEM total must not hide a proven new message.
                    badges.put(pkg,current == 0 ? 0 : Math.max(count,current-badge));
                }
            }
            if (mark.changed || remaining != mark.total || badge != mark.badge) {
                mark.total = remaining;
                mark.badge = badge;
                save(pkg,mark);
            }
        }
    }
}
