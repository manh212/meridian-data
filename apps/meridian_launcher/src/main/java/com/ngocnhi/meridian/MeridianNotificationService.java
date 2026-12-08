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
    private static final LauncherUnreadState unread = new LauncherUnreadState();
    private static final Map<String, Integer> badges = new HashMap<>();
    private static final Map<String, Long> badgeTimes = new HashMap<>();
    private static final Map<String, Long> observedTimes = new HashMap<>();
    private static Map<String, String> fingerprints = new HashMap<>();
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
        badges.clear();
        badgeTimes.clear();
        updateCounts(false, null);
    }

    public static void applyBadges(Bundle values, Bundle times, Bundle notifications) {
        badges.clear();
        badgeTimes.clear();
        observedTimes.clear();
        if (notifications != null) for (String pkg : notifications.keySet()) {
            observedTimes.put(pkg, notifications.getLong(pkg, 0));
        }
        if (values == null || times == null) return;
        for (String pkg : values.keySet()) {
            badges.put(pkg, values.getInt(pkg, -1));
            badgeTimes.put(pkg, times.getLong(pkg, 0));
        }
    }

    public static boolean countsAsUnread(StatusBarNotification sbn) {
        long now = System.currentTimeMillis();
        return sbn != null && unread.count(sbn.getPackageName(), now) > 0
                && unread.hasConsistentDetails(sbn.getPackageName(), now);
    }

    private static String fingerprint(StatusBarNotification sbn) {
        Notification notice = sbn.getNotification();
        StringBuilder value = new StringBuilder().append(sbn.getPostTime());
        if (notice == null) return value.toString();
        value.append(':').append(notice.number).append(':').append(notice.flags);
        Bundle extras = notice.extras;
        if (extras != null) {
            for (String key : new String[]{Notification.EXTRA_TITLE, Notification.EXTRA_TEXT,
                    Notification.EXTRA_BIG_TEXT, Notification.EXTRA_CONVERSATION_TITLE}) {
                append(value, extras.getCharSequence(key));
            }
            Parcelable[] messages = readMessages(extras);
            if (messages != null) for (Parcelable item : messages) {
                if (item instanceof Bundle) {
                    Bundle message = (Bundle) item;
                    value.append(':').append(message.getLong("time", 0));
                    append(value, message.getCharSequence("text"));
                    append(value, message.getCharSequence("sender"));
                }
            }
        }
        return value.toString();
    }

    private static void append(StringBuilder result, CharSequence value) {
        String text = value == null ? "" : value.toString();
        result.append(':').append(text.length()).append(':').append(text);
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
        unread.replace(fresh, new HashMap<>(observedTimes), ready ? badges : new HashMap<>(), ready ? badgeTimes : new HashMap<>());
        Map<String, Integer> resolved = unread.counts(System.currentTimeMillis());
        boolean changed = connected != ready || !counts.equals(resolved) || !active.isEmpty();
        connected = ready;
        counts.clear();
        counts.putAll(resolved);
        active = new ArrayList<>();
        fingerprints.clear();
        if (changed && listener != null) listener.onCountsChanged();
    }

    public static void update(boolean ready, List<StatusBarNotification> snapshot) {
        Map<String, Integer> fresh = new HashMap<>();
        Map<String, Integer> summaryOnly = new HashMap<>();
        java.util.Set<String> packagesWithChildren = new java.util.HashSet<>();
        Map<String, Long> notificationTimes = new HashMap<>();
        Map<String, String> nextFingerprints = new HashMap<>();
        List<StatusBarNotification> messages = new ArrayList<>();
        if (ready) {
            for (StatusBarNotification item : snapshot) {
                if (item == null || item.getNotification() == null) continue;
                String pkg = item.getPackageName();
                Notification notice = item.getNotification();
                Parcelable[] extras;
                try {
                    extras = readMessages(notice.extras);
                    nextFingerprints.put(item.getKey(), fingerprint(item));
                } catch (RuntimeException e) {
                    Log.w("MeridianLauncher", "Could not read notification contents", e);
                    continue;
                }
                boolean summary = (notice.flags & Notification.FLAG_GROUP_SUMMARY) != 0;
                messages.add(item);
                if ("android".equals(pkg) || item.isOngoing() || !item.isClearable()) continue;
                if (!summary) packagesWithChildren.add(pkg);
                notificationTimes.merge(pkg, Math.max(Math.max(item.getPostTime(), latestMessageTime(extras)), observedTimes.getOrDefault(pkg, 0L)), Math::max);
                if (summary) {
                    if (notice.number > 0) summaryOnly.merge(pkg, notice.number, Math::max);
                    continue;
                }
                fresh.merge(pkg, messageCount(notice, extras), Integer::sum);
            }
        }
        // The group summary number is only a fallback for packages whose individual
        // notifications are not visible at all; when children exist they are the truth,
        // even when every child was already acknowledged.
        summaryOnly.forEach((pkg, number) -> {
            if (!packagesWithChildren.contains(pkg)) fresh.putIfAbsent(pkg, number);
        });
        messages.sort((a, b) -> a.isOngoing() != b.isOngoing()
                ? (a.isOngoing() ? 1 : -1) : Long.compare(b.getPostTime(), a.getPostTime()));
        // Also carry forward observed removal/update timestamps for packages with 0 remaining notifications
        // so stale launcher badges cannot override cleared notifications.
        observedTimes.forEach((pkg, time) -> notificationTimes.merge(pkg, time, Math::max));
        unread.replace(fresh, notificationTimes, ready ? badges : new HashMap<>(), ready ? badgeTimes : new HashMap<>());
        Map<String, Integer> resolved = unread.counts(System.currentTimeMillis());
        boolean changed = connected != ready || !counts.equals(resolved) || !fingerprints.equals(nextFingerprints);
        fingerprints = nextFingerprints;
        connected = ready;
        counts.clear();
        counts.putAll(resolved);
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
