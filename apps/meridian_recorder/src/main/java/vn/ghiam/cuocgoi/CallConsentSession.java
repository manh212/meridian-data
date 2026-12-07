package vn.ghiam.cuocgoi;

final class CallConsentSession {
    private static final java.util.concurrent.atomic.AtomicInteger sequence=new java.util.concurrent.atomic.AtomicInteger((int)System.nanoTime());
    private int pending;
    private boolean automatic;

    synchronized int begin(boolean automatic) {
        this.automatic = automatic;
        pending = sequence.incrementAndGet();
        if(pending==0)pending=sequence.incrementAndGet();
        return pending;
    }

    synchronized boolean accept(int ticket, boolean armed, boolean callActive) {
        if (ticket == 0 || ticket != pending) return false;
        pending = 0;
        return !automatic || armed && callActive;
    }

    synchronized void cancel() { pending = 0; }
    synchronized boolean pending() { return pending != 0; }
}
