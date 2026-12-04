package com.ngocnhi.meridian;

import java.util.Calendar;

/**
 * Bộ tính Lịch Âm – Dương Việt Nam (múi giờ UTC+7) theo thuật toán thiên văn Hồ Ngọc Đức.
 * Chạy 100% offline: đổi dương ↔ âm, Can Chi ngày/tháng/năm, tháng đủ/thiếu, 24 tiết khí,
 * ngày lễ Việt Nam và tự động tính Tết Nguyên Đán sắp tới.
 */
final class VietnameseLunar {

    static final class LunarDate {
        final int day;
        final int month;
        final int year;
        final boolean leap;
        final int jd;

        LunarDate(int day, int month, int year, boolean leap, int jd) {
            this.day = day;
            this.month = month;
            this.year = year;
            this.leap = leap;
            this.jd = jd;
        }
    }

    private static final double PI = Math.PI;
    private static final double TZ_VN = 7.0;

    private static final String[] CAN = {
        "Giáp", "Ất", "Bính", "Đinh", "Mậu", "Kỷ", "Canh", "Tân", "Nhâm", "Quý"
    };
    private static final String[] CHI = {
        "Tý", "Sửu", "Dần", "Mão", "Thìn", "Tỵ", "Ngọ", "Mùi", "Thân", "Dậu", "Tuất", "Hợi"
    };
    private static final String[] TIET_KHI = {
        "Xuân phân", "Thanh minh", "Cốc vũ", "Lập hạ", "Tiểu mãn", "Mang chủng",
        "Hạ chí", "Tiểu thử", "Đại thử", "Lập thu", "Xử thử", "Bạch lộ",
        "Thu phân", "Hàn lộ", "Sương giáng", "Lập đông", "Tiểu tuyết", "Đại tuyết",
        "Đông chí", "Tiểu hàn", "Đại hàn", "Lập xuân", "Vũ thủy", "Kinh trập"
    };

    private VietnameseLunar() {}

    static int jdFromDate(int dd, int mm, int yy) {
        int a = (14 - mm) / 12;
        int y = yy + 4800 - a;
        int m = mm + 12 * a - 3;
        int jd = dd + (153 * m + 2) / 5 + 365 * y + y / 4 - y / 100 + y / 400 - 32045;
        if (jd < 2299161) {
            jd = dd + (153 * m + 2) / 5 + 365 * y + y / 4 - 32083;
        }
        return jd;
    }

    static int[] jdToDate(int jd) {
        int a, b, c;
        if (jd > 2299160) {
            a = jd + 32044;
            b = (4 * a + 3) / 146097;
            c = a - (b * 146097) / 4;
        } else {
            b = 0;
            c = jd + 32082;
        }
        int d = (4 * c + 3) / 1461;
        int e = c - (1461 * d) / 4;
        int m = (5 * e + 2) / 153;
        int day = e - (153 * m + 2) / 5 + 1;
        int month = m + 3 - 12 * (m / 10);
        int year = b * 100 + d - 4800 + m / 10;
        return new int[]{day, month, year};
    }

    private static double newMoon(int k) {
        double T = k / 1236.85;
        double T2 = T * T;
        double T3 = T2 * T;
        double dr = PI / 180.0;
        double Jd1 = 2415020.75933 + 29.53058868 * k + 0.0001178 * T2 - 0.000000155 * T3;
        Jd1 += 0.00033 * Math.sin((166.56 + 132.87 * T - 0.009173 * T2) * dr);
        double M = 359.2242 + 29.10535608 * k - 0.0000333 * T2 - 0.00000347 * T3;
        double Mpr = 306.0253 + 385.81691806 * k + 0.0107306 * T2 + 0.00001236 * T3;
        double F = 21.2964 + 390.67050646 * k - 0.0016528 * T2 - 0.00000239 * T3;
        double C1 = (0.1734 - 0.000393 * T) * Math.sin(M * dr) + 0.0021 * Math.sin(2 * dr * M);
        C1 = C1 - 0.4068 * Math.sin(Mpr * dr) + 0.0161 * Math.sin(dr * 2 * Mpr);
        C1 -= 0.0004 * Math.sin(dr * 3 * Mpr);
        C1 = C1 + 0.0104 * Math.sin(dr * 2 * F) - 0.0051 * Math.sin(dr * (M + Mpr));
        C1 = C1 - 0.0074 * Math.sin(dr * (M - Mpr)) + 0.0004 * Math.sin(dr * (2 * F + M));
        C1 = C1 - 0.0004 * Math.sin(dr * (2 * F - M)) - 0.0006 * Math.sin(dr * (2 * F + Mpr));
        C1 = C1 + 0.0010 * Math.sin(dr * (2 * F - Mpr)) + 0.0005 * Math.sin(dr * (2 * Mpr + M));
        double deltat;
        if (T < -11) {
            deltat = 0.001 + 0.000839 * T + 0.0002261 * T2 - 0.00000845 * T3 - 0.000000081 * T * T3;
        } else {
            deltat = -0.000278 + 0.000265 * T + 0.000262 * T2;
        }
        return Jd1 + C1 - deltat;
    }

    private static int getNewMoonDay(int k, double timeZone) {
        return (int) Math.floor(newMoon(k) + 0.5 + timeZone / 24.0);
    }

    private static double sunLongitude(double jdn) {
        double T = (jdn - 2451545.0) / 36525.0;
        double T2 = T * T;
        double dr = PI / 180.0;
        double M = 357.52910 + 35999.05030 * T - 0.0001559 * T2 - 0.00000048 * T * T2;
        double L0 = 280.46645 + 36000.76983 * T + 0.0003032 * T2;
        double DL = (1.914600 - 0.004817 * T - 0.000014 * T2) * Math.sin(dr * M);
        DL = DL + (0.019993 - 0.000101 * T) * Math.sin(dr * 2 * M) + 0.000290 * Math.sin(dr * 3 * M);
        double L = (L0 + DL) * dr;
        L = L - PI * 2 * Math.floor(L / (PI * 2));
        return L;
    }

    private static int getSunLongitudeSector(int dayNumber, double timeZone) {
        return (int) Math.floor(sunLongitude(dayNumber - 0.5 - timeZone / 24.0) / PI * 6.0);
    }

    private static int getLunarMonth11(int yy, double timeZone) {
        double off = jdFromDate(31, 12, yy) - 2415021.076998695;
        int k = (int) Math.floor(off / 29.530588853);
        int nm = getNewMoonDay(k, timeZone);
        int sunLong = getSunLongitudeSector(nm, timeZone);
        if (sunLong >= 9) {
            nm = getNewMoonDay(k - 1, timeZone);
        }
        return nm;
    }

    private static int getLeapMonthOffset(int a11, double timeZone) {
        int k = (int) Math.floor((a11 - 2415021.076998695) / 29.530588853 + 0.5);
        int last;
        int i = 1;
        int arc = getSunLongitudeSector(getNewMoonDay(k + i, timeZone), timeZone);
        do {
            last = arc;
            i++;
            arc = getSunLongitudeSector(getNewMoonDay(k + i, timeZone), timeZone);
        } while (arc != last && i < 14);
        return i - 1;
    }

    static LunarDate toLunar(int dd, int mm, int yy) {
        int dayNumber = jdFromDate(dd, mm, yy);
        int k = (int) Math.floor((dayNumber - 2415021.076998695) / 29.530588853);
        int monthStart = getNewMoonDay(k + 1, TZ_VN);
        if (monthStart > dayNumber) {
            monthStart = getNewMoonDay(k, TZ_VN);
        }
        int a11 = getLunarMonth11(yy, TZ_VN);
        int b11 = a11;
        int lunarYear;
        if (a11 >= monthStart) {
            lunarYear = yy;
            a11 = getLunarMonth11(yy - 1, TZ_VN);
        } else {
            lunarYear = yy + 1;
            b11 = getLunarMonth11(yy + 1, TZ_VN);
        }
        int lunarDay = dayNumber - monthStart + 1;
        int diff = (monthStart - a11) / 29;
        boolean lunarLeap = false;
        int lunarMonth = diff + 11;
        if (b11 - a11 > 365) {
            int leapMonthDiff = getLeapMonthOffset(a11, TZ_VN);
            if (diff >= leapMonthDiff) {
                lunarMonth = diff + 10;
                if (diff == leapMonthDiff) {
                    lunarLeap = true;
                }
            }
        }
        if (lunarMonth > 12) {
            lunarMonth -= 12;
        }
        if (lunarMonth >= 11 && diff < 4) {
            lunarYear -= 1;
        }
        return new LunarDate(lunarDay, lunarMonth, lunarYear, lunarLeap, dayNumber);
    }

    static int[] toSolar(int lunarDay, int lunarMonth, int lunarYear, boolean lunarLeap) {
        int a11, b11;
        if (lunarMonth < 11) {
            a11 = getLunarMonth11(lunarYear - 1, TZ_VN);
            b11 = getLunarMonth11(lunarYear, TZ_VN);
        } else {
            a11 = getLunarMonth11(lunarYear, TZ_VN);
            b11 = getLunarMonth11(lunarYear + 1, TZ_VN);
        }
        int k = (int) Math.floor(0.5 + (a11 - 2415021.076998695) / 29.530588853);
        int off = lunarMonth - 11;
        if (off < 0) off += 12;
        if (b11 - a11 > 365) {
            int leapOff = getLeapMonthOffset(a11, TZ_VN);
            int leapMonth = leapOff - 2;
            if (leapMonth < 0) leapMonth += 12;
            if (lunarLeap && lunarMonth != leapMonth) {
                return null;
            } else if (lunarLeap || off >= leapOff) {
                off += 1;
            }
        }
        int monthStart = getNewMoonDay(k + off, TZ_VN);
        return jdToDate(monthStart + lunarDay - 1);
    }

    static int lunarMonthLength(LunarDate l) {
        int k = (int) Math.floor((l.jd - 2415021.076998695) / 29.530588853);
        int start = getNewMoonDay(k + 1, TZ_VN);
        int idx = k + 1;
        if (start > l.jd) {
            start = getNewMoonDay(k, TZ_VN);
            idx = k;
        }
        int nextStart = getNewMoonDay(idx + 1, TZ_VN);
        return nextStart - start;
    }

    static String canChiYear(int lunarYear) {
        return CAN[(lunarYear + 6) % 10] + " " + CHI[(lunarYear + 8) % 12];
    }

    static String canChiMonth(int lunarMonth, int lunarYear) {
        int canIdx = (lunarYear * 12 + lunarMonth + 3) % 10;
        int chiIdx = (lunarMonth + 1) % 12;
        return CAN[canIdx] + " " + CHI[chiIdx];
    }

    static String canChiDay(int jd) {
        return CAN[(jd + 9) % 10] + " " + CHI[(jd + 1) % 12];
    }

    static String tietKhi(int jd) {
        double lon = sunLongitude(jd + 0.5 - TZ_VN / 24.0) * 180.0 / PI;
        int idx = ((int) Math.floor(lon / 15.0)) % 24;
        if (idx < 0) idx += 24;
        return TIET_KHI[idx];
    }

    static String holidayName(int solarDay, int solarMonth, LunarDate l) {
        if (!l.leap) {
            if (l.month == 1 && l.day == 1) return "Mùng 1 Tết Nguyên Đán";
            if (l.month == 1 && l.day == 2) return "Mùng 2 Tết Nguyên Đán";
            if (l.month == 1 && l.day == 3) return "Mùng 3 Tết Nguyên Đán";
            if (l.month == 1 && l.day == 15) return "Rằm tháng Giêng (Tết Nguyên Tiêu)";
            if (l.month == 3 && l.day == 3) return "Tết Hàn Thực";
            if (l.month == 3 && l.day == 10) return "Giỗ Tổ Hùng Vương";
            if (l.month == 4 && l.day == 15) return "Lễ Phật Đản";
            if (l.month == 5 && l.day == 5) return "Tết Đoan Ngọ";
            if (l.month == 7 && l.day == 15) return "Lễ Vu Lan";
            if (l.month == 8 && l.day == 15) return "Tết Trung Thu";
            if (l.month == 12 && l.day == 23) return "Ông Công Ông Táo";
            if (l.month == 12 && l.day == lunarMonthLength(l)) return "Ngày Giao thừa";
        }
        if (solarDay == 1 && solarMonth == 1) return "Tết Dương lịch";
        if (solarDay == 30 && solarMonth == 4) return "Ngày Giải phóng miền Nam";
        if (solarDay == 1 && solarMonth == 5) return "Quốc tế Lao động";
        if (solarDay == 2 && solarMonth == 9) return "Quốc khánh 2/9";
        if (solarDay == 20 && solarMonth == 11) return "Ngày Nhà giáo Việt Nam";
        if (solarDay == 25 && solarMonth == 12) return "Lễ Giáng sinh";
        if (l.day == 1) return "Ngày mùng 1 âm lịch";
        if (l.day == 15) return "Ngày Rằm âm lịch";
        return "";
    }

    static String summaryForToday() {
        Calendar c = Calendar.getInstance();
        return summaryForDate(c.get(Calendar.DAY_OF_MONTH), c.get(Calendar.MONTH) + 1, c.get(Calendar.YEAR));
    }

    static String summaryForDate(int d, int m, int y) {
        LunarDate l = toLunar(d, m, y);
        int len = lunarMonthLength(l);
        String monthType = len >= 30 ? "tháng đủ" : "tháng thiếu";
        String leapText = l.leap ? " nhuận" : "";
        StringBuilder sb = new StringBuilder();
        sb.append("Âm lịch: ").append(l.day).append("/").append(l.month).append(leapText)
                .append(" năm ").append(canChiYear(l.year))
                .append(" (").append(monthType).append("), ngày ").append(canChiDay(l.jd))
                .append(", tháng ").append(canChiMonth(l.month, l.year))
                .append(", tiết ").append(tietKhi(l.jd));
        String hol = holidayName(d, m, l);
        if (!hol.isEmpty()) sb.append(". ").append(hol);
        return sb.toString();
    }

    /** Trả về [daysLeft, lunarYear] cho Tết Nguyên Đán gần nhất từ hôm nay. */
    static int[] nextTetCountdown() {
        Calendar now = Calendar.getInstance();
        int todayJd = jdFromDate(now.get(Calendar.DAY_OF_MONTH), now.get(Calendar.MONTH) + 1, now.get(Calendar.YEAR));
        LunarDate todayLunar = toLunar(now.get(Calendar.DAY_OF_MONTH), now.get(Calendar.MONTH) + 1, now.get(Calendar.YEAR));
        int targetYear = todayLunar.year;
        int[] tetSolar = toSolar(1, 1, targetYear, false);
        int tetJd = tetSolar != null ? jdFromDate(tetSolar[0], tetSolar[1], tetSolar[2]) : todayJd;
        if (tetJd < todayJd) {
            targetYear += 1;
            tetSolar = toSolar(1, 1, targetYear, false);
            tetJd = tetSolar != null ? jdFromDate(tetSolar[0], tetSolar[1], tetSolar[2]) : todayJd;
        }
        return new int[]{tetJd - todayJd, targetYear};
    }
}
