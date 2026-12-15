package com.khiemthi.dienthoai;

public final class PhoneBackNavigationTest {
    public static void main(String[] args) {
        selectionBackLeavesTheListOpen();
        dirtyDraftStartsConfirmationInsteadOfClosing();
        registrationFollowsTheScreenStateAndClearsIdempotently();
        legacyDeviceStillDispatchesTheSameBack();
        System.out.println("4 Phone Back navigation cases passed");
    }

    private static void selectionBackLeavesTheListOpen() {
        PhoneBackNavigation navigation = new PhoneBackNavigation();
        FakeWindow window = new FakeWindow();
        int[] rootExits = {0};
        boolean[] selecting = {true};
        Runnable platformBack = () -> rootExits[0]++;
        Runnable back = () -> PhoneBackNavigation.dispatch(selecting[0], () -> {
            selecting[0] = false;
            navigation.clear();
        }, platformBack);
        navigation.update(true, () -> window.register(back));
        window.invoke();
        check(!selecting[0] && rootExits[0] == 0 && window.callback == null);
        back.run();
        check(rootExits[0] == 1);
    }

    private static void dirtyDraftStartsConfirmationInsteadOfClosing() {
        PhoneBackNavigation navigation = new PhoneBackNavigation();
        FakeWindow window = new FakeWindow();
        int[] confirmations = {0};
        int[] exits = {0};
        boolean[] dirty = {true};
        Runnable back = () -> PhoneBackNavigation.dispatch(dirty[0], () -> confirmations[0]++, () -> exits[0]++);
        navigation.update(true, () -> window.register(back));
        window.invoke();
        check(confirmations[0] == 1 && exits[0] == 0 && window.callback != null);
        window.invoke();
        check(confirmations[0] == 2 && exits[0] == 0);
        dirty[0] = false;
        navigation.update(false, () -> window.register(back));
        check(window.callback == null && exits[0] == 0);
        back.run();
        check(exits[0] == 1);
    }

    private static void registrationFollowsTheScreenStateAndClearsIdempotently() {
        PhoneBackNavigation navigation = new PhoneBackNavigation();
        FakeWindow window = new FakeWindow();
        Runnable noOp = () -> {};
        navigation.update(false, () -> window.register(noOp));
        navigation.update(true, () -> window.register(noOp));
        navigation.update(true, () -> window.register(noOp));
        check(window.registrations == 1 && window.removals == 0);
        navigation.update(false, () -> window.register(noOp));
        navigation.clear();
        check(window.registrations == 1 && window.removals == 1);
        navigation.update(true, () -> window.register(noOp));
        navigation.clear();
        check(window.registrations == 2 && window.removals == 2);
    }

    private static void legacyDeviceStillDispatchesTheSameBack() {
        PhoneBackNavigation navigation = new PhoneBackNavigation();
        int[] calls = {0};
        navigation.update(true, () -> null);
        PhoneBackNavigation.dispatch(true, () -> calls[0]++, () -> { throw new AssertionError("Unexpected system Back"); });
        navigation.clear();
        check(calls[0] == 1);
    }

    private static final class FakeWindow {
        private Runnable callback;
        private int registrations, removals;

        Runnable register(Runnable listener) {
            check(callback == null);
            callback = listener;
            registrations++;
            return () -> {
                check(callback == listener);
                callback = null;
                removals++;
            };
        }

        void invoke() {
            check(callback != null);
            callback.run();
        }
    }

    private static void check(boolean condition) {
        if (!condition) throw new AssertionError("Phone Back routing failed");
    }
}
