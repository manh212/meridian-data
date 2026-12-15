package com.ngocnhi.meridianmusic;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.PlaybackParams;
import android.net.Uri;

/**
 * Trình phát dự phòng bằng FFmpeg (thư viện FFmpegMediaPlayer), dùng khi máy
 * không tự phát được định dạng (APE, DSD, WavPack, AC3, DTS...).
 * Kế thừa MediaPlayer để MusicService dùng y như trình phát thường.
 * Không đổi được tốc độ, tone.
 */
public class MmFF extends MediaPlayer {

    private static Boolean ok;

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
    private wseemann.media.FFmpegMediaPlayer ff;
    private OnCompletionListener onDone;
    private OnErrorListener onErr;
    private boolean playing;

    public MmFF(Context c) {
        super();
        ctx = c.getApplicationContext();
        ff = new wseemann.media.FFmpegMediaPlayer();
        ff.setAudioStreamType(AudioManager.STREAM_MUSIC);
        ff.setOnCompletionListener(new wseemann.media.FFmpegMediaPlayer.OnCompletionListener() {
            public void onCompletion(wseemann.media.FFmpegMediaPlayer p) {
                playing = false;
                if (onDone != null) onDone.onCompletion(MmFF.this);
            }
        });
        ff.setOnErrorListener(new wseemann.media.FFmpegMediaPlayer.OnErrorListener() {
            public boolean onError(wseemann.media.FFmpegMediaPlayer p, int what, int extra) {
                playing = false;
                return onErr != null && onErr.onError(MmFF.this, what, extra);
            }
        });
    }

    @Override
    public void setDataSource(String path) throws java.io.IOException {
        ff.setDataSource(path);
    }

    @Override
    public void setDataSource(Context c, Uri u) throws java.io.IOException {
        ff.setDataSource(c, u);
    }

    @Override
    public void setAudioAttributes(AudioAttributes a) {
        // FFmpegMediaPlayer chỉ dùng kiểu luồng nhạc
    }

    @Override
    public void setWakeMode(Context c, int mode) {
        ff.setWakeMode(c, mode);
    }

    @Override
    public void setOnCompletionListener(OnCompletionListener l) {
        onDone = l;
    }

    @Override
    public void setOnErrorListener(OnErrorListener l) {
        onErr = l;
    }

    @Override
    public void prepare() throws java.io.IOException {
        ff.prepare();
    }

    @Override
    public void start() {
        ff.start();
        playing = true;
    }

    @Override
    public void pause() {
        ff.pause();
        playing = false;
    }

    @Override
    public void stop() {
        ff.stop();
        playing = false;
    }

    @Override
    public boolean isPlaying() {
        try {
            return ff.isPlaying();
        } catch (Exception e) {
            return playing;
        }
    }

    @Override
    public int getDuration() {
        try {
            return ff.getDuration();
        } catch (Exception e) {
            return 0;
        }
    }

    @Override
    public int getCurrentPosition() {
        try {
            return ff.getCurrentPosition();
        } catch (Exception e) {
            return 0;
        }
    }

    @Override
    public void seekTo(int ms) {
        ff.seekTo(ms);
    }

    @Override
    public void setVolume(float l, float r) {
        ff.setVolume(l, r);
    }

    @Override
    public int getAudioSessionId() {
        try {
            return ff.getAudioSessionId();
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
        try {
            ff.reset();
        } catch (Exception ignored) {
        }
    }

    @Override
    public void release() {
        playing = false;
        try {
            ff.release();
        } catch (Exception ignored) {
        }
        super.release();
    }
}
