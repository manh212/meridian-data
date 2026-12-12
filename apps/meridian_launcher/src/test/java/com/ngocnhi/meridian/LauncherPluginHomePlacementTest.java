package com.ngocnhi.meridian;

import java.io.File;
import java.nio.file.Files;

public final class LauncherPluginHomePlacementTest {
    public static void main(String[] args) throws Exception {
        usingPolicy();
        migrateExistingSmsShortcut();
        check(LauncherPluginHomePlacement.plan(true, false, false, false, false, false)
                == LauncherPluginHomePlacement.Action.RECORD);
        check(LauncherPluginHomePlacement.plan(true, false, false, false, true, true)
                == LauncherPluginHomePlacement.Action.NONE);
        check(LauncherPluginHomePlacement.plan(true, false, false, false, true, false)
                == LauncherPluginHomePlacement.Action.ADD);
        check(LauncherPluginHomePlacement.plan(true, false, true, false, true, true)
                == LauncherPluginHomePlacement.Action.RECORD);
        check(LauncherPluginHomePlacement.plan(false, true, true, false, true, true)
                == LauncherPluginHomePlacement.Action.REMOVE);
        check(".launcher-sms-home-v1".equals(LauncherPluginHomePlacement.markerName("meridian_sms")));
        check(".launcher-radio-home-v1".equals(LauncherPluginHomePlacement.markerName("meridian_radio")));
        check(".launcher-home-v1".equals(LauncherPluginHomePlacement.markerName("sample_app")));
        markerSurvivesUpdateAndResetsOnUninstall();
        smsMarkerIsIndependentFromRadio();
        System.out.println("Plugin home placement regression checks passed");
    }

    private static void migrateExistingSmsShortcut() {
        String key = "plugin:meridian_sms";
        String legacy = "host/com.google.android.accessibility.talkback.appstore.MeridianSmsActivity";
        java.util.List<String> page = new java.util.ArrayList<>(java.util.List.of("first", legacy, "last"));
        check(LauncherPluginHomePlacement.migrateShortcut(page, legacy, key, false, "_"));
        check(page.equals(java.util.List.of("first", key, "last")));
        check(!LauncherPluginHomePlacement.migrateShortcut(page, legacy, key, true, "_"));
        java.util.List<String> dock = new java.util.ArrayList<>(java.util.List.of(legacy, "other", legacy));
        check(LauncherPluginHomePlacement.migrateShortcut(dock, legacy, key, true, null));
        check(dock.equals(java.util.List.of("other")));
        page.set(0, legacy);
        check(LauncherPluginHomePlacement.migrateShortcut(page, legacy, key, true, "_"));
        check(page.equals(java.util.List.of("_", key, "last")));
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

    private static void smsMarkerIsIndependentFromRadio() throws Exception {
        File root = Files.createTempDirectory("sms-home-placement").toFile();
        File sms = new File(root, "meridian_sms");
        File version = new File(sms, "v8");
        try {
            check(version.mkdirs());
            File marker = LauncherPluginHomePlacement.marker(version, ".launcher-sms-home-v1");
            check(marker != null && !marker.equals(LauncherPluginHomePlacement.marker(version)));
            check(LauncherPluginHomePlacement.plan(true, false, false, false)
                    == LauncherPluginHomePlacement.Action.ADD);
            check(marker.createNewFile());
            check(LauncherPluginHomePlacement.plan(true, marker.isFile(), true, false)
                    == LauncherPluginHomePlacement.Action.NONE);
            check(LauncherPluginHomePlacement.plan(false, false, true, false)
                    == LauncherPluginHomePlacement.Action.REMOVE);
            check(marker.delete());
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
