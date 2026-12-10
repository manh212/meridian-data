package com.apk.radio;

import java.util.ArrayList;
import java.util.List;

final class RadioPlaylistPolicy {
    static class Station {
        String name;
        String url;
        Station(String n, String u) { name = n; url = u; }
    }

    static List<Station> parseM3uPlaylist(String content) {
        List<Station> result = new ArrayList<>();
        try {
            String pendingName = null;
            for (String rawLine : content.split("\\r?\\n")) {
                String line = rawLine.trim();
                if (line.isEmpty()) continue;
                if (line.startsWith("#EXTINF")) {
                    int commaIdx = line.lastIndexOf(',');
                    pendingName = (commaIdx >= 0 && commaIdx < line.length() - 1) ? line.substring(commaIdx + 1).trim() : "Kênh APtv";
                } else if (!line.startsWith("#")) {
                    String name = (pendingName != null && !pendingName.isEmpty()) ? pendingName : ("APtv " + (result.size() + 1));
                    result.add(new Station(name, line));
                    pendingName = null;
                }
            }
        } catch (Exception ignored) {}
        return result;
    }

    static boolean isExpiredSeed(String url) {
        if (url == null || !url.startsWith("https://vtvgolive-vtv02.vtvdigital.vn/")) return false;
        boolean token = url.contains("/1786945276/") || url.contains("/1787004610/") || url.contains("/1787005118/");
        return token && url.contains("/hls/vtv/live/vtv") && url.endsWith("/free/master.m3u8");
    }
}
