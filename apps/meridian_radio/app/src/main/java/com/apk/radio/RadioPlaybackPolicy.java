package com.apk.radio;

import com.google.android.accessibility.talkback.appstore.PluginToolProvider;

final class RadioPlaybackPolicy {
    private RadioPlaybackPolicy() {}

    static boolean ownsMediaSession(boolean readerEnabled, String channelKey) {
        return readerEnabled && channelKey != null && !channelKey.isEmpty();
    }

    static boolean isSameSelection(String original, String current) {
        return original != null && original.equals(current);
    }

    static String idleResult() {
        return PluginToolProvider.result("success", "",
                new org.json.JSONObject(java.util.Collections.singletonMap("radio_playback", "idle")));
    }
}
