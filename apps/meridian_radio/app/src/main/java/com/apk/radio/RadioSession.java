package com.apk.radio;

import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.OptIn;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.VideoSize;
import androidx.media3.common.audio.AudioProcessor;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.audio.AudioSink;
import androidx.media3.exoplayer.audio.DefaultAudioSink;
import androidx.media3.exoplayer.audio.TeeAudioProcessor;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.exoplayer.drm.DefaultDrmSessionManager;
import androidx.media3.exoplayer.drm.FrameworkMediaDrm;
import androidx.media3.exoplayer.drm.LocalMediaDrmCallback;

import com.apk.radio.core.ChannelCatalog;
import com.apk.radio.core.LocalRadioCatalog;
import com.apk.radio.core.LicensedSportsCatalog;
import com.apk.radio.core.SportsTvCatalog;
import com.apk.radio.core.RadioBroadcastSchedule;
import com.apk.radio.core.SearchText;

import java.io.File;
import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * One player for one channel. Tries the channel's sources in order (1, 2, 3…) until one plays,
 * and can record what it plays. The listening player and each scheduled/background recording own one session.
 */
@OptIn(markerClass = UnstableApi.class)
final class RadioSession {
    interface Owner {
        void changed(RadioSession session);
        void playing(RadioSession session, ChannelCatalog.Source source);
        void recordingFinished(RadioSession session, List<File> parts);
    }

    static final String UA = "Mozilla/5.0 (Linux; Android 10) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36";
    private static final ExecutorService RESOLVER = Executors.newSingleThreadExecutor();

    boolean silent;
    private boolean playRequested;
    final ExoPlayer player;
    private final Context context;
    private final Owner owner;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Tap tap = new Tap();

    ChannelCatalog.Channel channel;
    int index;
    boolean ready;
    boolean buffering;
    long bufferingSince;
    long connectStart;
    String status = "";
    boolean failedAll;
    /** A replay (recording of a past programme) finished playing. */
    boolean ended;

    static final String REPLAY = "replay:";

    boolean isReplay() { return channel != null && channel.key.startsWith(REPLAY); }

    /** Seek inside a replay; live streams ignore it. */
    void seekBy(long ms) {
        if (!ReaderAccess.enabled(context)) return;
        if (!isReplay() || !ready) return;
        long d = player.getDuration();
        long to = Math.max(0, player.getCurrentPosition() + ms);
        if (d > 0) to = Math.min(to, Math.max(0, d - 1000));
        player.setPlayWhenReady(RadioPlaybackPolicy.keepPlayingAfterSeek(playRequested, ended));
        ended = false;
        player.seekTo(to);
    }
    boolean stopped = true;
    float volume = 1f;
    double aspect = 16.0 / 9.0;
    /** End time for scheduled recordings; 0 for the listening player. */
    long keepTryingUntil;

    private int failedInRow;
    private boolean retriedSame;
    private int generation;
    private AacRecorder recorder;

    RadioSession(Context context, boolean silent, Owner owner) {
        this.context = context.getApplicationContext();
        this.silent = silent;
        this.owner = owner;
        DefaultRenderersFactory renderers = new DefaultRenderersFactory(this.context) {
            @Override
            protected AudioSink buildAudioSink(Context c, boolean enableFloatOutput, boolean enableAudioTrackPlaybackParams) {
                return new DefaultAudioSink.Builder(c)
                        .setEnableFloatOutput(false)
                        .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                        .setAudioProcessors(new AudioProcessor[]{new TeeAudioProcessor(tap)})
                        .build();
            }
        };
        player = new ExoPlayer.Builder(this.context, renderers).build();
        // AudioFocus được RadioEngine quản lý chủ động để hỗ trợ tự tạm dừng & phát lại sau cuộc gọi / nhập liệu giọng nói
        player.setAudioAttributes(new AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), false);
        player.setHandleAudioBecomingNoisy(!silent);
        player.setWakeMode(C.WAKE_MODE_NETWORK);
        if (silent) player.setVolume(0f);
        setVideo(false);
        player.addListener(new Player.Listener() {
            @Override public void onPlaybackStateChanged(int state) { onState(state); }
            @Override public void onPlayerError(PlaybackException error) { onError(error); }
            @Override public void onPlayWhenReadyChanged(boolean ready, int reason) {
                if (!silent && !ready && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY) {
                    playRequested = false;
                    status = "Đã tạm dừng";
                    owner.changed(RadioSession.this);
                }
            }
            @Override public void onVideoSizeChanged(VideoSize size) {
                if (size.width > 0 && size.height > 0) { aspect = size.width * size.pixelWidthHeightRatio / size.height; owner.changed(RadioSession.this); }
            }
        });
    }

    /** Chuyển phiên đang ghi âm thành phiên ghi âm nền im lặng để nhường trình nghe chính cho kênh khác. */
    void convertToSilentBackgroundRecording() {
        silent = true;
        player.setHandleAudioBecomingNoisy(false);
        player.setVolume(0f);
        owner.changed(this);
    }

    // ---------- playback ----------

    void play(ChannelCatalog.Channel c, int startIndex) {
        if (!ReaderAccess.enabled(context)) return;
        if (c == null || c.sources.isEmpty()) return;
        // Không tự động ngắt và ghi âm ngầm sang kênh mới; việc giữ ghi âm nền hay dừng ghi âm đã được người dùng xác nhận trước.
        if (recorder != null && (channel == null || !c.key.equals(channel.key))) {
            stopRecording();
        }
        channel = c;
        failedInRow = 0;
        failedAll = false;
        ended = false;
        stopped = false;
        playRequested = true;
        startSource(Math.max(0, Math.min(startIndex, c.sources.size() - 1)));
    }

    /** Manual "Chọn server". */
    void switchTo(int sourceIndex) {
        if (channel == null) return;
        failedInRow = 0;
        failedAll = false;
        stopped = false;
        playRequested = true;
        startSource(sourceIndex);
    }

    /** Kết nối lại luồng hiện tại khi đổi mạng Wi-Fi ↔ 4G/5G. */
    void reconnectCurrent() {
        if (stopped || channel == null || channel.sources.isEmpty()) return;
        if (isPaused()) return;
        failedInRow = 0;
        failedAll = false;
        RadioDiagnostics.log("Reconnect", "Reconnecting " + channel.name + " source #" + (index + 1));
        startSource(Math.max(0, Math.min(index, channel.sources.size() - 1)));
    }

    void stop() {
        generation++;
        stopped = true;
        playRequested = false;
        main.removeCallbacksAndMessages(null);
        player.stop();
        ready = false;
        stopRecording();
        status = "Đã dừng";
        owner.changed(this);
    }

    void release() {
        stop();
        player.release();
    }

    void pause() { playRequested = false; player.pause(); status = "Đã tạm dừng"; owner.changed(this); }

    void resume() {
        if (!ReaderAccess.enabled(context)) return;
        playRequested = true;
        if (ended) { ended = false; player.seekTo(0); player.play(); owner.changed(this); return; }
        if (player.getPlaybackState() == Player.STATE_IDLE && channel != null) { switchTo(index); return; }
        player.play(); owner.changed(this);
    }

    boolean isPaused() { return !stopped && !playRequested; }

    void setVolume(float v) { volume = v; if (!silent) player.setVolume(v); }

    void setVideo(boolean on) {
        player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, !on).build());
    }

    int sourceCount() { return channel == null ? 0 : channel.sources.size(); }

    ChannelCatalog.Source source() {
        return channel == null || channel.sources.isEmpty() ? null : channel.sources.get(index);
    }

    private void startSource(int i) {
        final int gen = ++generation;
        index = i;
        ready = false;
        buffering = false;
        retriedSame = false;
        connectStart = System.currentTimeMillis();
        final ChannelCatalog.Source s = channel.sources.get(i);
        status = "Đang kết nối " + channel.name;
        player.stop();
        owner.changed(this);
        if (LicensedSportsCatalog.isReference(s.resolveId)) {
            final String channelKey = channel.key;
            RESOLVER.execute(() -> {
                final SportsTvCatalog.Source resolved = LicensedSportsCatalog.resolve(context, s.resolveId, channelKey);
                main.post(() -> {
                    if (gen != generation || stopped) return;
                    if (resolved == null) { next(); return; }
                    prepare(s, resolved.getUrl(), gen, false, resolved);
                });
            });
        } else if (!s.resolveId.isEmpty()) {
            RESOLVER.execute(() -> {
                String resolved = null;
                try { resolved = LocalRadioCatalog.INSTANCE.resolve(s.resolveId); } catch (Throwable ignored) {}
                final String url = resolved == null || resolved.isEmpty() ? s.url : resolved;
                main.post(() -> { if (gen == generation) prepare(s, url, gen, false); });
            });
        } else prepare(s, s.url, gen, false);
    }

    private ChannelCatalog.Source preparedSource;
    private String preparedUrl;
    private boolean preparedAsHls;

    private void prepare(ChannelCatalog.Source s, String url, int gen, boolean forceHls) {
        prepare(s, url, gen, forceHls, null);
    }

    private void prepare(ChannelCatalog.Source s, String url, int gen, boolean forceHls, SportsTvCatalog.Source licensed) {
        preparedSource = s; preparedUrl = url; preparedAsHls = forceHls;
        Map<String, String> headers = new HashMap<>(licensed == null ? s.headers : licensed.getHeaders());
        String ua = headers.remove("User-Agent");
        DefaultHttpDataSource.Factory http = new DefaultHttpDataSource.Factory()
                .setUserAgent(ua == null || ua.isEmpty() ? UA : ua)
                .setAllowCrossProtocolRedirects(licensed == null)
                .setConnectTimeoutMs(10_000)
                .setReadTimeoutMs(15_000)
                .setDefaultRequestProperties(headers);
        MediaItem.Builder item = new MediaItem.Builder().setUri(Uri.parse(url));
        String mime = forceHls ? MimeTypes.APPLICATION_M3U8 : mimeOf(url);
        if (mime != null) item.setMimeType(mime);
        try {
            DefaultMediaSourceFactory factory = new DefaultMediaSourceFactory(http);
            if (licensed != null && !licensed.getClearKeys().isEmpty()) {
                LocalMediaDrmCallback callback = new LocalMediaDrmCallback(LicensedSportsCatalog.licenseResponse(licensed.getClearKeys()));
                factory.setDrmSessionManagerProvider(mediaItem -> new DefaultDrmSessionManager.Builder()
                        .setUuidAndExoMediaDrmProvider(C.CLEARKEY_UUID, FrameworkMediaDrm.DEFAULT_PROVIDER)
                        .setMultiSession(false)
                        .build(callback));
            }
            player.setMediaSource(factory.createMediaSource(item.build()));
            player.prepare();
            player.setPlayWhenReady(RadioPlaybackPolicy.mayPlayPreparedSource(silent, playRequested));
        } catch (Throwable t) {
            RadioDiagnostics.log("PlayerPrepare", channel.name + " src#" + (index + 1) + " err=" + t.getClass().getSimpleName());
            next();
            return;
        }
        long timeout = channel.radio ? 15_000 : 20_000;
        main.postDelayed(() -> {
            if (gen == generation && !ready && !stopped) {
                RadioDiagnostics.log("Timeout", channel.name + " src#" + (index + 1) + " timed out");
                next();
            }
        }, timeout);
    }

    static String mimeOf(String url) {
        String u = url.toLowerCase(Locale.ROOT);
        int q = u.indexOf('?');
        String path = q >= 0 ? u.substring(0, q) : u;
        if (path.endsWith(".m3u8") || u.contains(".m3u8?") || u.contains("/hls/") && !path.endsWith(".mp3") && !path.endsWith(".aac")) return MimeTypes.APPLICATION_M3U8;
        if (path.endsWith(".mpd")) return MimeTypes.APPLICATION_MPD;
        return null;
    }

    private void onState(int state) {
        if (stopped) return;
        if (state == Player.STATE_READY) {
            boolean first = !ready;
            ready = true;
            failedInRow = 0;
            failedAll = false;
            retriedSame = false;
            buffering = false;
            status = "Đang phát " + channel.name;
            if (first) {
                RadioDiagnostics.log("Playing", channel.name + " src#" + (index + 1) + "/" + sourceCount());
                owner.playing(this, channel.sources.get(index));
            }
            owner.changed(this);
        } else if (state == Player.STATE_BUFFERING && ready) {
            buffering = true;
            bufferingSince = System.currentTimeMillis();
            owner.changed(this);
        } else if (state == Player.STATE_ENDED) {
            if (isReplay()) {
                generation++;
                ended = true;
                playRequested = false;
                status = "Đã nghe hết " + channel.name;
                owner.changed(this);
                return;
            }
            onError(null);
        }
    }

    private void onError(PlaybackException e) {
        if (stopped) return;
        if (e != null) {
            RadioDiagnostics.log("StreamError", (channel != null ? channel.name : "?")
                    + " src#" + (index + 1) + " code=" + e.getErrorCodeName());
        }
        if (e != null && e.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
            player.seekToDefaultPosition();
            player.prepare();
            return;
        }
        main.removeCallbacksAndMessages(null);
        if (e != null && !ready && !preparedAsHls && preparedSource != null && mimeOf(preparedUrl) == null
                && (e.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED
                || e.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED)) {
            prepare(preparedSource, preparedUrl, generation, true);
            return;
        }
        if (ready && !retriedSame) {
            final int gen = ++generation;
            final int at = index;
            status = "Mất kết nối, đang kết nối lại…";
            owner.changed(this);
            main.postDelayed(() -> {
                if (gen != generation || stopped) return;
                startSource(at);
                retriedSame = true;
            }, 1500);
            return;
        }
        next();
    }

    /** Nối RadioBroadcastSchedule để giải thích khung giờ phát sóng mặt đất cho đài địa phương khi chưa có tín hiệu. */
    private String localBroadcastNotice(ChannelCatalog.Channel c) {
        if (c == null) return null;
        for (ChannelCatalog.Source s : c.sources) {
            if (s.resolveId != null && !s.resolveId.isEmpty()) {
                String n = RadioBroadcastSchedule.INSTANCE.notice(s.resolveId);
                if (n != null && !n.isEmpty()) return n;
            }
        }
        String norm = SearchText.INSTANCE.normalize(c.name);
        if (norm.contains("hue")) return RadioBroadcastSchedule.INSTANCE.notice("hue");
        if (norm.contains("lai chau")) return RadioBroadcastSchedule.INSTANCE.notice("laichau");
        if (norm.contains("gia lai")) return RadioBroadcastSchedule.INSTANCE.notice("gialai");
        return null;
    }

    private void next() {
        if (stopped || channel == null) return;
        failedInRow++;
        int total = channel.sources.size();
        if (failedInRow >= total) {
            if (keepTryingUntil > System.currentTimeMillis()) {
                final int gen = ++generation;
                status = "Chưa phát được, sẽ thử lại sau 30 giây";
                player.stop();
                owner.changed(this);
                main.postDelayed(() -> { if (gen == generation && !stopped) { failedInRow = 0; startSource(0); } }, 30_000);
                return;
            }
            generation++;
            failedAll = true;
            playRequested = false;
            player.stop();
            if (isReplay()) {
                status = "Chưa có bản nghe lại cho chương trình này";
            } else {
                String notice = localBroadcastNotice(channel);
                status = notice != null
                        ? "Không phát được " + channel.name + ". " + notice
                        : "Không phát được " + channel.name;
            }
            RadioDiagnostics.log("FailedAll", channel.name + " (" + total + " sources)");
            owner.changed(this);
            return;
        }
        startSource((index + 1) % total);
    }

    // ---------- recording ----------

    boolean recording() { return recorder != null; }

    long recordingMs() { return recorder == null ? 0 : recorder.elapsedMs(); }

    void startRecording(String title) {
        if (!ReaderAccess.enabled(context)) return;
        if (recorder != null || channel == null) return;
        String stamp = new java.text.SimpleDateFormat("yyyy-MM-dd HH-mm", Locale.US).format(new java.util.Date());
        String base = safe(channel.name) + " " + stamp + (title == null || title.isEmpty() ? "" : " - " + safe(title));
        recorder = new AacRecorder(Recordings.workFolder(context), base);
        tap.attach(recorder);
        RadioDiagnostics.log("RecordStart", channel.name);
        owner.changed(this);
    }

    void stopRecording() {
        final AacRecorder r = recorder;
        if (r == null) return;
        recorder = null;
        tap.attach(null);
        r.close(parts -> main.post(() -> owner.recordingFinished(this, parts)));
        owner.changed(this);
    }

    static String safe(String s) {
        String out = s.replaceAll("[\\\\/:*?\"<>|\\n\\r\\t]+", " ").replaceAll("\\s+", " ").trim();
        if (out.length() > 80) out = out.substring(0, 80).trim();
        return out.isEmpty() ? "Ghi âm" : out;
    }

    private static final class Tap implements TeeAudioProcessor.AudioBufferSink {
        private volatile AacRecorder recorder;
        private volatile int rate, channels, encoding;

        void attach(AacRecorder r) {
            if (r != null && rate > 0) r.format(rate, channels, encoding == C.ENCODING_PCM_FLOAT);
            recorder = r;
        }

        @Override public void flush(int sampleRateHz, int channelCount, int enc) {
            boolean usable = enc == C.ENCODING_PCM_16BIT || enc == C.ENCODING_PCM_FLOAT;
            rate = usable ? sampleRateHz : 0;
            channels = channelCount;
            encoding = enc;
            AacRecorder r = recorder;
            if (r != null) r.format(rate, channelCount, enc == C.ENCODING_PCM_FLOAT);
        }

        @Override public void handleBuffer(ByteBuffer buffer) {
            AacRecorder r = recorder;
            if (r != null) r.write(buffer);
        }
    }
}
