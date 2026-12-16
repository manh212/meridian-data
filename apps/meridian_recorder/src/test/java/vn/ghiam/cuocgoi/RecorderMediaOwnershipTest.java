package vn.ghiam.cuocgoi;

public final class RecorderMediaOwnershipTest {
    public static void main(String[] args) {
        RecorderMediaOwnership audio = new RecorderMediaOwnership();
        RecorderMediaOwnership dock = new RecorderMediaOwnership();
        check(!audio.hasFocus() && !dock.hasFocus(), "opening or restoring Recorder claims nothing");
        long request = audio.newRequest();
        check(!audio.hasFocus(), "loading a file does not yet enable controls");
        check(!audio.grant(request) && audio.hasFocus() && !dock.hasFocus(), "only the chosen player owns");
        audio.interrupt(request, true);
        check(!audio.hasFocus(), "another app does not share transport during transient interruption");
        check(audio.grant(request), "only this genuine transient interruption may resume");
        audio.interrupt(request, true);
        audio.cancelResume();
        check(!audio.grant(request) && audio.hasFocus(), "a user-paused recording stays paused");
        audio.release();
        check(!audio.grant(request) && !audio.hasFocus(), "stop/EOF/permanent loss invalidates callbacks");
        long second = audio.newRequest();
        check(!audio.grant(request) && !audio.hasFocus(), "stale callback must not start a different file");
        check(!audio.grant(second) && audio.hasFocus(), "only explicit play can reclaim controls");
        RecorderMediaOwnership.OpenRequest incoming = new RecorderMediaOwnership.OpenRequest("new");
        check(incoming.matches("new") && !incoming.matches("old"), "old player cannot satisfy a pending open");
        incoming.requestPlay(false);
        check(!incoming.playOnReady(), "pause immediately after selecting acts before prepare completes");
        incoming.requestPlay(true);
        check(incoming.playOnReady(), "later explicit Play restores the pending intention");
        incoming.stop();
        incoming.requestPlay(true);
        check(incoming.stopped() && !incoming.playOnReady(), "old replay cannot resurrect a stopped open");
        check(!RecorderMediaOwnership.sameOwner("", "") && !incoming.matches(null),
                "legacy and empty identifiers are never accepted as dock commands");
        System.out.println("Recorder media ownership: 14 checks passed");
    }

    private static void check(boolean pass, String error) {
        if (!pass) throw new AssertionError(error);
    }
}
