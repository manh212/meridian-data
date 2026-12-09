package com.ngocnhi.meridian;

public final class LauncherDrawerSearchPlacementTest {
    public static void main(String[] args) {
        check(LauncherDrawerSearchPlacement.fromPreference(null) == LauncherDrawerSearchPlacement.BOTTOM);
        check(LauncherDrawerSearchPlacement.fromPreference("") == LauncherDrawerSearchPlacement.BOTTOM);
        check(LauncherDrawerSearchPlacement.fromPreference("unknown") == LauncherDrawerSearchPlacement.BOTTOM);
        for (LauncherDrawerSearchPlacement position : LauncherDrawerSearchPlacement.values()) {
            check(LauncherDrawerSearchPlacement.fromPreference(position.preferenceValue) == position);
        }
        check(LauncherDrawerSearchPlacement.TOP.insertionIndex(2, 6) == 3);
        check(LauncherDrawerSearchPlacement.BOTTOM.insertionIndex(2, 6) == 6);
        check(LauncherDrawerSearchPlacement.TOP.previousForApps(1, 2, 3, false) == 2);
        check(LauncherDrawerSearchPlacement.TOP.previousForApps(1, 2, 3, true) == 3);
        check(LauncherDrawerSearchPlacement.TOP.previousForSearch(1, 4) == 1);
        check(LauncherDrawerSearchPlacement.BOTTOM.previousForApps(1, 2, 3, false) == 1);
        check(LauncherDrawerSearchPlacement.BOTTOM.previousForApps(1, 2, 3, true) == 1);
        check(LauncherDrawerSearchPlacement.BOTTOM.previousForSearch(1, 4) == 4);
    }

    private static void check(boolean condition) {
        if (!condition) throw new AssertionError("Unexpected drawer search placement");
    }
}
