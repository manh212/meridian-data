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
        reviewProjection();
        inlineReviewTransitions();
        automaticCue();
    }

    private static void reviewProjection() {
        List<String> raw = Arrays.asList("Một, hai\u00a0ba.", "Bốn năm.");
        List<LyricsViewMode.Cue> sentences = LyricsViewMode.build(raw, LyricsViewMode.Mode.SENTENCE, 30);
        expect(sentences.size(), 2);
        expect(sentences.get(0).text, raw.get(0));
        expect(sentences.get(1).line, 1);
        List<LyricsViewMode.Cue> words = LyricsViewMode.build(raw, LyricsViewMode.Mode.WORD, 30);
        expect(words.size(), 5);
        expect(words.get(2).text, "ba.");
        expect(words.get(2).offset, 9);
        expect(words.get(3).line, 1);
        List<LyricsViewMode.Cue> groups = LyricsViewMode.build(raw, LyricsViewMode.Mode.WORD_COUNT, 2);
        expect(groups.size(), 3);
        expect(groups.get(1).text, "ba. Bốn");
        expect(groups.get(2).text, "năm.");
        expect(LyricsViewMode.containing(groups, 1, 0), 1);
        expect(LyricsViewMode.containing(words, 1, 0), 3);
        expect(LyricsViewMode.containing(sentences, 1, 0), 1);
        List<String> many = new ArrayList<>();
        for (int i = 1; i <= 25; i++) many.add("từ" + i);
        List<LyricsViewMode.Cue> twentyOne = LyricsViewMode.build(many, LyricsViewMode.Mode.WORD_COUNT, 21);
        expect(twentyOne.size(), 2);
        expect(twentyOne.get(1).line, 21);
        expect(LyricsViewMode.build(many, LyricsViewMode.Mode.WORD_COUNT,
            LyricsViewMode.parseCount("999999999999999999999999999999")).size(), 1);
        expect(raw, Arrays.asList("Một, hai\u00a0ba.", "Bốn năm."));
        expect(LyricsViewMode.parseCount(" 0021 "), 21);
        expect(LyricsViewMode.parseCount("٢١"), 21);
        expect(LyricsViewMode.parseCount("0"), 0);
        expect(LyricsViewMode.parseCount("-2"), 0);
        expect(LyricsViewMode.parseCount(""), 0);
        expect(LyricsViewMode.parseCount("999999999999999999999X"), 0);
        expect(LyricsViewMode.parseCount("2147483648"), Integer.MAX_VALUE);
    }

    private static void inlineReviewTransitions() {
        expect(LyricsViewMode.Mode.fromPreference(null), LyricsViewMode.Mode.SENTENCE);
        List<String> raw = Arrays.asList("một hai ba bốn năm sáu bảy tám chín mười",
            "mười một mười hai mười ba mười bốn mười lăm mười sáu mười bảy mười tám",
            "câu cuối của bài");
        int line = 1, offset = raw.get(1).indexOf("sáu");
        List<LyricsViewMode.Cue> words = LyricsViewMode.build(raw, LyricsViewMode.Mode.WORD, 1);
        expect(words.get(LyricsViewMode.containing(words, line, offset)).text, "sáu");
        List<LyricsViewMode.Cue> groups = LyricsViewMode.build(
            raw, LyricsViewMode.Mode.WORD_COUNT, LyricsViewMode.parseCount("21"));
        int at = LyricsViewMode.containing(groups, line, offset);
        expect(at, 1);
        expect(groups.get(at).text.contains("sáu"), true);
        List<LyricsViewMode.Cue> larger = LyricsViewMode.build(
            raw, LyricsViewMode.Mode.WORD_COUNT, LyricsViewMode.parseCount("210"));
        expect(larger.size(), 1);
        expect(LyricsViewMode.containing(larger, line, offset), 0);
        List<LyricsViewMode.Cue> restored = LyricsViewMode.build(raw, LyricsViewMode.Mode.SENTENCE, 210);
        expect(restored.get(LyricsViewMode.containing(restored, line, offset)).text, raw.get(1));
        expect(words.get(LyricsViewMode.containing(words, line, offset)).text, "sáu");
    }

    private static void automaticCue() {
        long deadline = LyricsAutoCue.deadlineAfter(6000L, 5000L);
        expect(deadline, 11000L);
        expect(LyricsAutoCue.nextTimerLine(0, 3, false, 10999L, deadline), LyricsAutoCue.WAIT);
        expect(LyricsAutoCue.nextTimerLine(0, 3, false, 99999L, deadline), 1);
        expect(LyricsAutoCue.nextTimerLine(2, 3, false, 11000L, deadline), LyricsAutoCue.END);
        expect(LyricsAutoCue.nextTimerLine(0, 1, true, 10999L, deadline), LyricsAutoCue.WAIT);
        expect(LyricsAutoCue.nextTimerLine(0, 1, true, 11000L, deadline), 0);
        expect(LyricsAutoCue.nextTimerLine(0, 1, false, 11000L, deadline), LyricsAutoCue.END);
        expect(LyricsAutoCue.deadlineAfter(Long.MAX_VALUE - 1L, 10L), Long.MAX_VALUE);
        LyricsAutoCue.Track track = new LyricsAutoCue.Track();
        long[] times = {1000L, 2000L, 3000L, 4000L};
        expect(track.nextIfDue(times, null, "A", true, 1000L, 0L), LyricsAutoCue.WAIT);
        expect(track.nextIfDue(times, "A", "B", true, 3700L, 0L), LyricsAutoCue.WAIT);
        expect(track.nextIfDue(times, "A", "A", false, 2000L, 0L), LyricsAutoCue.WAIT);
        expect(track.nextIfDue(times, "A", "A", true, 1200L, 300L), LyricsAutoCue.WAIT);
        expect(track.nextIfDue(times, "A", "A", true, 1300L, 300L), 0);
        // No clock boundary since the user manually stepped; don't overwrite the manual cue.
        expect(track.nextIfDue(times, "A", "A", true, 1700L, 300L), LyricsAutoCue.WAIT);
        expect(track.nextIfDue(times, "A", "A", true, 2300L, 300L), 1);
        expect(track.nextIfDue(times, "A", "B", true, 4000L, 0L), LyricsAutoCue.WAIT);
        expect(track.nextIfDue(times, "A", "A", true, 2500L, 300L), LyricsAutoCue.WAIT);
        expect(track.nextIfDue(times, "A", "A", true, 3300L, 300L), 2);
        expect(track.nextIfDue(times, "A", "A", true, 1000L, 0L), 0);
        track.reset();
        expect(track.nextIfDue(times, "A", "A", true, 1000L, 0L), 0);
        expect(track.nextIfDue(times, "A", "A", true, Long.MAX_VALUE, -1L), 3);
    }
}
