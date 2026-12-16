package com.audiobook.blind;

public final class NewsMediaOwnershipTest {
    public static void main(String[] args) {
        NewsMediaOwnership owner = new NewsMediaOwnership();
        check(!owner.acceptsTransport(), "cold News must not receive global controls");
        int first = owner.newRequest();
        check(!owner.acceptsTransport(), "selecting content without a focus grant must not claim controls");
        check(!owner.granted(first) && owner.acceptsTransport(), "explicit focus grant claims without auto-start");
        owner.interrupt(first, true);
        owner.interrupt(first, false);
        check(!owner.acceptsTransport(), "temporarily interrupted News does not receive input");
        check(owner.granted(first), "repeated transient loss must not erase an actual resume request");
        owner.interrupt(first, true);
        owner.cancelResume();
        check(!owner.granted(first) && owner.acceptsTransport(), "explicit pause cancels automatic replay");
        owner.interrupt(first, false);
        check(!owner.granted(first), "paused News does not auto-resume on unrelated gain");
        owner.release();
        check(!owner.granted(first) && !owner.acceptsTransport(), "stale gain after stop, EOF or takeover");
        int later = owner.newRequest();
        check(!owner.granted(first) && !owner.acceptsTransport(), "old request must not affect the new story");
        check(!owner.granted(later) && owner.acceptsTransport(), "explicit selection may reclaim controls");
        System.out.println("News media ownership: 10 checks passed");
    }

    private static void check(boolean pass, String error) {
        if (!pass) throw new AssertionError(error);
    }
}
