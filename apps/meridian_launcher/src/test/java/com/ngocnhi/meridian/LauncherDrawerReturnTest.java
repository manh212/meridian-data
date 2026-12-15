package com.ngocnhi.meridian;

public final class LauncherDrawerReturnTest {
    public static void main(String[] args) {
        LauncherDrawerReturn state = new LauncherDrawerReturn();
        check(!state.closeAfterLaunch(true, false, "pkg/Main"));
        check(state.target(true, true) == null);
        state.onPause();
        check(state.target(false, true) == null);
        check(state.target(true, false) == null);
        check("pkg/Main".equals(state.target(true, true)));
        state.clear();
        check(state.target(true, true) == null);

        check(!state.closeAfterLaunch(true, false, "plugin:recorder"));
        state.onPause();
        state.clear();
        check(state.target(true, true) == null);

        check(!state.closeAfterLaunch(true, false, "pkg/Main"));
        state.onPause();
        check(!state.closeAfterLaunch(true, false, "work:42:pkg/Main"));
        check(state.target(true, true) == null);
        state.onPause();
        check("work:42:pkg/Main".equals(state.target(true, true)));

        check(!state.closeAfterLaunch(false, false, "from-home"));
        state.onPause();
        check(state.target(true, true) == null);
        check(state.closeAfterLaunch(true, true, "from-folder"));
        state.onPause();
        check(state.target(true, true) == null);
        check(!state.closeAfterLaunch(true, false, null));
        state.onPause();
        check(state.target(true, true) == null);
    }

    private static void check(boolean condition) {
        if (!condition) throw new AssertionError("Unexpected app drawer return state");
    }
}
