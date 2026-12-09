package com.ngocnhi.meridian;

import java.util.List;

public final class LauncherSettingsNavigationTest {
    public static void main(String[] args) {
        returnsOneLevelAtATime();
        remembersSelectionAndClampsRemovedRows();
        ignoresDismissalsFromOldSessions();
        clearsDialogsFromDeepestToRoot();
    }

    private static void returnsOneLevelAtATime() {
        LauncherSettingsNavigation<String> nav = new LauncherSettingsNavigation<>();
        var more = nav.open("more");
        more.select(3);
        var settings = nav.open("settings");
        settings.select(1);
        var layout = nav.open("layout");
        layout.select(0);
        var display = nav.open("display");
        check(nav.current() == display);
        check(nav.close(display) && nav.current() == layout);
        check(layout.selection(4) == 0);
        check(nav.close(layout) && nav.current() == settings);
        check(settings.selection(5) == 1);
        check(nav.close(settings) && nav.current() == more);
        check(more.selection(4) == 3);
        check(nav.close(more) && nav.current() == null);
    }

    private static void remembersSelectionAndClampsRemovedRows() {
        LauncherSettingsNavigation<String> nav = new LauncherSettingsNavigation<>();
        var page = nav.open("widgets");
        check(page.selection(5) == -1);
        page.select(4);
        check(page.selection(5) == 4);
        check(page.selection(2) == 1);
        check(page.selection(0) == -1);
        check(nav.current() == page);
    }

    private static void ignoresDismissalsFromOldSessions() {
        LauncherSettingsNavigation<String> nav = new LauncherSettingsNavigation<>();
        var root = nav.open("settings");
        var child = nav.open("widgets");
        check(!nav.close(root) && nav.current() == child);
        nav.clear();
        var next = nav.open("settings");
        check(!nav.close(child) && nav.current() == next);
        check(!nav.close(root) && nav.current() == next);
    }

    private static void clearsDialogsFromDeepestToRoot() {
        LauncherSettingsNavigation<String> nav = new LauncherSettingsNavigation<>();
        var root = nav.open("settings");
        var child = nav.open("widgets");
        var leaf = nav.open("widget options");
        check(nav.clear().equals(List.of(leaf, child, root)));
        check(nav.current() == null);
        check(nav.clear().isEmpty());
    }

    private static void check(boolean condition) {
        if (!condition) throw new AssertionError("Unexpected settings navigation state");
    }
}
