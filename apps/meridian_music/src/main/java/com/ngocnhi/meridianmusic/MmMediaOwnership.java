package com.ngocnhi.meridianmusic;

final class MmMediaOwnership {
    private boolean resumable;
    private boolean transientResume;
    private int generation;
    private long notificationEpoch;
    private boolean preparing;
    private boolean competingAtRequest;

    void audiblePlaybackStarted() { resumable = true; }

    void releaseMediaControls() {
        resumable = false;
        notificationEpoch = 0L;
        finishPreparation();
    }

    long notificationEpoch() { return notificationEpoch; }

    void renewNotification(long epoch) { notificationEpoch = epoch; }

    boolean acceptsNotification(long epoch) { return epoch > 0L && notificationEpoch == epoch; }

    boolean canRunQueuedHeadset(long epoch, boolean transportEligible) {
        return transportEligible && acceptsNotification(epoch);
    }

    boolean canRunQueuedFocusResume(int ticket, int requestedTrack, int currentTrack, boolean competingAudio) {
        return matches(ticket) && requestedTrack == currentTrack && !competingAudio;
    }

    void beginPreparation(boolean competing) {
        if (preparing) return;
        preparing = true;
        competingAtRequest = competing;
    }

    boolean newCompetitionDuringPreparation(boolean competing) {
        return preparing && !competingAtRequest && competing;
    }

    void finishPreparation() {
        preparing = false;
        competingAtRequest = false;
    }

    boolean advertises(boolean hasTrack, boolean playbackActive) {
        return hasTrack && (playbackActive || resumable);
    }

    boolean permitsGeneric(boolean hasTrack, boolean playbackActive, boolean competingAudio) {
        return advertises(hasTrack, playbackActive) && (playbackActive || !competingAudio);
    }

    boolean releaseIfCompeting(boolean competingAudio) {
        if (!resumable || !competingAudio) return false;
        releaseMediaControls();
        return true;
    }

    int newFocusRequest() {
        transientResume = false;
        return ++generation;
    }

    void abandonFocus() { newFocusRequest(); }

    boolean matches(int ticket) { return ticket == generation; }

    void transientLoss(boolean wasRequested) { transientResume = wasRequested; }

    void cancelResume() { transientResume = false; }

    boolean takeResume(int ticket) {
        if (!matches(ticket) || !transientResume) return false;
        transientResume = false;
        return true;
    }
}
