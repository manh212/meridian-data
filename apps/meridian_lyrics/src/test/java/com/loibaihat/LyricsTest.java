package com.loibaihat;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class LyricsTest {
    private static void expect(Object actual, Object expected) {
        if (!expected.equals(actual)) throw new AssertionError(actual + " != " + expected);
    }

    public static void main(String[] args) throws Exception {
        org.json.JSONArray songs = new org.json.JSONArray().put(new org.json.JSONObject());
        for (int i = 0; i < 19; i++) songs.put(new org.json.JSONObject()
            .put("encodeId", "song" + i).put("title", "Bài " + i)
            .put("artistsNames", "Ca sĩ").put("duration", 125));
        List<ZingMp3.BaiZing> hits = ZingMp3.parseResults(new org.json.JSONObject().put("songs", songs), "Tìm");
        expect(hits.size(), 15);
        expect(hits.get(0).moTa(), "Bài 0 - Ca sĩ, 2 phút 5 giây");
        expect(ZingMp3.parseResults(null, "Tìm").size(), 0);
        org.json.JSONObject data = new org.json.JSONObject(
            "{\"sentences\":[{\"words\":[{\"data\":\"Một\",\"startTime\":42},{\"data\":\"hai...\"}]}]}");
        expect(ZingMp3.parseLines(data, "[00:00]Ba bốn"), Arrays.asList("Một hai."));
        expect(ZingMp3.parseLines(null, "[00:02.00]Một hai\n[00:04.50]Ba bốn"),
            Arrays.asList("Một hai", "Ba bốn"));
        expect(ZingMp3.parseLines(null, null).size(), 0);
        expect(KhoLoi.chuanHoa("  ĐÊM   Trăng  "), "dem trang");
        expect(KhoLoi.tachCau("Một, hai...\r\nBa | bốn"), Arrays.asList("Một,", "hai.", "Ba | bốn"));
        expect(KhoLoi.boChamThua(Arrays.asList("…", "Một . . .", "Hai...")), Arrays.asList("Một .", "Hai."));
        List<String> lines = new ArrayList<>(Arrays.asList("Một,", "hai.", "Ba"));
        expect(KhoLoi.gopCauDuoi(lines, 2), false);
        expect(KhoLoi.gopCauDuoi(lines, 0), true);
        expect(lines, Arrays.asList("Một hai.", "Ba"));
        expect(KhoLoi.tachCauNgan(Arrays.asList("Một hai ba bốn năm sáu", "bảy")),
            Arrays.asList("Một hai ba", "bốn năm sáu bảy"));
        expect(KhoLoi.ghepTen("Bài", "Ca sĩ", "Tác giả"), "Bài - Ca sĩ - Sáng tác Tác giả");
        expect(Arrays.asList(KhoLoi.tachTen("Bài - Ca sĩ - Sáng tác Tác giả")),
            Arrays.asList("Bài", "Ca sĩ", "Tác giả"));
    }
}
