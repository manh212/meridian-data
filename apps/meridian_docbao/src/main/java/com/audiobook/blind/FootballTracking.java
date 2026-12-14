package com.audiobook.blind;

import android.content.Context;
import java.util.*;

final class FootballTracking {
    static final String[] LABELS = {
            "Tỷ số khi thay đổi", "Đọc phút và tỷ số mỗi 10 phút", "Bàn thắng", "Thẻ vàng", "Thẻ đỏ",
            "Thay người", "Phạt góc", "Kiểm soát bóng", "Tổng số cú sút", "Cứu thua",
            "", "Sút trúng đích", "Sút ngoài khung thành", "Sút bị chặn",
            "Sút trong vòng cấm", "Sút ngoài vòng cấm", "Cơ hội lớn", "Bàn thắng kỳ vọng (xG)",
            "Việt vị", "Phạm lỗi", "Đá phạt", "Ném biên", "Chuyền bóng", "Chuyền dài",
            "Tạt bóng", "Tắc bóng", "Cắt bóng", "Phá bóng", "Tranh chấp",
            "Chạm bóng trong vòng cấm", "Chuyền vào một phần ba cuối sân",
            "Sai lầm dẫn tới cú sút", "Sai lầm dẫn tới bàn thua", "Bàn thua ngăn chặn",
            "Bàn thắng kỳ vọng trúng đích (xGOT)", "Tấn công", "Tấn công nguy hiểm", "Sút trúng khung gỗ", "Đường chuyền chính xác",
            "Bàn thắng đánh đầu", "Kiến tạo kỳ vọng (xA)", "Phát bóng lên", "xGOT đối mặt"
    };
    static final long SCORE_INTERVAL_MS = 10 * 60_000L;
    private static final String PREF = "BONG_DA_THEO_DOI";
    private static final String KEY = "selected";
    static final String SCORE = "0", STATE = "1";
    static final long REFRESH_MS = 5_000L;

    static Set<String> choices(Context context) {
        Set<String> selected = new HashSet<>(context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
                .getStringSet(KEY, Collections.singleton(SCORE)));
        selected.remove("10");
        return selected;
    }

    static void save(Context context, Set<String> choices) {
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putStringSet(KEY, new HashSet<>(choices)).apply();
    }

    static String card(DigitalFootballData.Match match, boolean withDate, Map<String, String> metrics,
                       boolean followed) {
        return card(match, withDate, metrics, followed, " ");
    }

    static String card(DigitalFootballData.Match match, boolean withDate, Map<String, String> metrics,
                       boolean followed, String separator) {
        StringBuilder text = new StringBuilder(match.label(withDate, separator));
        for (int category = 2; category < LABELS.length; category++) {
            String prefix = category + ":";
            for (Map.Entry<String, String> metric : metrics.entrySet()) {
                if (metric.getKey().startsWith(prefix) && !metric.getKey().endsWith(":baseline"))
                    text.append(separator).append(metric.getValue());
            }
        }
        if (followed) text.append(separator).append("Đang theo dõi. Nhấn giữ để bỏ theo dõi.");
        return text.toString();
    }

    private static boolean matches(String value, String choices) {
        return value.matches(".*\\b(?:" + choices + ")\\b.*");
    }

    static boolean requiresStats(String key) {
        return key.equals("3") || key.equals("4") || key.equals("6") || key.equals("7")
                || key.equals("8") || key.equals("9") || key.matches("1[1-9]|[23][0-9]|4[0-2]");
    }

    static String category(String name) {
        String key = DigitalFootballData.fold(name);
        if (matches(key, "phat goc|corner|corners")) return "6";
        if (matches(key, "kiem soat bong|possession")) return "7";
        if (matches(key, "cuu thua|saves")) return "9";
        if (matches(key, "the vang|yellow cards?")) return "3";
        if (matches(key, "the do|red cards?")) return "4";
        if (matches(key, "xgot doi mat|xgot faced")) return "42";
        if (matches(key, "xgot|expected goals on target")) return "34";
        if (matches(key, "xg|ban thang ky vong|expected goals")) return "17";
        if (matches(key, "sut trong vong cam|shots inside (the )?box")) return "14";
        if (matches(key, "sut ngoai vong cam|shots outside (the )?box")) return "15";
        if (matches(key, "sut trung khung go|trung khung thanh|hit (the )?woodwork")) return "37";
        if (matches(key, "sut trung dich|shots on target")) return "11";
        if (matches(key, "sut ngoai khung thanh|sut lech khung thanh|sut ra ngoai|dut diem ra ngoai|shots off target")) return "12";
        if (matches(key, "sut bi chan|blocked shots")) return "13";
        if (matches(key, "(sai lam|loi) dan (den|toi) cu sut|errors leading to (a )?shot")) return "31";
        if (matches(key, "(sai lam|loi) dan (den|toi) ban (thua|thang)|errors leading to (a )?goal")) return "32";
        if (matches(key, "tong (so )?(cu )?sut|total shots|cu sut|suts?")) return "8";
        if (matches(key, "co hoi lon|co hoi nguy hiem|big chances")) return "16";
        if (matches(key, "viet vi|offsides?")) return "18";
        if (matches(key, "pham loi|fouls?")) return "19";
        if (matches(key, "da phat|free kicks?")) return "20";
        if (matches(key, "nem bien|throw ins?")) return "21";
        if (matches(key, "chuyen dai|long balls?")) return "23";
        if (matches(key, "(mot phan ba|1 3) cuoi|final third")) return "30";
        if (matches(key, "duong chuyen chinh xac|accurate passes")) return "38";
        if (matches(key, "chuyen bong|duong chuyen|passes")) return "22";
        if (matches(key, "tat bong|crosses")) return "24";
        if (matches(key, "tac bong|tackles")) return "25";
        if (matches(key, "cat bong|danh chan|interceptions")) return "26";
        if (matches(key, "pha bong|clearances")) return "27";
        if (matches(key, "tranh chap|duels")) return "28";
        if (matches(key, "cham bong trong|touches in")) return "29";
        if (matches(key, "ban thua ngan chan|ban thang bi can pha|goals prevented")) return "33";
        if (matches(key, "tan cong nguy hiem|dangerous attacks")) return "36";
        if (matches(key, "tan cong|attacks")) return "35";
        if (matches(key, "ban thang danh dau|headed goals")) return "39";
        if (matches(key, "kien tao (ky vong|du kien)|expected assists|xa")) return "40";
        if (matches(key, "phat bong len|goal kicks")) return "41";
        return "";
    }

    static final class ScoreClock {
        private long next = -1;
        boolean due(boolean enabled, long now) {
            if (!enabled) { next = -1; return false; }
            if (next < 0) { next = now + SCORE_INTERVAL_MS; return false; }
            if (now < next) return false;
            next = now + SCORE_INTERVAL_MS;
            return true;
        }
    }

    static final class Changes {
        private final Map<String, String> accepted = new HashMap<>(), pending = new HashMap<>();
        private final Set<String> spoken = new HashSet<>();
        private final Set<String> enabled = new HashSet<>();
        private final Set<String> eventSources = new HashSet<>();

        List<String> apply(Map<String, String> values, Set<String> selected) {
            List<String> updates = new ArrayList<>();
            pending.keySet().retainAll(values.keySet());
            Set<String> oldChoices = new HashSet<>(enabled);
            enabled.clear();
            enabled.addAll(selected);
            eventSources.retainAll(selected);
            Set<String> priorSources = new HashSet<>(eventSources);
            for (String key : values.keySet())
                if (key.endsWith(":baseline")) eventSources.add(key.split(":", 2)[0]);
            for (Map.Entry<String, String> item : values.entrySet()) {
                String key = item.getKey(), value = item.getValue();
                if (value == null || value.isEmpty() || key.endsWith(":baseline")) continue;
                String group = key.split(":", 2)[0];
                String old = accepted.get(key);
                if (!selected.contains(group)) {
                    accepted.put(key, value);
                    pending.remove(key);
                } else if (!oldChoices.contains(group) || (key.contains(":event:") && !priorSources.contains(group))
                        || (old == null && !key.contains(":event:"))) {
                    accepted.put(key, value);
                    pending.remove(key);
                } else if (value.equals(old)) {
                    pending.remove(key);
                } else if (value.equals(pending.put(key, value))) {
                    pending.remove(key);
                    accepted.put(key, value);
                    if (spoken.add(key + "\n" + value)) updates.add(value);
                }
            }
            return updates;
        }

        void interrupt() { pending.clear(); }
    }
}
