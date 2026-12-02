package com.ngocnhi.meridian;

import android.service.notification.StatusBarNotification;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Compatibility bridge for unread notification counts in `.mpk` plugin mode.
 * Does not register a duplicate NotificationListenerService alongside Meridian's built-in service.
 */
public final class MeridianNotificationService {

    public interface Listener {
        void onCountsChanged();
    }

    public static final Map<String, Integer> counts = new ConcurrentHashMap<>();
    public static volatile Listener listener;
    public static volatile boolean connected = false;
    public static volatile List<StatusBarNotification> active = new ArrayList<>();

    private MeridianNotificationService() {}

    public static boolean dismiss(String key) {
        return false;
    }

    public static boolean dismissAll() {
        return false;
    }
}
