package com.ngocnhi.meridian;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Pure helper for keeping home-screen pinned shortcuts (#s:pkg/id) separate from per-app
 * quick-action shortcuts and unpinning them from Android when removed from the launcher.
 */
final class LauncherPinnedShortcutHelper {
    static final String SHORTCUT_PREFIX = "#s:";
    static final String PIN_LABEL_PREFIX = "pin_label_";

    private LauncherPinnedShortcutHelper() {}

    static boolean isHomeShortcutKey(String key) {
        return key != null && key.startsWith(SHORTCUT_PREFIX);
    }

    /** Returns {@code [packageName, shortcutId]} for {@code #s:pkg/id}, or {@code null} if invalid. */
    static String[] parseHomeShortcutKey(String key) {
        if (!isHomeShortcutKey(key)) return null;
        String rest = key.substring(SHORTCUT_PREFIX.length());
        int slash = rest.indexOf('/');
        if (slash <= 0 || slash >= rest.length() - 1) return null;
        return new String[] {rest.substring(0, slash), rest.substring(slash + 1)};
    }

    static boolean shouldUnpinHomeShortcut(
            String key, boolean layoutLoaded, boolean placed, boolean pending) {
        return layoutLoaded && !placed && !pending && parseHomeShortcutKey(key) != null;
    }

    static Set<String> collectPlacedShortcutIds(String pkg, Iterable<String> placedKeys) {
        Set<String> ids = new HashSet<>();
        if (pkg == null || pkg.isEmpty() || placedKeys == null) return ids;
        for (String key : placedKeys) {
            String[] parsed = parseHomeShortcutKey(key);
            if (parsed != null && pkg.equals(parsed[0])) {
                ids.add(parsed[1]);
            }
        }
        return ids;
    }

    static Set<String> collectHomeShortcutIdsFromPrefKeys(String pkg, Iterable<String> prefKeys) {
        Set<String> ids = new HashSet<>();
        if (pkg == null || pkg.isEmpty() || prefKeys == null) return ids;
        for (String pk : prefKeys) {
            if (pk == null || !pk.startsWith(PIN_LABEL_PREFIX + SHORTCUT_PREFIX)) continue;
            String[] parsed = parseHomeShortcutKey(pk.substring(PIN_LABEL_PREFIX.length()));
            if (parsed != null && pkg.equals(parsed[0])) {
                ids.add(parsed[1]);
            }
        }
        return ids;
    }

    /**
     * Home-screen shortcuts pinned via PinItemRequest belong on the home screen, not in another
     * app's quick-action chat list as "<Label>, đã ghim".
     */
    static boolean shouldHideHomePinnedShortcutFromAppActions(
            String shortcutId,
            boolean isPinned,
            boolean isDynamic,
            boolean isManifest,
            Collection<String> homeShortcutIds) {
        if (shortcutId == null || shortcutId.isEmpty() || homeShortcutIds == null) return false;
        if (!homeShortcutIds.contains(shortcutId)) return false;
        return isPinned && !isDynamic && !isManifest;
    }

    /**
     * Removes {@code shortcutIdToUnpin} from {@code currentPinnedIds}. Returns {@code null} when
     * {@code shortcutIdToUnpin} was not present, avoiding unnecessary {@code pinShortcuts} calls.
     */
    static List<String> computeRemainingPinnedIds(
            List<String> currentPinnedIds, String shortcutIdToUnpin) {
        if (currentPinnedIds == null || shortcutIdToUnpin == null || shortcutIdToUnpin.isEmpty()) {
            return null;
        }
        if (!currentPinnedIds.contains(shortcutIdToUnpin)) return null;
        List<String> remaining = new ArrayList<>(currentPinnedIds.size());
        for (String id : currentPinnedIds) {
            if (id != null && !id.equals(shortcutIdToUnpin)) {
                remaining.add(id);
            }
        }
        return remaining;
    }
}
