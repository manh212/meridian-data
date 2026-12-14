package com.ngocnhi.meridian;

import android.content.Context;
import android.content.pm.ShortcutInfo;
import android.os.Process;
import android.os.UserHandle;
import android.os.UserManager;
import android.service.notification.StatusBarNotification;

/** Unqualified shortcut owners in existing layouts always mean the launcher user.
 * Other profiles use Android's persistent serial, never a reusable user ID. */
final class LauncherShortcutProfile {
    private LauncherShortcutProfile() {}

    static boolean personal(UserHandle user) {
        return Process.myUserHandle().equals(user);
    }

    static String owner(LauncherActivity.AppItem item) {
        if (item.userHandle == null || item.packageName == null) return null;
        if (personal(item.userHandle)) return item.packageName;
        return item.userSerial < 0 ? null : item.packageName + "#u" + item.userSerial;
    }

    static String pinKey(Context context, ShortcutInfo info) {
        UserHandle user = info.getUserHandle();
        if (user == null) return null;
        String owner = info.getPackage();
        if (!personal(user)) {
            UserManager users = context.getSystemService(UserManager.class);
            if (users == null) return null;
            long serial = users.getSerialNumberForUser(user);
            if (serial < 0) return null;
            owner += "#u" + serial;
            if (!user.equals(resolve(context, owner))) return null;
        }
        return LauncherActivity.SHORTCUT_PREFIX + owner + "/" + info.getId();
    }

    static String packageOf(String owner) {
        int marker = owner.indexOf("#u");
        return marker < 0 ? owner : owner.substring(0, marker);
    }

    static UserHandle resolve(Context context, String owner) {
        if (owner == null) return null;
        int marker = owner.indexOf("#u");
        if (marker < 0) return Process.myUserHandle();
        try {
            long serial = Long.parseLong(owner.substring(marker + 2));
            UserManager users = context.getSystemService(UserManager.class);
            if (users == null || serial < 0) return null;
            for (UserHandle user : users.getUserProfiles()) {
                if (!personal(user) && serial == users.getSerialNumberForUser(user)
                        && !users.isQuietModeEnabled(user)) return user;
            }
        } catch (RuntimeException unavailable) {
            // A removed, suspended or inaccessible profile must not become the personal one.
        }
        return null;
    }

    static boolean available(Context context, LauncherActivity.AppItem item) {
        return item.userHandle != null && item.userHandle.equals(resolve(context, owner(item)));
    }

    static boolean matches(ShortcutInfo info, String pkg, UserHandle user) {
        return info != null && user != null && user.equals(info.getUserHandle()) && pkg.equals(info.getPackage());
    }

    static boolean matches(StatusBarNotification sbn, String pkg, UserHandle user) {
        if (sbn == null || user == null || !user.equals(sbn.getUser()) || !pkg.equals(sbn.getPackageName())
                || sbn.getNotification() == null) return false;
        android.app.PendingIntent tap = sbn.getNotification().contentIntent;
        return tap == null || user.equals(tap.getCreatorUserHandle());
    }
}
