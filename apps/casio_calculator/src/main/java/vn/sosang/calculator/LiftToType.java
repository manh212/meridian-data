package vn.sosang.calculator;

/** Tracks a single touch-exploration gesture independently of accessibility focus. */
final class LiftToType {
    private static final long SETTLE_MS = 120;
    private int key = -1;
    private boolean active;
    private boolean changed;
    private long keySince;

    void begin(int hit, long time) {
        active = true;
        changed = hit == -1;
        key = hit;
        keySince = time;
    }

    void move(int hit, long time) {
        if (!active || hit == key) return;
        changed = true;
        key = hit;
        keySince = time;
    }

    int end(int hit, long time, boolean validWindow) {
        int selected = active && validWindow && key >= 0 && hit == key
            && (!changed || time - keySince >= SETTLE_MS) ? key : -1;
        reset();
        return selected;
    }

    void reset() {
        active = false;
        key = -1;
    }
}
