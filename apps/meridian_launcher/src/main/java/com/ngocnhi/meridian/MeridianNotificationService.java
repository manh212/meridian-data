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
    private static final Map<String, Long> acknowledgedAt = new HashMap<>();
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
        long maxTime = System.currentTimeMillis();
        for (StatusBarNotification sbn : active) {
            if (pkg.equals(sbn.getPackageName()) && sbn.getPostTime() > maxTime) {
                maxTime = sbn.getPostTime();
            }
        }
        acknowledgedAt.put(pkg, maxTime);
        if (counts.remove(pkg) != null && listener != null) {
            listener.onCountsChanged();
        }
    }

    public static void updateCounts(boolean ready, Bundle countsBundle) {
        Map<String, Integer> fresh = new HashMap<>();
        if (ready && countsBundle != null) {
            for (String pkg : countsBundle.keySet()) {
                int count = countsBundle.getInt(pkg, 0);
                if (count > 0) fresh.put(pkg, count);
            }
        }
        boolean changed = connected != ready || !counts.equals(fresh) || !active.isEmpty();
        connected = ready;
        counts.clear();
        counts.putAll(fresh);
        active = new ArrayList<>();
        if (changed && listener != null) listener.onCountsChanged();
    }

    public static void update(boolean ready, List<StatusBarNotification> snapshot) {
        Map<String, Integer> fresh = new HashMap<>();
        Map<String, Integer> summaryOnly = new HashMap<>();
        List<StatusBarNotification> messages = new ArrayList<>();
        if (ready) {
            for (StatusBarNotification item : snapshot) {
                if (item == null || item.getNotification() == null) continue;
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
                long ack = acknowledgedAt.containsKey(pkg) ? acknowledgedAt.get(pkg) : 0L;
                if (item.getPostTime() <= ack) continue;
                if (summary) {
                    if (notice.number > 0) summaryOnly.merge(pkg, notice.number, Math::max);
                    continue;
                }
                int number = extras != null && extras.length > 0 ? extras.length : Math.max(notice.number, 1);
                fresh.merge(pkg, number, Integer::sum);
            }
        }
        summaryOnly.forEach(fresh::putIfAbsent);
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
