package com.ngocnhi.meridian;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.LauncherActivityInfo;
import android.content.pm.LauncherApps;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.UserHandle;
import android.os.UserManager;
import android.provider.Settings;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/** One fresh drawer snapshot. A previous icon is a query hint, never proof of installation. */
final class LauncherDrawerQuery {
    private static final int MAX_SCOPED_QUERIES = 12;
    private final Context context;
    private final PackageManager pm;
    private final UserHandle self = android.os.Process.myUserHandle();
    private final Set<String> primary = new HashSet<>();
    final Map<String, LauncherActivity.AppItem> entries = new LinkedHashMap<>();
    boolean primaryLoaded;

    LauncherDrawerQuery(Context context) {
        this.context = context;
        pm = context.getPackageManager();
    }

    void collect(Iterable<LauncherActivity.AppItem> previous, List<String> placed) {
        collectProfiles();
        queryMain(null, PackageManager.MATCH_ALL);

        // Some ROMs return a partial bulk list during package updates. Only retry
        // missing personal packages, never the personal equivalent of a work icon.
        Set<String> missing = new LinkedHashSet<>();
        for (String key : placed) {
            if (key == null || key.indexOf('#') >= 0 || key.indexOf(':') >= 0) continue;
            ComponentName cn = ComponentName.unflattenFromString(key);
            if (cn != null && !cn.getPackageName().isEmpty()) missing.add(cn.getPackageName());
        }
        for (LauncherActivity.AppItem old : previous) {
            if (self.equals(old.userHandle) && old.className != null && !old.systemSettingsAction) {
                missing.add(old.packageName);
            }
        }
        missing.removeAll(primary);
        missing.remove(context.getPackageName());
        // Some vendor resolvers implement plain and MATCH_ALL queries differently.
        if (!hasPersonalApps() || missing.size() > MAX_SCOPED_QUERIES) {
            queryMain(null, 0);
            missing.removeAll(primary);
        }
        primaryLoaded = hasPersonalApps();
        // Do not turn a service outage or an obsolete layout into an unbounded
        // per-app binder loop on the UI thread.
        int budget = MAX_SCOPED_QUERIES;
        for (String pkg : missing) {
            if (budget-- <= 0) break;
            queryMain(pkg, 0);
        }
        addSystemSettings();
    }

    private boolean hasPersonalApps() {
        return primary.size() > (primary.contains(context.getPackageName()) ? 1 : 0);
    }

    private void collectProfiles() {
        try {
            LauncherApps launcher = (LauncherApps) context.getSystemService(Context.LAUNCHER_APPS_SERVICE);
            UserManager users = (UserManager) context.getSystemService(Context.USER_SERVICE);
            if (launcher == null || users == null) return;
            for (UserHandle user : users.getUserProfiles()) {
                try {
                    boolean current = self.equals(user);
                    long serial = current ? 0 : users.getSerialNumberForUser(user);
                    if (!current && serial < 0) continue;
                    List<LauncherActivityInfo> list = launcher.getActivityList(null, user);
                    if (list == null) continue;
                    for (LauncherActivityInfo info : list) {
                        try {
                            if (info != null && user.equals(info.getUser())) {
                                add(info.getComponentName(), user, serial, info::getLabel, false);
                            }
                        } catch (RuntimeException badEntry) { /* Skip one invalid component. */ }
                    }
                } catch (RuntimeException unavailable) { /* Other profiles remain independent. */ }
            }
        } catch (RuntimeException unavailable) { /* Personal PackageManager query still works. */ }
    }

    private void queryMain(String pkg, int flags) {
        Intent main = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(pkg);
        try {
            List<ResolveInfo> list = pm.queryIntentActivities(main, flags);
            if (list == null) return;
            for (ResolveInfo info : list) {
                try {
                    ActivityInfo a = info == null ? null : info.activityInfo;
                    if (!launchable(a) || (pkg != null && !pkg.equals(a.packageName))) continue;
                    add(new ComponentName(a.packageName, a.name), self, 0, () -> info.loadLabel(pm), false);
                } catch (RuntimeException badEntry) { /* A broken row must not truncate the list. */ }
            }
        } catch (RuntimeException unavailable) { /* Keep the independent LauncherApps results. */ }
    }

    private boolean launchable(ActivityInfo a) {
        return a != null && a.packageName != null && a.name != null && a.enabled && a.exported
                && a.applicationInfo != null && a.applicationInfo.enabled
                && (a.permission == null || a.permission.isEmpty()
                    || context.checkSelfPermission(a.permission) == PackageManager.PERMISSION_GRANTED);
    }

    // Some OEM Settings apps expose only ACTION_SETTINGS. Never invent a component,
    // use the resolver activity, or add a second entry when a launcher alias exists.
    private void addSystemSettings() {
        try {
            ResolveInfo info = pm.resolveActivity(new Intent(Settings.ACTION_SETTINGS),
                    PackageManager.MATCH_DEFAULT_ONLY | PackageManager.MATCH_SYSTEM_ONLY);
            ActivityInfo a = info == null ? null : info.activityInfo;
            if (!launchable(a) || "android".equals(a.packageName) || primary.contains(a.packageName)
                    || (a.applicationInfo.flags & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) == 0) return;
            add(new ComponentName(a.packageName, a.name), self, 0, () -> info.loadLabel(pm), true);
        } catch (RuntimeException unavailable) { /* No verified system Settings target. */ }
    }

    private void add(ComponentName cn, UserHandle user, long serial, Supplier<CharSequence> label,
                     boolean settings) {
        if (cn == null || "android.app.AppDetailsActivity".equals(cn.getClassName())) return;
        boolean current = self.equals(user);
        String key = cn.flattenToString() + (current ? "" : "#u" + serial);
        if (entries.containsKey(key)) return;
        LauncherActivity.AppItem item = new LauncherActivity.AppItem();
        item.key = key;
        item.userHandle = user;
        item.userSerial = serial;
        item.packageName = cn.getPackageName();
        item.className = cn.getClassName();
        item.systemSettingsAction = settings;
        String title = settings ? "Cài đặt" : item.packageName;
        try {
            CharSequence value = label.get();
            if (value != null && !value.toString().trim().isEmpty()) title = value.toString();
        } catch (RuntimeException badLabel) { /* A disappearing label is not an uninstall. */ }
        item.origLabel = current ? title : title + " (Tài khoản phụ)";
        entries.put(key, item);
        if (current) primary.add(item.packageName);
    }
}
