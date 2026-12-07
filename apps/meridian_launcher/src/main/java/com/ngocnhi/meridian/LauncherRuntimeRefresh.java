package com.ngocnhi.meridian;

public final class LauncherRuntimeRefresh {
    private int generation;
    private int pending;
    private boolean requested;

    public void request() {
        requested = true;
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
