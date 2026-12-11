package com.khiemthi.dienthoai;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.os.Handler;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Reads a recording or a spoken sentence into samples, passes it through the phone line, and plays it. */
final class PhoneVoice {
    private PhoneVoice() {}

    /** Mono 16-bit samples of a sound file (WAV from the voice engine, or a recording such as m4a or mp3), or null. */
    static PhoneLineDsp.Pcm decode(String path) {
        try {
            PhoneLineDsp.Pcm wav = readWav(new File(path));
            if (wav != null) return wav;
        } catch (Exception ignored) {}
        MediaExtractor ex = new MediaExtractor();
        MediaCodec codec = null;
        try {
            ex.setDataSource(path);
            int track = -1;
            MediaFormat f = null;
            for (int i = 0; i < ex.getTrackCount(); i++) {
                MediaFormat t = ex.getTrackFormat(i);
                String mime = t.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("audio/")) { track = i; f = t; break; }
            }
            if (track < 0) return null;
            ex.selectTrack(track);
            int rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE), channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
            codec = MediaCodec.createDecoderByType(f.getString(MediaFormat.KEY_MIME));
            codec.configure(f, null, null, 0);
            codec.start();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            boolean inDone = false, outDone = false;
            int encoding = AudioFormat.ENCODING_PCM_16BIT;
            long guard = System.currentTimeMillis() + 60_000;
            while (!outDone && System.currentTimeMillis() < guard) {
                if (!inDone) {
                    int in = codec.dequeueInputBuffer(10_000);
                    if (in >= 0) {
                        ByteBuffer b = codec.getInputBuffer(in);
                        int n = b == null ? -1 : ex.readSampleData(b, 0);
                        if (n < 0) { codec.queueInputBuffer(in, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inDone = true; }
                        else { codec.queueInputBuffer(in, 0, n, ex.getSampleTime(), 0); ex.advance(); }
                    }
                }
                int o = codec.dequeueOutputBuffer(info, 10_000);
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    MediaFormat of = codec.getOutputFormat();
                    rate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                    channels = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                    if (of.containsKey("pcm-encoding")) encoding = of.getInteger("pcm-encoding");
                } else if (o >= 0) {
                    ByteBuffer b = codec.getOutputBuffer(o);
                    if (b != null && info.size > 0) {
                        byte[] chunk = new byte[info.size];
                        b.position(info.offset);
                        b.get(chunk);
                        out.write(chunk, 0, chunk.length);
                    }
                    codec.releaseOutputBuffer(o, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outDone = true;
                }
            }
            return toMono(out.toByteArray(), channels, encoding == AudioFormat.ENCODING_PCM_FLOAT ? 32 : 16, true, rate);
        } catch (Exception e) {
            return null;
        } finally {
            if (codec != null) { try { codec.stop(); } catch (Exception ignored) {} codec.release(); }
            ex.release();
        }
    }

    /** Plain PCM WAV, as the voice engine writes it. Null when the file is anything else. */
    static PhoneLineDsp.Pcm readWav(File f) throws Exception {
        byte[] all;
        try (InputStream in = new FileInputStream(f)) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
            all = o.toByteArray();
        }
        return parseWav(all);
    }

    static PhoneLineDsp.Pcm parseWav(byte[] all) {
        if (all.length < 12 || !"RIFF".equals(new String(all, 0, 4, java.nio.charset.StandardCharsets.US_ASCII))
                || !"WAVE".equals(new String(all, 8, 4, java.nio.charset.StandardCharsets.US_ASCII))) return null;
        ByteBuffer b = ByteBuffer.wrap(all).order(ByteOrder.LITTLE_ENDIAN);
        int pos = 12, format = 0, channels = 1, rate = 0, bits = 16;
        while (pos + 8 <= all.length) {
            String id = new String(all, pos, 4, java.nio.charset.StandardCharsets.US_ASCII);
            int size = b.getInt(pos + 4);
            int body = pos + 8;
            if (size < 0) return null;
            if ("fmt ".equals(id) && size >= 16) {
                format = b.getShort(body) & 0xffff;
                channels = b.getShort(body + 2);
                rate = b.getInt(body + 4);
                bits = b.getShort(body + 14);
            } else if ("data".equals(id)) {
                if ((format != 1 && format != 3) || rate <= 0 || channels <= 0) return null;
                int len = Math.min(size, all.length - body);
                byte[] data = new byte[Math.max(0, len)];
                System.arraycopy(all, body, data, 0, data.length);
                if (format == 1 && bits != 16) return null;
                return toMono(data, channels, format == 3 ? 32 : 16, format == 3, rate);
            }
            pos = body + size + (size & 1);
        }
        return null;
    }

    private static PhoneLineDsp.Pcm toMono(byte[] data, int channels, int bits, boolean floatIfWide, int rate) {
        ByteBuffer b = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        int bytes = bits / 8, frames = data.length / (bytes * Math.max(1, channels));
        short[] s = new short[frames];
        for (int i = 0; i < frames; i++) {
            double sum = 0;
            for (int c = 0; c < channels; c++) {
                int at = (i * channels + c) * bytes;
                sum += bits == 32 && floatIfWide ? b.getFloat(at) * 32767.0 : b.getShort(at);
            }
            s[i] = (short) Math.max(-32768, Math.min(32767, Math.round(sum / channels)));
        }
        return new PhoneLineDsp.Pcm(s, rate);
    }

    /** One sound at a time through the given sound path; tells when it is done. */
    static final class Player {
        private final Handler main;
        private AudioTrack track;
        private Runnable done;
        private int session;

        Player(Handler main) { this.main = main; }

        boolean play(PhoneLineDsp.Pcm pcm, int usage, float volume, Runnable then) {
            stop();
            if (pcm == null || pcm.data.length == 0) return false;
            try {
                int bytes = pcm.data.length * 2;
                track = new AudioTrack.Builder()
                        .setAudioAttributes(new AudioAttributes.Builder().setUsage(usage).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                        .setAudioFormat(new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(pcm.rate)
                                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                        .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(bytes).build();
                track.write(pcm.data, 0, pcm.data.length);
                track.setVolume(Math.max(0f, Math.min(1f, volume)));
                int mine = ++session;
                done = then;
                Runnable finish = () -> { if (mine == session) finished(); };
                track.setNotificationMarkerPosition(Math.max(1, pcm.data.length - 1));
                track.setPlaybackPositionUpdateListener(new AudioTrack.OnPlaybackPositionUpdateListener() {
                    @Override public void onMarkerReached(AudioTrack t) { main.post(finish); }
                    @Override public void onPeriodicNotification(AudioTrack t) {}
                }, main);
                main.postDelayed(finish, pcm.ms() + 600);   // in case the marker never comes
                track.play();
                return true;
            } catch (Exception e) {
                release();
                return false;
            }
        }

        private void finished() {
            Runnable r = done;
            done = null;
            session++;
            release();
            if (r != null) r.run();
        }

        /** Stops without telling. */
        void stop() {
            session++;
            done = null;
            release();
        }

        private void release() {
            if (track != null) {
                try { track.stop(); } catch (Exception ignored) {}
                track.release();
                track = null;
            }
        }
    }
}
