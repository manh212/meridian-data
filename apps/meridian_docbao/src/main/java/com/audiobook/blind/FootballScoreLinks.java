package com.audiobook.blind;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Locale;
import java.util.TimeZone;

/** Public Baomoi football-score destinations used by the three-choice screen. */
final class FootballScoreLinks {
    static final int FIXTURES = 0;
    static final int RESULTS = 1;
    static final int LIVE_SCORES = 2;
    static final String BASE_URL = "https://baomoi.com/bong-da/livescore.epi";
    static final String[] LABELS = {"Lịch thi đấu", "Kết quả", "Tỷ số trực tiếp"};
    static final String[] DESCRIPTIONS = {
            "Các trận sắp diễn ra · ngày mai",
            "Các trận đã kết thúc · ngày hôm qua",
            "Tỷ số và trận đấu trong ngày hôm nay"
    };

    private FootballScoreLinks() { }

    static String urlFor(int choice, Calendar todayVietnam) {
        if (choice < FIXTURES || choice > LIVE_SCORES)
            throw new IllegalArgumentException("Chế độ bóng đá không hợp lệ.");
        if (choice == LIVE_SCORES) return BASE_URL;
        if (todayVietnam == null) throw new IllegalArgumentException("Cần ngày Việt Nam hiện tại.");
        Calendar date = (Calendar) todayVietnam.clone();
        date.add(Calendar.DAY_OF_MONTH, choice == FIXTURES ? 1 : -1);
        SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT);
        format.setTimeZone(TimeZone.getTimeZone("Asia/Ho_Chi_Minh"));
        return BASE_URL + "?date=" + format.format(date.getTime());
    }
}
