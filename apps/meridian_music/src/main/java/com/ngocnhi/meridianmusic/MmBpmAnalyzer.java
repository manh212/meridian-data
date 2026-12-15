package com.ngocnhi.meridianmusic;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;

import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Phân tích nhịp độ (BPM) cục bộ & Trộn danh sách mượt (Auto-Mix BPM).
 * Thuật toán:
 * 1. Tách năng lượng đa băng (Trầm < 250 Hz, Trung 250–2000 Hz, Cao > 2000 Hz) trên cửa sổ trượt 1024 mẫu (hop 512).
 * 2. Tính hàm khởi phát nhịp Half-Wave Rectified Spectral Flux (Onset Strength Envelope).
 * 3. Lọc lược tự tương quan (Autocorrelation Comb Filter) kết hợp trọng số Gaussian ưu tiên dải 60–180 BPM (đỉnh 120 BPM).
 * 4. Tự động tính thời gian Crossfade khớp phách (4 phách, kẹp 1.5–5.0 giây) và sắp xếp chuỗi hàng đợi mượt nhất theo BPM.
 */
public final class MmBpmAnalyzer {

    private static final String PREF_BPM_PREFIX = "bpm_v1_";
    private static final int HOP = 512;
    private static final int WIN = 1024;
    private static final float MIN_BPM = 60f;
    private static final float MAX_BPM = 180f;

    public static final class Result {
        public final float bpm;
        public final float confidence;

        public Result(float bpm, float confidence) {
            this.bpm = bpm;
            this.confidence = confidence;
        }
    }

    /**
     * Ước lượng BPM trực tiếp từ mảng PCM mono float (tốc độ cao, có thể gọi trực tiếp trong kiểm thử).
     */
    public static Result estimateFromMono(float[] mono, int sampleRate) {
        if (mono == null || mono.length < WIN * 8 || sampleRate < 8000) {
            return new Result(0f, 0f);
        }
        int numHops = (mono.length - WIN) / HOP + 1;
        if (numHops < 16) return new Result(0f, 0f);

        // Bộ lọc 1-pole tách nhanh 3 băng (Low < 250 Hz, Mid 250-2000 Hz, High > 2000 Hz)
        double aLow = Math.exp(-2.0 * Math.PI * 250.0 / sampleRate);
        double aMid = Math.exp(-2.0 * Math.PI * 2000.0 / sampleRate);

        float[] onset = new float[numHops];
        double prevL = 0, prevM = 0, prevH = 0;
        double lp250 = 0, lp2000 = 0;

        for (int h = 0; h < numHops; h++) {
            int base = h * HOP;
            double eL = 0, eM = 0, eH = 0;
            for (int i = 0; i < WIN; i++) {
                double x = mono[base + i];
                lp250 = (1.0 - aLow) * x + aLow * lp250;
                lp2000 = (1.0 - aMid) * x + aMid * lp2000;
                double lo = lp250;
                double mi = lp2000 - lp250;
                double hi = x - lp2000;
                eL += lo * lo;
                eM += mi * mi;
                eH += hi * hi;
            }
            double logL = Math.log(1.0 + 100.0 * eL / WIN);
            double logM = Math.log(1.0 + 100.0 * eM / WIN);
            double logH = Math.log(1.0 + 100.0 * eH / WIN);

            // Half-wave rectified spectral flux ưu tiên dải trầm (kick) và dải trung (snare)
            double fL = Math.max(0.0, logL - prevL);
            double fM = Math.max(0.0, logM - prevM);
            double fH = Math.max(0.0, logH - prevH);
            onset[h] = (float) (1.6 * fL + 1.0 * fM + 0.5 * fH);
            prevL = logL;
            prevM = logM;
            prevH = logH;
        }

        // Khử trung bình trượt cục bộ để làm nổi đỉnh nhịp
        double mean = 0;
        for (float v : onset) mean += v;
        mean /= onset.length;
        for (int i = 0; i < onset.length; i++) {
            onset[i] = (float) Math.max(0.0, onset[i] - mean * 0.85);
        }

        // Autocorrelation Comb Filter với trọng số Gaussian quanh 120 BPM
        double hopRate = (double) sampleRate / HOP;
        int minLag = Math.max(2, (int) Math.floor(hopRate * 60.0 / MAX_BPM));
        int maxLag = Math.min(onset.length / 2, (int) Math.ceil(hopRate * 60.0 / MIN_BPM));
        if (maxLag <= minLag) return new Result(0f, 0f);

        double bestScore = -1.0;
        double sumScores = 0.0;
        int bestLag = minLag;
        int count = 0;

        for (int lag = minLag; lag <= maxLag; lag++) {
            double corr = 0.0;
            int n = onset.length - lag;
            for (int i = 0; i < n; i++) {
                corr += onset[i] * onset[i + lag];
            }
            corr /= Math.max(1, n);
            // Thêm hài bậc 2 (2 * lag) để tránh chọn nhầm nửa nhịp / gấp đôi nhịp
            if (lag * 2 < onset.length) {
                double corr2 = 0.0;
                int n2 = onset.length - lag * 2;
                for (int i = 0; i < n2; i++) corr2 += onset[i] * onset[i + lag * 2];
                corr += 0.5 * (corr2 / Math.max(1, n2));
            }
            double candBpm = 60.0 * hopRate / lag;
            double logDist = Math.log(candBpm / 120.0) / Math.log(2.0);
            double prior = Math.exp(-0.5 * (logDist / 0.55) * (logDist / 0.55));
            double score = corr * prior;
            sumScores += score;
            count++;
            if (score > bestScore) {
                bestScore = score;
                bestLag = lag;
            }
        }

        double avgScore = sumScores / Math.max(1, count);
        float bpm = (float) (Math.round((60.0 * hopRate / bestLag) * 10.0) / 10.0);
        float conf = avgScore > 1e-9 ? (float) Math.min(1.0, Math.max(0.0, (bestScore / avgScore - 1.0) / 3.0)) : 0f;
        return new Result(bpm, conf);
    }

    /** Tính thời lượng Crossfade khớp 4 phách (giây), kẹp an toàn trong 1.5s – 5.0s. */
    public static int beatMatchedCrossfadeSec(float bpm) {
        if (bpm < 50f || bpm > 220f) return 2;
        float fourBeats = (4.0f * 60.0f) / bpm;
        float clamped = Math.max(1.5f, Math.min(5.0f, fourBeats));
        return Math.round(clamped);
    }

    /** Phân tích BPM cho tệp nhạc trên máy (có lưu cache trong SharedPreferences). */
    /** Đọc nhịp độ BPM đã lưu bộ đệm (0 nếu chưa phân tích). */
    public static float getCachedBpm(Context ctx, String path) {
        if (ctx == null || path == null || path.isEmpty()) return 0f;
        return Mm.prefs(ctx).getFloat(cacheKey(path), 0f);
    }

    public static float analyzeFileCached(Context ctx, String path) {
        if (ctx == null || path == null || path.isEmpty()) return 0f;
        SharedPreferences p = Mm.prefs(ctx);
        String key = PREF_BPM_PREFIX + cacheKey(path);
        float cached = p.getFloat(key, -1f);
        if (cached > 0f) return cached;

        float bpm = decodeMiddleAndEstimate(ctx, path);
        if (bpm > 0f) {
            p.edit().putFloat(key, bpm).apply();
        }
        return bpm;
    }

    /**
     * Sắp xếp hàng đợi theo chuỗi chuyển tiếp BPM mượt nhất (Nearest-Neighbor bắt đầu từ bài hiện tại).
     */
    public static List<String> buildAutoMixOrder(List<String> queue, int currentIdx, Map<String, Float> bpmMap) {
        if (queue == null || queue.size() <= 2) return queue == null ? new ArrayList<String>() : new ArrayList<>(queue);
        int start = Math.max(0, Math.min(currentIdx, queue.size() - 1));
        List<String> result = new ArrayList<>(queue.size());
        List<String> pool = new ArrayList<>(queue);
        String cur = pool.remove(start);
        result.add(cur);

        float curBpm = bpmOf(bpmMap, cur);
        while (!pool.isEmpty()) {
            int bestIdx = 0;
            float bestDiff = Float.MAX_VALUE;
            for (int i = 0; i < pool.size(); i++) {
                float cand = bpmOf(bpmMap, pool.get(i));
                float diff = (curBpm > 0f && cand > 0f) ? Math.abs(cand - curBpm) : 999f;
                if (diff < bestDiff) {
                    bestDiff = diff;
                    bestIdx = i;
                }
            }
            String next = pool.remove(bestIdx);
            result.add(next);
            float nb = bpmOf(bpmMap, next);
            if (nb > 0f) curBpm = nb;
        }
        return result;
    }

    static List<String> buildRemainingMix(List<String> queue, int currentIndex, Map<String, Float> bpmMap) {
        if (currentIndex < 0 || currentIndex >= queue.size() - 1) return new ArrayList<>(queue);
        List<String> ordered = new ArrayList<>(queue.subList(0, currentIndex));
        ordered.addAll(buildAutoMixOrder(queue.subList(currentIndex, queue.size()), 0, bpmMap));
        return ordered;
    }

    static boolean sameQueueForMix(List<String> snapshot, int selected, int generation,
                                   List<String> current, int currentIndex, int currentGeneration) {
        return generation == currentGeneration && selected == currentIndex && snapshot.equals(current);
    }

    static int mixCrossfade(List<String> queue, int index, Map<String, Float> bpm, int fallback) {
        if (index < 0 || index >= queue.size() - 1) return fallback;
        float from = bpmOf(bpm, queue.get(index));
        float to = bpmOf(bpm, queue.get(index + 1));
        return from > 0f && to > 0f ? beatMatchedCrossfadeSec((from + to) * 0.5f) : fallback;
    }

    private static float bpmOf(Map<String, Float> map, String path) {
        if (map == null || path == null) return 0f;
        Float v = map.get(path);
        return v != null ? v : 0f;
    }

    private static String cacheKey(String path) {
        if (!path.startsWith("content:")) {
            File f = new File(path);
            if (f.isFile()) return Integer.toHexString((path + "|" + f.length()).hashCode());
        }
        return Integer.toHexString(path.hashCode());
    }

    /** Giải mã tối đa 25 giây ở đoạn giữa bài sang mono float để đo BPM nhanh (< 0.4 giây/bài). */
    private static float decodeMiddleAndEstimate(Context ctx, String path) {
        MediaExtractor ex = new MediaExtractor();
        MediaCodec dec = null;
        try {
            if (path.startsWith("content:")) ex.setDataSource(ctx, Uri.parse(path), null);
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
            if (trackIdx < 0 || fmt == null) return 0f;
            ex.selectTrack(trackIdx);
            int sr = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE);
            int ch = Math.max(1, fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT));
            long durUs = fmt.containsKey(MediaFormat.KEY_DURATION) ? fmt.getLong(MediaFormat.KEY_DURATION) : 0L;
            if (durUs > 45_000_000L) {
                ex.seekTo(durUs / 3L, MediaExtractor.SEEK_TO_CLOSEST_SYNC);
            }

            dec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME));
            dec.configure(fmt, null, null, 0);
            dec.start();

            int targetSamples = Math.min(sr * 25, 1_200_000);
            float[] mono = new float[targetSamples];
            int filled = 0;
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            boolean inDone = false;
            int idle = 0;

            while (filled < targetSamples && idle < 600) {
                boolean prog = false;
                if (!inDone) {
                    int inIdx = dec.dequeueInputBuffer(5000);
                    if (inIdx >= 0) {
                        ByteBuffer ib = dec.getInputBuffer(inIdx);
                        int n = ex.readSampleData(ib, 0);
                        if (n < 0) {
                            dec.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inDone = true;
                        } else {
                            dec.queueInputBuffer(inIdx, 0, n, ex.getSampleTime(), 0);
                            ex.advance();
                            prog = true;
                        }
                    }
                }
                int outIdx = dec.dequeueOutputBuffer(info, 5000);
                if (outIdx >= 0) {
                    prog = true;
                    if (info.size > 0) {
                        ByteBuffer ob = dec.getOutputBuffer(outIdx);
                        ob.position(info.offset);
                        ob.limit(info.offset + info.size);
                        ob.order(ByteOrder.LITTLE_ENDIAN);
                        int frames = (info.size / 2) / ch;
                        for (int f = 0; f < frames && filled < targetSamples; f++) {
                            float acc = 0f;
                            for (int c = 0; c < ch; c++) acc += ob.getShort() / 32768f;
                            mono[filled++] = acc / ch;
                        }
                    }
                    dec.releaseOutputBuffer(outIdx, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break;
                }
                idle = prog ? 0 : idle + 1;
            }
            if (filled < WIN * 8) return 0f;
            float[] trimmed = (filled == mono.length) ? mono : java.util.Arrays.copyOf(mono, filled);
            return estimateFromMono(trimmed, sr).bpm;
        } catch (Throwable ignored) {
            return 0f;
        } finally {
            try { if (dec != null) { dec.stop(); dec.release(); } } catch (Throwable ignored) {}
            try { ex.release(); } catch (Throwable ignored) {}
        }
    }
}
