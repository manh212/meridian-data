package com.Braille;

import android.view.KeyEvent;
import android.view.inputmethod.ExtractedText;
import android.view.inputmethod.ExtractedTextRequest;
import android.view.inputmethod.InputConnection;

final class EditorReading {
    static String word(String text, int cursor) {
        int start = Math.max(0, Math.min(cursor, text.length()));
        if (start == text.length() || (start > 0 && Character.isWhitespace(text.charAt(start)))) {
            while (start > 0 && Character.isWhitespace(text.charAt(start - 1))) start--;
            if (start > 0) start--;
        }
        if (start >= text.length() || Character.isWhitespace(text.charAt(start))) return "";
        int end = start + 1;
        while (start > 0 && !Character.isWhitespace(text.charAt(start - 1))) start--;
        while (end < text.length() && !Character.isWhitespace(text.charAt(end))) end++;
        return text.substring(start, end);
    }

    static String line(String text, int cursor) {
        int position = Math.max(0, Math.min(cursor, text.length()));
        int start = text.lastIndexOf('\n', position - 1) + 1;
        int end = text.indexOf('\n', position);
        return text.substring(start, end < 0 ? text.length() : end);
    }

    static String moveDocument(InputConnection connection, boolean end) {
        try {
            ExtractedText extracted = connection.getExtractedText(new ExtractedTextRequest(), 0);
            if (extracted != null && extracted.text != null && extracted.startOffset == 0) {
                int target = end ? extracted.text.length() : 0;
                if (connection.setSelection(target, target)) return end ? "Cuối văn bản" : "Đầu văn bản";
            }
        } catch (RuntimeException ignored) {
            // Some editors only support navigation through key events.
        }
        try {
            int key = end ? KeyEvent.KEYCODE_MOVE_END : KeyEvent.KEYCODE_MOVE_HOME;
            long time = android.os.SystemClock.uptimeMillis();
            boolean down = connection.sendKeyEvent(new KeyEvent(time, time, KeyEvent.ACTION_DOWN,
                key, 0, KeyEvent.META_CTRL_ON));
            boolean up = connection.sendKeyEvent(new KeyEvent(time, time, KeyEvent.ACTION_UP,
                key, 0, KeyEvent.META_CTRL_ON));
            if (down && up) return end ? "Đã gửi lệnh về cuối văn bản" : "Đã gửi lệnh về đầu văn bản";
        } catch (RuntimeException ignored) {
            // Report that navigation is unavailable.
        }
        return "Ứng dụng này không hỗ trợ di chuyển đến đầu hoặc cuối văn bản.";
    }
}
