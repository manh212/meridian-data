package com.ngocnhi.meridianmusic;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.util.Arrays;
import java.util.List;

/**
 * Đọc, ghi thông tin bài hát (thẻ ID3v2) trong tệp MP3.
 * Giữ nguyên ảnh bìa, lời bài hát và các thẻ khác đã có trong tệp.
 */
public class MmTag {

    /** Thông tin một bài. Chuỗi rỗng là để trống. */
    public static class Meta {
        public String title = "", artist = "", composer = "", album = "", albumArtist = "", year = "", genre = "", track = "";
        public String lyrics = "";
        public String source = "";
        /** Địa chỉ ảnh bìa tìm được trên mạng (nếu có). */
        public String artUrl = "";
        /** Ảnh bìa mới sẽ ghi vào tệp (null: giữ ảnh cũ). */
        public byte[] art;
        /** Tệp đã có ảnh bìa. */
        public boolean hasArt;
        /** Mức cân bằng âm lượng ReplayGain (dB), NaN nếu không có thẻ. */
        public float replayGainDb = Float.NaN;

        public Meta copy() {
            Meta m = new Meta();
            m.title = title;
            m.artist = artist;
            m.composer = composer;
            m.albumArtist = albumArtist;
            m.lyrics = lyrics;
            m.artUrl = artUrl;
            m.art = art;
            m.hasArt = hasArt;
            m.replayGainDb = replayGainDb;
            m.album = album;
            m.year = year;
            m.genre = genre;
            m.track = track;
            m.source = source;
            return m;
        }

        /** Đọc thành câu ngắn cho trình đọc màn hình. */
        public String spoken() {
            StringBuilder sb = new StringBuilder(title);
            if (artist.length() > 0) sb.append(", ").append(artist);
            if (composer.length() > 0) sb.append(", sáng tác ").append(composer);
            if (album.length() > 0) sb.append(", album ").append(album);
            if (year.length() > 0) sb.append(", năm ").append(year);
            if (genre.length() > 0) sb.append(", ").append(genre);
            return sb.toString();
        }
    }

    /** Các khung thẻ do ứng dụng ghi (khung khác được giữ nguyên). */
    private static final List<String> OURS = Arrays.asList("TIT2", "TPE1", "TCOM", "TALB", "TPE2", "USLT", "TYER", "TDRC", "TCON", "TRCK");

    public static boolean isMp3(String path) {
        return path != null && path.toLowerCase(java.util.Locale.ROOT).endsWith(".mp3");
    }

    // =====================================================================
    //  ĐỌC
    // =====================================================================

    private static final java.util.Map<String, Float> rgCache = new java.util.concurrent.ConcurrentHashMap<>();

    /** Đọc nhanh mức ReplayGain (dB) của tệp (có cache). Trả về Float.NaN nếu không có thẻ. */
    public static float replayGainDb(File f) {
        if (f == null || !f.isFile()) return Float.NaN;
        String k = f.getAbsolutePath();
        Float cached = rgCache.get(k);
        if (cached != null) return cached;
        float db = read(f).replayGainDb;
        if (rgCache.size() > 1000) rgCache.clear();
        rgCache.put(k, db);
        return db;
    }

    /** Đọc thông tin bài hát từ MP3 (ID3v2, hỗ trợ Unsynchronization), FLAC, OGG/OPUS và M4A/MP4. */
    public static Meta read(File f) {
        Meta m = new Meta();
        if (f == null || !f.isFile()) return m;
        String name = f.getName().toLowerCase(java.util.Locale.ROOT);
        if (name.endsWith(".flac")) { readFlac(f, m); return m; }
        if (name.endsWith(".ogg") || name.endsWith(".oga") || name.endsWith(".opus")) { readOggVorbis(f, m); return m; }
        if (name.endsWith(".m4a") || name.endsWith(".m4b") || name.endsWith(".mp4")) { readMp4(f, m); return m; }
        RandomAccessFile raf = null;
        try {
            raf = new RandomAccessFile(f, "r");
            byte[] h = new byte[10];
            raf.readFully(h);
            if (h[0] != 'I' || h[1] != 'D' || h[2] != '3') return m;
            int ver = h[3];
            if (ver != 3 && ver != 4) return m;
            boolean unsync = (h[5] & 0x80) != 0;
            int size = syncsafe(h, 6);
            if (size <= 0 || size > 32 * 1024 * 1024) return m;
            byte[] body = new byte[size];
            raf.readFully(body);
            if (unsync) body = unsyncDecode(body);
            int pos = skipExtHeader(body, ver, h[5]);
            float albumGain = Float.NaN;
            while (pos + 10 <= body.length) {
                String id = new String(body, pos, 4, "ISO-8859-1");
                if (id.charAt(0) == 0) break;
                int fs = ver == 4 ? syncsafe(body, pos + 4) : int32(body, pos + 4);
                if (fs <= 0 || pos + 10 + fs > body.length) break;
                if (id.equals("APIC")) m.hasArt = true;
                else if (id.equals("USLT") && m.lyrics.length() == 0) m.lyrics = decodeLyrics(body, pos + 10, fs);
                else if (id.equals("TXXX")) {
                    String[] kv = decodeTxxx(body, pos + 10, fs);
                    if (kv != null) {
                        String kk = kv[0].toUpperCase(java.util.Locale.ROOT);
                        if (kk.equals("REPLAYGAIN_TRACK_GAIN")) m.replayGainDb = parseGainDb(kv[1]);
                        else if (kk.equals("REPLAYGAIN_ALBUM_GAIN") && Float.isNaN(albumGain)) albumGain = parseGainDb(kv[1]);
                    }
                } else if (id.startsWith("T")) {
                    String v = decodeText(body, pos + 10, fs);
                    if (id.equals("TIT2")) m.title = v;
                    else if (id.equals("TPE1")) m.artist = v;
                    else if (id.equals("TCOM")) m.composer = v;
                    else if (id.equals("TALB")) m.album = v;
                    else if (id.equals("TPE2")) m.albumArtist = v;
                    else if (id.equals("TYER") || id.equals("TDRC")) m.year = v.length() > 4 ? v.substring(0, 4) : v;
                    else if (id.equals("TCON")) m.genre = cleanGenre(v);
                    else if (id.equals("TRCK")) m.track = v;
                }
                pos += 10 + fs;
            }
            if (Float.isNaN(m.replayGainDb) && !Float.isNaN(albumGain)) m.replayGainDb = albumGain;
        } catch (Exception ignored) {
        } finally {
            close(raf);
        }
        return m;
    }

    private static byte[] unsyncDecode(byte[] in) {
        ByteArrayOutputStream bo = new ByteArrayOutputStream(in.length);
        for (int i = 0; i < in.length; i++) {
            bo.write(in[i]);
            if ((in[i] & 0xFF) == 0xFF && i + 1 < in.length && in[i + 1] == 0x00) i++;
        }
        return bo.toByteArray();
    }

    private static String[] decodeTxxx(byte[] b, int off, int len) {
        if (len < 2) return null;
        int enc = b[off] & 0xFF;
        try {
            if (enc == 0 || enc == 3) {
                String cs = enc == 3 ? "UTF-8" : "ISO-8859-1";
                int z = -1;
                for (int i = off + 1; i < off + len; i++) { if (b[i] == 0) { z = i; break; } }
                if (z < 0) return null;
                String k = new String(b, off + 1, z - off - 1, cs).trim();
                String v = new String(b, z + 1, off + len - z - 1, cs).replace("\0", "").trim();
                return new String[]{k, v};
            } else if (enc == 1 || enc == 2) {
                String cs = enc == 1 ? "UTF-16" : "UTF-16BE";
                int z = -1;
                for (int i = off + 1; i + 1 < off + len; i += 2) {
                    if (b[i] == 0 && b[i + 1] == 0) { z = i; break; }
                }
                if (z < 0) return null;
                String k = new String(b, off + 1, z - off - 1, cs).trim();
                String v = new String(b, z + 2, Math.max(0, off + len - z - 2), cs).replace("\0", "").trim();
                return new String[]{k, v};
            }
        } catch (Exception ignored) {}
        return null;
    }

    private static float parseGainDb(String raw) {
        if (raw == null) return Float.NaN;
        String s = raw.trim().toLowerCase(java.util.Locale.ROOT).replace("db", "").replace(',', '.').trim();
        try {
            float v = Float.parseFloat(s);
            return Math.max(-24f, Math.min(12f, v));
        } catch (Exception e) {
            return Float.NaN;
        }
    }

    private static void applyVorbisComment(String kv, Meta m, float[] albumGain) {
        int eq = kv.indexOf('=');
        if (eq <= 0) return;
        String k = kv.substring(0, eq).trim().toUpperCase(java.util.Locale.ROOT);
        String v = kv.substring(eq + 1).trim();
        if (v.isEmpty()) return;
        if (k.equals("TITLE") && m.title.isEmpty()) m.title = v;
        else if (k.equals("ARTIST") && m.artist.isEmpty()) m.artist = v;
        else if (k.equals("COMPOSER") && m.composer.isEmpty()) m.composer = v;
        else if (k.equals("ALBUM") && m.album.isEmpty()) m.album = v;
        else if (k.equals("ALBUMARTIST") && m.albumArtist.isEmpty()) m.albumArtist = v;
        else if ((k.equals("DATE") || k.equals("YEAR")) && m.year.isEmpty()) m.year = v.length() > 4 ? v.substring(0, 4) : v;
        else if (k.equals("GENRE") && m.genre.isEmpty()) m.genre = v;
        else if (k.equals("TRACKNUMBER") && m.track.isEmpty()) m.track = v;
        else if ((k.equals("LYRICS") || k.equals("UNSYNCEDLYRICS")) && m.lyrics.isEmpty()) m.lyrics = v;
        else if (k.equals("REPLAYGAIN_TRACK_GAIN")) m.replayGainDb = parseGainDb(v);
        else if (k.equals("REPLAYGAIN_ALBUM_GAIN") && Float.isNaN(albumGain[0])) albumGain[0] = parseGainDb(v);
    }

    private static int le32(byte[] b, int o) {
        return (b[o] & 0xFF) | ((b[o + 1] & 0xFF) << 8) | ((b[o + 2] & 0xFF) << 16) | ((b[o + 3] & 0xFF) << 24);
    }

    private static void parseVorbisBlock(byte[] block, int off, int end, Meta m) {
        if (off + 4 > end) return;
        int vLen = le32(block, off);
        off += 4;
        if (vLen < 0 || off + vLen + 4 > end) return;
        off += vLen;
        int count = le32(block, off);
        off += 4;
        float[] albumGain = {Float.NaN};
        for (int i = 0; i < count && off + 4 <= end; i++) {
            int len = le32(block, off);
            off += 4;
            if (len < 0 || off + len > end) break;
            try {
                applyVorbisComment(new String(block, off, len, "UTF-8"), m, albumGain);
            } catch (Exception ignored) {}
            off += len;
        }
        if (Float.isNaN(m.replayGainDb) && !Float.isNaN(albumGain[0])) m.replayGainDb = albumGain[0];
    }

    private static void readFlac(File f, Meta m) {
        RandomAccessFile raf = null;
        try {
            raf = new RandomAccessFile(f, "r");
            byte[] magic = new byte[4];
            raf.readFully(magic);
            if (magic[0] != 'f' || magic[1] != 'L' || magic[2] != 'a' || magic[3] != 'C') return;
            boolean last = false;
            byte[] bh = new byte[4];
            while (!last) {
                raf.readFully(bh);
                last = (bh[0] & 0x80) != 0;
                int type = bh[0] & 0x7F;
                int len = ((bh[1] & 0xFF) << 16) | ((bh[2] & 0xFF) << 8) | (bh[3] & 0xFF);
                if (len < 0 || len > 16 * 1024 * 1024) break;
                if (type == 4) {
                    byte[] blk = new byte[len];
                    raf.readFully(blk);
                    parseVorbisBlock(blk, 0, len, m);
                } else {
                    if (type == 6) m.hasArt = true;
                    raf.skipBytes(len);
                }
            }
        } catch (Exception ignored) {
        } finally {
            close(raf);
        }
    }

    private static void readOggVorbis(File f, Meta m) {
        InputStream in = null;
        try {
            in = new FileInputStream(f);
            byte[] buf = new byte[(int) Math.min(f.length(), 128 * 1024)];
            int n = in.read(buf);
            if (n < 16) return;
            for (int i = 0; i < n - 12; i++) {
                if (buf[i] == 3 && buf[i + 1] == 'v' && buf[i + 2] == 'o' && buf[i + 3] == 'r'
                        && buf[i + 4] == 'b' && buf[i + 5] == 'i' && buf[i + 6] == 's') {
                    parseVorbisBlock(buf, i + 7, n, m);
                    return;
                }
                if (buf[i] == 'O' && buf[i + 1] == 'p' && buf[i + 2] == 'u' && buf[i + 3] == 's'
                        && buf[i + 4] == 'T' && buf[i + 5] == 'a' && buf[i + 6] == 'g' && buf[i + 7] == 's') {
                    parseVorbisBlock(buf, i + 8, n, m);
                    return;
                }
            }
        } catch (Exception ignored) {
        } finally {
            try { if (in != null) in.close(); } catch (Exception ignored) {}
        }
    }

    private static void readMp4(File f, Meta m) {
        RandomAccessFile raf = null;
        try {
            raf = new RandomAccessFile(f, "r");
            scanMp4Atoms(raf, 0, raf.length(), m, 0);
        } catch (Exception ignored) {
        } finally {
            close(raf);
        }
    }

    private static void scanMp4Atoms(RandomAccessFile raf, long start, long end, Meta m, int depth) throws Exception {
        if (depth > 6) return;
        long pos = start;
        byte[] hdr = new byte[8];
        while (pos + 8 <= end) {
            raf.seek(pos);
            raf.readFully(hdr);
            long size = ((hdr[0] & 0xFFL) << 24) | ((hdr[1] & 0xFFL) << 16) | ((hdr[2] & 0xFFL) << 8) | (hdr[3] & 0xFFL);
            if (size == 0) size = end - pos;
            if (size < 8 || pos + size > end) break;
            String type = new String(hdr, 4, 4, "ISO-8859-1");
            long bodyStart = pos + 8;
            if (type.equals("moov") || type.equals("udta") || type.equals("ilst")) {
                scanMp4Atoms(raf, bodyStart, pos + size, m, depth + 1);
            } else if (type.equals("meta")) {
                scanMp4Atoms(raf, bodyStart + 4, pos + size, m, depth + 1);
            } else if (type.equals("covr")) {
                m.hasArt = true;
            } else if (type.equals("----")) {
                if (size < 2048) {
                    byte[] raw = new byte[(int) (size - 8)];
                    raf.seek(bodyStart);
                    raf.readFully(raw);
                    String txt = new String(raw, "UTF-8");
                    String low = txt.toLowerCase(java.util.Locale.ROOT);
                    if (low.contains("replaygain_track_gain")) {
                        String val = extractMp4DataText(raw);
                        if (!val.isEmpty()) m.replayGainDb = parseGainDb(val);
                    } else if (low.contains("replaygain_album_gain") && Float.isNaN(m.replayGainDb)) {
                        String val = extractMp4DataText(raw);
                        if (!val.isEmpty()) m.replayGainDb = parseGainDb(val);
                    }
                }
            } else if (depth >= 3 && size < 256 * 1024) {
                byte[] raw = new byte[(int) (size - 8)];
                raf.seek(bodyStart);
                raf.readFully(raw);
                String val = extractMp4DataText(raw);
                if (!val.isEmpty()) {
                    if (type.equals("©nam") && m.title.isEmpty()) m.title = val;
                    else if (type.equals("©ART") && m.artist.isEmpty()) m.artist = val;
                    else if (type.equals("©wrt") && m.composer.isEmpty()) m.composer = val;
                    else if (type.equals("©alb") && m.album.isEmpty()) m.album = val;
                    else if (type.equals("aART") && m.albumArtist.isEmpty()) m.albumArtist = val;
                    else if (type.equals("©day") && m.year.isEmpty()) m.year = val.length() > 4 ? val.substring(0, 4) : val;
                    else if (type.equals("©gen") && m.genre.isEmpty()) m.genre = val;
                    else if (type.equals("©lyr") && m.lyrics.isEmpty()) m.lyrics = val;
                }
            }
            pos += size;
        }
    }

    private static String extractMp4DataText(byte[] raw) {
        for (int i = 0; i + 16 <= raw.length; i++) {
            if (raw[i + 4] == 'd' && raw[i + 5] == 'a' && raw[i + 6] == 't' && raw[i + 7] == 'a') {
                int len = int32(raw, i);
                if (len > 16 && i + len <= raw.length) {
                    try {
                        return new String(raw, i + 16, len - 16, "UTF-8").trim();
                    } catch (Exception ignored) {}
                }
            }
        }
        return "";
    }

    // =====================================================================
    //  GHI
    // =====================================================================

    /**
     * Ghi thông tin vào tệp MP3. Ghi ra tệp tạm trước, xong mới chép đè,
     * nên lỗi giữa chừng không làm hỏng tệp gốc.
     */
    public static void write(File f, Meta m, File tmpDir) throws Exception {
        int ver = 3;
        long audioStart = 0;
        ByteArrayOutputStream keep = new ByteArrayOutputStream();
        RandomAccessFile raf = new RandomAccessFile(f, "r");
        try {
            byte[] h = new byte[10];
            if (raf.length() >= 10) raf.readFully(h);
            if (h[0] == 'I' && h[1] == 'D' && h[2] == '3') {
                int size = syncsafe(h, 6);
                audioStart = 10L + size + ((h[5] & 0x10) != 0 ? 10 : 0);
                int oldVer = h[3];
                if ((oldVer == 3 || oldVer == 4) && (h[5] & 0x80) == 0) {
                    ver = oldVer;
                    byte[] body = new byte[size];
                    raf.readFully(body);
                    int pos = skipExtHeader(body, ver, h[5]);
                    while (pos + 10 <= body.length) {
                        if (body[pos] == 0) break;
                        String id = new String(body, pos, 4, "ISO-8859-1");
                        int fs = ver == 4 ? syncsafe(body, pos + 4) : int32(body, pos + 4);
                        if (fs <= 0 || pos + 10 + fs > body.length) break;
                        boolean replace = OURS.contains(id) || (id.equals("APIC") && m.art != null);
                        if (!replace) keep.write(body, pos, 10 + fs); // giữ ảnh bìa, các thẻ khác
                        pos += 10 + fs;
                    }
                }
            }
        } finally {
            close(raf);
        }

        ByteArrayOutputStream frames = new ByteArrayOutputStream();
        textFrame(frames, ver, "TIT2", m.title);
        textFrame(frames, ver, "TPE1", m.artist);
        textFrame(frames, ver, "TCOM", m.composer);
        textFrame(frames, ver, "TALB", m.album);
        textFrame(frames, ver, "TPE2", m.albumArtist);
        textFrame(frames, ver, ver == 4 ? "TDRC" : "TYER", m.year);
        textFrame(frames, ver, "TCON", m.genre);
        textFrame(frames, ver, "TRCK", m.track);
        lyricsFrame(frames, ver, m.lyrics);
        if (m.art != null) artFrame(frames, ver, m.art);
        keep.writeTo(frames);
        byte[] fr = frames.toByteArray();
        int padding = 2048;
        int tagSize = fr.length + padding;

        File tmp = new File(tmpDir, "tag_" + System.currentTimeMillis() + ".tmp");
        OutputStream out = new FileOutputStream(tmp);
        InputStream in = null;
        try {
            byte[] head = {'I', 'D', '3', (byte) ver, 0, 0, 0, 0, 0, 0};
            putSyncsafe(head, 6, tagSize);
            out.write(head);
            out.write(fr);
            out.write(new byte[padding]);
            in = new FileInputStream(f);
            skipFully(in, audioStart);
            copy(in, out);
        } finally {
            close(in);
            close(out);
        }
        // Chép đè tệp gốc
        in = new FileInputStream(tmp);
        out = new FileOutputStream(f, false);
        try {
            copy(in, out);
        } finally {
            close(in);
            close(out);
            tmp.delete();
        }
    }

    private static void textFrame(ByteArrayOutputStream o, int ver, String id, String v) throws Exception {
        if (v == null || v.trim().length() == 0) return;
        v = v.trim();
        byte[] text;
        byte enc;
        if (ver == 4) {
            enc = 3; // UTF-8
            text = v.getBytes("UTF-8");
        } else {
            enc = 1; // UTF-16 có BOM, đọc được tiếng Việt
            text = v.getBytes("UTF-16"); // Java tự thêm BOM
        }
        int size = 1 + text.length;
        byte[] h = new byte[10];
        System.arraycopy(id.getBytes("ISO-8859-1"), 0, h, 0, 4);
        if (ver == 4) putSyncsafe(h, 4, size);
        else {
            h[4] = (byte) (size >>> 24);
            h[5] = (byte) (size >>> 16);
            h[6] = (byte) (size >>> 8);
            h[7] = (byte) size;
        }
        o.write(h);
        o.write(enc);
        o.write(text);
    }

    /** Khung lời bài hát (USLT), ngôn ngữ tiếng Việt. */
    private static void lyricsFrame(ByteArrayOutputStream o, int ver, String v) throws Exception {
        if (v == null || v.trim().length() == 0) return;
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        if (ver == 4) {
            b.write(3);
            b.write("vie".getBytes("ISO-8859-1"));
            b.write(0); // mô tả rỗng
            b.write(v.trim().getBytes("UTF-8"));
        } else {
            b.write(1);
            b.write("vie".getBytes("ISO-8859-1"));
            b.write(new byte[]{(byte) 0xFE, (byte) 0xFF, 0, 0}); // mô tả rỗng
            b.write(v.trim().getBytes("UTF-16"));
        }
        frame(o, ver, "USLT", b.toByteArray());
    }

    /** Khung ảnh bìa (APIC), loại ảnh mặt trước. */
    private static void artFrame(ByteArrayOutputStream o, int ver, byte[] img) throws Exception {
        boolean png = img.length > 4 && (img[0] & 0xff) == 0x89 && img[1] == 'P';
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        b.write(0);
        b.write((png ? "image/png" : "image/jpeg").getBytes("ISO-8859-1"));
        b.write(0);
        b.write(3); // bìa trước
        b.write(0); // mô tả rỗng
        b.write(img);
        frame(o, ver, "APIC", b.toByteArray());
    }

    private static void frame(ByteArrayOutputStream o, int ver, String id, byte[] body) throws Exception {
        byte[] h = new byte[10];
        System.arraycopy(id.getBytes("ISO-8859-1"), 0, h, 0, 4);
        int size = body.length;
        if (ver == 4) putSyncsafe(h, 4, size);
        else {
            h[4] = (byte) (size >>> 24);
            h[5] = (byte) (size >>> 16);
            h[6] = (byte) (size >>> 8);
            h[7] = (byte) size;
        }
        o.write(h);
        o.write(body);
    }

    private static String decodeLyrics(byte[] b, int off, int len) {
        try {
            int enc = b[off];
            int p = off + 4; // bỏ mã hoá và 3 chữ ngôn ngữ
            int end = off + len;
            // bỏ phần mô tả (kết thúc bằng 0 hoặc 00 00)
            if (enc == 1 || enc == 2) {
                while (p + 1 < end && !(b[p] == 0 && b[p + 1] == 0)) p += 2;
                p += 2;
            } else {
                while (p < end && b[p] != 0) p++;
                p++;
            }
            if (p >= end) return "";
            String cs = enc == 0 ? "ISO-8859-1" : enc == 1 ? "UTF-16" : enc == 2 ? "UTF-16BE" : "UTF-8";
            return new String(b, p, end - p, cs).replace("\u0000", "").trim();
        } catch (Exception e) {
            return "";
        }
    }

    // =====================================================================
    //  TIỆN ÍCH
    // =====================================================================

    private static int skipExtHeader(byte[] body, int ver, byte flags) {
        if ((flags & 0x40) == 0 || body.length < 4) return 0;
        int n = ver == 4 ? syncsafe(body, 0) : int32(body, 0) + 4;
        return Math.max(0, Math.min(n, body.length));
    }

    private static String decodeText(byte[] b, int off, int len) {
        try {
            int enc = b[off];
            String cs = enc == 0 ? "ISO-8859-1" : enc == 1 ? "UTF-16" : enc == 2 ? "UTF-16BE" : "UTF-8";
            String s = new String(b, off + 1, len - 1, cs);
            int z = s.indexOf('\u0000');
            if (z >= 0) s = s.substring(0, z);
            return s.trim();
        } catch (Exception e) {
            return "";
        }
    }

    /** Thể loại kiểu "(13)" của thẻ cũ. */
    private static String cleanGenre(String g) {
        return g.replaceAll("^\\(\\d+\\)", "").trim();
    }

    private static int syncsafe(byte[] b, int o) {
        return ((b[o] & 0x7f) << 21) | ((b[o + 1] & 0x7f) << 14) | ((b[o + 2] & 0x7f) << 7) | (b[o + 3] & 0x7f);
    }

    private static void putSyncsafe(byte[] b, int o, int v) {
        b[o] = (byte) ((v >>> 21) & 0x7f);
        b[o + 1] = (byte) ((v >>> 14) & 0x7f);
        b[o + 2] = (byte) ((v >>> 7) & 0x7f);
        b[o + 3] = (byte) (v & 0x7f);
    }

    private static int int32(byte[] b, int o) {
        return ((b[o] & 0xff) << 24) | ((b[o + 1] & 0xff) << 16) | ((b[o + 2] & 0xff) << 8) | (b[o + 3] & 0xff);
    }

    private static void skipFully(InputStream in, long n) throws Exception {
        while (n > 0) {
            long s = in.skip(n);
            if (s <= 0) {
                if (in.read() < 0) return;
                s = 1;
            }
            n -= s;
        }
    }

    private static void copy(InputStream in, OutputStream out) throws Exception {
        byte[] buf = new byte[65536];
        int r;
        while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
    }

    private static void close(java.io.Closeable c) {
        try {
            if (c != null) c.close();
        } catch (Exception ignored) {
        }
    }
}
