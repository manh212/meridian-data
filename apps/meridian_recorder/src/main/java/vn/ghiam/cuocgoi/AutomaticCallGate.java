package vn.ghiam.cuocgoi;

/** Service-side admission: an automatic input/consent failure must not retry the same call. */
final class AutomaticCallGate {
    private boolean attempted;
    private long idleSince = -1;

    AutomaticCallGate(boolean attempted) { this.attempted = attempted; }

    void observe(boolean inCall, long now) {
        if (inCall) idleSince = -1;
        else if (idleSince < 0) idleSince = now;
        else if (now - idleSince >= 3000L) attempted = false;
    }

    boolean start(boolean armed, boolean busy, boolean inCall, long now) {
        observe(inCall, now);
        if (!armed || busy || !inCall || attempted) return false;
        attempted = true;
        return true;
    }

    boolean attempted() { return attempted; }
    void reset() { attempted = false; idleSince = -1; }
}
