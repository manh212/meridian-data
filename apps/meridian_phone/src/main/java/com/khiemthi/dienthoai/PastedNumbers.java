package com.khiemthi.dienthoai;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Tự tách các số điện thoại hợp lệ từ đoạn văn bản hoặc tin nhắn dán vào bàn phím. */
final class PastedNumbers {
    private static final Pattern NUMBER = Pattern.compile(
            "(?<![\\p{L}0-9+*#])(?:(?:\\+84|0084)[ .-]?(?:2(?:[ .-]?[0-9]){9}|[13-9](?:[ .-]?[0-9]){8})"
                    + "|0[1-9][0-9]{1,2}[ .-][0-9]{3,4}[ .-][0-9]{3,4}|(?:\\+|00)[1-9][0-9]{7,14}"
                    + "|[0-9]{8,15})(?![0-9*#])");

    static final class Candidate {
        final String number, context;

        Candidate(String number, String context) {
            this.number = number;
            this.context = context;
        }
    }

    static List<Candidate> find(String text) {
        LinkedHashMap<String, Candidate> found = new LinkedHashMap<>();
        if (text == null || text.isEmpty()) return new ArrayList<>();
        String clipped = text.substring(0, Math.min(20_000, text.length()));
        for (String line : clipped.split("\\R")) {
            Matcher matcher = NUMBER.matcher(line);
            while (matcher.find()) {
                String number = PhoneNumbers.clean(matcher.group());
                String key = DialSuggestions.normalizeKey(number);
                if (key.isEmpty()) continue;
                String context = line.substring(
                        Math.max(0, matcher.start() - 32),
                        Math.min(line.length(), matcher.end() + 24)).trim();
                if (!found.containsKey(key)) {
                    found.put(key, new Candidate(number, context));
                }
                if (found.size() == 20) return new ArrayList<>(found.values());
            }
        }
        return new ArrayList<>(found.values());
    }

    private PastedNumbers() {}
}
