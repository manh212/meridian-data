package com.ngocnhi.meridian;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

public final class LauncherUnreadState {
    private final Map<String, Integer> notifications = new HashMap<>();
    private final Map<String, Long> notificationTimes = new HashMap<>();
    private final Map<String, Integer> badges = new HashMap<>();
    private final Map<String, Long> badgeTimes = new HashMap<>();

    public void replace(Map<String, Integer> notices, Map<String, Long> noticeTimes,
            Map<String, Integer> values, Map<String, Long> times) {
        notifications.clear(); notifications.putAll(notices);
        notificationTimes.clear(); notificationTimes.putAll(noticeTimes);
        badges.clear(); badges.putAll(values);
        badgeTimes.clear(); badgeTimes.putAll(times);
    }

    private boolean useBadge(String pkg, long now) {
        Long time = badgeTimes.get(pkg);
        Integer count = badges.get(pkg);
        return time != null && time > 0 && count != null && count >= 0 && count <= 999999
                && now >= time && now - time <= 900000L
                && notificationTimes.getOrDefault(pkg, 0L) <= time;
    }

    public int count(String pkg, long now) {
        return useBadge(pkg, now) ? badges.get(pkg) : notifications.getOrDefault(pkg, 0);
    }

    public boolean hasConsistentDetails(String pkg, long now) {
        return !useBadge(pkg, now) || badges.get(pkg).equals(notifications.getOrDefault(pkg, 0));
    }

    public Map<String, Integer> counts(long now) {
        Set<String> packages = new HashSet<>(notifications.keySet());
        packages.addAll(badges.keySet());
        Map<String, Integer> result = new HashMap<>();
        for (String pkg : packages) {
            int count = count(pkg, now);
            if (count > 0) result.put(pkg, count);
        }
        return result;
    }
}
