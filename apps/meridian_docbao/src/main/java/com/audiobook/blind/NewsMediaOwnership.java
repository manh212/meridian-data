package com.audiobook.blind;

final class NewsMediaOwnership {
    private int request;
    private boolean current;
    private boolean focused;
    private boolean resume;

    int newRequest() {
        release();
        current = true;
        return request;
    }

    boolean isCurrent(int candidate) {
        return current && request == candidate;
    }

    boolean granted(int candidate) {
        if (!isCurrent(candidate)) return false;
        focused = true;
        boolean wasInterrupted = resume;
        resume = false;
        return wasInterrupted;
    }

    void interrupt(int candidate, boolean playing) {
        if (!isCurrent(candidate)) return;
        focused = false;
        resume |= playing;
    }

    void cancelResume() {
        resume = false;
    }

    void release() {
        request++;
        current = false;
        focused = false;
        resume = false;
    }

    boolean hasFocus() {
        return focused;
    }

    boolean acceptsTransport() {
        return current && focused;
    }
}
