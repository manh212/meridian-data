package com.ngocnhi.meridian;

final class LauncherDrawerReturn {
    private String key;
    private boolean away;

    boolean closeAfterLaunch(boolean visible, boolean folder, String itemKey) {
        clear();
        if (visible && !folder) key = itemKey;
        return visible && folder;
    }

    void onPause() {
        away = key != null;
    }

    String target(boolean resumed, boolean windowFocused) {
        return away && resumed && windowFocused ? key : null;
    }

    void clear() {
        key = null;
        away = false;
    }
}
