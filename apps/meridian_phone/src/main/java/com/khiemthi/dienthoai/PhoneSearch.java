package com.khiemthi.dienthoai;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

final class PhoneSearch {
    private static final Pattern ACCENTS = Pattern.compile("\\p{M}+");
    private static final Pattern SPACE = Pattern.compile("\\s+");
    private static final Pattern LETTER = Pattern.compile("\\p{L}");
    private static final Pattern DIALABLE = Pattern.compile("\\+?[0-9][0-9 ().-]*");

    private final String query;
    private final String digits;
    private final String local;

    PhoneSearch(String input) {
        query = nameKey(input);
        digits = LETTER.matcher(input).find() ? "" : PhoneNumbers.clean(input).replace("+", "");
        local = digits.isEmpty() ? "" : numberKey(input);
    }

    static String fold(String value) {
        String n = ACCENTS.matcher(Normalizer.normalize(value == null ? "" : value, Normalizer.Form.NFD))
                .replaceAll("");
        return n.replace('đ', 'd').replace('Đ', 'D').toLowerCase(Locale.ROOT);
    }

    static String nameKey(String value) {
        return SPACE.matcher(fold(value).trim()).replaceAll(" ");
    }

    static String numberKey(String raw) {
        if (raw == null || raw.trim().startsWith("-")) return "";
        String n = PhoneNumbers.clean(raw);
        if (n.startsWith("+84") || n.startsWith("0084") || n.startsWith("84")) {
            String tail = n.substring(n.startsWith("+") ? 3 : n.startsWith("00") ? 4 : 2);
            if (tail.length() == 10 && tail.startsWith("2")) return "0" + tail;
        }
        return PhoneNumbers.national(n);
    }

    boolean isEmpty() { return query.isEmpty(); }

    boolean name(String key) { return key.contains(query); }

    static final class Number {
        final String value;
        final String clean;
        final String local;
        final String identity;

        Number(String value) {
            this.value = value;
            clean = PhoneNumbers.clean(value);
            local = numberKey(value);
            identity = value != null && DIALABLE.matcher(value.trim()).matches()
                    ? local.startsWith("00") ? "+" + local.substring(2) : local
                    : "";
        }
    }

    boolean number(Number n) {
        return !digits.isEmpty() && !n.local.isEmpty()
                && (n.clean.contains(digits) || n.local.contains(digits)
                        || (local.length() > 1 && !local.equals(digits) && n.local.startsWith(local)));
    }

    static final class Contact<T> {
        final T value;
        final String name;
        final List<Number> numbers = new ArrayList<>();

        Contact(T value, String name, List<String> numbers) {
            this.value = value;
            this.name = nameKey(name);
            for (String n : numbers) this.numbers.add(new Number(n));
        }
    }

    boolean contact(Contact<?> entry) {
        if (name(entry.name)) return true;
        for (Number n : entry.numbers) if (number(n)) return true;
        return false;
    }

    List<String> extraNumbers(Contact<?> entry, Set<String> visibleHistoryNumbers) {
        List<String> unmatched = Collections.emptyList();
        if (isEmpty()) return unmatched;
        boolean nameMatches = name(entry.name);
        for (Number n : entry.numbers) {
            if ((nameMatches || number(n)) && !visibleHistoryNumbers.contains(n.identity)) {
                if (unmatched.isEmpty()) unmatched = new ArrayList<>();
                unmatched.add(n.value);
            }
        }
        return unmatched;
    }
}
