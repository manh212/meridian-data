package com.apk.radio;

import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.media.MediaMuxer;

import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Encodes the PCM that the player is about to send to the speaker into AAC (.m4a).
 * Audio arrives on the player thread; encoding happens on its own thread so playback never waits.
 * If the stream changes sample rate or channel count, the recording continues in a new part file.
 */
final class AacRecorder {
    interface Listener { void onFinished(List<File> parts); }

    private static final String TAG = "AacRecorder";
    private static final int QUEUE_LIMIT = 400;
    private static final java.util.concurrent.atomic.AtomicInteger OPEN = new java.util.concurrent.atomic.AtomicInteger();

    /** Recorders that are still writing (the service stays alive until they finish). */
    static int openCount() { return OPEN.get(); }

    private static final class Chunk {
        final byte[] data; final int rate; final int channels; final boolean floating; final boolean end;
        Chunk(byte[] d, int r, int c, boolean f, boolean e) { data = d; rate = r; channels = c; floating = f; end = e; }
    }

    private final File folder;
    private final String baseName;
    private final LinkedBlockingQueue<Chunk> queue = new LinkedBlockingQueue<>();
    private final List<File> parts = new ArrayList<>();
    private final Thread worker;
    private volatile boolean closed;
    private volatile int rate, channels; private volatile boolean floating;
    private volatile long dropped;
    private final long startedAt = System.currentTimeMillis();
    private Listener listener;

    // encoder state (worker thread only)
    private MediaCodec codec; private MediaMuxer muxer; private int track = -1; private boolean muxing;
    private long samplesWritten; private int partRate, partChannels; private File partFile; private long partBytes;

    AacRecorder(File folder, String baseName) {
        this.folder = folder; this.baseName = baseName;
        OPEN.incrementAndGet();
        worker = new Thread(this::loop, "aac-recorder");
        worker.start();
    }

    long elapsedMs() { return System.currentTimeMillis() - startedAt; }

    /** Called when the audio format becomes known or changes (TeeAudioProcessor.flush). */
    void format(int sampleRate, int channelCount, boolean pcmFloat) {
        rate = sampleRate; channels = channelCount; floating = pcmFloat;
    }

    /** Copies the buffer; never blocks the caller. */
    void write(ByteBuffer buffer) {
        if (closed || rate <= 0 || channels <= 0) return;
        int n = buffer.remaining();
        if (n == 0) return;
        if (queue.size() >= QUEUE_LIMIT) { dropped++; return; }
        byte[] copy = new byte[n];
        buffer.duplicate().get(copy);
        queue.offer(new Chunk(copy, rate, channels, floating, false));
    }

    /** Finishes the file(s); the listener runs on the recorder thread when everything is written. */
    void close(Listener done) {
        if (closed) return;
        listener = done; closed = true;
        queue.offer(new Chunk(new byte[0], 0, 0, false, true));
    }

    private void loop() {
        try {
            while (true) {
                Chunk c = queue.poll(500, TimeUnit.MILLISECONDS);
                if (c == null) { drain(false); continue; }
                if (c.end) break;
                int outChannels = Math.min(2, c.channels);
                if (codec == null || c.rate != partRate || outChannels != partChannels) {
                    finishPart();
                    startPart(c.rate, outChannels);
                }
                feed(toPcm16(c, outChannels));
            }
            finishPart();
        } catch (Throwable t) {
            RadioDiagnostics.log("AacRecorder", "recording stopped: " + t.getClass().getSimpleName());
            try { finishPart(); } catch (Throwable ignored) {}
        }
        if (dropped > 0) RadioDiagnostics.log("AacRecorder", "dropped chunks: " + dropped);
        OPEN.decrementAndGet();
        Listener l = listener;
        if (l != null) l.onFinished(new ArrayList<>(parts));
    }

    private static byte[] toPcm16(Chunk c, int outChannels) { return pcm16(c.data, c.channels, c.floating, outChannels); }

    /** 16-bit or float PCM (any channel count) to 16-bit little-endian PCM with at most outChannels channels. */
    static byte[] pcm16(byte[] data, int channels, boolean floating, int outChannels) {
        int inBytes = floating ? 4 : 2;
        int frames = data.length / (inBytes * channels);
        ByteBuffer in = ByteBuffer.wrap(data).order(ByteOrder.nativeOrder());
        ByteBuffer out = ByteBuffer.allocate(frames * outChannels * 2).order(ByteOrder.LITTLE_ENDIAN);
        for (int f = 0; f < frames; f++) {
            int base = f * channels * inBytes;
            for (int ch = 0; ch < outChannels; ch++) {
                int at = base + ch * inBytes;
                short s;
                if (floating) {
                    float v = in.getFloat(at);
                    if (v > 1f) v = 1f; else if (v < -1f) v = -1f;
                    s = (short) (v * 32767f);
                } else s = in.getShort(at);
                out.putShort(s);
            }
        }
        return out.array();
    }

    private void startPart(int sampleRate, int outChannels) throws Exception {
        if (!folder.exists() && !folder.mkdirs()) throw new IllegalStateException("Không tạo được thư mục ghi âm");
        String suffix = parts.isEmpty() ? "" : " (phần " + (parts.size() + 1) + ")";
        partFile = new File(folder, baseName + suffix + ".m4a");
        int i = 2;
        while (partFile.exists()) partFile = new File(folder, baseName + suffix + " " + (i++) + ".m4a");
        MediaFormat format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, outChannels);
        format.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC);
        format.setInteger(MediaFormat.KEY_BIT_RATE, outChannels == 1 ? 64_000 : 128_000);
        format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 64 * 1024);
        codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC);
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
        codec.start();
        muxer = new MediaMuxer(partFile.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
        track = -1; muxing = false; samplesWritten = 0; partBytes = 0;
        partRate = sampleRate; partChannels = outChannels;
    }

    private void feed(byte[] pcm) {
        int offset = 0;
        while (offset < pcm.length) {
            int index = codec.dequeueInputBuffer(10_000);
            if (index < 0) { drain(false); continue; }
            ByteBuffer input = codec.getInputBuffer(index);
            if (input == null) continue;
            input.clear();
            int n = Math.min(input.remaining(), pcm.length - offset);
            n -= n % (2 * partChannels);
            if (n <= 0) { codec.queueInputBuffer(index, 0, 0, pts(), 0); break; }
            input.put(pcm, offset, n);
            codec.queueInputBuffer(index, 0, n, pts(), 0);
            samplesWritten += n / (2 * partChannels);
            offset += n;
            drain(false);
        }
    }

    private long pts() { return samplesWritten * 1_000_000L / Math.max(1, partRate); }

    private void drain(boolean untilEnd) {
        if (codec == null) return;
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        int idle = 0;
        while (true) {
            int index = codec.dequeueOutputBuffer(info, untilEnd ? 10_000 : 0);
            if (index == MediaCodec.INFO_TRY_AGAIN_LATER) {
                if (!untilEnd || ++idle > 300) return; // tối đa khoảng 3 giây chờ phần cuối
                continue;
            }
            idle = 0;
            if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                track = muxer.addTrack(codec.getOutputFormat());
                muxer.start(); muxing = true;
                continue;
            }
            if (index < 0) continue;
            ByteBuffer out = codec.getOutputBuffer(index);
            boolean config = (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0;
            if (out != null && info.size > 0 && muxing && !config) {
                out.position(info.offset); out.limit(info.offset + info.size);
                muxer.writeSampleData(track, out, info);
                partBytes += info.size;
            }
            codec.releaseOutputBuffer(index, false);
            if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) return;
        }
    }

    private void finishPart() {
        if (codec == null) return;
        try {
            int index;
            long waited = 0;
            while ((index = codec.dequeueInputBuffer(10_000)) < 0 && waited < 2_000) { drain(false); waited += 10; }
            if (index >= 0) codec.queueInputBuffer(index, 0, 0, pts(), MediaCodec.BUFFER_FLAG_END_OF_STREAM);
            drain(true);
        } catch (Throwable t) { RadioDiagnostics.log("AacRecorder", "finish: " + t.getClass().getSimpleName()); }
        try { codec.stop(); } catch (Throwable ignored) {}
        try { codec.release(); } catch (Throwable ignored) {}
        boolean ok = false;
        try { if (muxing && partBytes > 0) { muxer.stop(); ok = true; } } catch (Throwable t) { RadioDiagnostics.log("AacRecorder", "muxer: " + t.getClass().getSimpleName()); }
        try { muxer.release(); } catch (Throwable ignored) {}
        if (ok) parts.add(partFile);
        else if (partFile != null && partFile.exists() && !partFile.delete()) RadioDiagnostics.log("AacRecorder", "could not delete empty part");
        codec = null; muxer = null; muxing = false; partFile = null;
    }
}
