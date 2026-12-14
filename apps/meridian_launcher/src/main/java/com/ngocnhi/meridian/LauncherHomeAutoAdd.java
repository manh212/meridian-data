package com.ngocnhi.meridian;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.ToLongFunction;

/** A package is observed once, not once per activity, screen refresh or app update. */
final class LauncherHomeAutoAdd {
    final Set<String> seen;
    final Set<String> pending;

    LauncherHomeAutoAdd(Set<String> seen, Set<String> pending) {
        this.seen = new HashSet<>(seen);
        this.pending = new HashSet<>(pending);
    }

    static boolean fresh(boolean savedScreen, boolean savedDock, boolean savedFolders, boolean initialized) {
        // A saved empty page is an explicit layout too.
        return !savedScreen && !savedDock && !savedFolders && !initialized;
    }

    void packageEvent(String pkg, boolean added, boolean replacing, boolean enabled) {
        if (pkg == null || pkg.isEmpty()) return;
        if (replacing) {
            if (!pending.contains(pkg)) seen.add(pkg);
        } else if (!added) {
            pending.remove(pkg);
            seen.remove(pkg);
        } else if (!enabled) {
            pending.remove(pkg);
            seen.add(pkg);
        } else if (!seen.contains(pkg)) {
            pending.add(pkg);
        }
    }

    /** On upgrade only establish a baseline. Never infer "new" merely from a missing icon. */
    List<String> plan(Map<String, String> visible, Set<String> installed, Set<String> placed,
                      boolean seed, long since, boolean enabled, boolean locked,
                      ToLongFunction<String> installedAt) {
        List<String> add = new ArrayList<>();
        if (!enabled) pending.clear();
        for (String pkg : installed) {
            if (seen.contains(pkg)) continue;
            if (!enabled || !visible.containsKey(pkg) || placed.contains(pkg)) {
                pending.remove(pkg);
                seen.add(pkg);
                continue;
            }
            if (!seed && !pending.contains(pkg)) {
                // Do not re-add old packages after an alias change, unhide or incomplete query.
                long firstInstall = since == 0 ? 0 : installedAt.applyAsLong(pkg);
                if (firstInstall < 0) continue; // Temporarily unavailable; retry on next load.
                if (firstInstall <= since) {
                    seen.add(pkg);
                    continue;
                }
            }
            pending.add(pkg);
        }
        // Iterate in drawer order, not hash order. Locks defer; OFF forgets.
        if (!locked && enabled) {
            for (Map.Entry<String,String> app : visible.entrySet()) {
                if (pending.remove(app.getKey()) && seen.add(app.getKey())) add.add(app.getValue());
            }
        }
        return add;
    }
}
