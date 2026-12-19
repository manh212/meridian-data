package com.ngocnhi.meridianmusic;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;
import java.io.IOException;
import java.util.function.BiFunction;

final class MmMetrolistPlayer extends MediaPlayer {
    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile BiFunction<String, Object, Object> session;
    private volatile boolean released;
    private OnCompletionListener completion;
    private OnErrorListener error;
    private String source;
    private volatile String failure = "";

    MmMetrolistPlayer(Context context) {
        this.context = context.getApplicationContext();
    }

    @Override public void setDataSource(String source) { this.source = source; }
    @Override public void setOnCompletionListener(OnCompletionListener listener) { completion = listener; }
    @Override public void setOnErrorListener(OnErrorListener listener) { error = listener; }
    @Override public void setAudioAttributes(AudioAttributes attributes) {}
    @Override public void setWakeMode(Context context, int mode) {}
    @Override public void reset() { source = null; }

    @Override public void prepare() throws IOException {
        String input = MmYouTubeMusic.metadata(context, source);
        BiFunction<String, Object, Object> opened = MmYouTubeMusic.session(context, detail -> main.post(() -> {
            if (released) return;
            if (detail.isEmpty()) {
                if (completion != null) completion.onCompletion(this);
            } else {
                failure = detail;
                if (error != null) error.onError(this, MEDIA_ERROR_UNKNOWN, 0);
            }
        }));
        synchronized (this) {
            if (released) {
                main.post(() -> opened.apply("release", null));
                throw new IOException("Cancelled");
            }
            session = opened;
        }
        String result = (String) opened.apply("prepare", input);
        if (released || result == null) throw new IOException("Cancelled");
        if (!result.isEmpty()) {
            failure = result;
            throw new IOException("Metrolist");
        }
    }

    String failure() { return failure; }

    private Object call(String command, Object value) {
        BiFunction<String, Object, Object> active = session;
        return released || active == null ? null : active.apply(command, value);
    }

    private int number(String command) {
        Object value = call(command, null);
        if (!(value instanceof Number)) return 0;
        return (int) Math.max(0L, Math.min(Integer.MAX_VALUE, ((Number) value).longValue()));
    }

    @Override public void start() {
        if (!failure.isEmpty()) throw new IllegalStateException("Metrolist");
        call("start", null);
    }
    @Override public void pause() { call("pause", null); }
    @Override public boolean isPlaying() { return Boolean.TRUE.equals(call("playing", null)); }
    @Override public int getDuration() { return number("duration"); }
    @Override public int getCurrentPosition() { return number("position"); }
    @Override public void seekTo(int ms) { call("seek", ms); }
    @Override public int getAudioSessionId() { return number("audioSession"); }
    @Override public void setVolume(float left, float right) { call("volume", (left + right) * 0.5f); }
    @Override public boolean setPreferredDevice(AudioDeviceInfo device) { return call("device", device) != null; }

    @Override public synchronized void release() {
        if (released) return;
        released = true;
        BiFunction<String, Object, Object> active = session;
        session = null;
        completion = null;
        error = null;
        try {
            if (active != null) active.apply("release", null);
        } finally {
            super.release();
        }
    }
}
