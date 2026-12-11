package com.ngocnhi.meridian;

import java.io.File;

final class LauncherPluginHomePlacement {
    enum Action { NONE, ADD, RECORD, REMOVE }

    static Action plan(boolean installed, boolean recorded, boolean placed, boolean hidden) {
        if (!installed) return placed ? Action.REMOVE : Action.NONE;
        if (recorded) return Action.NONE;
        return placed || hidden ? Action.RECORD : Action.ADD;
    }

    static File marker(File activeVersion) {
        return marker(activeVersion, ".launcher-radio-home-v1");
    }

    static File marker(File activeVersion, String markerName) {
        if (activeVersion == null || activeVersion.getParentFile() == null) return null;
        return new File(activeVersion.getParentFile(), markerName);
    }
}
