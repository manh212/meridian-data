package com.apk.radio;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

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
            for (String rawLine : content.split("\r?\n")) {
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

    /**
     * Phân tích danh sách kênh độc quyền (M3U/TXT):
     * - Lấy tên kênh sau dấu phẩy đầu tiên nằm NGOÀI dấu ngoặc kép (tránh cắt nhầm tên có dấu phẩy như ", Kênh On sports").
     * - Bỏ qua dòng nhắc mẫu (example.com / "Vui lòng update list trước khi xem").
     * - Chỉ nhận luồng http:// hoặc https:// hợp lệ.
     */
    static List<Station> parseExclusivePlaylist(String content) {
        List<Station> result = new ArrayList<>();
        if (content == null || content.trim().isEmpty()) return result;
        try {
            String pendingName = null;
            for (String rawLine : content.split("\r?\n")) {
                String line = rawLine.trim();
                if (line.isEmpty()) continue;
                if (line.startsWith("#EXTINF")) {
                    int commaIdx = indexOfTitleComma(line);
                    pendingName = (commaIdx >= 0 && commaIdx < line.length() - 1)
                            ? line.substring(commaIdx + 1).trim()
                            : "Kênh độc quyền";
                } else if (!line.startsWith("#")) {
                    String lowerUrl = line.toLowerCase(Locale.ROOT);
                    String name = (pendingName != null && !pendingName.isEmpty())
                            ? pendingName
                            : ("Kênh độc quyền " + (result.size() + 1));
                    pendingName = null;
                    if (!(lowerUrl.startsWith("http://") || lowerUrl.startsWith("https://"))) continue;
                    if (lowerUrl.contains("example.com/update")) continue;
                    if (name.toLowerCase(Locale.ROOT).contains("vui lòng update list")) continue;
                    result.add(new Station(name, line));
                }
            }
        } catch (Exception ignored) {}
        return result;
    }

    static int indexOfTitleComma(String extinfLine) {
        boolean inQuotes = false;
        for (int i = 0; i < extinfLine.length(); i++) {
            char c = extinfLine.charAt(i);
            if (c == '"') {
                inQuotes = !inQuotes;
            } else if (c == ',' && !inQuotes) {
                return i;
            }
        }
        return -1;
    }

    static boolean isExpiredSeed(String url) {
        if (url == null || !url.startsWith("https://vtvgolive-vtv02.vtvdigital.vn/")) return false;
        boolean token = url.contains("/1786945276/") || url.contains("/1787004610/") || url.contains("/1787005118/");
        return token && url.contains("/hls/vtv/live/vtv") && url.endsWith("/free/master.m3u8");
    }
}
