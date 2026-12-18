package com.audiobook.blind;

final class NewsMediaOwnership {
    private int request;
    private boolean current;
    private boolean focused;
    private boolean resume;

    int newRequest() {
        release();
        current = true;
        return request;
    }

    boolean isCurrent(int candidate) {
        return current && request == candidate;
    }

    boolean granted(int candidate) {
        if (!isCurrent(candidate)) return false;
        focused = true;
        boolean wasInterrupted = resume;
        resume = false;
        return wasInterrupted;
    }

    void interrupt(int candidate, boolean playing) {
        if (!isCurrent(candidate)) return;
        focused = false;
        resume |= playing;
    }

    void cancelResume() {
        resume = false;
    }

    void release() {
        request++;
        current = false;
        focused = false;
        resume = false;
    }

    boolean hasFocus() {
        return focused;
    }

    boolean acceptsTransport() {
        return current && focused;
    }
}

final class NewsAudioBuffer {
    private final java.util.Map<String, Double> costs = new java.util.HashMap<>();

    synchronized void record(String key, long elapsedMs, long audioMs) {
        if (elapsedMs < 20 || audioMs < 200) return;
        double ratio = Math.min(2.0, (double) elapsedMs / audioMs);
        Double previous = costs.get(key);
        costs.put(key, previous == null ? ratio : previous * 0.7 + ratio * 0.3);
    }

    synchronized int ahead(String key, float speed) {
        Double observed = costs.get(key);
        if (observed == null) return 4;
        double load = observed * speed;
        return load < 0.5 ? 3 : load < 0.85 ? 4 : 5;
    }

    static float baseRate(boolean ai, float selected, float online, boolean even, int chars, int durationMs) {
        if (ai) return selected;
        if (!even || chars < 40 || durationMs < 1500) return online;
        double cps = chars / (durationMs / 1000.0);
        return online * (float) Math.max(1.0, Math.min(1.3, 18.0 / cps));
    }

    static long duration(java.io.File file) {
        try (java.io.RandomAccessFile wav = new java.io.RandomAccessFile(file, "r")) {
            if (wav.readInt() != 0x52494646) return 0;
            wav.seek(8);
            if (wav.readInt() != 0x57415645) return 0;
            long bytesPerSecond = 0;
            while (wav.getFilePointer() + 8 <= wav.length()) {
                int chunk = wav.readInt();
                long size = Integer.reverseBytes(wav.readInt()) & 0xffffffffL;
                long start = wav.getFilePointer();
                if (size > wav.length() - start) return 0;
                if (chunk == 0x666d7420 && size >= 16) {
                    wav.seek(start + 8);
                    bytesPerSecond = Integer.reverseBytes(wav.readInt());
                }
                if (chunk == 0x64617461 && bytesPerSecond > 0) return size * 1000L / bytesPerSecond;
                wav.seek(start + size + (size & 1L));
            }
        } catch (java.io.IOException ignored) { }
        return 0;
    }

    static java.util.List<String> sentences(String text) {
        java.util.List<String> parts = new java.util.ArrayList<>();
        for (String sentence : text.trim().split("(?<=[.!?…;])\\s+|[\\r\\n]+")) {
            split(sentence, 140, parts);
        }
        return parts;
    }

    static void split(String sentence, int limit, java.util.List<String> parts) {
        int start = 0;
        while (start < sentence.length()) {
            while (start < sentence.length() && Character.isWhitespace(sentence.charAt(start))) start++;
            int end = Math.min(start + limit, sentence.length());
            if (end < sentence.length()) {
                int word = -1;
                for (int i = end; i > start; i--) {
                    if (!Character.isWhitespace(sentence.charAt(i))) continue;
                    if (word < 0) word = i;
                    if (i - start >= limit / 2 && ",:–—".indexOf(sentence.charAt(i - 1)) >= 0) {
                        word = i;
                        break;
                    }
                }
                if (word > start) end = word;
                else if (Character.isLowSurrogate(sentence.charAt(end))) end--;
            }
            String piece = sentence.substring(start, end).trim();
            if (!piece.isEmpty()) parts.add(piece);
            start = end;
        }
    }
}
