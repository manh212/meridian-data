package com.loibaihat;

import java.util.ArrayList;
import java.util.List;

/** A review-only projection over lyrics. Source line and character offsets never change. */
final class LyricsViewMode {
    enum Mode {
        SENTENCE("Theo câu"), WORD("Theo từ"), WORD_COUNT("Theo số từ");

        final String label;

        Mode(String label) { this.label = label; }

        static Mode fromPreference(String value) {
            if (value != null) for (Mode mode : values()) if (mode.name().equals(value)) return mode;
            return SENTENCE;
        }
    }

    static final class Cue {
        final int line, offset;
        final String text;

        Cue(int line, int offset, String text) {
            this.line = line;
            this.offset = offset;
            this.text = text;
        }

        long id() { return ((long) line << 32) | (offset & 0xffffffffL); }
    }

    /** Zero means invalid. Large positive counts saturate above any possible song length. */
    static int parseCount(String value) {
        if (value == null) return 0;
        String s = value.trim();
        int result = 0;
        for (int i = 0; i < s.length();) {
            int c = s.codePointAt(i);
            int digit = Character.digit(c, 10);
            if (digit < 0) return 0;
            if (result > (Integer.MAX_VALUE - digit) / 10) result = Integer.MAX_VALUE;
            else result = result * 10 + digit;
            i += Character.charCount(c);
        }
        return result;
    }

    private static boolean space(char c) {
        return Character.isWhitespace(c) || Character.isSpaceChar(c);
    }

    static List<Cue> build(List<String> lines, Mode mode, int count) {
        List<Cue> cues = new ArrayList<>();
        if (mode == Mode.SENTENCE) {
            for (int i = 0; i < lines.size(); i++) cues.add(new Cue(i, 0, lines.get(i)));
            return cues;
        }
        int size = mode == Mode.WORD ? 1 : Math.max(1, count);
        StringBuilder text = new StringBuilder();
        int used = 0, startLine = 0, startOffset = 0;
        for (int line = 0; line < lines.size(); line++) {
            String source = lines.get(line);
            for (int at = 0; at < source.length();) {
                if (space(source.charAt(at))) {
                    at++;
                    continue;
                }
                int start = at++;
                while (at < source.length() && !space(source.charAt(at))) at++;
                if (used == 0) {
                    startLine = line;
                    startOffset = start;
                } else {
                    text.append(' ');
                }
                text.append(source, start, at);
                if (++used == size) {
                    cues.add(new Cue(startLine, startOffset, text.toString()));
                    used = 0;
                    text.setLength(0);
                }
            }
        }
        if (used != 0) cues.add(new Cue(startLine, startOffset, text.toString()));
        return cues;
    }

    /** Locate the current chunk by source location, even after changing review granularity. */
    static int containing(List<Cue> cues, int line, int offset) {
        if (cues.isEmpty()) return -1;
        int lo = 0, hi = cues.size() - 1, result = 0;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            Cue cue = cues.get(mid);
            if (cue.line < line || (cue.line == line && cue.offset <= offset)) {
                result = mid;
                lo = mid + 1;
            } else {
                hi = mid - 1;
            }
        }
        return result;
    }
}
