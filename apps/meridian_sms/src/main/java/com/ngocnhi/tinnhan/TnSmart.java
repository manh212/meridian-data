package com.ngocnhi.tinnhan;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * PHẦN THÔNG MINH
 *  - Tìm mã OTP.
 *  - Đọc gọn tin biến động số dư ngân hàng.
 *  - Chia hộp thư: Cá nhân, OTP, Ngân hàng, Nhà mạng, Khuyến mãi.
 *  - Cảnh báo tin có thể lừa đảo.
 *  - Lấy số điện thoại, liên kết trong tin.
 */
public class TnSmart {

    public static final int CAT_ALL = 0, CAT_PERSONAL = 1, CAT_OTP = 2, CAT_BANK = 3, CAT_CARRIER = 4, CAT_PROMO = 5;
    public static final String[] CAT_NAMES = {"Tất cả", "Cá nhân", "Mã OTP", "Ngân hàng", "Nhà mạng", "Khuyến mãi"};

    private static final String[] BANKS = {"vietcombank", "vcb", "techcombank", "tcb", "tpbank", "mbbank", "mb bank",
            "bidv", "vietinbank", "agribank", "acb", "sacombank", "vpbank", "hdbank", "shb", "ocb", "msb", "vib",
            "seabank", "eximbank", "lpbank", "lienvietpostbank", "namabank", "bacabank", "pvcombank", "abbank",
            "kienlongbank", "vietabank", "baovietbank", "scb", "cake", "timo", "momo", "zalopay", "viettelmoney",
            "viettel money", "vnpay", "shopeepay", "vietbank", "ncb", "pgbank", "saigonbank", "uob", "hsbc",
            "standard chartered", "shinhan", "woori", "citibank"};
    private static final String[] CARRIERS = {"viettel", "vinaphone", "mobifone", "vietnamobile", "gmobile", "itelecom",
            "reddi", "wintel", "local"};

    private static String compact(String a) {
        return Tn.fold(a).replaceAll("[^a-z0-9]", "");
    }

    public static boolean isBankSender(String address) {
        String a = compact(address);
        if (a.length() == 0 || a.matches("\\d+")) return false;
        for (String b : BANKS) if (a.contains(b.replace(" ", ""))) return true;
        return false;
    }

    public static boolean isCarrierSender(String address) {
        String a = compact(address);
        for (String b : CARRIERS) if (a.contains(b)) return true;
        // Tổng đài số ngắn (191, 9123, 900...) thường là nhà mạng
        return a.matches("\\d{3,5}");
    }

    // ----- Mã OTP -----

    private static final Pattern OTP_WORD = Pattern.compile(
            "(otp|ma xac (thuc|nhan|minh)|xac thuc|ma kich hoat|mat khau|ma bao mat|ma dang nhap|ma giao dich|ma cua ban|verification|verify|\\bcode\\b|passcode)");
    private static final Pattern OTP_NUM = Pattern.compile("(?<![\\d])(?<![\\d][.,])(\\d{4,8})(?![\\d])(?![.,]\\d)");

    /** Mã OTP trong tin, hoặc null. */
    public static String otp(String body) {
        if (body == null) return null;
        String f = Tn.fold(body);
        if (!OTP_WORD.matcher(f).find()) return null;
        Matcher m = OTP_NUM.matcher(body);
        String best = null;
        while (m.find()) {
            String d = m.group(1);
            // Bỏ năm (19xx/20xx) đứng cạnh dấu / hoặc -, và số tiền đứng cạnh vnd/đ/%
            int s = m.start();
            int e = m.end();
            char prev = s > 0 ? body.charAt(s - 1) : 0;
            char next = e < body.length() ? body.charAt(e) : 0;
            if (d.length() == 4 && (d.startsWith("19") || d.startsWith("20"))
                    && (prev == '/' || prev == '-' || next == '/' || next == '-')) continue;
            if (prev == '/') continue;
            String after = Tn.fold(body.substring(e, Math.min(body.length(), e + 6))).trim();
            if (after.startsWith("vnd") || after.startsWith("dong") || after.startsWith("%")
                    || (e < body.length() && body.charAt(e) == 'đ')) continue;
            if (best == null) best = d;
            // Ưu tiên số đứng ngay sau chữ OTP / mã / code
            String before = Tn.fold(body.substring(Math.max(0, s - 25), s));
            if (OTP_WORD.matcher(before).find()) return d;
        }
        return best;
    }

    /** Đọc mã từng chữ số: 4 8 2 1. */
    public static String digits(String code) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < code.length(); i++) {
            if (i > 0) sb.append(", ");
            sb.append(code.charAt(i));
        }
        return sb.toString();
    }

    // ----- Ngân hàng -----

    private static final Pattern CHANGE = Pattern.compile(
            "(?<![\\w])([+-])\\s?([\\d]{1,3}(?:[.,]\\d{3})+|\\d{4,})(?:[.,]\\d{1,2})?\\s?(vnd|vnđ|đ|d|dong)?", Pattern.CASE_INSENSITIVE);
    private static final Pattern BALANCE = Pattern.compile(
            "(so du|sd|sodu|balance|bal|so du kha dung|sdkd)[^\\d]{0,20}([\\d]{1,3}(?:[.,]\\d{3})+)(?![\\d])", Pattern.CASE_INSENSITIVE);

    private static long money(String s) {
        try {
            return Long.parseLong(s.replaceAll("[.,]", ""));
        } catch (Exception e) {
            return -1;
        }
    }

    /** 2300000 thành "2 triệu 300 nghìn". */
    public static String spokenMoney(long v) {
        if (v < 0) return "";
        if (v == 0) return "0 đồng";
        StringBuilder sb = new StringBuilder();
        long ty = v / 1000000000L, trieu = (v / 1000000L) % 1000, nghin = (v / 1000L) % 1000, dong = v % 1000;
        if (ty > 0) sb.append(ty).append(" tỷ ");
        if (trieu > 0) sb.append(trieu).append(" triệu ");
        if (nghin > 0) sb.append(nghin).append(" nghìn ");
        if (dong > 0) sb.append(dong).append(" đồng");
        return sb.toString().trim();
    }

    /** Câu đọc gọn của tin biến động số dư, hoặc null nếu không phải. */
    public static String bankSummary(String address, String body) {
        if (body == null) return null;
        String f = Tn.fold(body);
        Matcher b = BALANCE.matcher(f);
        Matcher c = CHANGE.matcher(body);
        String change = null;
        while (c.find()) {
            // Dấu +/- phải là giao dịch, không phải số điện thoại kiểu +84
            if (c.group(2).startsWith("84") && c.group(2).length() >= 10) continue;
            long v = money(c.group(2));
            if (v <= 0) continue;
            change = ("+".equals(c.group(1)) ? "Cộng " : "Trừ ") + spokenMoney(v);
            break;
        }
        String bal = null;
        while (b.find()) { // lấy số dư cuối cùng trong tin
            long v = money(b.group(2));
            if (v >= 0) bal = "số dư " + spokenMoney(v);
        }
        if (change == null && bal == null) return null;
        if (change == null && !isBankSender(address)) return null;
        StringBuilder sb = new StringBuilder();
        if (change != null) sb.append(change);
        if (bal != null) sb.append(sb.length() > 0 ? ", " : "").append(bal);
        // Nội dung chuyển khoản (ND: ...)
        Matcher nd = Pattern.compile("(?i)\\b(nd|noi dung|nội dung|nd gd|description)\\s*[:]\\s*([^\\n]{1,80})").matcher(body);
        if (nd.find()) sb.append(". Nội dung: ").append(nd.group(2).trim());
        return sb.toString();
    }

    // ----- Phân loại -----

    public static int category(String address, String body) {
        if (isBankSender(address)) return CAT_BANK;
        if (otp(body) != null && !Tn.isPhone(address)) return CAT_OTP;
        if (otp(body) != null && Tn.fold(body).contains("otp")) return CAT_OTP;
        if (isCarrierSender(address)) return CAT_CARRIER;
        if (Tn.isPhone(address)) {
            String f = Tn.fold(body == null ? "" : body);
            if (f.matches("(?s).*(khuyen mai|uu dai|giam gia|tu choi qc|tc gui|\\bqc\\b|soan .* gui|dang ky ngay).*")) return CAT_PROMO;
            return CAT_PERSONAL;
        }
        return CAT_PROMO; // tên thương hiệu khác: thường là quảng cáo, dịch vụ
    }

    // ----- Lừa đảo -----

    private static final Pattern LINK = Pattern.compile(
            "(?i)\\b((?:https?://|www\\.)[^\\s]+|(?:bit\\.ly|tinyurl\\.com|cutt\\.ly|rb\\.gy|t\\.ly|is\\.gd|s\\.id|tiny\\.cc|goo\\.gl)/[^\\s]*|[a-z0-9-]+\\.(?:com|net|vn|xyz|top|info|site|online|link|click|cc|io|me|shop|store|app|tk|ml|ga|cf|gq|live|vip|pro|club)(?:/[^\\s]*)?)");
    private static final String[] SHORT = {"bit.ly", "tinyurl", "cutt.ly", "shorturl", "rb.gy", "t.ly", "is.gd", "goo.gl", "s.id", "tiny.cc"};
    private static final Pattern RISK = Pattern.compile(
            "(tai khoan|khoa|bi khoa|xac minh|cap nhat|trung thuong|qua tang|nhan thuong|hoan tien|phat nguoi|dinh danh|vneid|"
                    + "chuyen tien|nop phat|het han|bao hiem|thue|dien luc|evn|cong an|toa an|vay|giai ngan|vietcombank|bidv|"
                    + "agribank|vietinbank|techcombank|mbbank|tpbank)");

    public static List<String> links(String body) {
        List<String> out = new ArrayList<>();
        if (body == null) return out;
        Matcher m = LINK.matcher(body);
        while (m.find()) {
            String l = m.group(1).replaceAll("[.,;)]+$", "");
            if (l.matches("(?i)\\d+(\\.\\d+)+")) continue; // số tiền như 1.000.000
            if (!out.contains(l)) out.add(l);
        }
        return out;
    }

    /** Lý do nghi lừa đảo, hoặc null. */
    public static String scam(String address, String body) {
        List<String> ls = links(body);
        if (ls.isEmpty()) return null;
        String f = Tn.fold(body);
        for (String l : ls) {
            String ll = l.toLowerCase(Locale.ROOT);
            for (String s : SHORT) if (ll.contains(s)) return "liên kết rút gọn, không rõ dẫn đến đâu";
        }
        boolean risky = RISK.matcher(f).find();
        if (Tn.isPhone(address) && risky) return "số lạ gửi liên kết kèm lời mời hoặc đe doạ";
        if (Tn.isPhone(address) && isBankSender(body.trim().split("\\s+")[0])) return "số cá nhân giả danh ngân hàng";
        if (!Tn.isPhone(address) && risky && (f.contains("khoa") || f.contains("xac minh") || f.contains("trung thuong"))) {
            return "tin có liên kết và yêu cầu xác minh tài khoản";
        }
        return null;
    }

    // ----- Số điện thoại trong tin -----

    private static final Pattern PHONE = Pattern.compile("(?<![\\d])((?:\\+84|0)(?:[\\s.]?\\d){8,10})(?![\\d])");

    public static List<String> phones(String body) {
        List<String> out = new ArrayList<>();
        if (body == null) return out;
        Matcher m = PHONE.matcher(body);
        while (m.find()) {
            String p = Tn.norm(m.group(1));
            if (p.length() >= 10 && p.length() <= 11 && !out.contains(p)) out.add(p);
        }
        return out;
    }

    /** Chia câu để đọc từng câu. */
    public static List<String> sentences(String body) {
        List<String> out = new ArrayList<>();
        if (body == null) return out;
        for (String s : body.split("(?<=[.!?…])\\s+|\\n+")) {
            s = s.trim();
            if (s.length() > 0) out.add(s);
        }
        return out;
    }

    /** Câu đọc cho một tin (dùng trong danh sách và thông báo): cảnh báo, mã OTP, số dư đặt lên trước. */
    public static String spoken(String address, String body) {
        String warn = scam(address, body);
        if (warn != null) return "Cảnh báo, tin có thể lừa đảo. " + body;
        String code = otp(body);
        String bank = bankSummary(address, body);
        if (code != null && bank != null) return "Mã " + digits(code) + ". " + bank;
        if (code != null) return "Mã " + digits(code) + ". " + body;
        if (bank != null) return bank;
        return body;
    }
}
