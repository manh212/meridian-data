package com.ngocnhi.meridianmusic;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.PlaybackParams;
import android.net.Uri;
import android.os.Looper;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Trình phát dự phòng bằng FFmpeg (thư viện FFmpegMediaPlayer), dùng khi máy
 * không tự phát được định dạng (APE, DSD, WavPack, AC3, DTS...).
 * Kế thừa MediaPlayer để MusicService dùng y như trình phát thường.
 * Không đổi được tốc độ, tone.
 */
public class MmFF extends MediaPlayer {

    private static Boolean ok;

    private static final ExecutorService RELEASE_EXEC = Executors.newCachedThreadPool(new ThreadFactory() {
        @Override
        public Thread newThread(Runnable r) {
            Thread t = new Thread(r, "MmFF-Release");
            t.setDaemon(true);
            return t;
        }
    });

    /** Máy có đủ bộ giải mã FFmpeg (các tệp .so) hay không (kiểm tra nhẹ, không cấp phát player đồng bộ). */
    static synchronized boolean available() {
        if (ok == null) {
            try {
                Class.forName("wseemann.media.FFmpegMediaPlayer");
                System.loadLibrary("ffmpeg_mediaplayer_jni");
                ok = true;
            } catch (Throwable t) {
                try {
                    Class.forName("wseemann.media.FFmpegMediaPlayer");
                    ok = true;
                } catch (Throwable t2) {
                    ok = false;
                }
            }
        }
        return ok;
    }

    private final Context ctx;
    private final AtomicBoolean released = new AtomicBoolean(false);
    private volatile wseemann.media.FFmpegMediaPlayer ff;
    private volatile OnCompletionListener onDone;
    private volatile OnErrorListener onErr;
    private volatile boolean playing;

    public MmFF(Context c) {
        super();
        ctx = c.getApplicationContext();
        wseemann.media.FFmpegMediaPlayer player = new wseemann.media.FFmpegMediaPlayer();
        ff = player;
        player.setAudioStreamType(AudioManager.STREAM_MUSIC);
        player.setOnCompletionListener(new wseemann.media.FFmpegMediaPlayer.OnCompletionListener() {
            public void onCompletion(wseemann.media.FFmpegMediaPlayer p) {
                if (released.get()) return;
                playing = false;
                OnCompletionListener l = onDone;
                if (l != null) l.onCompletion(MmFF.this);
            }
        });
        player.setOnErrorListener(new wseemann.media.FFmpegMediaPlayer.OnErrorListener() {
            public boolean onError(wseemann.media.FFmpegMediaPlayer p, int what, int extra) {
                if (released.get()) return false;
                playing = false;
                OnErrorListener l = onErr;
                return l != null && l.onError(MmFF.this, what, extra);
            }
        });
    }

    private wseemann.media.FFmpegMediaPlayer activePlayer() {
        wseemann.media.FFmpegMediaPlayer target = ff;
        if (target == null || released.get()) {
            throw new IllegalStateException("MmFF already released");
        }
        return target;
    }

    private static void releaseNative(wseemann.media.FFmpegMediaPlayer target) {
        try {
            target.setOnCompletionListener(null);
            target.setOnErrorListener(null);
        } catch (Throwable ignored) {
        }
        try {
            target.release();
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void setDataSource(String path) throws java.io.IOException {
        activePlayer().setDataSource(path);
    }

    @Override
    public void setDataSource(Context c, Uri u) throws java.io.IOException {
        activePlayer().setDataSource(c, u);
    }

    @Override
    public void setAudioAttributes(AudioAttributes a) {
        // FFmpegMediaPlayer chỉ dùng kiểu luồng nhạc
    }

    @Override
    public void setWakeMode(Context c, int mode) {
        wseemann.media.FFmpegMediaPlayer target = ff;
        if (target != null && !released.get()) {
            target.setWakeMode(c, mode);
        }
    }

    @Override
    public void setOnCompletionListener(OnCompletionListener l) {
        onDone = released.get() ? null : l;
    }

    @Override
    public void setOnErrorListener(OnErrorListener l) {
        onErr = released.get() ? null : l;
    }

    @Override
    public void prepare() throws java.io.IOException {
        wseemann.media.FFmpegMediaPlayer target = ff;
        if (target == null || released.get()) {
            throw new java.io.IOException("MmFF already released");
        }
        target.prepare();
    }

    @Override
    public void start() {
        activePlayer().start();
        playing = true;
    }

    @Override
    public void pause() {
        wseemann.media.FFmpegMediaPlayer target = ff;
        if (target != null && !released.get()) {
            target.pause();
        }
        playing = false;
    }

    @Override
    public void stop() {
        wseemann.media.FFmpegMediaPlayer target = ff;
        if (target != null && !released.get()) {
            target.stop();
        }
        playing = false;
    }

    @Override
    public boolean isPlaying() {
        wseemann.media.FFmpegMediaPlayer target = ff;
        if (target == null || released.get()) return false;
        try {
            return target.isPlaying();
        } catch (Exception e) {
            return playing;
        }
    }

    @Override
    public int getDuration() {
        wseemann.media.FFmpegMediaPlayer target = ff;
        if (target == null || released.get()) return 0;
        try {
            return target.getDuration();
        } catch (Exception e) {
            return 0;
        }
    }

    @Override
    public int getCurrentPosition() {
        wseemann.media.FFmpegMediaPlayer target = ff;
        if (target == null || released.get()) return 0;
        try {
            return target.getCurrentPosition();
        } catch (Exception e) {
            return 0;
        }
    }

    @Override
    public void seekTo(int ms) {
        wseemann.media.FFmpegMediaPlayer target = ff;
        if (target != null && !released.get()) {
            target.seekTo(ms);
        }
    }

    @Override
    public void setVolume(float l, float r) {
        wseemann.media.FFmpegMediaPlayer target = ff;
        if (target != null && !released.get()) {
            target.setVolume(l, r);
        }
    }

    @Override
    public int getAudioSessionId() {
        wseemann.media.FFmpegMediaPlayer target = ff;
        if (target == null || released.get()) return 0;
        try {
            return target.getAudioSessionId();
        } catch (Exception e) {
            return super.getAudioSessionId();
        }
    }

    @Override
    public PlaybackParams getPlaybackParams() {
        return new PlaybackParams().setSpeed(1f).setPitch(1f);
    }

    @Override
    public void setPlaybackParams(PlaybackParams p) {
        // Không hỗ trợ đổi tốc độ, tone
    }

    @Override
    public boolean setPreferredDevice(AudioDeviceInfo d) {
        return false;
    }

    @Override
    public void reset() {
        playing = false;
        wseemann.media.FFmpegMediaPlayer target = ff;
        if (target == null || released.get()) return;
        try {
            target.reset();
        } catch (Exception ignored) {
        }
    }

    @Override
    public void release() {
        if (!released.compareAndSet(false, true)) return;
        playing = false;
        onDone = null;
        onErr = null;
        final wseemann.media.FFmpegMediaPlayer target = ff;
        ff = null;
        if (target != null) {
            if (Looper.myLooper() == Looper.getMainLooper()) {
                RELEASE_EXEC.execute(new Runnable() {
                    @Override
                    public void run() {
                        releaseNative(target);
                    }
                });
            } else {
                releaseNative(target);
            }
        }
        try {
            super.release();
        } catch (Throwable ignored) {
        }
    }
}
