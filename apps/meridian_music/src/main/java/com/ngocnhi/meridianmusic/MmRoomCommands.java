package com.ngocnhi.meridianmusic;

/** Fixed vocabulary for local room gestures. No media source or current playback state is rewritten. */
final class MmRoomCommands {
    interface Transport {
        void seekByStep(int direction);
        void previousTrack();
        void nextTrack();
        void togglePlayPause();
    }

    private MmRoomCommands() {}

    static boolean apply(String command, Transport transport) {
        if (command == null) return false;
        switch (command) {
            case "seek_forward": transport.seekByStep(1); return true;
            case "seek_back": transport.seekByStep(-1); return true;
            case "previous": transport.previousTrack(); return true;
            case "next": transport.nextTrack(); return true;
            case "toggle_play_pause": transport.togglePlayPause(); return true;
            default: return false;
        }
    }

    /** One explicit room command. Even if the current request is silently
     * waiting for speakers, a toggle pauses it without another prompt. */
    static void explicitToggle(boolean requested, boolean empty, Runnable pause, Runnable start, Runnable hint) {
        if (requested) {
            pause.run();
            return;
        }
        start.run();
        if (empty) hint.run();
    }
}
