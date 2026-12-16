package vn.ghiam.cuocgoi;

final class RecorderMediaOwnership {
    private long request;
    private boolean current;
    private boolean focused;
    private boolean pendingResume;

    long newRequest() {
        release();
        current = true;
        return request;
    }

    boolean isCurrent(long candidate) { return current && request == candidate; }

    boolean grant(long candidate) {
        if (!isCurrent(candidate)) return false;
        focused = true;
        boolean resume = pendingResume;
        pendingResume = false;
        return resume;
    }

    void interrupt(long candidate, boolean wasPlaying) {
        if (!isCurrent(candidate)) return;
        focused = false;
        pendingResume |= wasPlaying;
    }

    void cancelResume() { pendingResume = false; }

    void release() {
        request++;
        current = false;
        focused = false;
        pendingResume = false;
    }

    boolean hasFocus() { return current && focused; }

    static boolean sameOwner(String current, String candidate) {
        return candidate != null && !candidate.isEmpty() && candidate.equals(current);
    }

    static final class OpenRequest {
        private final String owner;
        private volatile boolean play = true;
        private volatile boolean stopped;

        OpenRequest(String owner) { this.owner = owner; }

        boolean matches(String candidate) { return sameOwner(owner, candidate); }

        void requestPlay(boolean enabled) { play = enabled; }

        void stop() { stopped = true; }

        boolean stopped() { return stopped; }

        boolean playOnReady() { return play && !stopped; }
    }
}
