package com.ngocnhi.meridian;

import java.io.File;
import java.util.List;

final class LauncherPluginHomePlacement {
    enum Action { NONE, ADD, RECORD, REMOVE }

    static Action plan(boolean installed, boolean recorded, boolean placed, boolean hidden) {
        if (!installed) return placed ? Action.REMOVE : Action.NONE;
        if (recorded) return Action.NONE;
        return placed || hidden ? Action.RECORD : Action.ADD;
    }

    static Action plan(boolean installed, boolean recorded, boolean placed, boolean hidden,
                       boolean autoAdd, boolean locked) {
        Action action = plan(installed, recorded, placed, hidden || !autoAdd);
        return locked && action == Action.ADD ? Action.NONE : action;
    }

    static boolean migrateShortcut(List<String> items, String oldKey, String key,
                                   boolean placed, String emptySlot) {
        boolean changed = false;
        for (int index = 0; index < items.size(); index++) {
            if (!oldKey.equals(items.get(index))) continue;
            if (!placed) {
                items.set(index, key);
                placed = true;
            } else if (emptySlot != null) {
                items.set(index, emptySlot);
            } else {
                items.remove(index--);
            }
            changed = true;
        }
        return changed;
    }

    static String markerName(String id) {
        if ("meridian_radio".equals(id)) return ".launcher-radio-home-v1";
        if ("meridian_sms".equals(id)) return ".launcher-sms-home-v1";
        return ".launcher-home-v1";
    }

    static File marker(File activeVersion) {
        return marker(activeVersion, ".launcher-radio-home-v1");
    }

    static File marker(File activeVersion, String markerName) {
        if (activeVersion == null || activeVersion.getParentFile() == null) return null;
        return new File(activeVersion.getParentFile(), markerName);
    }
}
