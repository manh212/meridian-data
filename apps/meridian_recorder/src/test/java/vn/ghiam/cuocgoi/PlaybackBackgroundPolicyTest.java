package vn.ghiam.cuocgoi;

public final class PlaybackBackgroundPolicyTest {
    private static void require(boolean condition) {
        if (!condition) throw new AssertionError("Incorrect background playback policy");
    }

    public static void main(String[] args) {
        require(PlaybackBackgroundPolicy.canContinue(false, false, false));
        require(!PlaybackBackgroundPolicy.canContinue(true, false, false));
        require(!PlaybackBackgroundPolicy.canContinue(false, true, false));
        require(!PlaybackBackgroundPolicy.canContinue(false, false, true));
        require(!PlaybackBackgroundPolicy.canContinue(true, true, true));
        System.out.println("Recorder screen-off playback policy is correct");
    }
}
