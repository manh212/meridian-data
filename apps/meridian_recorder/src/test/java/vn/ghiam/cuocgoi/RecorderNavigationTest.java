package vn.ghiam.cuocgoi;

import java.util.ArrayDeque;
import java.util.Deque;
import vn.ghiam.cuocgoi.RecorderNavigation.Back;
import vn.ghiam.cuocgoi.RecorderNavigation.ScreenState;

public final class RecorderNavigationTest {
    private static ScreenState page(int screen) {
        ScreenState state = new ScreenState();
        state.screen = screen;
        state.owner = RecorderNavigation.isCapture(screen) ? 1 : screen;
        return state;
    }

    private static void check(boolean valid, String label) {
        if (!valid) throw new AssertionError(label);
    }

    private static void checkPop(Deque<ScreenState> stack, int screen, ScreenState expected) {
        check(RecorderNavigation.back(screen, false, false, !stack.isEmpty()) == Back.PREVIOUS, "Back skipped parent");
        check(stack.pop() == expected, "Back did not use the original snapshot");
    }

    public static void main(String[] args) {
        Deque<ScreenState> history = new ArrayDeque<>();
        ScreenState settings = page(4);
        for (int mode = 1; mode <= 3; mode++) {
            ScreenState capture = page(mode);
            check(RecorderNavigation.back(mode, false, false, false) == Back.EXIT, "Capture must be a root");
            RecorderNavigation.select(history, capture, 4);
            RecorderNavigation.select(history, settings, 4);
            checkPop(history, 4, capture);
            check(history.isEmpty(), "Repeated Settings must not create another parent");
        }
        ScreenState library = page(0);
        library.page = 3;
        library.group = 2;
        library.query = "example";
        library.scroll = 70;
        ScreenState recording = page(1);
        ScreenState call = page(11);
        call.owner = 4;
        settings.focus = 3;
        RecorderNavigation.select(history, recording, 0);
        RecorderNavigation.select(history, library, 4);
        history.push(settings);
        history.push(call);
        Deque<ScreenState> restored = new ArrayDeque<>(history);
        checkPop(restored, 16, call);
        checkPop(restored, 11, settings);
        check(settings.focus == 3, "Lost focus");
        checkPop(restored, 4, library);
        check(library.page == 3 && library.group == 2 && library.scroll == 70 && "example".equals(library.query), "Lost library state");
        checkPop(restored, 0, recording);
        check(RecorderNavigation.back(0, false, false, false) == Back.EXIT, "Direct library shortcut needs no artificial parent");
        check(RecorderNavigation.back(4, false, false, false) == Back.CAPTURE, "Settings without saved parent");
        check(RecorderNavigation.back(9, false, false, false) == Back.OWNER, "Direct child without saved parent");
        check(RecorderNavigation.back(0, true, true, true) == Back.PLAYER, "Player must close before search");
        check(RecorderNavigation.back(0, false, true, true) == Back.SEARCH, "Search must close before switching tabs");
        check(RecorderNavigation.back(6, false, true, true) == Back.PREVIOUS, "Help should close before library search");
        RecorderNavigation.select(history, page(16), 0);
        checkPop(history, 0, recording);
        check(history.isEmpty(), "Repeated tab cycle left stale history");
        history.push(library);
        history.push(page(15));
        checkPop(history, 26, history.peek());
        checkPop(history, 15, library);
        history.push(settings);
        RecorderNavigation.select(history, call, 2);
        check(history.isEmpty(), "Explicit switch to capture must reset the stack");
        System.out.println("Recorder navigation paths passed");
    }
}
