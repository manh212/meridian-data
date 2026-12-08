package com.ngocnhi.meridian;

import java.util.Map;

public final class LauncherUnreadStateTest {
    private static final String PKG = "org.telegram.messenger";
    public static void main(String[] args) {
        LauncherUnreadState state = new LauncherUnreadState();
        state.replace(Map.of(PKG, 2), Map.of(PKG, 900L), Map.of(PKG, 0), Map.of(PKG, 1000L));
        equal(0, state.count(PKG, 1100L));
        check(!state.hasConsistentDetails(PKG, 1100L));
        state.replace(Map.of(PKG, 2), Map.of(PKG, 1200L), Map.of(PKG, 0), Map.of(PKG, 1000L));
        equal(2, state.count(PKG, 1300L));
        check(state.hasConsistentDetails(PKG, 1300L));
        state.replace(Map.of(PKG, 5), Map.of(PKG, 900L), Map.of(PKG, 2), Map.of(PKG, 1000L));
        equal(2, state.count(PKG, 1100L));
        check(!state.hasConsistentDetails(PKG, 1100L));
        equal(5, state.count(PKG, 901001L));
        state.replace(Map.of(), Map.of(), Map.of(PKG, 2), Map.of(PKG, 1000L));
        equal(2, state.counts(1100L).get(PKG));
        check(!state.hasConsistentDetails(PKG, 1100L));
        state.replace(Map.of(PKG, 3), Map.of(PKG, 900L), Map.of(), Map.of());
        equal(3, state.count(PKG, 1100L));
        state.replace(Map.of(), Map.of(), Map.of(PKG, 0), Map.of(PKG, 1000L));
        check(state.counts(1100L).isEmpty());
        state.replace(Map.of(PKG, 1), Map.of(PKG, 900L), Map.of(PKG, 4), Map.of(PKG, 2000L));
        equal(1, state.count(PKG, 1100L));
        // Clearing all notifications (observed removal timestamp newer than cached badge) must return 0.
        state.replace(Map.of(), Map.of(PKG, 1200L), Map.of(PKG, 3), Map.of(PKG, 1000L));
        equal(0, state.count(PKG, 1300L));
        check(state.counts(1300L).isEmpty());
        // Removing 1 of 3 notifications (observed removal timestamp newer than cached badge) must return 2.
        state.replace(Map.of(PKG, 2), Map.of(PKG, 1200L), Map.of(PKG, 3), Map.of(PKG, 1000L));
        equal(2, state.count(PKG, 1300L));
        System.out.println("Launcher unread state regression checks passed");
    }

    private static void equal(int expected, int actual) {
        if (expected != actual) throw new AssertionError("Expected " + expected + " but was " + actual);
    }

    private static void check(boolean value) {
        if (!value) throw new AssertionError("Unread state invariant failed");
    }
}
