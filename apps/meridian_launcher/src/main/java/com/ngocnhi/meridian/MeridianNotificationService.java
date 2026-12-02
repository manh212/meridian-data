package com.ngocnhi.meridian;

import android.app.Notification;
import android.os.Parcelable;
import android.service.notification.StatusBarNotification;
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
        update(false, new ArrayList<>());
    }

    public static void update(boolean ready, List<StatusBarNotification> snapshot) {
        Map<String, Integer> fresh = new HashMap<>();
        Map<String, Integer> summaryOnly = new HashMap<>();
        List<StatusBarNotification> messages = new ArrayList<>();
        if (ready) {
            for (StatusBarNotification item : snapshot) {
                String pkg = item.getPackageName();
                Notification notice = item.getNotification();
                boolean summary = (notice.flags & Notification.FLAG_GROUP_SUMMARY) != 0;
                if (!summary) messages.add(item);
                if ("android".equals(pkg) || item.isOngoing() || !item.isClearable()) continue;
                if (summary) {
                    if (notice.number > 0) summaryOnly.merge(pkg, notice.number, Math::max);
                    continue;
                }
                Parcelable[] extras = notice.extras == null ? null
                        : notice.extras.getParcelableArray(Notification.EXTRA_MESSAGES);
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
