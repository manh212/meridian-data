package com.Braille;

import android.text.TextUtils;
import android.view.inputmethod.ExtractedText;
import android.view.inputmethod.ExtractedTextRequest;
import android.view.inputmethod.InputConnection;
import java.text.Normalizer;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class TextGestureEdits {
    private static final String[] LABELS = {
        "Xóa từ con trỏ về đầu văn bản", "Xóa từ con trỏ về cuối văn bản",
        "Xóa từ chứa emoji", "Xóa từ lặp liên tiếp", "Dọn khoảng trắng thừa",
        "Xóa từ con trỏ về đầu dòng", "Xóa từ con trỏ về cuối dòng"
    };
    private static final Pattern TOKENS = Pattern.compile("[^\\s\\p{Z}]+");
    private static final Pattern WORDS = Pattern.compile("[\\p{L}\\p{M}\\p{N}]+");
    private static final Pattern EMOJI = Pattern.compile(
        "[\\x{1F300}-\\x{1FAFF}\\x{1F1E6}-\\x{1F1FF}\\x{1F004}\\x{1F0CF}\\u231A-\\u231B\\u23E9-\\u23EC\\u23F0\\u23F3\\u2614-\\u2615\\u2648-\\u2653\\u267F\\u2693\\u26A1\\u26AA-\\u26AB\\u26BD-\\u26BE\\u26C4-\\u26C5\\u26CE\\u26D4\\u26EA\\u26F2-\\u26F3\\u26F5\\u26FA\\u26FD\\u2705\\u270A-\\u270B\\u2728\\u274C\\u274E\\u2753-\\u2755\\u2757\\u2795-\\u2797\\u27B0\\u27BF]"
        + "|[0-9#*]\\uFE0F?\\u20E3|[\\u00A9\\u00AE\\u2122\\u2190-\\u2BFF]\\uFE0F");
    private static final Pattern HORIZONTAL = Pattern.compile("[\\p{Zs}\\t]+");
    private static final Pattern REPEATED = Pattern.compile("[\\p{Zs}\\t]{2,}");
    private static final Pattern TRAILING = Pattern.compile("[\\p{Zs}\\t]+(?=\\r?$)", Pattern.MULTILINE);

    static void addNames(Map<String, String> names) {
        for (int i = 0; i < LABELS.length; i++) names.put("EDIT_TEXT_" + i, LABELS[i]);
    }

    static int command(String name) {
        if (name == null || !name.startsWith("EDIT_TEXT_") || name.length() != 11) return -1;
        int index = name.charAt(10) - '0';
        return index >= 0 && index < LABELS.length ? index : -1;
    }

    static final class Change {
        final StringBuilder text = new StringBuilder();
        int copied;
        int cursor;

        Change(int cursor) {
            this.cursor = cursor;
        }

        void replace(String original, int start, int end, String replacement) {
            text.append(original.substring(copied, start)).append(replacement);
            copied = end;
        }
    }

    static int edit(StringBuilder buffer, int cursor, int action) {
        String original = buffer.toString();
        int position = Math.max(0, Math.min(cursor, original.length()));
        if (position > 0 && position < original.length() &&
                Character.isHighSurrogate(original.charAt(position - 1)) &&
                Character.isLowSurrogate(original.charAt(position))) position--;
        Change change = new Change(position);
        switch (action) {
            case 0: remove(change, original, position, 0, position); break;
            case 1: remove(change, original, position, position, original.length()); break;
            case 2: removeEmoji(change, original, position); break;
            case 3: removeRepeated(change, original, position); break;
            case 4:
                cleanSpaces(change, original, position);
                break;
            case 5: remove(change, original, position,
                    original.lastIndexOf('\n', position - 1) + 1, position); break;
            case 6:
                int end = original.indexOf('\n', position);
                if (end > position && original.charAt(end - 1) == '\r') end--;
                remove(change, original, position, position, end < 0 ? original.length() : end);
                break;
            default: return cursor;
        }
        change.text.append(original.substring(change.copied));
        if (!original.contentEquals(change.text)) {
            buffer.replace(0, buffer.length(), change.text.toString());
        }
        return change.cursor;
    }

    private static void replace(Change c, String text, int cursor, int start, int end, String value) {
        if (start >= end) return;
        if (cursor >= end) c.cursor += value.length() - (end - start);
        else if (cursor > start) c.cursor += start - cursor;
        c.replace(text, start, end, value);
    }

    private static void remove(Change c, String text, int cursor, int start, int end) {
        replace(c, text, cursor, start, end, "");
    }

    private static void removeEmoji(Change c, String text, int cursor) {
        Matcher tokens = TOKENS.matcher(text);
        while (tokens.find()) {
            if (!EMOJI.matcher(tokens.group()).find()) continue;
            int start = tokens.start();
            int end = tokens.end();
            while (end < text.length() && horizontal(text.charAt(end))) end++;
            if (end == tokens.end()) {
                while (start > c.copied && horizontal(text.charAt(start - 1))) start--;
            }
            remove(c, text, cursor, start, end);
        }
    }

    private static boolean horizontal(char ch) {
        return ch == '\t' || Character.getType(ch) == Character.SPACE_SEPARATOR;
    }

    private static void removeRepeated(Change c, String text, int cursor) {
        Matcher words = WORDS.matcher(text);
        String previous = null;
        int previousEnd = 0;
        while (words.find()) {
            String word = Normalizer.normalize(words.group(), Normalizer.Form.NFC)
                .toLowerCase(Locale.ROOT);
            if (word.equals(previous) &&
                    HORIZONTAL.matcher(text.substring(previousEnd, words.start())).matches()) {
                remove(c, text, cursor, previousEnd, words.end());
            }
            previous = word;
            previousEnd = words.end();
        }
    }

    private static void cleanSpaces(Change c, String text, int cursor) {
        Matcher trailing = TRAILING.matcher(text);
        Matcher repeated = REPEATED.matcher(text);
        boolean hasTrailing = trailing.find();
        while (repeated.find()) {
            while (hasTrailing && trailing.end() <= repeated.start()) {
                remove(c, text, cursor, trailing.start(), trailing.end());
                hasTrailing = trailing.find();
            }
            boolean atEnd = hasTrailing && trailing.start() == repeated.start();
            replace(c, text, cursor, repeated.start(), repeated.end(), atEnd ? "" : " ");
            if (atEnd) hasTrailing = trailing.find();
        }
        while (hasTrailing) {
            remove(c, text, cursor, trailing.start(), trailing.end());
            hasTrailing = trailing.find();
        }
    }

    static String status(int action, boolean changed) {
        return changed ? "Đã thực hiện. " + LABELS[action] : "Không có nội dung cần thay đổi.";
    }

    static String apply(InputConnection connection, int action) {
        if (connection == null) return "Hãy mở một ô nhập văn bản.";
        try {
            ExtractedTextRequest request = new ExtractedTextRequest();
            request.hintMaxChars = 0;
            request.hintMaxLines = 0;
            ExtractedText extracted = connection.getExtractedText(request, 0);
            if (extracted == null || extracted.text == null || extracted.startOffset != 0
                    || extracted.partialStartOffset >= 0 || extracted.selectionEnd < 0
                    || extracted.selectionEnd > extracted.text.length()) {
                return "Ô nhập không cung cấp toàn bộ văn bản để chỉnh sửa.";
            }
            String before = extracted.text.toString();
            StringBuilder buffer = new StringBuilder(before);
            int cursor = edit(buffer, extracted.selectionEnd, action);
            if (before.contentEquals(buffer)) return status(action, false);
            if (!TextUtils.equals(before, currentText(connection, request))) {
                return "Văn bản vừa thay đổi. Hãy gọi lại lệnh.";
            }
            int start = 0;
            int common = Math.min(before.length(), buffer.length());
            while (start < common && before.charAt(start) == buffer.charAt(start)) start++;
            if (start > 0 && start < before.length() && Character.isLowSurrogate(before.charAt(start))) start--;
            int oldEnd = before.length(), newEnd = buffer.length();
            while (oldEnd > start && newEnd > start &&
                    before.charAt(oldEnd - 1) == buffer.charAt(newEnd - 1)) {
                oldEnd--;
                newEnd--;
            }
            if (oldEnd < before.length() && Character.isLowSurrogate(before.charAt(oldEnd))
                    && newEnd < buffer.length()) {
                oldEnd++;
                newEnd++;
            }
            connection.beginBatchEdit();
            try {
                if (!connection.setSelection(start, oldEnd)) return "Ô nhập từ chối chọn phần cần sửa.";
                if (!connection.commitText(buffer.substring(start, newEnd), 1)) {
                    connection.setSelection(extracted.selectionStart, extracted.selectionEnd);
                    return "Ô nhập từ chối chỉnh sửa.";
                }
                connection.setSelection(cursor, cursor);
                return status(action, true);
            } finally {
                connection.endBatchEdit();
            }
        } catch (RuntimeException error) {
            return "Không hoàn tất chỉnh sửa trong ô nhập này.";
        }
    }

    private static CharSequence currentText(InputConnection connection, ExtractedTextRequest request) {
        ExtractedText current = connection.getExtractedText(request, 0);
        return current == null || current.startOffset != 0 || current.partialStartOffset >= 0
            ? null : current.text;
    }
}
