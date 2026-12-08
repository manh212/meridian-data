package vn.ghiam.cuocgoi;

final class PlaybackBackgroundPolicy {
    private PlaybackBackgroundPolicy() {}

    static boolean canContinue(boolean video, boolean protectedFile, boolean applicationPin) {
        return !video && !protectedFile && !applicationPin;
    }
}
