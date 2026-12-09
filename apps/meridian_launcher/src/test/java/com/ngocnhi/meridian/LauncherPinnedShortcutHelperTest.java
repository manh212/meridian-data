package com.ngocnhi.meridian;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;

public class LauncherPinnedShortcutHelperTest {
    public static void main(String[] args) {
        testParseHomeShortcutKey();
        testCollectPlacedAndPrefShortcutIds();
        testHideHomePinnedShortcutFromAppActions();
        testComputeRemainingPinnedIds();
        testUnpinOnlyAfterLayoutLoadedAndLastPlacementRemoved();
        System.out.println("LauncherPinnedShortcutHelperTest passed");
    }

    private static void testParseHomeShortcutKey() {
        String[] parsed = LauncherPinnedShortcutHelper.parseHomeShortcutKey("#s:com.example.media/bhx_1");
        assertTrue(parsed != null && "com.example.media".equals(parsed[0]) && "bhx_1".equals(parsed[1]),
                "Should parse package and shortcut id");
        assertTrue(LauncherPinnedShortcutHelper.parseHomeShortcutKey("app:com.example") == null,
                "Should ignore normal app keys");
        assertTrue(LauncherPinnedShortcutHelper.parseHomeShortcutKey("#s:com.example/") == null,
                "Should reject empty shortcut id");
    }

    private static void testCollectPlacedAndPrefShortcutIds() {
        Set<String> placed = LauncherPinnedShortcutHelper.collectPlacedShortcutIds(
                "com.example.media",
                Arrays.asList(
                        "app:com.example.media",
                        "#s:com.example.media/bhx_1",
                        "#s:com.other.app/other_1"));
        assertTrue(placed.equals(Collections.singleton("bhx_1")),
                "Should collect only shortcut ids for the target package");

        Set<String> fromPrefs = LauncherPinnedShortcutHelper.collectHomeShortcutIdsFromPrefKeys(
                "com.example.media",
                Arrays.asList(
                        "pin_label_#s:com.example.media/bhx_1",
                        "pin_label_#s:com.other.app/other_1",
                        "other_pref"));
        assertTrue(fromPrefs.equals(Collections.singleton("bhx_1")),
                "Should collect shortcut ids from pin_label_ prefs");
    }

    private static void testHideHomePinnedShortcutFromAppActions() {
        Set<String> homeIds = Collections.singleton("bhx_1");
        assertTrue(
                LauncherPinnedShortcutHelper.shouldHideHomePinnedShortcutFromAppActions(
                        "bhx_1", true, false, false, homeIds),
                "Home-screen pinned shortcut should be hidden from app quick actions");
        assertTrue(
                !LauncherPinnedShortcutHelper.shouldHideHomePinnedShortcutFromAppActions(
                        "chat_1", true, false, false, homeIds),
                "Pinned chat shortcut not on home screen should remain visible");
        assertTrue(
                !LauncherPinnedShortcutHelper.shouldHideHomePinnedShortcutFromAppActions(
                        "bhx_1", true, true, false, homeIds),
                "Dynamic shortcut should remain visible");
    }

    private static void testComputeRemainingPinnedIds() {
        List<String> remaining = LauncherPinnedShortcutHelper.computeRemainingPinnedIds(
                Arrays.asList("bhx_1", "chat_2"), "bhx_1");
        assertTrue(remaining != null && remaining.equals(Collections.singletonList("chat_2")),
                "Should remove only the unpinned home shortcut id");
        assertTrue(
                LauncherPinnedShortcutHelper.computeRemainingPinnedIds(
                        Collections.singletonList("chat_2"), "bhx_1") == null,
                "Should return null when shortcut id is already absent");
    }

    private static void testUnpinOnlyAfterLayoutLoadedAndLastPlacementRemoved() {
        String key = "#s:com.example.media/bhx_1";
        assertTrue(!LauncherPinnedShortcutHelper.shouldUnpinHomeShortcut(key, false, false, false),
                "Do not unpin before loading the layout");
        assertTrue(!LauncherPinnedShortcutHelper.shouldUnpinHomeShortcut(key, true, true, false),
                "Do not unpin a shortcut that remains placed");
        assertTrue(!LauncherPinnedShortcutHelper.shouldUnpinHomeShortcut(key, true, false, true),
                "Do not unpin a shortcut awaiting placement");
        assertTrue(LauncherPinnedShortcutHelper.shouldUnpinHomeShortcut(key, true, false, false),
                "Unpin the shortcut after its final placement is removed");
        assertTrue(!LauncherPinnedShortcutHelper.shouldUnpinHomeShortcut("app:com.example", true, false, false),
                "Do not unpin a normal app");
    }

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
    }
}
