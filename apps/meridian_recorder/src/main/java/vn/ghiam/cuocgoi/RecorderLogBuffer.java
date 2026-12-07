package vn.ghiam.cuocgoi;

import java.util.ArrayDeque;

final class RecorderLogBuffer {
    private final int limit;
    private final ArrayDeque<String> lines = new ArrayDeque<>();
    private int length;

    RecorderLogBuffer(int limit) {
        if (limit < 128) throw new IllegalArgumentException("Log limit is too small");
        this.limit = limit;
    }

    synchronized String append(boolean enabled, long timestamp, String name, String detail) {
        if (!enabled) return null;
        String line = timestamp + " " + clean(name) + " " + clean(detail);
        if (line.length() >= limit) line = line.substring(0, limit - 1);
        while (length + line.length() + 1 > limit && !lines.isEmpty()) {
            length -= lines.removeFirst().length() + 1;
        }
        lines.addLast(line);
        length += line.length() + 1;
        return line;
    }

    synchronized String snapshot() {
        StringBuilder result = new StringBuilder(length);
        for (String line : lines) result.append(line).append('\n');
        return result.toString();
    }

    private static String clean(String value) {
        if (value == null) return "";
        String clean = value.replaceAll("[a-fA-F0-9-]{36}", "[id]")
                .replaceAll("(?:content|file)://[^\\s]+", "[uri]")
                .replaceAll("(?:/[^\\s/]+){2,}", "[path]")
                .replace('\r', ' ').replace('\n', ' ');
        return clean.length() > 1600 ? clean.substring(0, 1600) : clean;
    }
}
