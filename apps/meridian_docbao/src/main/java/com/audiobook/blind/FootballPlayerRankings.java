package com.audiobook.blind;

import org.json.JSONArray;
import org.json.JSONObject;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.GZIPInputStream;

final class FootballPlayerRankings {
    private FootballPlayerRankings() { }

    private static String route(String league) {
        if (league.equals("vleague 1")) return "9088/stats/v-league";
        if (league.equals("anh ngoai hang anh") || league.equals("ngoai hang anh")) return "47/stats/premier-league";
        if (league.equals("tay ban nha la liga") || league.equals("la liga")) return "87/stats/laliga";
        if (league.equals("duc bundesliga") || league.equals("bundesliga")) return "54/stats/bundesliga";
        if (league.equals("y serie a") || league.equals("serie a")) return "55/stats/serie-a";
        if (league.equals("phap ligue 1") || league.equals("ligue 1")) return "53/stats/ligue-1";
        return "";
    }

    static Map<String, List<String>> players(String league) {
        Map<String, List<String>> ranks = new LinkedHashMap<>();
        if (league.equals("vleague 1") && DigitalFootballData.today().isBefore(java.time.LocalDate.of(2027, 8, 1))) {
            try {
                List<String> goals = DigitalFootballData.vpfScorers(DigitalFootballData.fetch(
                        "https://vpf.vn/top-vua-pha-luoi/?sid=154439"));
                if (!goals.isEmpty()) ranks.put("Vua phá lưới", goals);
            } catch (Exception ignored) { }
        }
        String route = route(league);
        if (route.isEmpty()) return ranks;
        try {
            Element data = DigitalFootballData.fetch("https://www.fotmob.com/leagues/" + route).getElementById("__NEXT_DATA__");
            if (data == null) return ranks;
            JSONObject props = new JSONObject(data.data()).getJSONObject("props").getJSONObject("pageProps");
            JSONArray stats = props.getJSONObject("stats").getJSONArray("players");
            String leagueId = route.substring(0, route.indexOf('/'));
            for (int i = 0; i < stats.length(); i++) {
                JSONObject card = stats.getJSONObject(i);
                String url = card.optString("fetchAllUrl");
                if (!url.matches("https://data\\.fotmob\\.com/stats/" + leagueId + "/season/\\d+/(goals|goal_assist)\\.json")) continue;
                boolean assists = url.endsWith("/goal_assist.json");
                String section = assists ? "Vua kiến tạo" : "Vua phá lưới";
                if (ranks.containsKey(section)) continue;
                try {
                    List<String> rows = parse(fetchRankJson(url), assists);
                    if (!rows.isEmpty()) ranks.put(section, rows);
                } catch (Exception unavailable) {
                    List<String> preview = preview(card.optJSONArray("topThree"), assists);
                    if (!preview.isEmpty()) ranks.put(section, preview);
                }
            }
        } catch (Exception ignored) { }
        return ranks;
    }

    private static JSONObject fetchRankJson(String url) throws Exception {
        byte[] bytes = Jsoup.connect(url).ignoreContentType(true).timeout(7000)
                .maxBodySize(2 * 1024 * 1024).execute().bodyAsBytes();
        if (bytes.length > 2 && bytes[0] == (byte) 0x1f && bytes[1] == (byte) 0x8b) {
            try (GZIPInputStream gzip = new GZIPInputStream(new ByteArrayInputStream(bytes));
                 ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[4096];
                for (int n; (n = gzip.read(buffer)) != -1; ) {
                    if (output.size() + n > 3 * 1024 * 1024) throw new IOException("Bảng cầu thủ quá lớn.");
                    output.write(buffer, 0, n);
                }
                bytes = output.toByteArray();
            }
        }
        return new JSONObject(new String(bytes, StandardCharsets.UTF_8));
    }

    private static List<String> parse(JSONObject payload, boolean assists) throws Exception {
        JSONArray tables = payload.getJSONArray("TopLists");
        String stat = assists ? "goal_assist" : "goals";
        List<String> rows = new ArrayList<>();
        for (int i = 0; i < tables.length(); i++) {
            JSONObject table = tables.getJSONObject(i);
            if (!stat.equals(table.optString("StatName"))) continue;
            JSONArray entries = table.getJSONArray("StatList");
            for (int j = 0; j < entries.length(); j++) {
                JSONObject entry = entries.getJSONObject(j);
                add(rows, entry.optInt("Rank"), entry.optString("ParticipantName"),
                        entry.optString("TeamName"), entry.optInt("StatValueCount", entry.optInt("StatValue")), assists);
            }
        }
        return rows;
    }

    private static List<String> preview(JSONArray values, boolean assists) {
        List<String> rows = new ArrayList<>();
        if (values == null) return rows;
        for (int i = 0; i < values.length(); i++) {
            JSONObject entry = values.optJSONObject(i);
            if (entry != null) add(rows, entry.optInt("rank", i + 1), entry.optString("name"),
                    entry.optString("teamName"), entry.optInt("value"), assists);
        }
        if (!rows.isEmpty()) rows.add(0, "Các cầu thủ dẫn đầu do nguồn công bố.");
        return rows;
    }

    private static void add(List<String> rows, int rank, String name, String team, int value, boolean assists) {
        if (rank < 1 || name.isEmpty() || value < 1) return;
        rows.add("Hạng " + rank + ", " + name + (team.isEmpty() ? "" : ", " + team) + ", "
                + value + (assists ? " pha kiến tạo." : " bàn thắng."));
    }
}
