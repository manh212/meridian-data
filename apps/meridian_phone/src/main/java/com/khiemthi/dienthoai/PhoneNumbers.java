package com.khiemthi.dienthoai;

import java.util.HashMap;
import java.util.Map;

/**
 * Vietnamese phone numbers: digits for comparison, how to read them out, and where a number comes from
 * (original mobile network from its prefix, or province from a landline area code).
 * A mobile number says nothing about where its owner is; numbers moved to another network keep their prefix,
 * so the network is the one the number was first issued by.
 */
final class PhoneNumbers {
    private PhoneNumbers() {}

    private static final Map<String, String> MOBILE = new HashMap<>();
    private static final Map<String, String> AREA = new HashMap<>();

    private static void mobile(String network, String... prefixes) { for (String p : prefixes) MOBILE.put(p, network); }
    private static void area(String province, String code) { AREA.put(code, province); }

    static {
        mobile("Viettel", "086", "096", "097", "098", "032", "033", "034", "035", "036", "037", "038", "039");
        mobile("Vinaphone", "088", "091", "094", "081", "082", "083", "084", "085");
        mobile("MobiFone", "089", "090", "093", "070", "076", "077", "078", "079");
        mobile("Vietnamobile", "092", "056", "058");
        mobile("Gmobile", "099", "059");
        mobile("iTel", "087");
        mobile("Reddi", "055");
        mobile("Wintel", "052");

        area("Hà Nội", "024"); area("Thành phố Hồ Chí Minh", "028");
        area("Quảng Ninh", "0203"); area("Bắc Giang", "0204"); area("Lạng Sơn", "0205"); area("Cao Bằng", "0206");
        area("Tuyên Quang", "0207"); area("Thái Nguyên", "0208"); area("Bắc Kạn", "0209"); area("Phú Thọ", "0210");
        area("Vĩnh Phúc", "0211"); area("Sơn La", "0212"); area("Lai Châu", "0213"); area("Lào Cai", "0214");
        area("Điện Biên", "0215"); area("Yên Bái", "0216"); area("Hòa Bình", "0218"); area("Hà Giang", "0219");
        area("Hải Dương", "0220"); area("Hưng Yên", "0221"); area("Bắc Ninh", "0222"); area("Hải Phòng", "0225");
        area("Hà Nam", "0226"); area("Thái Bình", "0227"); area("Nam Định", "0228"); area("Ninh Bình", "0229");
        area("Quảng Bình", "0232"); area("Quảng Trị", "0233"); area("Thừa Thiên Huế", "0234"); area("Quảng Nam", "0235");
        area("Đà Nẵng", "0236"); area("Thanh Hóa", "0237"); area("Nghệ An", "0238"); area("Hà Tĩnh", "0239");
        area("Đồng Nai", "0251"); area("Bình Thuận", "0252"); area("Bà Rịa – Vũng Tàu", "0254"); area("Quảng Ngãi", "0255");
        area("Bình Định", "0256"); area("Phú Yên", "0257"); area("Khánh Hòa", "0258"); area("Ninh Thuận", "0259");
        area("Kon Tum", "0260"); area("Đắk Nông", "0261"); area("Đắk Lắk", "0262"); area("Lâm Đồng", "0263");
        area("Gia Lai", "0269"); area("Vĩnh Long", "0270"); area("Bình Phước", "0271"); area("Long An", "0272");
        area("Tiền Giang", "0273"); area("Bình Dương", "0274"); area("Bến Tre", "0275"); area("Tây Ninh", "0276");
        area("Đồng Tháp", "0277"); area("Cà Mau", "0290"); area("Bạc Liêu", "0291"); area("Cần Thơ", "0292");
        area("Hậu Giang", "0293"); area("Trà Vinh", "0294"); area("An Giang", "0296"); area("Kiên Giang", "0297");
        area("Sóc Trăng", "0299");
    }

    /** Only the characters a phone can dial: digits, a leading +, * and #. Spaces, dots, dashes and brackets go. */
    static String clean(String raw) {
        if (raw == null) return "";
        StringBuilder out = new StringBuilder();
        String s = raw.trim();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= '0' && c <= '9' || c == '*' || c == '#') out.append(c);
            else if (c >= '٠' && c <= '٩') out.append((char) ('0' + (c - '٠')));
            else if (c == '+' && out.length() == 0) out.append(c);
        }
        return out.toString();
    }

    /**
     * The phone number inside pasted text such as "Gọi anh Hùng 0912.345.678 lúc 9h ngày 12/5":
     * the run of digits that looks most like a phone number, without the other words and numbers.
     * Text with no letters is just cleaned.
     */
    static String extract(String raw) {
        if (raw == null) return "";
        boolean letters = false;
        for (int i = 0; i < raw.length() && !letters; i++) if (Character.isLetter(raw.charAt(i))) letters = true;
        if (!letters) return clean(raw);
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\(?[+*#]?[0-9*#](?:[0-9*#]|[ .\\-)]+(?=[0-9]))*").matcher(raw);
        String best = "";
        int bestScore = -1;
        while (m.find()) {
            String n = clean(m.group());
            String digits = n.replaceAll("[^0-9]", "");
            if (digits.length() < 3) continue;
            int score = digits.length();
            String nat = national(n);
            if (nat.matches("0\\d{9,10}")) score += 100;
            else if (n.startsWith("+") && digits.length() >= 8) score += 80;
            else if (n.matches("1[89]00\\d{4,6}")) score += 60;
            else if (n.startsWith("*") || n.endsWith("#")) score += 40;
            if (score > bestScore) { bestScore = score; best = n; }
        }
        return best;
    }

    /** National form used for lookups: +84 / 84 become 0. */
    static String national(String raw) {
        String n = clean(raw);
        if (n.startsWith("+84")) return "0" + n.substring(3);
        if (n.startsWith("0084")) return "0" + n.substring(4);
        if (n.startsWith("84") && n.length() == 11) return "0" + n.substring(2);
        return n;
    }

    /** Key that matches the same number written in different ways (last 9 digits). */
    static String key(String raw) {
        String n = national(raw).replaceAll("[^0-9]", "");
        return n.length() > 9 ? n.substring(n.length() - 9) : n;
    }

    /** "Viettel", "Cố định Hà Nội", "Số quốc tế", or "" when unknown. */
    static String origin(String raw) {
        String n = national(raw);
        if (n.startsWith("+")) return "Số quốc tế";
        if (n.startsWith("00")) return "Số quốc tế";
        if (n.length() == 10 && n.startsWith("0") && !n.startsWith("02")) {
            String network = MOBILE.get(n.substring(0, 3));
            return network == null ? "" : network;
        }
        if (n.startsWith("02") && n.length() >= 10) {
            String province = AREA.get(n.substring(0, 4));
            if (province == null) province = AREA.get(n.substring(0, 3));
            return province == null ? "" : "Cố định " + province;
        }
        if (n.startsWith("1800")) return "Tổng đài miễn phí";
        if (n.startsWith("1900")) return "Tổng đài có tính phí";
        if (n.equals("113") || n.equals("114") || n.equals("115") || n.equals("112")) return "Số khẩn cấp";
        return "";
    }

    /** Groups digits for the eye: 0912 345 678, 024 3826 1234. */
    static String pretty(String raw) {
        String n = clean(raw);
        if (n.matches("02\\d{9}")) {
            if (n.startsWith("024") || n.startsWith("028")) return n.substring(0, 3) + " " + n.substring(3, 7) + " " + n.substring(7);
            return n.substring(0, 4) + " " + n.substring(4, 7) + " " + n.substring(7);
        }
        if (!n.matches("0\\d{9}")) return n;
        return n.substring(0, 4) + " " + n.substring(4, 7) + " " + n.substring(7);
    }

    /** For TalkBack: digits one by one in small groups so they are not read as one big number. */
    static String spoken(String raw) {
        String p = pretty(raw);
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < p.length(); i++) {
            char c = p.charAt(i);
            if (c == ' ') { out.append(", "); continue; }
            if (out.length() > 0 && out.charAt(out.length() - 1) != ' ') out.append(' ');
            if (c == '*') out.append("sao");
            else if (c == '#') out.append("thăng");
            else if (c == '+') out.append("cộng");
            else out.append(c);
        }
        return out.toString();
    }

    /** Call duration as words: "45 giây", "2 phút 5 giây", "1 giờ 3 phút". */
    static String duration(long seconds) {
        if (seconds <= 0) return "0 giây";
        long h = seconds / 3600, m = (seconds % 3600) / 60, s = seconds % 60;
        StringBuilder out = new StringBuilder();
        if (h > 0) out.append(h).append(" giờ ");
        if (m > 0) out.append(m).append(" phút ");
        if (s > 0 && h == 0) out.append(s).append(" giây");
        return out.toString().trim();
    }

    /** Một chạm: typing 0 when only "0" is before the cursor turns the pair into "+" (the start of an international number). */
    static boolean zerosMakePlus(String beforeCursor) { return "0".equals(beforeCursor); }
}
