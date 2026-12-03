package com.Braille;

/** Describes the text window immediately before and after the insertion caret. */
public final class CursorSpeech {
    private static final int WINDOW_CODE_POINTS = 24;

    private CursorSpeech() {}

    public static String describe(String text, int cursor) {
        if (text == null || text.isEmpty()) {
            return "Ô nhập trống.";
        }
        int length = text.length();
        int clamped = Math.min(Math.max(cursor, 0), length);
        int beforeCount = Math.min(text.codePointCount(0, clamped), WINDOW_CODE_POINTS);
        int start = text.offsetByCodePoints(clamped, -beforeCount);
        int afterCount = Math.min(text.codePointCount(clamped, length), WINDOW_CODE_POINTS);
        int end = text.offsetByCodePoints(clamped, afterCount);
        return text.substring(start, clamped) + ". Con trỏ. " + text.substring(clamped, end);
    }
}
