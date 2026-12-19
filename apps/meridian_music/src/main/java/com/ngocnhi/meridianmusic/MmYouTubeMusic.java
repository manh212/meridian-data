package com.ngocnhi.meridianmusic;

import org.schabi.newpipe.extractor.MediaFormat;
import org.schabi.newpipe.extractor.ServiceList;
import org.schabi.newpipe.extractor.stream.AudioStream;
import org.schabi.newpipe.extractor.stream.AudioTrackType;
import org.schabi.newpipe.extractor.stream.DeliveryMethod;
import org.schabi.newpipe.extractor.stream.StreamExtractor;

import java.io.IOException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;

final class MmYouTubeMusic {
    private static final int MAX_ATTEMPTS = 3;
    private final String track;
    private final List<MmOnlineExtractor.ResolvedStream> variants;
    private int cursor;

    interface Catalog {
        List<AudioStream> load(String page) throws Exception;
    }

    private MmYouTubeMusic(String track, List<MmOnlineExtractor.ResolvedStream> variants) {
        this.track = track;
        this.variants = variants;
    }

    static MmYouTubeMusic open(String track, BooleanSupplier canceled) throws Exception {
        MmOnlineExtractor.ensureInit();
        return open(track, canceled, page -> {
            StreamExtractor extractor = ServiceList.YouTube.getStreamExtractor(page);
            extractor.fetchPage();
            MmRoomBuffer.checkCanceled(canceled);
            return extractor.getAudioStreams();
        });
    }

    static MmYouTubeMusic open(String track, BooleanSupplier canceled, Catalog catalog) throws Exception {
        if (!MmOnlineExtractor.isYouTubeUri(track)
                || !track.substring(MmOnlineExtractor.PREFIX_YT.length()).matches("[A-Za-z0-9_-]{11}")) {
            throw new IllegalArgumentException("Invalid YouTube Music track");
        }
        String page = MmOnlineExtractor.toPageUrl(track);
        MmRoomBuffer.checkCanceled(canceled);
        List<AudioStream> streams;
        try {
            streams = catalog.load(page);
        } catch (ConnectException | SocketTimeoutException transientFailure) {
            MmRoomBuffer.checkCanceled(canceled);
            streams = catalog.load(page);
        }
        MmRoomBuffer.checkCanceled(canceled);
        List<AudioStream> sorted = new ArrayList<>();
        if (streams != null) {
            for (AudioStream stream : streams) {
                if (stream == null || !stream.isUrl() || !MmPlaybackGuard.remote(stream.getContent())
                        || !stream.getContent().regionMatches(true, 0, "https://", 0, 8)) continue;
                DeliveryMethod method = stream.getDeliveryMethod();
                if (method != DeliveryMethod.PROGRESSIVE_HTTP && method != DeliveryMethod.HLS) continue;
                if (stream.getAudioTrackType() != null && stream.getAudioTrackType() != AudioTrackType.ORIGINAL) continue;
                sorted.add(stream);
            }
        }
        Collections.sort(sorted, (a, b) -> {
            int byFormat = Integer.compare(priority(a), priority(b));
            return byFormat != 0 ? byFormat : Integer.compare(b.getAverageBitrate(), a.getAverageBitrate());
        });
        List<MmOnlineExtractor.ResolvedStream> choices = new ArrayList<>();
        Set<String> urls = new HashSet<>();
        Set<String> formats = new HashSet<>();
        for (int pass = 0; pass < 2; pass++) {
            for (AudioStream stream : sorted) {
                String url = stream.getContent();
                if (urls.contains(url)) continue;
                MediaFormat format = stream.getFormat();
                String ext = format == null ? "m4a" : format.getSuffix();
                boolean hls = isHls(stream);
                if (pass == 0 && !formats.add(ext + "/" + hls)) continue;
                urls.add(url);
                choices.add(new MmOnlineExtractor.ResolvedStream(url, ext,
                        Math.max(0, stream.getAverageBitrate()), hls, "", "", 0L));
                if (choices.size() == MAX_ATTEMPTS) break;
            }
            if (choices.size() == MAX_ATTEMPTS) break;
        }
        if (choices.isEmpty()) throw new NoPlayableAudio();
        return new MmYouTubeMusic(track, choices);
    }

    private static boolean isHls(AudioStream stream) {
        return stream.getDeliveryMethod() == DeliveryMethod.HLS || stream.getContent().contains(".m3u8");
    }

    private static int priority(AudioStream stream) {
        if (isHls(stream)) return 2;
        return stream.getFormat() == MediaFormat.M4A ? 0 : 1;
    }

    MmOnlineExtractor.ResolvedStream current() {
        return variants.get(cursor);
    }

    boolean advance(String selected) {
        if (!track.equals(selected) || cursor + 1 >= variants.size()) return false;
        cursor++;
        return true;
    }

    static final class NoPlayableAudio extends IOException {}
}
