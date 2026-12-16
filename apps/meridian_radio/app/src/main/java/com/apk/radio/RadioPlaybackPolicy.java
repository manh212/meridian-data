package com.apk.radio;

import org.json.JSONObject;

final class RadioPlaybackPolicy {
    private RadioPlaybackPolicy() {}

    static boolean ownsMediaSession(boolean readerEnabled, String channelKey) {
        return readerEnabled && channelKey != null && !channelKey.isEmpty();
    }

    static boolean isSameSelection(String original, String current) {
        return original != null && original.equals(current);
    }

    static boolean mayPlayPreparedSource(boolean silentCapture, boolean listeningRequested) {
        return silentCapture || listeningRequested;
    }

    static boolean keepPlayingAfterSeek(boolean listeningRequested, boolean ended) {
        return listeningRequested && !ended;
    }

    static final class ForegroundRequest {
        private long token;
        private Runnable pending;

        long request(Runnable action) {
            pending = action;
            return ++token;
        }

        Runnable take(long candidate) {
            if (candidate != token) return null;
            Runnable ready = pending;
            pending = null;
            return ready;
        }

        void clear() { pending = null; }
    }

    static final class Ownership {
        private long generation;
        private boolean ready;

        void grant() { ready = true; }
        void interrupt() { revoke(); }
        void revoke() { ready = false; generation++; }
        void selectionChanged() { generation++; }

        boolean ready() { return ready; }
        long generation() { return generation; }

        boolean matches(long expected) { return ready && generation == expected; }
    }

    static JSONObject idleData() {
        return new JSONObject(java.util.Collections.singletonMap("radio_playback", "idle"));
    }
}
