package com.ngocnhi.meridian;

import java.util.List;

public final class LauncherLayoutPlacementTest {
    public static void main(String[] args) {
        List<List<String>> source = List.of(List.of("A", "B", "_"));
        LauncherLayoutPlacement.Result swap = LauncherLayoutPlacement.plan(source, "B", 0, 0, 4, true, "_");
        check(swap.error == null && swap.pages.equals(List.of(List.of("B", "A", "_"))));
        check(source.equals(List.of(List.of("A", "B", "_"))));
        LauncherLayoutPlacement.Result add = LauncherLayoutPlacement.plan(source, "C", 0, -1, 4, false, "_");
        check(add.error == null && add.pages.get(0).equals(List.of("A", "B", "C")));
        check(LauncherLayoutPlacement.plan(source, "C", 0, 0, 4, true, "_").error != null);
        check(LauncherLayoutPlacement.plan(source, "A", 0, -1, 4, false, "_").error != null);
        LauncherLayoutPlacement.Result next = LauncherLayoutPlacement.plan(source, "A", 1, 2, 4, true, "_");
        check(next.error == null && next.pages.equals(List.of(List.of("_", "B", "_"), List.of("_", "_", "A"))));
        check(LauncherLayoutPlacement.plan(source, "C", 100, 0, 4, true, "_").error != null);
        check(LauncherLayoutPlacement.plan(source, "C", 0, 4, 4, true, "_").error != null);
        check(LauncherLayoutPlacement.plan(List.of(List.of("A", "A")), "A", 0, 1, 4, true, "_").error != null);
        System.out.println("Launcher layout placement regression checks passed");
    }
    private static void check(boolean condition) {
        if (!condition) throw new AssertionError("Layout placement changed or lost existing items");
    }
}
