package com.ngocnhi.meridianmusic;

/** Selected song/cursor are retained independently of sound and audio focus. */
final class MmRoomSpeakerWait {
    private boolean waiting, requested;
    private long cursor = -1L;

    void enter(boolean play, long position) {
        waiting = true;
        requested = play;
        cursor = Math.max(-1L, position);
    }

    boolean active() { return waiting; }
    boolean requested() { return waiting && requested; }
    long cursor() { return cursor; }
    void pause() { requested = false; }
    void seek(long position) { cursor = Math.max(0L, position); }
    void clear() { waiting = requested = false; cursor = -1L; }
}
