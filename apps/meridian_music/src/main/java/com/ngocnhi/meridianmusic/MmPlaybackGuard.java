package com.ngocnhi.meridianmusic;

import java.io.IOException;

/** Separate transport errors from decoder failures. No UI or service dependency. */
final class MmPlaybackGuard {
    private MmPlaybackGuard() {}

    static boolean ownsMediaSession(String selectedTrack) {
        return selectedTrack != null && !selectedTrack.isEmpty();
    }

    static long validResumePosition(long saved, long duration) {
        return duration > 15_000L && saved > 0L && saved < duration - 15_000L ? saved : 0L;
    }

    static int smallIcon(int applicationIcon) {
        return applicationIcon != 0 ? applicationIcon : android.R.drawable.ic_media_play;
    }

    static boolean remote(String path) {
        if (path == null || !(path.regionMatches(true, 0, "https://", 0, 8)
                || path.regionMatches(true, 0, "http://", 0, 7))) return false;
        try {
            java.net.URL url = new java.net.URL(path);
            return !url.getHost().isEmpty();
        } catch (java.net.MalformedURLException e) {
            return false;
        }
    }

    // Online extractors may return inline manifests, not just playable URLs.
    // Only a real cache path may be handed to an in-process file decoder.
    static boolean allowNative(String source) {
        return source != null && (source.startsWith("/") || source.startsWith("content:"));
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
            if (!source.startsWith("/") && !remote(source))
                throw new IOException("Unsupported online media source");
            return source;
        } catch (IOException | SecurityException | IllegalArgumentException | LinkageError e) {
            throw new SourceUnavailable(e);
        }
    }
}
