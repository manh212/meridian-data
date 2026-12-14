package com.audiobook.blind;

import java.time.LocalDate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class DigitalFootballVoice {
    static final int HOME = -1, WEATHER = -2, FAVORITE = -3, TEAM = -4, FAVORITE_LEAGUE = -5, FAVORITE_MATCH = -6;
    final int mode;
    final String term;
    final LocalDate day, through;
    final boolean nextOnly;

    private DigitalFootballVoice(int mode, String term, LocalDate day, boolean nextOnly) {
        this(mode, term, day, null, nextOnly);
    }

    private DigitalFootballVoice(int mode, String term, LocalDate day, LocalDate through, boolean nextOnly) {
        this.mode = mode;
        this.term = term;
        this.day = day;
        this.through = through;
        this.nextOnly = nextOnly;
    }

    static DigitalFootballVoice parse(String command) {
        if (command == null || command.trim().isEmpty()) return null;
        String text = DigitalFootballData.fold(command).replaceFirst("^(ban |hay |lam on |xin |cho toi |mo |xem |doc |nghe )+", "");
        text = text.replaceFirst("^(?:(?:vui long|giup toi|giup|tra cuu|tim kiem|cho biet) +)+", "")
                .replaceFirst("^tim +(?=ket qua|lich|bang xep hang|ti so|ty so)", "")
                .replaceFirst("^(?:xem|doc|nghe) +", "");
        if (text.matches("(du bao )?thoi tiet(?: .*|)")) return new DigitalFootballVoice(WEATHER, "", null, false);
        if (text.matches("bong da so|bong da")) return new DigitalFootballVoice(HOME, "", null, false);
        Matcher favorite = Pattern.compile("^(?:them|luu|danh dau) (doi bong|doi tuyen|doi|giai dau|giai|tran dau|tran) (.+?) (?:vao|la) (?:muc |danh sach )?yeu thich(?: nhe)?$").matcher(text);
        if (favorite.matches()) {
            String type = favorite.group(1);
            int target = type.startsWith("doi") ? FAVORITE : type.startsWith("giai") ? FAVORITE_LEAGUE : FAVORITE_MATCH;
            return new DigitalFootballVoice(target, favorite.group(2), null, false);
        }
        String term;
        int mode;
        boolean next = text.endsWith(" da khi nao") || text.startsWith("tran tiep theo cua ");
        if (next) {
            mode = DigitalFootballData.SCHEDULE;
            term = text.replaceFirst("^tran tiep theo cua ", "").replaceFirst(" da khi nao$", "");
        } else {
            Matcher request = Pattern.compile("^(lich thi dau|lich bong da|lich dau|lich|ti so truc tiep|ty so truc tiep|ti so|ty so|tran nao dang da|truc tiep bong da|ket qua bong da|ket qua tran dau|ket qua thi dau|ket qua|bang xep hang|theo doi doi|theo doi|tim doi bong|tim doi|chon doi bong|chon doi)(?: +(.*)|)$").matcher(text);
            if (!request.matches()) return null;
            term = request.group(2) == null ? "" : request.group(2);
            String verb = request.group(1);
            if (verb.startsWith("ket qua") && term.matches("(xo so|xos[o]|vietlott|tim kiem)( .*|)")) return null;
            if (verb.equals("ket qua") && term.isEmpty()) return null;
            if (verb.startsWith("lich")) mode = DigitalFootballData.SCHEDULE;
            else if (verb.contains("so") || verb.startsWith("tran") || verb.startsWith("truc tiep")) mode = DigitalFootballData.LIVE;
            else if (verb.startsWith("ket qua")) mode = DigitalFootballData.RESULTS;
            else if (verb.startsWith("bang")) mode = DigitalFootballData.TABLE;
            else if (verb.startsWith("theo doi")) mode = FAVORITE;
            else if (verb.startsWith("tim doi") || verb.startsWith("chon doi")) mode = TEAM;
            else return null;
            if (verb.equals("lich") && (term.isEmpty() || term.matches("(phat song|phat|chieu)( .*|)"))) return null;
            if ((mode == FAVORITE || mode == TEAM) && term.isEmpty()) return null;
        }
        LocalDate now = DigitalFootballData.today(), day = null, through = null;
        if (term.contains("cuoi tuan nay")) {
            day = now.with(java.time.temporal.TemporalAdjusters.nextOrSame(java.time.DayOfWeek.SATURDAY));
            if (now.getDayOfWeek() == java.time.DayOfWeek.SUNDAY) day = now;
            through = day.with(java.time.temporal.TemporalAdjusters.nextOrSame(java.time.DayOfWeek.SUNDAY));
        } else if (term.contains("hom nay")) day = now;
        else if (term.contains("hom qua")) day = now.minusDays(1);
        else if (term.contains("ngay mai") || term.equals("mai")) day = now.plusDays(1);
        else if (term.contains("ngay kia")) day = now.plusDays(2);
        term = term.replaceAll("\\b(hom nay|hom qua|ngay mai|ngay kia|cuoi tuan nay)\\b", "")
                .replaceFirst("^(?:(?:theo ten|theo|cua|o|cho|ve|giai dau|giai|doi tuyen|doi bong|doi) +)+", "")
                .replaceFirst(" +(?:giup toi|cho toi|nhe|voi)$", "").trim();
        if (term.equals("mai")) term = "";
        return new DigitalFootballVoice(mode, term, day, through, next);
    }
}
