package com.ngocnhi.meridianmusic;

import java.io.IOException;

/** Separate transport errors from decoder failures. No UI or service dependency. */
final class MmPlaybackGuard {
    private MmPlaybackGuard() {}

    static int smallIcon(int applicationIcon) {
        return applicationIcon != 0 ? applicationIcon : android.R.drawable.ic_media_play;
    }

    interface Resolver {
        String resolve(String onlineUri) throws IOException;
    }

    static final class SourceUnavailable extends IOException {
        SourceUnavailable(Throwable cause) { super(cause); }
    }

    static String source(String path, boolean online, Resolver resolver) throws SourceUnavailable {
        if (!online) return path;
        try {
            String source = resolver.resolve(path);
            if (source == null || source.trim().isEmpty()) throw new IOException("Empty audio source");
            return source;
        } catch (IOException | SecurityException | IllegalArgumentException | LinkageError e) {
            throw new SourceUnavailable(e);
        }
    }
}
