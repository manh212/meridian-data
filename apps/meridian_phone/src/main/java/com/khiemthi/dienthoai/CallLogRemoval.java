package com.khiemthi.dienthoai;

import android.content.ContentResolver;
import android.database.Cursor;
import android.provider.CallLog.Calls;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/** Deletes only an enumerated, confirmed snapshot. No number or unqualified table deletes. */
final class CallLogRemoval {
    private CallLogRemoval() {}

    private static final Pattern NUMERIC = Pattern.compile("\\+?[0-9][0-9 ().-]*");

    // PhoneNumbers.key is a loose caller lookup. Never use a suffix for destructive actions.
    static String identity(String raw) {
        if (raw == null || !NUMERIC.matcher(raw.trim()).matches()) return "";
        String n = PhoneNumbers.clean(raw);
        if (n.startsWith("+84") || n.startsWith("0084") || n.startsWith("84")) {
            String local = n.substring(n.startsWith("+") ? 3 : n.startsWith("00") ? 4 : 2);
            if ((local.length() == 9 && !local.startsWith("0"))
                    || (local.length() == 10 && local.startsWith("2"))) return "0" + local;
        }
        return n;
    }

    static long readId(Cursor cursor) {
        if (cursor.isNull(0)) throw new IllegalArgumentException();
        long id = Long.parseLong(cursor.getString(0));
        if (id <= 0) throw new IllegalArgumentException();
        return id;
    }

    // Invoked only by the explicit whole-log option, never as a fallback for a subset.
    static Set<Long> snapshotAll(ContentResolver resolver) {
        Set<Long> ids = new LinkedHashSet<>();
        try (Cursor cursor = resolver.query(Calls.CONTENT_URI, new String[]{Calls._ID}, null, null, null)) {
            if (cursor == null) return null;
            while (cursor.moveToNext()) {
                if (Thread.currentThread().isInterrupted()) return null;
                ids.add(readId(cursor));
            }
            return ids;
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    static final class Result {
        final int requested;
        int verified, remaining, zero, failed, denied, unsupported;
        boolean checked;
        Result(int n) { requested = n; }
        boolean complete() { return checked && requested > 0 && verified == requested; }

        String message() {
            if (complete()) return requested == 1 ? "Đã xóa cuộc gọi" : "Đã xóa " + verified + " cuộc gọi";
            String text;
            if (!checked) text = "Chưa xác minh được kết quả xóa. Hãy làm mới nhật ký.";
            else {
                text = verified == 0 ? "Không xác nhận được cuộc gọi nào đã xóa."
                        : "Đã xóa " + verified + " trong " + requested + " cuộc gọi.";
                text += " Còn " + remaining + " trong nhật ký.";
            }
            if (denied > 0) text += " Hệ thống từ chối " + denied + " yêu cầu.";
            if (unsupported > 0) text += " Hệ thống không hỗ trợ " + unsupported + " yêu cầu.";
            if (failed > 0) text += " Có " + failed + " yêu cầu gặp lỗi.";
            if (zero > 0) text += " Có " + zero + " yêu cầu không thay đổi dữ liệu.";
            return text;
        }
    }

    static Result remove(ContentResolver resolver, Collection<Long> confirmed) {
        List<Long> ids = new ArrayList<>(new LinkedHashSet<>(confirmed));
        Result result = new Result(ids.size());
        if (ids.isEmpty()) return result;
        for (Long id : ids) if (id == null || id <= 0) return result;
        Set<Long> acknowledged = new HashSet<>();
        for (long id : ids) {
            if (Thread.currentThread().isInterrupted()) return result;
            try {
                int count = resolver.delete(Calls.CONTENT_URI, Calls._ID + "=?", new String[]{Long.toString(id)});
                if (count == 1) acknowledged.add(id);
                else if (count == 0) result.zero++;
                else { result.failed++; break; } // unexpected provider response: stop writing
            } catch (SecurityException refused) {
                result.denied++;
                break;
            } catch (UnsupportedOperationException unsupported) {
                result.unsupported++;
                break;
            } catch (RuntimeException failure) {
                result.failed++;
            }
        }

        // Check exactly the original IDs, not the first 3,000 rows of an updated screen.
        // A missing row alone does not imply that this app deleted it.
        Set<Long> remaining = new HashSet<>();
        try {
            for (int i = 0; i < ids.size(); i += 100) {
                if (Thread.currentThread().isInterrupted()) return result;
                String[] args = new String[Math.min(100, ids.size() - i)];
                StringBuilder where = new StringBuilder(Calls._ID).append(" IN (");
                for (int j = 0; j < args.length; j++) {
                    if (j > 0) where.append(',');
                    where.append('?');
                    args[j] = Long.toString(ids.get(i+j));
                }
                try (Cursor cursor = resolver.query(Calls.CONTENT_URI, new String[]{Calls._ID},
                        where.append(')').toString(), args, null)) {
                    if (cursor == null) return result;
                    Set<Long> batch = new HashSet<>(ids.subList(i, i + args.length));
                    while (cursor.moveToNext()) {
                        long id = readId(cursor);
                        if (!batch.contains(id)) return result;
                        remaining.add(id);
                    }
                }
            }
        } catch (RuntimeException unavailable) { return result; }
        acknowledged.removeAll(remaining);
        result.verified = acknowledged.size();
        result.remaining = remaining.size();
        result.checked = true;
        return result;
    }
}
