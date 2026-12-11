package com.khiemthi.dienthoai;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Turns what the speech recogniser heard into a phone number: "không chín một hai, ba bốn năm…",
 * "0912 345 678", "chín mươi", "hai mươi lăm", "cộng tám tư…" all become digits.
 */
final class VoiceNumbers {
    private VoiceNumbers() {}

    /** Digits of a spoken number, or "" when fewer than 3 digits were heard (then it is probably a name). */
    static String parse(String heard) {
        String d = digits(heard);
        int count = d.replaceAll("[^0-9]", "").length();
        return count >= 3 ? d : "";
    }

    static String digits(String heard) {
        if (heard == null) return "";
        List<String> t = tokens(heard);
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < t.size(); i++) {
            String w = t.get(i), next = i + 1 < t.size() ? t.get(i + 1) : "";
            if (w.matches("[0-9*#]+")) { out.append(w); continue; }
            if (w.equals("+") || w.equals("cong")) { if (out.length() == 0) out.append('+'); continue; }
            if (w.equals("sao")) { out.append('*'); continue; }
            if (w.equals("thang")) { out.append('#'); continue; }
            String digit = digit(w);
            if (digit != null) { out.append(digit); continue; }
            switch (w) {
                case "muoi":                       // "mười": 10, or 1x when a unit follows
                    if (isTensWord(t, i)) out.append(unitFollows(next) ? "" : "0");
                    else out.append(unitFollows(next) ? "1" : "10");
                    break;
                case "chuc":
                    out.append(unitFollows(next) ? "" : "0");
                    break;
                case "tram":
                    if (next.equals("linh") || next.equals("le")) out.append('0');
                    else if (!unitFollows(next)) out.append("00");
                    break;
                default:
                    // other words (gọi, số, là, chấm…) are ignored
            }
        }
        return out.toString();
    }

    /** "mươi" (after a digit: tens) and "mười" (ten) are the same once accents are removed: tell them apart by the word before. */
    private static boolean isTensWord(List<String> t, int i) {
        if (i == 0) return false;
        String prev = t.get(i - 1);
        return digit(prev) != null || prev.matches("[0-9]");
    }

    private static boolean unitFollows(String next) { return digit(next) != null || next.matches("[0-9]"); }

    /** One spoken digit, accents removed: "một/mốt" 1, "bốn/tư" 4, "năm/lăm" 5. */
    private static String digit(String w) {
        switch (w) {
            case "khong": return "0";
            case "mot": return "1";
            case "hai": return "2";
            case "ba": return "3";
            case "bon": case "tu": return "4";
            case "nam": case "lam": return "5";
            case "sau": return "6";
            case "bay": return "7";
            case "tam": return "8";
            case "chin": return "9";
            default: return null;
        }
    }

    static List<String> tokens(String heard) {
        String s = Normalizer.normalize(heard.toLowerCase(Locale.ROOT), Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "").replace('đ', 'd');
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            boolean digit = c >= '0' && c <= '9' || c == '*' || c == '#';
            boolean letter = c >= 'a' && c <= 'z';
            if (c == '+') { flush(out, cur); out.add("+"); continue; }
            if (cur.length() > 0) {
                char last = cur.charAt(cur.length() - 1);
                boolean lastDigit = last >= '0' && last <= '9' || last == '*' || last == '#';
                if ((digit && !lastDigit) || (letter && lastDigit)) flush(out, cur);
            }
            if (digit || letter) cur.append(c);
            else flush(out, cur);
        }
        flush(out, cur);
        return out;
    }

    private static void flush(List<String> out, StringBuilder cur) {
        if (cur.length() > 0) { out.add(cur.toString()); cur.setLength(0); }
    }
}
