package com.ngocnhi.meridianmusic;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaPlayer;
import android.media.PlaybackParams;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Bộ phát âm thanh DSP phòng thu & Không gian 3D thống nhất:
 * - Nguồn 1 (Sân khấu Đa lớp 3D - AI Demucs): 4 tệp stem PCM 48 kHz đồng bộ 0 ms lệch pha -> Steam Audio Multi-Object -> MmSonicPitch -> AudioTrack.
 * - Nguồn 2 (MediaCodec): giải mã chuẩn hệ thống -> MmSonicPitch (WSOLA 0.5x–3.0x + Cubic Hermite Pitch -12..+12 nửa cung) -> MmSpatialDsp -> AudioTrack.
 * - Nguồn 3 (FFmpeg PCM JNI): tự động tiếp quản APE, DSD, AC3, DTS, WavPack, WMA... để vẫn đi chung ống dẫn MmSonicPitch + MmSpatialDsp -> AudioTrack.
 */
public class Mm8D extends MediaPlayer {

    private static final int BLOCK_FRAMES = 512;

    private final Context ctx;
    private final Handler main = new Handler(Looper.getMainLooper());

    private String path;
    private Uri uri;
    private AudioAttributes attrs;
    private OnCompletionListener onDone;
    private OnErrorListener onErr;

    private MediaExtractor ex;
    private MediaCodec dec;
    private AudioTrack track;
    private int sr = 48000, ch = 2;
    private long durUs = 0;

    // Nguồn 1: 4 stem AI đồng bộ (0 ms lệch pha)
    private boolean multiStemActive = false;
    private final RandomAccessFile[] stemFiles = new RandomAccessFile[4];
    private long stemTotalFrames = 0;
    private long stemCurFrame = 0;

    // Nguồn 3: FFmpeg PCM JNI đi chung ống dẫn DSP
    private long ffPcmHandle = 0L;

    // Bộ đổi Tốc độ (WSOLA 0.5x–3.0x) & Cao độ (Cubic Hermite -12..+12 nửa cung) độc lập trong ống dẫn PCM
    private final MmSonicPitch sonic = new MmSonicPitch();
    private volatile float curSpeed = 1.0f;
    private volatile float curPitch = 1.0f;

    private volatile boolean playing = false;
    private volatile boolean released = false;
    private volatile long curUs = 0;
    private volatile long seekTargetUs = -1;
    private volatile float volL = 1f, volR = 1f;
    private volatile PlaybackParams params;
    private volatile AudioDeviceInfo device;
    private static volatile MmSpatialConfig globalProConfig = new MmSpatialConfig();
    private volatile MmSpatialConfig proConfig = globalProConfig;

    private final Object lock = new Object();
    private Thread worker;
    private final MmSpatialDsp spatialDsp;

    public Mm8D(Context c) {
        this.ctx = c.getApplicationContext();
        this.spatialDsp = new MmSpatialDsp(this.ctx);
    }

    public static void applyProConfig(MmSpatialConfig cfg) {
        globalProConfig = cfg != null ? cfg.copy() : new MmSpatialConfig();
    }

    public void setProConfig(MmSpatialConfig cfg) {
        this.proConfig = cfg != null ? cfg.copy() : null;
        if (this.proConfig != null) {
            spatialDsp.updateConfig(this.proConfig);
        }
    }

    @Override
    public void setDataSource(String p) {
        this.path = p;
        this.uri = null;
    }

    @Override
    public void setDataSource(Context c, Uri u) {
        this.uri = u;
        this.path = u != null ? u.toString() : null;
    }

    @Override
    public void setAudioAttributes(AudioAttributes a) {
        this.attrs = a;
    }

    @Override
    public void setWakeMode(Context c, int m) {
        // WakeLock do MusicService quản lý
    }

    @Override
    public void setOnCompletionListener(OnCompletionListener l) {
        this.onDone = l;
    }

    @Override
    public void setOnErrorListener(OnErrorListener l) {
        this.onErr = l;
    }

    @Override
    public void prepare() throws IOException {
        released = false;
        playing = false;
        curUs = 0;
        seekTargetUs = -1;
        multiStemActive = false;
        ffPcmHandle = 0L;

        // 1. Kiểm tra nếu đang ở chế độ Sân khấu Đa lớp 3D VÀ bài hiện tại đã có 4 stem AI Demucs
        MmSpatialConfig cfg = this.proConfig;
        if (cfg != null && cfg.enabled && cfg.mode == MmSpatialConfig.MODE_MULTI_LAYER
                && path != null && MmStemSeparator.hasStems(ctx, path)) {
            File[] files = MmStemSeparator.getStemFiles(ctx, path);
            if (files != null) {
                try {
                    long minLen = Long.MAX_VALUE;
                    for (int i = 0; i < 4; i++) {
                        stemFiles[i] = new RandomAccessFile(files[i], "r");
                        minLen = Math.min(minLen, stemFiles[i].length());
                    }
                    stemTotalFrames = minLen / 8L; // stereo float32 = 8 bytes/frame
                    if (stemTotalFrames > 0) {
                        sr = MmStemSeparator.OUT_SR; // 48000 Hz
                        ch = 2;
                        durUs = (stemTotalFrames * 1_000_000L) / sr;
                        stemCurFrame = 0;
                        multiStemActive = true;
                    }
                } catch (Throwable t) {
                    closeStemFiles();
                    multiStemActive = false;
                }
            }
        }

        // 2. Nếu không phải Multi-Stem, thử MediaExtractor + MediaCodec trước; nếu định dạng hiếm lỗi -> chuyển qua FFmpeg PCM JNI
        if (!multiStemActive) {
            boolean mediaCodecOk = false;
            IOException mcErr = null;
            try {
                ex = new MediaExtractor();
                if (uri != null) ex.setDataSource(ctx, uri, null);
                else if (path != null && path.startsWith("content:")) ex.setDataSource(ctx, Uri.parse(path), null);
                else ex.setDataSource(path);

                int trackIdx = -1;
                MediaFormat fmt = null;
                for (int i = 0; i < ex.getTrackCount(); i++) {
                    MediaFormat f = ex.getTrackFormat(i);
                    String mime = f.getString(MediaFormat.KEY_MIME);
                    if (mime != null && mime.startsWith("audio/")) {
                        trackIdx = i;
                        fmt = f;
                        break;
                    }
                }
                if (trackIdx < 0 || fmt == null) {
                    throw new IOException("Không tìm thấy luồng âm thanh trong tệp.");
                }
                ex.selectTrack(trackIdx);
                sr = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                ch = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                durUs = fmt.containsKey(MediaFormat.KEY_DURATION) ? fmt.getLong(MediaFormat.KEY_DURATION) : 0L;
                dec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME));
                dec.configure(fmt, null, null, 0);
                dec.start();
                mediaCodecOk = true;
            } catch (Throwable t) {
                try { if (dec != null) { dec.stop(); dec.release(); } } catch (Throwable ignored) {}
                dec = null;
                try { if (ex != null) ex.release(); } catch (Throwable ignored) {}
                ex = null;
                mcErr = (t instanceof IOException) ? (IOException) t : new IOException(t.getMessage(), t);
            }

            if (!mediaCodecOk) {
                // Thử giải mã qua FFmpeg PCM JNI để các định dạng hiếm (APE, DSD, AC3, DTS, WavPack...) vẫn đi chung ống dẫn DSP
                if (path != null && !path.startsWith("content:") && MmFfPcmNative.isAvailable()) {
                    long h = MmFfPcmNative.nativeOpen(path);
                    if (h != 0L) {
                        ffPcmHandle = h;
                        sr = Math.max(8000, MmFfPcmNative.nativeGetSampleRate(h));
                        ch = 2;
                        durUs = Math.max(0L, MmFfPcmNative.nativeGetDurationMs(h) * 1000L);
                        mediaCodecOk = true;
                    }
                }
                if (!mediaCodecOk) {
                    throw mcErr != null ? mcErr : new IOException("Không thể giải mã tệp âm thanh.");
                }
            }
        }

        sonic.configure(sr);
        sonic.setSpeed(curSpeed);
        sonic.setPitch(curPitch);
        spatialDsp.configure(sr, BLOCK_FRAMES, proConfig);
        buildTrack();

        worker = new Thread(new Runnable() {
            @Override
            public void run() {
                if (multiStemActive) loopMultiStem();
                else if (ffPcmHandle != 0L) loopFfPcm();
                else loopSingleMix();
            }
        }, "MmSpatialPlayer");
        worker.start();
    }

    private void buildTrack() {
        int minBuf = AudioTrack.getMinBufferSize(sr, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT);
        int bufBytes = Math.max(minBuf * 2, BLOCK_FRAMES * 4 * 6);
        if (Build.VERSION.SDK_INT >= 21) {
            AudioAttributes a = attrs != null ? attrs : new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build();
            AudioFormat af = new AudioFormat.Builder()
                    .setSampleRate(sr)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                    .build();
            track = new AudioTrack(a, af, bufBytes, AudioTrack.MODE_STREAM, AudioManager.AUDIO_SESSION_ID_GENERATE);
        } else {
            track = new AudioTrack(AudioManager.STREAM_MUSIC, sr,
                    AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT,
                    bufBytes, AudioTrack.MODE_STREAM);
        }
        if (Build.VERSION.SDK_INT >= 21) track.setVolume(Math.max(volL, volR));
        else track.setStereoVolume(volL, volR);
        if (Build.VERSION.SDK_INT >= 23 && device != null) {
            track.setPreferredDevice(device);
        }
        // Tốc độ và cao độ do MmSonicPitch (WSOLA + Cubic Hermite) xử lý trực tiếp trên PCM float32
    }

    @Override
    public void start() {
        synchronized (lock) {
            playing = true;
            try { if (track != null) track.play(); } catch (Exception ignored) {}
            lock.notifyAll();
        }
    }

    @Override
    public void pause() {
        synchronized (lock) {
            playing = false;
            try { if (track != null) track.pause(); } catch (Exception ignored) {}
        }
    }

    @Override
    public void stop() {
        pause();
    }

    @Override
    public boolean isPlaying() {
        return playing && !released;
    }

    @Override
    public int getDuration() {
        return (int) (durUs / 1000L);
    }

    @Override
    public int getCurrentPosition() {
        long t = seekTargetUs >= 0 ? seekTargetUs : curUs;
        return (int) Math.max(0L, t / 1000L);
    }

    @Override
    public void seekTo(int ms) {
        synchronized (lock) {
            seekTargetUs = Math.max(0L, ms * 1000L);
            curUs = seekTargetUs;
            lock.notifyAll();
        }
    }

    @Override
    public void setVolume(float l, float r) {
        volL = l;
        volR = r;
        if (track != null) {
            try {
                if (Build.VERSION.SDK_INT >= 21) track.setVolume(Math.max(l, r));
                else track.setStereoVolume(l, r);
            } catch (Exception ignored) {}
        }
    }

    @Override
    public PlaybackParams getPlaybackParams() {
        if (params != null) return params;
        return new PlaybackParams().setSpeed(curSpeed).setPitch(curPitch);
    }

    @Override
    public void setPlaybackParams(PlaybackParams p) {
        try {
            float spd = Math.max(0.5f, Math.min(3.0f, p.getSpeed() > 0f ? p.getSpeed() : 1f));
            float pt = Math.max(0.5f, Math.min(2.0f, p.getPitch() > 0f ? p.getPitch() : 1f));
            curSpeed = spd;
            curPitch = pt;
            params = new PlaybackParams().setSpeed(spd).setPitch(pt);
        } catch (Exception e) {
            curSpeed = 1f;
            curPitch = 1f;
            params = new PlaybackParams().setSpeed(1f).setPitch(1f);
        }
        synchronized (sonic) {
            sonic.setSpeed(curSpeed);
            sonic.setPitch(curPitch);
        }
    }

    @Override
    public int getAudioSessionId() {
        return track != null ? track.getAudioSessionId() : super.getAudioSessionId();
    }

    @Override
    public boolean setPreferredDevice(AudioDeviceInfo d) {
        device = d;
        if (track != null && Build.VERSION.SDK_INT >= 23) {
            try { return track.setPreferredDevice(d); } catch (Exception ignored) {}
        }
        return true;
    }

    @Override
    public void reset() {
        release();
    }

    @Override
    public void release() {
        released = true;
        playing = false;
        synchronized (lock) {
            lock.notifyAll();
        }
        if (worker != null) {
            try { worker.join(400); } catch (InterruptedException ignored) {}
            worker = null;
        }
        closeStemFiles();
        if (ffPcmHandle != 0L) {
            try { MmFfPcmNative.nativeClose(ffPcmHandle); } catch (Throwable ignored) {}
            ffPcmHandle = 0L;
        }
        try { if (dec != null) { dec.stop(); dec.release(); } } catch (Throwable ignored) {}
        dec = null;
        try { if (ex != null) ex.release(); } catch (Throwable ignored) {}
        ex = null;
        try { if (track != null) { track.stop(); track.release(); } } catch (Throwable ignored) {}
        track = null;
        spatialDsp.release();
    }

    private void closeStemFiles() {
        for (int i = 0; i < 4; i++) {
            try { if (stemFiles[i] != null) stemFiles[i].close(); } catch (Throwable ignored) {}
            stemFiles[i] = null;
        }
    }

    /** Đưa khối PCM qua MmSonicPitch -> (tuỳ chọn) MmSpatialDsp -> AudioTrack. */
    private void pushThroughSonicAndTrack(
            float[] inStereo, int inFrames,
            float[] sonicBlock, float[] dspOut, short[] outPcm,
            double playSec, boolean runSpatial) {
        synchronized (sonic) {
            sonic.write(inStereo, inFrames);
            while (!released && sonic.availableFrames() >= BLOCK_FRAMES) {
                int got = sonic.read(sonicBlock, BLOCK_FRAMES);
                if (got <= 0) break;
                float[] srcForTrack;
                if (runSpatial) {
                    spatialDsp.process(sonicBlock, dspOut, got, playSec);
                    srcForTrack = dspOut;
                } else {
                    srcForTrack = sonicBlock;
                }
                for (int k = 0; k < got * 2; k++) {
                    float v = srcForTrack[k];
                    if (v > 1f) v = 1f;
                    else if (v < -1f) v = -1f;
                    outPcm[k] = (short) (v * 32767f);
                }
                if (track != null && !released) {
                    track.write(outPcm, 0, got * 2);
                }
            }
        }
    }

    /** Vòng lặp phát đồng bộ 4 tệp stem AI Demucs (48 kHz stereo float32 LE -> Steam Audio Multi-Object -> Sonic -> AudioTrack). */
    private void loopMultiStem() {
        byte[] rawBytes = new byte[BLOCK_FRAMES * 8];
        float[][] stemBlocks = new float[4][BLOCK_FRAMES * 2];
        float[] mixedSpatial = new float[BLOCK_FRAMES * 2];
        float[] sonicBlock = new float[BLOCK_FRAMES * 2];
        short[] outPcm = new short[BLOCK_FRAMES * 2];
        try {
            while (!released) {
                synchronized (lock) {
                    while (!playing && !released && seekTargetUs < 0) {
                        lock.wait(100);
                    }
                    if (released) break;
                    if (seekTargetUs >= 0) {
                        long targetFrame = (seekTargetUs * sr) / 1_000_000L;
                        stemCurFrame = Math.max(0L, Math.min(stemTotalFrames, targetFrame));
                        long byteOff = stemCurFrame * 8L;
                        for (int i = 0; i < 4; i++) stemFiles[i].seek(byteOff);
                        spatialDsp.reset();
                        synchronized (sonic) { sonic.reset(); }
                        if (track != null) {
                            try { track.flush(); } catch (Exception ignored) {}
                        }
                        seekTargetUs = -1;
                        if (!playing) continue;
                    }
                }
                if (stemCurFrame >= stemTotalFrames) {
                    notifyComplete();
                    break;
                }
                int framesToRead = (int) Math.min(BLOCK_FRAMES, stemTotalFrames - stemCurFrame);
                int bytesToRead = framesToRead * 8;
                for (int layer = 0; layer < 4; layer++) {
                    int readTotal = 0;
                    while (readTotal < bytesToRead) {
                        int n = stemFiles[layer].read(rawBytes, readTotal, bytesToRead - readTotal);
                        if (n <= 0) break;
                        readTotal += n;
                    }
                    ByteBuffer bb = ByteBuffer.wrap(rawBytes, 0, readTotal).order(ByteOrder.LITTLE_ENDIAN);
                    int gotFloats = readTotal / 4;
                    for (int k = 0; k < gotFloats; k++) stemBlocks[layer][k] = bb.getFloat();
                    for (int k = gotFloats; k < BLOCK_FRAMES * 2; k++) stemBlocks[layer][k] = 0f;
                }

                double playSec = (double) stemCurFrame / sr;
                spatialDsp.processMultiStems(
                        stemBlocks[0], stemBlocks[1], stemBlocks[2], stemBlocks[3],
                        mixedSpatial, BLOCK_FRAMES, playSec);
                pushThroughSonicAndTrack(mixedSpatial, framesToRead, sonicBlock, mixedSpatial, outPcm, playSec, false);
                stemCurFrame += framesToRead;
                curUs = (stemCurFrame * 1_000_000L) / sr;
            }
        } catch (Throwable t) {
            if (!released) notifyError();
        }
    }

    /** Vòng lặp phát FFmpeg PCM JNI -> MmSonicPitch -> MmSpatialDsp -> AudioTrack. */
    private void loopFfPcm() {
        float[] inBlock = new float[BLOCK_FRAMES * 2];
        float[] sonicBlock = new float[BLOCK_FRAMES * 2];
        float[] outFloat = new float[BLOCK_FRAMES * 2];
        short[] outPcm = new short[BLOCK_FRAMES * 2];
        try {
            while (!released) {
                synchronized (lock) {
                    while (!playing && !released && seekTargetUs < 0) {
                        lock.wait(100);
                    }
                    if (released) break;
                    if (seekTargetUs >= 0) {
                        MmFfPcmNative.nativeSeekMs(ffPcmHandle, seekTargetUs / 1000L);
                        spatialDsp.reset();
                        synchronized (sonic) { sonic.reset(); }
                        if (track != null) {
                            try { track.flush(); } catch (Exception ignored) {}
                        }
                        seekTargetUs = -1;
                        if (!playing) continue;
                    }
                }
                int got = MmFfPcmNative.nativeReadFloat(ffPcmHandle, inBlock, BLOCK_FRAMES);
                if (got < 0) {
                    notifyComplete();
                    break;
                }
                if (got == 0) continue;
                double playSec = curUs / 1_000_000.0;
                pushThroughSonicAndTrack(inBlock, got, sonicBlock, outFloat, outPcm, playSec, true);
                curUs += (got * 1_000_000L) / sr;
            }
        } catch (Throwable t) {
            if (!released) notifyError();
        }
    }

    /** Vòng lặp phát Full-Mix (MediaCodec -> MmSonicPitch -> MmSpatialDsp -> AudioTrack). */
    private void loopSingleMix() {
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        float[] accum = new float[BLOCK_FRAMES * 2];
        int accumFrames = 0;
        float[] sonicBlock = new float[BLOCK_FRAMES * 2];
        float[] outFloat = new float[BLOCK_FRAMES * 2];
        short[] outPcm = new short[BLOCK_FRAMES * 2];
        boolean inEos = false;
        try {
            while (!released) {
                synchronized (lock) {
                    while (!playing && !released && seekTargetUs < 0) {
                        lock.wait(100);
                    }
                    if (released) break;
                    if (seekTargetUs >= 0) {
                        ex.seekTo(seekTargetUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC);
                        dec.flush();
                        spatialDsp.reset();
                        synchronized (sonic) { sonic.reset(); }
                        accumFrames = 0;
                        inEos = false;
                        if (track != null) {
                            try { track.flush(); } catch (Exception ignored) {}
                        }
                        seekTargetUs = -1;
                        if (!playing) continue;
                    }
                }

                if (!inEos) {
                    int inIdx = dec.dequeueInputBuffer(5000);
                    if (inIdx >= 0) {
                        ByteBuffer ib = dec.getInputBuffer(inIdx);
                        int n = ex.readSampleData(ib, 0);
                        if (n < 0) {
                            dec.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inEos = true;
                        } else {
                            dec.queueInputBuffer(inIdx, 0, n, ex.getSampleTime(), 0);
                            ex.advance();
                        }
                    }
                }

                int outIdx = dec.dequeueOutputBuffer(info, 5000);
                if (outIdx >= 0) {
                    if (info.size > 0) {
                        ByteBuffer ob = dec.getOutputBuffer(outIdx);
                        ob.position(info.offset);
                        ob.limit(info.offset + info.size);
                        ob.order(ByteOrder.LITTLE_ENDIAN);
                        int samples = info.size / 2;
                        int frames = samples / Math.max(1, ch);
                        for (int f = 0; f < frames; f++) {
                            float l = ob.getShort() / 32768f;
                            float r = (ch >= 2) ? (ob.getShort() / 32768f) : l;
                            for (int extra = 2; extra < ch; extra++) ob.getShort();
                            accum[accumFrames * 2] = l;
                            accum[accumFrames * 2 + 1] = r;
                            accumFrames++;
                            if (accumFrames == BLOCK_FRAMES) {
                                double playSec = curUs / 1_000_000.0;
                                pushThroughSonicAndTrack(accum, BLOCK_FRAMES, sonicBlock, outFloat, outPcm, playSec, true);
                                accumFrames = 0;
                            }
                        }
                        if (info.presentationTimeUs >= 0) curUs = info.presentationTimeUs;
                    }
                    dec.releaseOutputBuffer(outIdx, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        notifyComplete();
                        break;
                    }
                } else if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    MediaFormat of = dec.getOutputFormat();
                    int newSr = of.containsKey(MediaFormat.KEY_SAMPLE_RATE) ? of.getInteger(MediaFormat.KEY_SAMPLE_RATE) : sr;
                    ch = of.containsKey(MediaFormat.KEY_CHANNEL_COUNT) ? of.getInteger(MediaFormat.KEY_CHANNEL_COUNT) : ch;
                    if (newSr != sr) {
                        sr = newSr;
                        synchronized (sonic) {
                            sonic.configure(sr);
                            sonic.setSpeed(curSpeed);
                            sonic.setPitch(curPitch);
                        }
                        spatialDsp.configure(sr, BLOCK_FRAMES, proConfig);
                        try { if (track != null) { track.stop(); track.release(); } } catch (Throwable ignored) {}
                        buildTrack();
                        if (playing && track != null) {
                            try { track.play(); } catch (Exception ignored) {}
                        }
                    }
                }
            }
        } catch (Throwable t) {
            if (!released) notifyError();
        }
    }

    private void notifyComplete() {
        playing = false;
        final OnCompletionListener cb = onDone;
        if (cb != null && !released) {
            main.post(new Runnable() {
                @Override
                public void run() {
                    if (!released) cb.onCompletion(Mm8D.this);
                }
            });
        }
    }

    private void notifyError() {
        playing = false;
        final OnErrorListener cb = onErr;
        if (cb != null && !released) {
            main.post(new Runnable() {
                @Override
                public void run() {
                    if (!released) cb.onError(Mm8D.this, MEDIA_ERROR_UNKNOWN, 0);
                }
            });
        }
    }
}
