package com.ngocnhi.meridian;

import android.app.Notification;
import android.os.Bundle;
import android.os.Parcelable;
import android.service.notification.StatusBarNotification;
import android.util.Log;
import com.google.android.accessibility.talkback.appstore.MeridianLauncherRuntimeHost;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class MeridianNotificationService {
    public interface Listener {
        void onCountsChanged();
    }

    public static final Map<String, Integer> counts = new HashMap<>();
    private static final Map<String, String> acknowledged = new HashMap<>();
    public static Listener listener;
    public static boolean connected;
    public static List<StatusBarNotification> active = new ArrayList<>();
    private static MeridianLauncherRuntimeHost host;

    private MeridianNotificationService() {}

    public static void attach(MeridianLauncherRuntimeHost runtime) {
        host = runtime;
    }

    public static void detach() {
        host = null;
        listener = null;
        updateCounts(false, null);
    }

    public static void acknowledgePackage(String pkg) {
        if (pkg == null || pkg.isEmpty()) return;
        // Remember each notification's current content: apps like Telegram update one
        // notification per chat in place without changing getPostTime(), so a timestamp
        // watermark would hide every later message until the notification is reposted.
        for (StatusBarNotification sbn : active) {
            if (sbn != null && pkg.equals(sbn.getPackageName())) {
                acknowledged.put(sbn.getKey(), fingerprint(sbn));
            }
        }
        if (counts.remove(pkg) != null && listener != null) {
            listener.onCountsChanged();
        }
    }

    /** True when this notification carries content the user has not acknowledged yet. */
    public static boolean countsAsUnread(StatusBarNotification sbn) {
        if (sbn == null) return false;
        String seen = acknowledged.get(sbn.getKey());
        return seen == null || !seen.equals(fingerprint(sbn));
    }

    private static String fingerprint(StatusBarNotification sbn) {
        Notification notice = sbn.getNotification();
        if (notice == null) return sbn.getPostTime() + ":0:0:0";
        Parcelable[] messages;
        try {
            messages = readMessages(notice.extras);
        } catch (RuntimeException e) {
            return sbn.getPostTime() + ":0:0:" + notice.number;
        }
        return sbn.getPostTime() + ":" + messageCount(notice, messages) + ":"
                + latestMessageTime(messages) + ":" + notice.number;
    }

    private static int messageCount(Notification notice, Parcelable[] messages) {
        return messages != null && messages.length > 0
                ? messages.length : Math.max(notice.number, 1);
    }

    private static long latestMessageTime(Parcelable[] messages) {
        long latest = 0L;
        if (messages == null) return latest;
        for (Parcelable item : messages) {
            if (item instanceof Bundle) {
                long time = ((Bundle) item).getLong("time", 0L);
                if (time > latest) latest = time;
            }
        }
        return latest;
    }

    public static void updateCounts(boolean ready, Bundle countsBundle) {
        Map<String, Integer> fresh = new HashMap<>();
        if (ready && countsBundle != null) {
            for (String pkg : countsBundle.keySet()) {
                int count = countsBundle.getInt(pkg, 0);
                if (count > 0) fresh.put(pkg, count);
            }
        }
        boolean changed = connected != ready || !counts.equals(fresh) || (!ready && !active.isEmpty());
        connected = ready;
        counts.clear();
        counts.putAll(fresh);
        if (!ready) {
            active = new ArrayList<>();
        }
        if (changed && listener != null) listener.onCountsChanged();
    }

    public static void update(boolean ready, List<StatusBarNotification> snapshot) {
        Map<String, Integer> fresh = new HashMap<>();
        Map<String, Integer> summaryOnly = new HashMap<>();
        java.util.Set<String> packagesWithChildren = new java.util.HashSet<>();
        java.util.Set<String> snapshotKeys = new java.util.HashSet<>();
        List<StatusBarNotification> messages = new ArrayList<>();
        if (ready) {
            for (StatusBarNotification item : snapshot) {
                if (item == null || item.getNotification() == null) continue;
                snapshotKeys.add(item.getKey());
                String pkg = item.getPackageName();
                Notification notice = item.getNotification();
                Parcelable[] extras;
                try {
                    extras = readMessages(notice.extras);
                } catch (RuntimeException e) {
                    Log.w("MeridianLauncher", "Could not read notification contents", e);
                    continue;
                }
                boolean summary = (notice.flags & Notification.FLAG_GROUP_SUMMARY) != 0;
                messages.add(item);
                if ("android".equals(pkg) || item.isOngoing() || !item.isClearable()) continue;
                if (!summary) packagesWithChildren.add(pkg);
                if (!countsAsUnread(item)) continue;
                if (summary) {
                    if (notice.number > 0) summaryOnly.merge(pkg, notice.number, Math::max);
                    continue;
                }
                fresh.merge(pkg, messageCount(notice, extras), Integer::sum);
            }
            acknowledged.keySet().retainAll(snapshotKeys);
        }
        // The group summary number is only a fallback for packages whose individual
        // notifications are not visible at all; when children exist they are the truth,
        // even when every child was already acknowledged.
        summaryOnly.forEach((pkg, number) -> {
            if (!packagesWithChildren.contains(pkg)) fresh.putIfAbsent(pkg, number);
        });
        messages.sort((a, b) -> a.isOngoing() != b.isOngoing()
                ? (a.isOngoing() ? 1 : -1) : Long.compare(b.getPostTime(), a.getPostTime()));
        boolean changed = connected != ready || !counts.equals(fresh) || !sameSnapshot(messages);
        connected = ready;
        counts.clear();
        counts.putAll(fresh);
        active = messages;
        if (changed && listener != null) listener.onCountsChanged();
    }

    private static Parcelable[] readMessages(Bundle extras) {
        if (extras == null) return null;
        extras.getCharSequence(Notification.EXTRA_TITLE);
        extras.getCharSequence(Notification.EXTRA_BIG_TEXT);
        extras.getCharSequence(Notification.EXTRA_TEXT);
        extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE);
        Parcelable[] messages = extras.getParcelableArray(Notification.EXTRA_MESSAGES);
        if (messages != null && messages.length > 0 && messages[messages.length - 1] instanceof Bundle) {
            ((Bundle) messages[messages.length - 1]).getCharSequence("text");
        }
        return messages;
    }

    private static boolean sameSnapshot(List<StatusBarNotification> other) {
        if (active.size() != other.size()) return false;
        for (int i = 0; i < active.size(); i++) {
            StatusBarNotification previous = active.get(i);
            StatusBarNotification next = other.get(i);
            if (!previous.getKey().equals(next.getKey()) || previous.getPostTime() != next.getPostTime()) return false;
        }
        return true;
    }

    public static boolean dismiss(String key) {
        if (!connected || host == null) return false;
        host.dismissLauncherNotification(key);
        return true;
    }

    public static boolean dismissAll() {
        if (!connected || host == null) return false;
        host.dismissLauncherNotification(null);
        return true;
    }
}
