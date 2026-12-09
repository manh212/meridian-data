package com.ngocnhi.meridian;

enum LauncherDrawerSearchPlacement {
    TOP("top"),
    BOTTOM("bottom");

    final String preferenceValue;

    LauncherDrawerSearchPlacement(String preferenceValue) {
        this.preferenceValue = preferenceValue;
    }

    static LauncherDrawerSearchPlacement fromPreference(String value) {
        return TOP.preferenceValue.equals(value) ? TOP : BOTTOM;
    }

    int insertionIndex(int moreIndex, int childCountWithoutSearch) {
        return this == TOP ? moreIndex + 1 : childCountWithoutSearch;
    }

    int previousForApps(int moreId, int searchId, int clearId, boolean clearVisible) {
        if (this == BOTTOM) return moreId;
        return clearVisible ? clearId : searchId;
    }

    int previousForSearch(int moreId, int appsId) {
        return this == TOP ? moreId : appsId;
    }
}
