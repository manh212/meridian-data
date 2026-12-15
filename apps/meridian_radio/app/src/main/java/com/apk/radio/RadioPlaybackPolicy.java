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

    static JSONObject idleData() {
        return new JSONObject(java.util.Collections.singletonMap("radio_playback", "idle"));
    }
}
