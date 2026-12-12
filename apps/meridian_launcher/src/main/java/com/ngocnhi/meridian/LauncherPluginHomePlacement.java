package com.ngocnhi.meridian;

import java.io.File;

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
