package com.khiemthi.dienthoai;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Gợi ý số điện thoại khi bấm bàn phím ngay từ chữ số đầu tiên (khớp đầu số, dãy số con và tên kiểu T9). */
final class DialSuggestions {

    static final class Entry {
        final String number, national, international, name, nameT9;
        final MainActivity.Contact contact;
        final MainActivity.CallEntry callEntry;
        long recent;

        Entry(String number, String key, String name, MainActivity.Contact contact, MainActivity.CallEntry callEntry, long recent) {
            this.number = number;
            this.national = key.replace("+", "");
            this.international = key.matches("0[1-9][0-9]{8,9}") ? "84" + key.substring(1)
                    : key.startsWith("+") ? national : "";
            this.name = name == null ? "" : name;
            this.nameT9 = encode(this.name);
            this.contact = contact;
            this.callEntry = callEntry;
            this.recent = recent;
        }

        String displayLabel() {
            String pretty = PhoneNumbers.pretty(number);
            return name.isEmpty() ? pretty : name + " · " + pretty;
        }
    }

    private final Map<String, Entry> entries = new LinkedHashMap<>();
    private final Set<String> savedKeys = new HashSet<>();

    void clear() {
        entries.clear();
        savedKeys.clear();
    }

    void addContact(MainActivity.Contact card) {
        if (card == null) return;
        for (String number : card.numbers) {
            String key = normalizeKey(number);
            if (key.isEmpty()) continue;
            savedKeys.add(PhoneNumbers.key(number));
            if (!entries.containsKey(key)) {
                entries.put(key, new Entry(number, key, card.name, card, null, 0L));
            }
        }
    }

    void addCall(MainActivity.CallEntry call) {
        if (call == null || call.number == null || call.number.isEmpty()) return;
        String key = normalizeKey(call.number);
        if (key.isEmpty()) return;
        Entry existing = entries.get(key);
        if (existing == null) {
            String label = !call.name.isEmpty() ? call.name : call.note;
            existing = new Entry(call.number, key, label, null, call, call.date);
            entries.put(key, existing);
        } else if (call.date > existing.recent) {
            existing.recent = call.date;
        }
    }

    boolean isSaved(String number) {
        return savedKeys.contains(PhoneNumbers.key(number));
    }

    static String normalizeKey(String raw) {
        if (raw == null) return "";
        String cleaned = PhoneNumbers.clean(raw);
        if (cleaned.isEmpty()) return "";
        if (cleaned.startsWith("+84") && cleaned.length() >= 11) return "0" + cleaned.substring(3);
        if (cleaned.startsWith("0084") && cleaned.length() >= 12) return "0" + cleaned.substring(4);
        if (cleaned.startsWith("00") && cleaned.length() > 4) return "+" + cleaned.substring(2);
        return cleaned;
    }

    static String encode(String name) {
        if (name == null || name.isEmpty()) return "";
        String letters = "22233344455566677778889999";
        StringBuilder result = new StringBuilder();
        for (char c : MainActivity.fold(name).toCharArray()) {
            if (c >= 'a' && c <= 'z') {
                result.append(letters.charAt(c - 'a'));
            } else if (result.length() > 0 && result.charAt(result.length() - 1) != ' ') {
                result.append(' ');
            }
        }
        return result.toString().trim();
    }

    private static int rank(Entry entry, String entered, String query) {
        boolean international = entered.startsWith("+") || entered.startsWith("00");
        if (international) {
            if (entry.international.equals(query)) return 0;
            return entry.international.startsWith(query) ? 1 : 4;
        }
        if (entry.national.equals(query) || entry.international.equals(query)) return 0;
        if (entry.national.startsWith(query) || entry.international.startsWith(query)) return 1;
        if (entry.national.contains(query) || entry.international.contains(query)) return 2;
        if (query.length() >= 2 && !entry.nameT9.isEmpty() && matchesT9(entry.nameT9, query)) return 3;
        return 4;
    }

    private static boolean matchesT9(String encoded, String query) {
        return (" " + encoded).contains(" " + query) || encoded.replace(" ", "").startsWith(query);
    }

    List<Entry> find(String entered, int limit) {
        List<Entry> result = new ArrayList<>();
        if (entered == null || !entered.matches("\\+?[0-9]{1,15}") || limit <= 0) return result;
        String query = entered.startsWith("00") ? entered.substring(2) : entered.replace("+", "");
        if (query.isEmpty()) return result;
        final Map<Entry, Integer> ranks = new LinkedHashMap<>();
        for (Entry entry : entries.values()) {
            int r = rank(entry, entered, query);
            if (r < 4) {
                ranks.put(entry, r);
                result.add(entry);
            }
        }
        result.sort(Comparator.comparingInt((Entry e) -> ranks.get(e))
                .thenComparing(e -> e.contact == null)
                .thenComparing(Comparator.comparingLong((Entry e) -> e.recent).reversed()));
        return result.size() <= limit ? result : new ArrayList<>(result.subList(0, limit));
    }
}
