package vn.ghiam.cuocgoi;

import java.util.Deque;

final class RecorderNavigation {
    static final int LIBRARY = 0;
    static final int CAPTURE = 1;
    static final int SETTINGS = 4;

    static final class ScreenState {
        int screen, owner, group, page, scroll;
        int focus = -1;
        String query;
    }

    enum Back { PLAYER, SEARCH, PREVIOUS, CAPTURE, OWNER, EXIT }

    private RecorderNavigation() {}

    static boolean isCapture(int screen) {
        return screen >= CAPTURE && screen <= 3;
    }

    static boolean isTab(int screen) {
        return screen >= LIBRARY && screen <= SETTINGS;
    }

    static void select(Deque<ScreenState> history, ScreenState current, int destination) {
        if (isCapture(destination)) {
            history.clear();
            return;
        }
        if (current.screen == destination) return;
        int count = 0;
        for (ScreenState page : history) {
            count++;
            if (page.screen == destination) {
                for (int i = 0; i < count; i++) history.pop();
                return;
            }
        }
        history.push(current);
    }

    static Back back(int screen, boolean player, boolean searching, boolean hasPrevious) {
        if (player) return Back.PLAYER;
        if (screen == LIBRARY && searching) return Back.SEARCH;
        if (hasPrevious) return Back.PREVIOUS;
        if (screen == SETTINGS) return Back.CAPTURE;
        return isTab(screen) ? Back.EXIT : Back.OWNER;
    }
}
