package com.audiobook.blind.features;

/** Arbitrates the app's music and reading while allowing radio, TV or audiobooks beside reading. */
public final class PlaybackSessions {
    public enum Kind { MUSIC, READING }
    private static Object owner;
    private static Runnable stop;
    private static Kind kind;
    private static long revision;

    private PlaybackSessions() {}

    public static synchronized void begin(Object next, Kind type, Runnable cancel) {
        Runnable previous = owner == next ? null : stop;
        if (owner != next) revision++;
        owner = next;
        kind = type;
        stop = cancel;
        if (previous != null) previous.run();
    }

    public static synchronized void ambientStarted() {
        if (kind == Kind.MUSIC) stopCurrent();
    }

    public static synchronized long revision() { return revision; }

    public static synchronized void interruptReading() {
        if (kind == Kind.READING) stopCurrent();
    }

    public static synchronized boolean canAnnounce(Object candidate) {
        return owner == null || owner == candidate;
    }

    public static synchronized void release(Object previous) {
        if (owner != previous) return;
        owner = null;
        stop = null;
        kind = null;
    }

    public static synchronized void stopCurrent() {
        Runnable previous = stop;
        release(owner);
        if (previous != null) previous.run();
    }
}
