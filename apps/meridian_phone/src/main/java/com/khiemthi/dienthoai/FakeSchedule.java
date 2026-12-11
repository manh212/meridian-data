package com.khiemthi.dienthoai;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/** When a fake call rings. Pure Java, so it is checked without a phone. */
final class FakeSchedule {
    private FakeSchedule() {}

    static final int AFTER = 0, ONCE = 1, WEEKLY = 2, MONTHLY = 3;
    static final String[] DAY_NAMES = {"Thứ 2", "Thứ 3", "Thứ 4", "Thứ 5", "Thứ 6", "Thứ 7", "Chủ nhật"};
    static final long LAST_DAY = 1L;   // bit 0 of the month mask: "ngày cuối tháng"; bits 1..31 are the days

    /** 0 = Monday … 6 = Sunday. */
    static int weekIndex(Calendar c) { return (c.get(Calendar.DAY_OF_WEEK) + 5) % 7; }

    /**
     * Next ring time after now, or 0 when there is none.
     * @param date yyyymmdd for ONCE
     * @param week bit i = weekday i (0 Monday)
     * @param month bit d = day d of the month, bit 0 = last day
     */
    static long next(int type, int hour, int minute, int date, int week, long month, long now) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(now);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        c.set(Calendar.HOUR_OF_DAY, hour);
        c.set(Calendar.MINUTE, minute);
        switch (type) {
            case ONCE: {
                if (date <= 0) return 0;
                c.set(date / 10000, date / 100 % 100 - 1, date % 100);
                return c.getTimeInMillis() > now ? c.getTimeInMillis() : 0;
            }
            case WEEKLY: {
                if (week == 0) return 0;
                for (int i = 0; i < 8; i++) {
                    if (c.getTimeInMillis() > now && (week & (1 << weekIndex(c))) != 0) return c.getTimeInMillis();
                    c.add(Calendar.DAY_OF_MONTH, 1);
                }
                return 0;
            }
            case MONTHLY: {
                if (month == 0) return 0;
                for (int i = 0; i < 63; i++) {
                    if (c.getTimeInMillis() > now && monthMatches(month, c.get(Calendar.DAY_OF_MONTH), c.getActualMaximum(Calendar.DAY_OF_MONTH))) return c.getTimeInMillis();
                    c.add(Calendar.DAY_OF_MONTH, 1);
                }
                return 0;
            }
            default: return 0;
        }
    }

    /** Day 31 in a 30-day month rings on the 30th, like "ngày cuối tháng". */
    static boolean monthMatches(long mask, int day, int lastDay) {
        if ((mask & (1L << day)) != 0) return true;
        if (day != lastDay) return false;
        if ((mask & LAST_DAY) != 0) return true;
        for (int d = lastDay + 1; d <= 31; d++) if ((mask & (1L << d)) != 0) return true;
        return false;
    }

    static String time(int hour, int minute) { return String.format(Locale.US, "%d:%02d", hour, minute); }

    /** "Sau 5 phút", "17:30 ngày 12/12/2026", "17:30 thứ 2, 4, 6", "20:00 ngày 1, 15 và ngày cuối tháng". */
    static String describe(int type, int after, int hour, int minute, int date, int week, long month) {
        switch (type) {
            case AFTER: return "Sau " + after + " phút kể từ lúc lưu";
            case ONCE: return date <= 0 ? "Chưa chọn ngày" : time(hour, minute) + " ngày " + (date % 100) + "/" + (date / 100 % 100) + "/" + (date / 10000);
            case WEEKLY: {
                if (week == 0) return "Chưa chọn thứ";
                if (week == 127) return time(hour, minute) + " hằng ngày";
                List<String> d = new ArrayList<>();
                for (int i = 0; i < 7; i++) if ((week & (1 << i)) != 0) d.add(i == 6 ? "chủ nhật" : String.valueOf(i + 2));
                String s = String.join(", ", d);
                return time(hour, minute) + " " + (s.startsWith("chủ") ? "" : "thứ ") + s;
            }
            case MONTHLY: {
                if (month == 0) return "Chưa chọn ngày";
                List<String> d = new ArrayList<>();
                for (int i = 1; i <= 31; i++) if ((month & (1L << i)) != 0) d.add(String.valueOf(i));
                String s = d.isEmpty() ? "" : "ngày " + String.join(", ", d);
                if ((month & LAST_DAY) != 0) s += (s.isEmpty() ? "" : " và ") + "ngày cuối tháng";
                return time(hour, minute) + " " + s + " hằng tháng";
            }
            default: return "";
        }
    }

    /** "17:30 thứ Hai 14/12" for the next ring. */
    static String when(long at) {
        if (at <= 0) return "không có";
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(at);
        String[] names = {"thứ Hai", "thứ Ba", "thứ Tư", "thứ Năm", "thứ Sáu", "thứ Bảy", "Chủ nhật"};
        return time(c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE)) + " " + names[weekIndex(c)] + " " + c.get(Calendar.DAY_OF_MONTH) + "/" + (c.get(Calendar.MONTH) + 1);
    }
}
