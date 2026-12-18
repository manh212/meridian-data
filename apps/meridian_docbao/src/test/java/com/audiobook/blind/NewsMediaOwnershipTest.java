package com.audiobook.blind;

public final class NewsMediaOwnershipTest {
    public static void main(String[] args) throws Exception {
        NewsMediaOwnership owner = new NewsMediaOwnership();
        check(!owner.acceptsTransport(), "cold News must not receive global controls");
        int first = owner.newRequest();
        check(!owner.acceptsTransport(), "selecting content without a focus grant must not claim controls");
        check(!owner.granted(first) && owner.acceptsTransport(), "explicit focus grant claims without auto-start");
        owner.interrupt(first, true);
        owner.interrupt(first, false);
        check(!owner.acceptsTransport(), "temporarily interrupted News does not receive input");
        check(owner.granted(first), "repeated transient loss must not erase an actual resume request");
        owner.interrupt(first, true);
        owner.cancelResume();
        check(!owner.granted(first) && owner.acceptsTransport(), "explicit pause cancels automatic replay");
        owner.interrupt(first, false);
        check(!owner.granted(first), "paused News does not auto-resume on unrelated gain");
        owner.release();
        check(!owner.granted(first) && !owner.acceptsTransport(), "stale gain after stop, EOF or takeover");
        int later = owner.newRequest();
        check(!owner.granted(first) && !owner.acceptsTransport(), "old request must not affect the new story");
        check(!owner.granted(later) && owner.acceptsTransport(), "explicit selection may reclaim controls");
        java.io.File sample = java.io.File.createTempFile("news", ".wav");
        try {
            try (java.io.RandomAccessFile wav = new java.io.RandomAccessFile(sample, "rw")) {
                wav.writeBytes("RIFF");
                wav.writeInt(Integer.reverseBytes(96036));
                wav.writeBytes("WAVEfmt ");
                wav.writeInt(Integer.reverseBytes(16));
                wav.writeLong(0);
                wav.writeInt(Integer.reverseBytes(96000));
                wav.writeInt(0);
                wav.writeBytes("data");
                wav.writeInt(Integer.reverseBytes(96000));
                wav.setLength(96044);
            }
            check(NewsAudioBuffer.duration(sample) == 1000, "WAV playback time");
        } finally {
            sample.delete();
        }
        for (int chars : new int[]{8, 39, 40, 140}) {
            for (int ms : new int[]{500, 1500, 13000}) {
                check(NewsAudioBuffer.baseRate(true, 1f, 1.5f, true, chars, ms) == 1f, "AI at normal speed");
                check(NewsAudioBuffer.baseRate(true, 0.8f, 1f, true, chars, ms) * 1.25f == 1f, "play speed applied once");
                check(NewsAudioBuffer.baseRate(true, 1.2f, 1f, false, chars, ms) == 1.2f, "translated voice rate");
            }
        }
        check(NewsAudioBuffer.baseRate(false, 1f, 1f, true, 45, 6000) == 1.3f, "other voices unchanged");
        NewsAudioBuffer buffer = new NewsAudioBuffer();
        check(buffer.ahead("low", 1f) == 4, "unknown model");
        buffer.record("low", 350, 1000);
        buffer.record("high", 950, 1000);
        buffer.record("high", 2, 1000);
        check(buffer.ahead("low", 1f) == 3, "fast generation");
        check(buffer.ahead("low", 2f) == 4, "fast playback");
        check(buffer.ahead("high", 1f) == 5, "slow generation");
        check(buffer.ahead("low", 3f) == 5, "bounded prefetch");
        check(NewsAudioBuffer.sentences("Một. Hai! Ba?").size() == 3, "short sentences stay independent");
        String words = String.join(" ", java.util.Collections.nCopies(120, "tiếng"));
        java.util.List<String> parts = NewsAudioBuffer.sentences(words);
        for (String part : parts) check(part.length() <= 140, "strict length");
        check(words.equals(String.join(" ", parts)), "word boundaries");
        String longWord = String.join("", java.util.Collections.nCopies(139, "a")) + "🎵xyz";
        parts = NewsAudioBuffer.sentences(longWord);
        check(parts.get(0).length() == 139 && longWord.equals(String.join("", parts)), "surrogate pair");
        check(NewsAudioBuffer.sentences("  ").isEmpty(), "ignore empty text");
        System.out.println("News media ownership and adaptive speech checks passed");
    }

    private static void check(boolean pass, String error) {
        if (!pass) throw new AssertionError(error);
    }
}
