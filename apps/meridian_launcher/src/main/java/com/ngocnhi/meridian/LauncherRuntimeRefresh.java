package com.ngocnhi.meridian;

public final class LauncherRuntimeRefresh {
    static final int SKIP = 0;
    static final int WAIT = 1;
    static final int RESTORE = 2;

    static int restoreDecision(boolean windowFocused, boolean ready, boolean alreadyFocused,
            int frames, long elapsedMs) {
        if (!windowFocused || alreadyFocused || elapsedMs < 0 || elapsedMs > 180) return SKIP;
        if (ready) return RESTORE;
        return frames < 8 ? WAIT : SKIP;
    }

    private int generation;
    private int pending;
    private boolean requested;

    public void request() {
        requested = true;
    }

    public void cancel() {
        pending = 0;
        requested = false;
    }

    public int begin() {
        if (pending != 0) {
            request();
            return 0;
        }
        requested = false;
        pending = ++generation;
        return pending;
    }

    public boolean accepts(int request) {
        return request != 0 && pending == request;
    }

    public boolean hasQueuedRefresh() {
        return requested;
    }

    public long complete(int request, boolean successful) {
        if (!accepts(request)) return -1;
        pending = 0;
        long delay = requested ? 100 : successful ? 5000 : 500;
        requested = false;
        return delay;
    }
}
