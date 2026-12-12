package com.ngocnhi.tinnhan;

import java.util.List;

final class SmsRecipients {
    static String cleanDialable(String a) {
        if (a == null) return "";
        String s = a.replaceAll("[\\u200E\\u200F\\u202A-\\u202E\\u2066-\\u2069\\uFEFF\\u00A0]", "").trim();
        return s.replaceAll("[\\s\\-().]", "");
    }

    static String norm(String a) {
        if (a == null) return "";
        String s = a.replaceAll("[\\u200E\\u200F\\u202A-\\u202E\\u2066-\\u2069\\uFEFF\\u00A0]", "").trim();
        boolean digits = s.replaceAll("[\\s\\-().+]", "").matches("\\d+");
        if (!digits) return s;
        s = s.replaceAll("[\\s\\-().]", "");
        if (s.startsWith("+84")) s = "0" + s.substring(3);
        else if (s.startsWith("84") && s.length() >= 11) s = "0" + s.substring(2);
        return s;
    }

    static int recipientIndex(List<String> numbers, String number) {
        String key = norm(number);
        for (int i = 0; i < numbers.size(); i++) {
            if (key.equals(norm(numbers.get(i)))) return i;
        }
        return -1;
    }

    static void addRecipient(List<String> numbers, String number) {
        String clean = cleanDialable(number);
        if (!clean.isEmpty() && recipientIndex(numbers, clean) < 0) numbers.add(clean);
    }
}
