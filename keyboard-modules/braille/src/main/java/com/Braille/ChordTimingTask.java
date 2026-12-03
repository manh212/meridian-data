package com.Braille;

public final class ChordTimingTask implements Runnable {
    final String chord;
    private final ChordTimingQueue queue;

    public ChordTimingTask(ChordTimingQueue chordTimingQueue, String str) {
        this.queue = chordTimingQueue;
        this.chord = str;
    }

    @Override // java.lang.Runnable
    public void run() {
        this.queue.runThrough(this);
    }
}
