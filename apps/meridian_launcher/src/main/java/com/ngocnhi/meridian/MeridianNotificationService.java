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
    private static String hostPackage = "io.github.aaron_gh.meridian";

    private MeridianNotificationService() {}

    public static void setHostPackage(String pkg) {
        if (pkg != null && !pkg.isEmpty()) hostPackage = pkg;
    }

    static String notificationBucket(StatusBarNotification item) {
        if (item == null) return null;
        String pkg = item.getPackageName();
        if (pkg == null || pkg.isEmpty()) return null;
        if (!hostPackage.equals(pkg)) return pkg;
        Notification notice = item.getNotification();
        if (notice == null || android.os.Build.VERSION.SDK_INT < 26) return null;
        String ch = notice.getChannelId();
        if (ch == null || ch.isEmpty()) return null;
        if (ch.startsWith("doc_bao_")) return "plugin:meridian_docbao";
        if ("tin_moi".equals(ch) || "tin_moi_am_rieng".equals(ch) || "thong_tin".equals(ch)) return "plugin:meridian_sms";
        if ("incoming".equals(ch) || "ongoing".equals(ch) || "missed".equals(ch) || "blocked".equals(ch) || "sos".equals(ch)) return "plugin:meridian_phone";
        if ("fm_smart_downloads".equals(ch) || "file_ops".equals(ch) || "wifi_share".equals(ch)) return "plugin:meridian_file_manager";
        if ("radio_playback".equals(ch) || "radio_notice".equals(ch)) return "plugin:meridian_radio";
        if ("meridian_music_playback".equals(ch)) return "plugin:meridian_music";
        if ("recording".equals(ch) || "recording_done".equals(ch) || "recorder_playback".equals(ch) || "call_speaker".equals(ch)) return "plugin:meridian_recorder";
        return null;
    }

    private static LauncherBadgeSeen seen;
    private static Map<String,Integer> rawTotals = new HashMap<>();
    private static Map<String,Map<String,Integer>> rawDetails = new HashMap<>();
    private static Map<String,Integer> unreadByKey = new HashMap<>();

    public static void attach(MeridianLauncherRuntimeHost runtime, android.content.SharedPreferences store) {
        host = runtime;
        seen = new LauncherBadgeSeen(store);
    }

    static void opened(String pkg, long now) {
        if (seen == null || pkg == null || pkg.isEmpty()) return;
        if (!counts.containsKey(pkg)) {
            // A cold launch may beat the first host snapshot. The first aggregate
            // then sets the baseline; timestamps still identify newer messages.
            if (!connected && seen.get(pkg) == null)
                seen.opened(pkg,now,Integer.MAX_VALUE,Integer.MAX_VALUE,null);
            return;
        }
        int total = Math.max(0,rawTotals.getOrDefault(pkg,0));
        int badge = badges.getOrDefault(pkg,-1);
        seen.opened(pkg,now,total,
                badge < 0 || badge > 999999 ? total : badge,rawDetails.get(pkg));
        counts.remove(pkg);
        if (listener != null) listener.onCountsChanged();
    }

    public static void detach() {
        host = null;
        seen = null;
        observedTimes.clear();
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
        return unreadCount(sbn) > 0;
    }

    static int unreadCount(StatusBarNotification item) {
        String bucket = notificationBucket(item);
        if (bucket == null || !counts.containsKey(bucket)
                || !unread.hasConsistentDetails(bucket,System.currentTimeMillis())) return 0;
        return unreadByKey.getOrDefault(item.getKey(),0);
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
        update(ready, java.util.Collections.emptyList(), countsBundle);
    }

    public static void update(boolean ready, List<StatusBarNotification> snapshot) {
        update(ready,snapshot,null);
    }

    public static void update(boolean ready, List<StatusBarNotification> snapshot, Bundle countsBundle) {
        Map<String,Integer> fresh = new HashMap<>();
        Map<String,Integer> totals = new HashMap<>();
        Map<String,Integer> summaryOnly = new HashMap<>();
        Map<String,Integer> summaryVisible = new HashMap<>();
        Map<String,Map<String,Integer>> details = new HashMap<>();
        Map<String,Integer> perKey = new HashMap<>();
        Map<String,Long> notificationTimes = new HashMap<>();
        Map<String,String> nextFingerprints = new HashMap<>();
        List<StatusBarNotification> messages = new ArrayList<>();
        if (ready) {
            for (StatusBarNotification item : snapshot) {
                if (item == null || item.getNotification() == null
                        || !android.os.Process.myUserHandle().equals(item.getUser())) continue;
                String pkg = notificationBucket(item);
                Notification notice = item.getNotification();
                Parcelable[] extras;
                try {
                    extras = readMessages(notice.extras);
                    nextFingerprints.put(item.getKey(), fingerprint(item));
                } catch (RuntimeException e) {
                    Log.w("MeridianLauncher", "Could not read notification contents");
                    continue;
                }
                messages.add(item);
                if (pkg == null || "android".equals(pkg) || item.isOngoing() || !item.isClearable()) continue;
                notificationTimes.merge(pkg, Math.max(item.getPostTime(), latestMessageTime(extras)), Math::max);
                if ((notice.flags & Notification.FLAG_GROUP_SUMMARY) != 0) {
                    if (notice.number > 0) {
                        summaryOnly.merge(pkg, notice.number, Math::max);
                        details.computeIfAbsent(pkg,k -> new HashMap<>()).put(item.getKey(),notice.number);
                        LauncherBadgeSeen.Mark mark = seen == null ? null : seen.get(pkg);
                        int remaining = mark == null ? notice.number : mark.unread(item,notice.number,null);
                        if (remaining > 0) summaryVisible.merge(pkg,remaining,Math::max);
                    }
                    continue;
                }
                int raw = messageCount(notice,extras);
                totals.merge(pkg,raw,Integer::sum);
                details.computeIfAbsent(pkg,k -> new HashMap<>()).put(item.getKey(),raw);
                LauncherBadgeSeen.Mark mark = seen == null ? null : seen.get(pkg);
                int count = mark == null ? raw : mark.unread(item,raw,extras);
                if (count > 0) {
                    fresh.merge(pkg,count,Integer::sum);
                    perKey.put(item.getKey(),count);
                }
            }
            // The host caps detailed parcels, but also sends totals over all active notices.
            // For missing details use only the increase in that total. Never add summaries
            // on top of children, or suppress a proven new key when an old one vanished.
            summaryVisible.forEach((pkg,count) -> {
                if (!totals.containsKey(pkg)) fresh.put(pkg,count);
            });
            summaryOnly.forEach(totals::putIfAbsent);
            if (countsBundle != null) for (String pkg : countsBundle.keySet()) {
                if (hostPackage.equals(pkg)) continue;
                int total = countsBundle.getInt(pkg,0);
                if (total > totals.getOrDefault(pkg,0)) {
                    totals.put(pkg,total);
                    resolveTotal(pkg,total,fresh);
                }
            }
        }
        messages.sort((a, b) -> a.isOngoing() != b.isOngoing()
                ? (a.isOngoing() ? 1 : -1) : Long.compare(b.getPostTime(), a.getPostTime()));
        observedTimes.forEach((pkg,time) -> notificationTimes.merge(pkg,time,Math::max));
        Map<String,Integer> adjusted = ready ? new HashMap<>(badges) : new HashMap<>();
        if (ready && seen != null) {
            for (String pkg : adjusted.keySet()) seen.get(pkg);
            seen.reconcile(totals,fresh,adjusted,badgeTimes);
        }
        unread.replace(fresh,notificationTimes,adjusted,ready ? badgeTimes : new HashMap<>());
        Map<String,Integer> resolved = unread.counts(System.currentTimeMillis());
        boolean changed = connected != ready || !counts.equals(resolved) || !fingerprints.equals(nextFingerprints)
                || !unreadByKey.equals(perKey);
        fingerprints = nextFingerprints;
        connected = ready;
        rawTotals = totals;
        rawDetails = details;
        unreadByKey = perKey;
        counts.clear();
        counts.putAll(resolved);
        active = messages;
        if (changed && listener != null) listener.onCountsChanged();
    }

    private static void resolveTotal(String pkg, int total, Map<String,Integer> fresh) {
        LauncherBadgeSeen.Mark mark = seen == null ? null : seen.get(pkg);
        int count = mark == null ? total : Math.max(0,total - mark.total);
        if (count > 0) fresh.merge(pkg,count,Math::max);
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
        if (!connected || !(host instanceof android.content.Context)
                || !ReaderAccess.enabled((android.content.Context)host)) return false;
        host.dismissLauncherNotification(key);
        return true;
    }

    public static boolean dismissAll() {
        if (!connected || !(host instanceof android.content.Context)
                || !ReaderAccess.enabled((android.content.Context)host)) return false;
        host.dismissLauncherNotification(null);
        return true;
    }
}
