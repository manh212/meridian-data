package com.ngocnhi.meridian;

import java.io.File;
import java.nio.file.Files;

public final class LauncherPluginHomePlacementTest {
    public static void main(String[] args) throws Exception {
        usingPolicy();
        markerSurvivesUpdateAndResetsOnUninstall();
        System.out.println("Radio home placement regression checks passed");
    }

    private static void usingPolicy() {
        check(LauncherPluginHomePlacement.plan(false, false, false, false) == LauncherPluginHomePlacement.Action.NONE);
        check(LauncherPluginHomePlacement.plan(true, false, false, false) == LauncherPluginHomePlacement.Action.ADD);
        check(LauncherPluginHomePlacement.plan(true, false, true, false) == LauncherPluginHomePlacement.Action.RECORD);
        check(LauncherPluginHomePlacement.plan(true, false, false, true) == LauncherPluginHomePlacement.Action.RECORD);
        check(LauncherPluginHomePlacement.plan(true, true, true, false) == LauncherPluginHomePlacement.Action.NONE);
        check(LauncherPluginHomePlacement.plan(true, true, false, false) == LauncherPluginHomePlacement.Action.NONE);
        check(LauncherPluginHomePlacement.plan(false, true, true, false) == LauncherPluginHomePlacement.Action.REMOVE);
    }

    private static void markerSurvivesUpdateAndResetsOnUninstall() throws Exception {
        File root = Files.createTempDirectory("radio-home-placement").toFile();
        File radio = new File(root, "meridian_radio");
        File v1 = new File(radio, "v231");
        File v2 = new File(radio, "v232");
        try {
            check(v1.mkdirs());
            check(v2.mkdir());
            File marker = LauncherPluginHomePlacement.marker(v1);
            check(marker != null && marker.createNewFile());
            check(marker.equals(LauncherPluginHomePlacement.marker(v2)));
            check(v1.delete());
            check(LauncherPluginHomePlacement.marker(v2).isFile());
            check(marker.delete());
            check(v2.delete());
            check(radio.delete());
            check(v2.mkdirs());
            check(!LauncherPluginHomePlacement.marker(v2).exists());
            check(LauncherPluginHomePlacement.plan(true, false, false, false) == LauncherPluginHomePlacement.Action.ADD);
        } finally {
            delete(root);
        }
    }

    private static void delete(File file) {
        File[] children = file.listFiles();
        if (children != null) for (File child : children) delete(child);
        file.delete();
    }

    private static void check(boolean condition) {
        if (!condition) throw new AssertionError("Radio home placement policy failed");
    }
}
