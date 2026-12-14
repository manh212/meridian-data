package com.audiobook.blind;

import de.sciss.jump3r.mp3.MP3Data;
import de.sciss.jump3r.mp3.VBRTag;
import de.sciss.jump3r.mpg.Common;
import de.sciss.jump3r.mpg.Interface;
import de.sciss.jump3r.mpg.MPGLib;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.util.List;

/**
 * Đọc song ngữ chồng tiếng (bản 2.6): giọng gốc chạy trước, sau khoảng cách đã chọn giọng dịch chạy cùng lúc đè lên.
 * Dùng khi xuất bản tin ra MP3: giải mã các đoạn (MP3 hoặc WAV) về PCM 24 kHz một kênh, trộn hai đường rồi mã hóa lại.
 */
final class Mix {
    static final int RATE = 24000;

    private Mix() { }

    /** PCM 16 bit, 24 kHz, một kênh của một tệp âm thanh (WAV hoặc MP3). */
    static short[] pcm(File f) throws IOException {
        byte[] b = Files.readAllBytes(f.toPath());
        if (b.length >= 12 && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F') {
            byte[] p = WavAudio.normalize(b);
            short[] out = new short[p.length / 2];
            for (int i = 0; i < out.length; i++) out[i] = (short) ((p[2 * i] & 255) | (p[2 * i + 1] << 8));
            return out;
        }
        return mp3(b);
    }

    /** Giải mã MP3 (bỏ thẻ ID3), trộn về một kênh và đổi tần số lấy mẫu về 24 kHz. */
    static short[] mp3(byte[] b) throws IOException {
        int start = 0;
        while (start + 10 <= b.length && b[start] == 'I' && b[start + 1] == 'D' && b[start + 2] == '3') {
            int size = ((b[start + 6] & 127) << 21) | ((b[start + 7] & 127) << 14) | ((b[start + 8] & 127) << 7) | (b[start + 9] & 127);
            start += 10 + size + ((b[start + 5] & 0x10) != 0 ? 10 : 0);
        }
        MPGLib lib = new MPGLib();
        Interface in = new Interface();
        Common common = new Common();
        VBRTag tag = new VBRTag();
        lib.setModules(in, common);
        in.setModules(tag, common);
        MPGLib.mpstr_tag mp = lib.hip_decode_init();
        MP3Data data = new MP3Data();
        short[] l = new short[8192], r = new short[8192];
        ShortList out = new ShortList();
        int rate = 0, channels = 1;
        byte[] chunk = new byte[4096];
        try {
            for (int pos = start; pos < b.length; pos += chunk.length) {
                if (Thread.currentThread().isInterrupted()) throw new java.io.InterruptedIOException();
                int len = Math.min(chunk.length, b.length - pos);
                System.arraycopy(b, pos, chunk, 0, len);
                int n = lib.hip_decode1_headers(mp, chunk, len, l, r, data);
                // Lần nạp đầu có thể chỉ đọc đầu khung (trả 0): gọi tiếp một lần để giải mã phần đã nạp.
                if (n == 0) n = lib.hip_decode1_headers(mp, chunk, 0, l, r, data);
                while (n > 0) {
                    if (data.header_parsed) { rate = data.samplerate; channels = data.stereo; }
                    for (int i = 0; i < n; i++) out.add(channels > 1 ? (short) ((l[i] + r[i]) / 2) : l[i]);
                    n = lib.hip_decode1_headers(mp, chunk, 0, l, r, data);
                }
                if (n < 0 && out.size == 0 && pos > start + 64 * 1024) throw new IOException("Tệp MP3 hỏng.");
            }
        } finally { lib.hip_decode_exit(mp); }
        if (data.header_parsed) rate = data.samplerate;
        if (rate <= 0) throw new IOException("Không đọc được tệp MP3.");
        return resample(out.toArray(), rate);
    }

    static short[] resample(short[] s, int rate) {
        if (rate == RATE || s.length == 0) return s;
        int count = (int) ((long) s.length * RATE / rate);
        short[] out = new short[count];
        for (int n = 0; n < count; n++) {
            double x = (double) n * rate / RATE;
            int a = Math.min((int) x, s.length - 1), c = Math.min(a + 1, s.length - 1);
            double f = x - a;
            out[n] = (short) Math.round(s[a] * (1 - f) + s[c] * f);
        }
        return out;
    }

    static short[] join(List<File> files) throws IOException {
        ShortList all = new ShortList();
        for (File f : files) for (short v : pcm(f)) all.add(v);
        return all.toArray();
    }

    /** Trộn: đường gốc a từ đầu, đường dịch b bắt đầu sau gapMs; mỗi đường một mức âm lượng, chặn tràn biên. */
    static short[] overlay(short[] a, short[] b, int gapMs, float va, float vb) {
        int offset = (int) ((long) gapMs * RATE / 1000);
        int len = Math.max(a.length, b.length == 0 ? 0 : offset + b.length);
        short[] out = new short[len];
        for (int i = 0; i < len; i++) {
            double v = 0;
            if (i < a.length) v += a[i] * va;
            int j = i - offset;
            if (j >= 0 && j < b.length) v += b[j] * vb;
            out[i] = (short) Math.max(-32768, Math.min(32767, Math.round(v)));
        }
        return out;
    }

    /** Ghép các đoạn gốc và các đoạn dịch thành một tệp MP3 đọc chồng tiếng. */
    static void overlayMp3(List<File> original, List<File> translated, int gapMs, float va, float vb, File mp3) throws IOException {
        short[] mixed = overlay(join(original), join(translated), gapMs, va, vb);
        File raw = new File(mp3.getPath() + ".pcm");
        try {
            try (OutputStream o = new FileOutputStream(raw)) {
                byte[] buf = new byte[mixed.length * 2];
                for (int i = 0; i < mixed.length; i++) { buf[2 * i] = (byte) mixed[i]; buf[2 * i + 1] = (byte) (mixed[i] >> 8); }
                o.write(buf);
            }
            Mp3Audio.encode(raw, mp3, RATE, 40);
        } finally { //noinspection ResultOfMethodCallIgnored
            raw.delete(); }
    }

    private static final class ShortList {
        short[] a = new short[1 << 16];
        int size;
        void add(short v) {
            if (size == a.length) a = java.util.Arrays.copyOf(a, a.length * 2);
            a[size++] = v;
        }
        short[] toArray() { return java.util.Arrays.copyOf(a, size); }
    }
}
