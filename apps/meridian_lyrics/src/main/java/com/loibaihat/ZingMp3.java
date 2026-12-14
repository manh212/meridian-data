package com.loibaihat;

import java.util.List;
import java.util.ArrayList;
import org.json.JSONArray;
import org.json.JSONObject;

public class ZingMp3 {

    public static class BaiZing {
        public String id, tenBai, caSi;
        public int thoiLuong;
        JSONObject json;

        public String moTa() {
            StringBuilder sb = new StringBuilder(tenBai);
            if (!caSi.isEmpty()) sb.append(" - ").append(caSi);
            if (thoiLuong > 0) {
                sb.append(", ").append(thoiLuong / 60).append(" phút");
                if (thoiLuong % 60 > 0) sb.append(" ").append(thoiLuong % 60).append(" giây");
            }
            return sb.toString();
        }
    }

    public interface KetQuaTim {
        void coKetQua(List<BaiZing> ds);
        void thatBai(String loi);
    }

    public interface KetQua {

        void thanhCong(String tieuDe, String nguon, List<String> cau);
        void thatBai(String loi);
    }

    static List<BaiZing> parseResults(JSONObject data, String query) {
        JSONArray songs = data == null ? null : data.optJSONArray("songs");
        List<BaiZing> result = new ArrayList<>();
        if (songs == null) return result;
        for (int i = 0; i < songs.length() && result.size() < 15; i++) {
            JSONObject item = songs.optJSONObject(i);
            if (item == null || item.optString("encodeId", "").isEmpty()) continue;
            BaiZing song = new BaiZing();
            song.json = item;
            song.id = item.optString("encodeId");
            song.tenBai = item.optString("title", query).trim();
            song.caSi = item.optString("artistsNames", "").trim();
            song.thoiLuong = item.optInt("duration", 0);
            result.add(song);
        }
        return result;
    }

    static List<String> parseLines(JSONObject data, String fallback) {
        List<String> lines = new ArrayList<>();
        JSONArray sentences = data == null ? null : data.optJSONArray("sentences");
        for (int i = 0; sentences != null && i < sentences.length(); i++) {
            JSONObject sentence = sentences.optJSONObject(i);
            JSONArray words = sentence == null ? null : sentence.optJSONArray("words");
            if (words == null) continue;
            StringBuilder line = new StringBuilder();
            for (int j = 0; j < words.length(); j++) {
                JSONObject entry = words.optJSONObject(j);
                if (entry == null) continue;
                String word = entry.optString("data", "").trim();
                if (word.isEmpty()) continue;
                if (line.length() > 0) line.append(' ');
                line.append(word);
            }
            if (line.length() > 0) lines.add(line.toString());
        }
        if (lines.isEmpty() && fallback != null) {
            for (String line : fallback.split("\n")) {
                String clean = line.replaceAll("\\[[^\\]]*\\]", "").trim();
                if (!clean.isEmpty()) lines.add(clean);
            }
        }
        return KhoLoi.tachCauNgan(KhoLoi.boChamThua(lines));
    }

    public interface Source {
        void search(String query, java.util.function.Consumer<JSONObject> success,
                    java.util.function.Consumer<String> failure);
        void lyrics(BaiZing song, Result success, java.util.function.Consumer<String> failure);
    }

    public interface Result {
        void accept(JSONObject data, String fallback, String author, String source);
    }

    private final Source source;

    public ZingMp3(Source source) {
        this.source = source;
    }

    public void timBai(String query, KetQuaTim callback) {
        source.search(query, data -> {
            List<BaiZing> results = parseResults(data, query);
            if (results.isEmpty()) callback.thatBai("Không tìm thấy bài trên Zing MP3");
            else callback.coKetQua(results);
        }, callback::thatBai);
    }

    public void layLoi(BaiZing song, KetQua callback) {
        source.lyrics(song, (data, fallback, author, attribution) -> {
            List<String> lines = parseLines(data, fallback);
            if (lines.isEmpty()) callback.thatBai("Bài hát chưa có lời trên Zing MP3");
            else callback.thanhCong(KhoLoi.ghepTen(song.tenBai, song.caSi, author == null ? "" : author),
                    attribution == null ? "Zing MP3" : attribution, lines);
        }, callback::thatBai);
    }
}
