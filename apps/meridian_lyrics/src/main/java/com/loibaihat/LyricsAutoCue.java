package com.loibaihat;

/** Scheduling decisions shared by visible and locked-screen manual/automatic sessions. */
final class LyricsAutoCue {
    static final int WAIT = -1;
    static final int END = -2;

    static long deadlineAfter(long elapsedNow, long intervalMs) {
        if (intervalMs <= 0L || elapsedNow >= Long.MAX_VALUE - intervalMs) return Long.MAX_VALUE;
        return elapsedNow + intervalMs;
    }

    static int nextTimerLine(int line, int lineCount, boolean includeCurrent, long elapsedNow, long deadline) {
        if (elapsedNow < deadline) return WAIT;
        if (line < 0 || line >= lineCount) return END;
        if (includeCurrent) return line;
        return line >= lineCount - 1 ? END : line + 1;
    }

    static final class Track {
        // Independent from the review cursor: a manual step may intentionally leave this line.
        private int lastLine = WAIT;

        void reset() { lastLine = WAIT; }

        int nextIfDue(long[] times, String expectedPath, String reportedPath, boolean playing,
                long positionMs, long offsetMs) {
            if (times == null || times.length == 0 || expectedPath == null || expectedPath.isEmpty()
                    || !expectedPath.equals(reportedPath) || !playing || positionMs < 0L) {
                return WAIT;
            }
            long adjusted = offsetMs < 0L && positionMs > Long.MAX_VALUE + offsetMs
                ? Long.MAX_VALUE : positionMs - offsetMs;
            int lo = 0, hi = times.length - 1, line = WAIT;
            while (lo <= hi) {
                int mid = (lo + hi) >>> 1;
                if (times[mid] <= adjusted) {
                    line = mid;
                    lo = mid + 1;
                } else {
                    hi = mid - 1;
                }
            }
            if (line == lastLine) return WAIT;
            lastLine = line;
            return line;
        }
    }
}
