package com.khiemthi.dienthoai;

import android.provider.CallLog;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Gom nhóm nhật ký cuộc gọi theo từng người / từng số điện thoại (mỗi người chỉ hiện 1 dòng mới nhất,
 * đếm số cuộc gọi nhỡ chưa đọc) và lọc lịch sử cuộc gọi đầy đủ của một liên hệ hoặc số điện thoại.
 */
final class ContactCallHistory {
    private ContactCallHistory() {}

    /**
     * Gom toàn bộ danh sách cuộc gọi đã lọc sao cho mỗi người trong danh bạ (dù lưu 1 hay nhiều số)
     * hoặc mỗi số điện thoại chỉ xuất hiện đúng 1 dòng đại diện cho cuộc gọi mới nhất.
     */
    static List<MainActivity.CallEntry> groupByPerson(
            List<MainActivity.CallEntry> filtered,
            Map<String, MainActivity.Contact> contactByNumber,
            boolean newestFirst) {
        List<MainActivity.CallEntry> sorted = new ArrayList<>(filtered);
        sorted.sort(Comparator.comparingLong((MainActivity.CallEntry e) -> e.date).reversed());

        LinkedHashMap<String, MainActivity.CallEntry> byKey = new LinkedHashMap<>();
        for (MainActivity.CallEntry c : sorted) {
            String key = groupKey(c, contactByNumber);
            MainActivity.CallEntry group = byKey.get(key);
            if (group == null) {
                group = copyAsGroup(c);
                byKey.put(key, group);
            } else {
                group.groupCount++;
                group.groupIds.add(c.id);
                group.groupEntries.add(c);
                if (group.type != c.type) group.groupSameType = false;
                if (isUnreadMissed(c)) group.unreadMissedCount++;
            }
        }

        List<MainActivity.CallEntry> result = new ArrayList<>(byKey.values());
        if (!newestFirst) {
            result.sort(Comparator.comparingLong((MainActivity.CallEntry e) -> e.date));
        }
        return result;
    }

    static boolean isUnreadMissed(MainActivity.CallEntry c) {
        return c != null && c.type == CallLog.Calls.MISSED_TYPE && !c.isRead;
    }

    private static String groupKey(MainActivity.CallEntry c, Map<String, MainActivity.Contact> contactByNumber) {
        if (c == null) return "u:0";
        String phoneKey = PhoneNumbers.key(c.number);
        if (contactByNumber != null && !phoneKey.isEmpty()) {
            MainActivity.Contact contact = contactByNumber.get(phoneKey);
            if (contact != null) return "c:" + contact.id;
        }
        String identity = CallLogRemoval.identity(c.number);
        if (!identity.isEmpty()) return "n:" + identity;
        return "u:" + c.id;
    }

    private static MainActivity.CallEntry copyAsGroup(MainActivity.CallEntry c) {
        MainActivity.CallEntry g = new MainActivity.CallEntry();
        g.id = c.id;
        g.number = c.number;
        g.name = c.name;
        g.note = c.note;
        g.type = c.type;
        g.date = c.date;
        g.duration = c.duration;
        g.isRead = c.isRead;
        g.unreadMissedCount = isUnreadMissed(c) ? 1 : 0;
        g.groupCount = 1;
        g.groupSameType = true;
        g.groupIds.add(c.id);
        g.groupEntries.add(c);
        return g;
    }

    static List<MainActivity.CallEntry> forContact(List<MainActivity.CallEntry> allCalls, MainActivity.Contact contact) {
        List<MainActivity.CallEntry> out = new ArrayList<>();
        if (allCalls == null || contact == null || contact.numbers == null || contact.numbers.isEmpty()) return out;
        Set<String> keys = new HashSet<>();
        for (String n : contact.numbers) {
            String k = PhoneNumbers.key(n);
            if (!k.isEmpty()) keys.add(k);
        }
        if (keys.isEmpty()) return out;
        for (MainActivity.CallEntry entry : allCalls) {
            if (entry == null || entry.number == null || entry.number.isEmpty()) continue;
            if (keys.contains(PhoneNumbers.key(entry.number))) {
                out.add(entry);
            }
        }
        out.sort(Comparator.comparingLong((MainActivity.CallEntry e) -> e.date).reversed());
        return out;
    }

    static List<MainActivity.CallEntry> forEntry(
            List<MainActivity.CallEntry> allCalls,
            MainActivity.CallEntry entry,
            Map<String, MainActivity.Contact> contactByNumber) {
        if (entry == null) return new ArrayList<>();
        String phoneKey = PhoneNumbers.key(entry.number);
        if (contactByNumber != null && !phoneKey.isEmpty()) {
            MainActivity.Contact contact = contactByNumber.get(phoneKey);
            if (contact != null) return forContact(allCalls, contact);
        }
        List<MainActivity.CallEntry> out = new ArrayList<>();
        if (allCalls == null) return out;
        String targetId = CallLogRemoval.identity(entry.number);
        if (targetId.isEmpty()) {
            out.add(entry);
            return out;
        }
        for (MainActivity.CallEntry c : allCalls) {
            if (c != null && targetId.equals(CallLogRemoval.identity(c.number))) {
                out.add(c);
            }
        }
        out.sort(Comparator.comparingLong((MainActivity.CallEntry e) -> e.date).reversed());
        return out;
    }

    static boolean hasMultipleNumbers(List<MainActivity.CallEntry> entries) {
        Set<String> keys = new HashSet<>();
        for (MainActivity.CallEntry e : entries) {
            if (e != null && e.number != null && !e.number.isEmpty()) {
                keys.add(PhoneNumbers.key(e.number));
                if (keys.size() > 1) return true;
            }
        }
        return false;
    }

    static String rowLabel(MainActivity.CallEntry entry, boolean showNumber) {
        StringBuilder sb = new StringBuilder();
        sb.append(MainActivity.typeName(entry.type));
        sb.append(", ").append(DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(new Date(entry.date)));
        if (entry.duration > 0) {
            sb.append(", ").append(PhoneNumbers.duration(entry.duration));
        }
        if (showNumber && entry.number != null && !entry.number.isEmpty()) {
            sb.append(", số ").append(PhoneNumbers.pretty(entry.number));
        }
        return sb.toString();
    }
}
