package com.ngocnhi.meridianmusic;

import android.content.Context;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.security.MessageDigest;
import java.util.Collections;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Bộ tách 4 nhạc cụ bằng mô hình AI Demucs HT 4-stems ONNX (port từ AudioSeparator.kt + StemModelRegistry.kt bản gốc).
 * - Tải mô hình chính hãng Demucs 4-stems ONNX (304 MB) có kiểm tra SHA-256, hoặc chọn tệp .onnx trên máy.
 * - Giải mã bài hát bằng MediaCodec về 44.1 kHz stereo float32.
 * - Chạy suy luận ONNX Runtime (chunk 343.980 frames, overlap 85.995 frames, cửa sổ sin² bổ sung, chuẩn hóa GLOBAL_MONO_MEAN_STD).
 * - Lưu cache 4 tệp stem PCM stereo float32 48 kHz (vocals.pcm, drums.pcm, bass.pcm, other.pcm) để phát đồng bộ 0 ms lệch pha
 *   qua Steam Audio Multi-Object (multi_object_spatial_jni.cpp).
 */
public final class MmStemSeparator {

    public static final String MODEL_NAME = "Demucs HT 4-stems (ONNX)";
    public static final String MODEL_URL =
            "https://huggingface.co/jackjiangxinfa/demucs-onnx/resolve/49fcb820b3fa39937e955dda5cef1ad35dec1f7c/model.onnx?download=true";
    public static final String MODEL_FILENAME = "demucs-4stems-49fcb820b3fa39937e955dda5cef1ad35dec1f7c.onnx";
    public static final long MODEL_EXPECTED_BYTES = 304_330_587L;
    public static final String MODEL_SHA256 =
            "0cf9f378b3a736efacafe09b8c07aafbb3109568c274ffb7b963b540aa1978d2";

    public static final int MODEL_SR = 44100;
    public static final int OUT_SR = 48000;
    public static final int CHUNK_FRAMES = 343_980;
    public static final int OVERLAP_FRAMES = 85_995;
    public static final int STEP_FRAMES = CHUNK_FRAMES - OVERLAP_FRAMES;

    // Thứ tự nguồn trong Demucs 4-stems: 0=drums, 1=bass, 2=other, 3=vocals
    // Thứ tự layer trong MmSpatialConfig: 0=Vocals, 1=Drums, 2=Bass, 3=Other
    private static final int[] LAYER_TO_DEMUCS_SRC = {3, 0, 1, 2};
    public static final String[] STEM_FILES = {"vocals.pcm", "drums.pcm", "bass.pcm", "other.pcm"};

    public interface ProgressListener {
        void onProgress(int percent, String status);
        void onDone(boolean ok, String message);
    }

    private static final AtomicBoolean BUSY = new AtomicBoolean(false);
    private static final AtomicBoolean CANCEL = new AtomicBoolean(false);

    public static boolean isBusy() {
        return BUSY.get();
    }

    public static void cancel() {
        CANCEL.set(true);
    }

    public static boolean isOnnxRuntimeAvailable() {
        try {
            Class.forName("ai.onnxruntime.OrtEnvironment");
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static File modelDir(Context ctx) {
        File d = new File(ctx.getFilesDir(), "meridian_music_models");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    public static File defaultModelFile(Context ctx) {
        return new File(modelDir(ctx), MODEL_FILENAME);
    }

    public static File resolveModelFile(Context ctx, String customPath) {
        if (customPath != null && !customPath.trim().isEmpty()) {
            File f = new File(customPath.trim());
            if (f.isFile() && f.length() > 1_000_000L) return f;
        }
        File def = defaultModelFile(ctx);
        return (def.isFile() && def.length() > 1_000_000L) ? def : null;
    }

    public static File stemsCacheRoot(Context ctx) {
        File d = new File(ctx.getFilesDir(), "meridian_music_stems");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    public static File stemDirForTrack(Context ctx, String trackPath) {
        if (trackPath == null || trackPath.isEmpty()) return null;
        String key = trackPath;
        if (!trackPath.startsWith("content:")) {
            File f = new File(trackPath);
            if (f.isFile()) key = f.getAbsolutePath() + "|" + f.length() + "|" + f.lastModified();
        }
        return new File(stemsCacheRoot(ctx), sha1Hex(key));
    }

    public static boolean hasStems(Context ctx, String trackPath) {
        File dir = stemDirForTrack(ctx, trackPath);
        if (dir == null || !dir.isDirectory()) return false;
        File ready = new File(dir, ".ready");
        if (!ready.isFile()) return false;
        for (String name : STEM_FILES) {
            File f = new File(dir, name);
            if (!f.isFile() || f.length() < 8) return false;
        }
        return true;
    }

    public static File[] getStemFiles(Context ctx, String trackPath) {
        if (!hasStems(ctx, trackPath)) return null;
        File dir = stemDirForTrack(ctx, trackPath);
        File[] out = new File[4];
        for (int i = 0; i < 4; i++) out[i] = new File(dir, STEM_FILES[i]);
        return out;
    }

    public static long clearStemCache(Context ctx) {
        File root = stemsCacheRoot(ctx);
        return deleteRecursive(root);
    }

    /** Tải mô hình Demucs HT 4-stems ONNX (304 MB) có kiểm tra SHA-256. */
    public static void downloadModel(Context ctx, ProgressListener cb) {
        if (!BUSY.compareAndSet(false, true)) {
            if (cb != null) cb.onDone(false, "Đang có tác vụ AI khác đang chạy.");
            return;
        }
        CANCEL.set(false);
        new Thread(() -> {
            File part = new File(modelDir(ctx), MODEL_FILENAME + ".part");
            File dest = defaultModelFile(ctx);
            HttpURLConnection conn = null;
            try {
                if (dest.isFile() && dest.length() == MODEL_EXPECTED_BYTES) {
                    if (cb != null) cb.onDone(true, "Mô hình Demucs 4-stems đã sẵn sàng.");
                    return;
                }
                if (cb != null) cb.onProgress(0, "Đang kết nối tải mô hình Demucs 4-stems (304 MB)...");
                long existing = part.isFile() ? part.length() : 0L;
                URL url = new URL(MODEL_URL);
                conn = (HttpURLConnection) url.openConnection();
                conn.setInstanceFollowRedirects(true);
                conn.setConnectTimeout(20000);
                conn.setReadTimeout(30000);
                conn.setRequestProperty("User-Agent", "MeridianMusic/1.2");
                if (existing > 0 && existing < MODEL_EXPECTED_BYTES) {
                    conn.setRequestProperty("Range", "bytes=" + existing + "-");
                } else {
                    existing = 0L;
                }
                int code = conn.getResponseCode();
                boolean append = (code == 206 && existing > 0);
                if (code != 200 && code != 206) {
                    throw new Exception("Máy chủ trả mã lỗi HTTP " + code);
                }
                long total = append ? MODEL_EXPECTED_BYTES : conn.getContentLengthLong();
                if (total <= 0) total = MODEL_EXPECTED_BYTES;
                long downloaded = append ? existing : 0L;

                try (InputStream in = new BufferedInputStream(conn.getInputStream(), 65536);
                     FileOutputStream out = new FileOutputStream(part, append)) {
                    byte[] buf = new byte[65536];
                    int n;
                    int lastPct = -1;
                    while ((n = in.read(buf)) > 0) {
                        if (CANCEL.get()) {
                            throw new InterruptedException("Đã hủy tải mô hình.");
                        }
                        out.write(buf, 0, n);
                        downloaded += n;
                        int pct = (int) Math.min(99, (downloaded * 100L) / total);
                        if (pct != lastPct) {
                            lastPct = pct;
                            if (cb != null) {
                                cb.onProgress(pct, String.format(Locale.US,
                                        "Đang tải Demucs 4-stems: %d%% (%.1f / %.1f MB)",
                                        pct, downloaded / 1048576.0, total / 1048576.0));
                            }
                        }
                    }
                }
                if (cb != null) cb.onProgress(99, "Đang kiểm tra toàn vẹn SHA-256...");
                String sha = sha256File(part);
                if (!MODEL_SHA256.equalsIgnoreCase(sha)) {
                    part.delete();
                    throw new Exception("Tệp mô hình tải về bị hỏng (sai mã SHA-256). Vui lòng tải lại.");
                }
                if (dest.exists()) dest.delete();
                if (!part.renameTo(dest)) {
                    throw new Exception("Không thể lưu tệp mô hình.");
                }
                if (cb != null) cb.onDone(true, "Đã tải xong mô hình Demucs 4-stems.");
            } catch (Throwable t) {
                if (cb != null) cb.onDone(false, t.getMessage() != null ? t.getMessage() : "Tải mô hình thất bại.");
            } finally {
                if (conn != null) conn.disconnect();
                BUSY.set(false);
            }
        }, "MmStemDownload").start();
    }

    /**
     * Tách bài hát thành 4 tệp stem PCM stereo 48 kHz bằng mô hình Demucs 4-stems ONNX.
     */
    public static void separateTrack(Context ctx, String trackPath, String customModelPath, ProgressListener cb) {
        if (!BUSY.compareAndSet(false, true)) {
            if (cb != null) cb.onDone(false, "Đang có tác vụ tách nhạc cụ khác đang chạy.");
            return;
        }
        CANCEL.set(false);
        new Thread(() -> {
            Object ortSession = null;
            Object opts = null;
            try {
                if (!isOnnxRuntimeAvailable()) {
                    throw new Exception("Gói plugin chưa chứa thư viện ONNX Runtime Android. Hãy cập nhật bản phát hành mới nhất.");
                }
                File modelFile = resolveModelFile(ctx, customModelPath);
                if (modelFile == null) {
                    throw new Exception("Chưa có mô hình AI Demucs 4-stems. Hãy chọn 'Tải mô hình Demucs 4-stems (304 MB)' trước.");
                }
                if (hasStems(ctx, trackPath)) {
                    if (cb != null) cb.onDone(true, "Bài hát này đã được tách sẵn 4 nhạc cụ AI.");
                    return;
                }

                if (cb != null) cb.onProgress(2, "Đang giải mã âm thanh sang 44.1 kHz stereo...");
                float[] stereo44k = decodeToStereo44k(ctx, trackPath);
                if (stereo44k == null || stereo44k.length < 16) {
                    throw new Exception("Không thể giải mã tệp âm thanh này.");
                }
                int totalFrames = stereo44k.length / 2;

                // Chuẩn hóa GLOBAL_MONO_MEAN_STD đúng công thức Demucs gốc
                double sum = 0.0;
                for (int i = 0; i < totalFrames; i++) {
                    sum += 0.5 * (stereo44k[i * 2] + stereo44k[i * 2 + 1]);
                }
                double mean = sum / totalFrames;
                double varSum = 0.0;
                for (int i = 0; i < totalFrames; i++) {
                    double m = 0.5 * (stereo44k[i * 2] + stereo44k[i * 2 + 1]) - mean;
                    varSum += m * m;
                }
                double std = Math.sqrt(varSum / totalFrames);
                if (std < 1e-6) std = 1.0;

                if (cb != null) cb.onProgress(8, "Đang khởi tạo mô hình AI Demucs 4-stems...");
                Class<?> envCls = Class.forName("ai.onnxruntime.OrtEnvironment");
                Class<?> optsCls = Class.forName("ai.onnxruntime.OrtSession$SessionOptions");
                Class<?> tensorCls = Class.forName("ai.onnxruntime.OnnxTensor");
                Class<?> resultCls = Class.forName("ai.onnxruntime.OrtSession$Result");
                Class<?> valCls = Class.forName("ai.onnxruntime.OnnxValue");

                Object env = envCls.getMethod("getEnvironment").invoke(null);
                opts = optsCls.getDeclaredConstructor().newInstance();
                int threads = Math.max(2, Math.min(4, Runtime.getRuntime().availableProcessors() / 2));
                try {
                    optsCls.getMethod("setIntraOpNumThreads", int.class).invoke(opts, threads);
                    optsCls.getMethod("setInterOpNumThreads", int.class).invoke(opts, 1);
                } catch (Throwable ignored) {}

                Method createSession = envCls.getMethod("createSession", String.class, optsCls);
                ortSession = createSession.invoke(env, modelFile.getAbsolutePath(), opts);
                Method runMethod = ortSession.getClass().getMethod("run", Map.class);
                Method createTensor = tensorCls.getMethod("createTensor", envCls, FloatBuffer.class, long[].class);
                Method closeMethod = AutoCloseable.class.getMethod("close");

                // Chuẩn bị mảng đầu ra 4 lớp (Vocals, Drums, Bass, Other)
                float[][] outStems = new float[4][CHUNK_FRAMES * 2];
                float[] weightSum = new float[CHUNK_FRAMES];
                float[] chunkIn = new float[2 * CHUNK_FRAMES];
                long[] shape = new long[]{1L, 2L, CHUNK_FRAMES};

                int numChunks = Math.max(1, (int) Math.ceil((double) Math.max(0, totalFrames - OVERLAP_FRAMES) / STEP_FRAMES));
                File outDir = stemDirForTrack(ctx, trackPath);
                if (!outDir.isDirectory() && !outDir.mkdirs()) throw new java.io.IOException("Không tạo được thư mục tách nhạc.");
                // Keep only the unfinished overlap in RAM; each finished frame
                // is written exactly once, in original track coordinates.
                try (StemWriter output = new StemWriter(outDir, totalFrames)) {
                    for (int cIdx = 0; cIdx < numChunks; cIdx++) {
                        if (CANCEL.get()) throw new InterruptedException("Đã hủy tách nhạc cụ.");
                        int start = cIdx * STEP_FRAMES;
                        if (start >= totalFrames) break;
                        int valid = Math.min(CHUNK_FRAMES, totalFrames - start);

                        // Nạp [1, 2, CHUNK_FRAMES] đã chuẩn hóa GLOBAL_MONO_MEAN_STD
                        for (int i = 0; i < valid; i++) {
                            chunkIn[i] = (float) ((stereo44k[(start + i) * 2] - mean) / std);
                            chunkIn[CHUNK_FRAMES + i] = (float) ((stereo44k[(start + i) * 2 + 1] - mean) / std);
                        }
                        for (int i = valid; i < CHUNK_FRAMES; i++) {
                            chunkIn[i] = 0f;
                            chunkIn[CHUNK_FRAMES + i] = 0f;
                        }

                        int pct = 10 + (int) ((cIdx * 82.0) / numChunks);
                        if (cb != null) {
                            cb.onProgress(pct, String.format(Locale.US,
                                    "AI đang tách 4 nhạc cụ: đoạn %d/%d (%d%%)...", cIdx + 1, numChunks, pct));
                        }

                        Object inTensor = createTensor.invoke(null, env, FloatBuffer.wrap(chunkIn), shape);
                        Object res = null;
                        try {
                            res = runMethod.invoke(ortSession, Collections.singletonMap("input", inTensor));
                            Method get0 = resultCls.getMethod("get", int.class);
                            Object outVal = get0.invoke(res, 0);
                            // Output tensor shape: [1, 4, 2, CHUNK_FRAMES]
                            Object rawObj = valCls.getMethod("getValue").invoke(outVal);
                            float[][][][] arr4 = (float[][][][]) rawObj;

                            for (int i = 0; i < valid; i++) {
                                float w = 1f;
                                if (cIdx > 0 && i < OVERLAP_FRAMES) {
                                    double pos = (double) i / Math.max(1, OVERLAP_FRAMES - 1);
                                    double s = Math.sin(pos * Math.PI * 0.5);
                                    w = (float) (s * s);
                                } else if (cIdx < numChunks - 1 && i >= CHUNK_FRAMES - OVERLAP_FRAMES) {
                                    int tailIdx = i - (CHUNK_FRAMES - OVERLAP_FRAMES);
                                    double pos = (double) tailIdx / Math.max(1, OVERLAP_FRAMES - 1);
                                    double s = Math.sin(pos * Math.PI * 0.5);
                                    w = (float) (1.0 - s * s);
                                }
                                int dst = i;
                                weightSum[dst] += w;
                                for (int layer = 0; layer < 4; layer++) {
                                    int srcIdx = LAYER_TO_DEMUCS_SRC[layer];
                                    float l = (float) (arr4[0][srcIdx][0][i] * std + mean);
                                    float r = (float) (arr4[0][srcIdx][1][i] * std + mean);
                                    outStems[layer][dst * 2] += l * w;
                                    outStems[layer][dst * 2 + 1] += r * w;
                                }
                            }
                        } finally {
                            try { if (res != null) closeMethod.invoke(res); } catch (Throwable ignored) {}
                            try { if (inTensor != null) closeMethod.invoke(inTensor); } catch (Throwable ignored) {}
                        }

                        int finished = cIdx == numChunks - 1 ? valid : STEP_FRAMES;
                        output.write(outStems, weightSum, start, finished);
                    }
                    if (CANCEL.get()) throw new InterruptedException("Đã hủy tách nhạc cụ.");
                    if (cb != null) cb.onProgress(93, "Đang lưu 4 tệp nhạc cụ 48 kHz vào bộ nhớ đệm...");
                    output.finish();
                }
                if (cb != null) cb.onDone(true, "Đã tách xong 4 nhạc cụ bằng AI Demucs! Sân khấu Đa lớp 3D đã sẵn sàng.");
            } catch (Throwable t) {
                if (cb != null) cb.onDone(false, failureMessage(t));
            } finally {
                if (ortSession != null) {
                    try { ortSession.getClass().getMethod("close").invoke(ortSession); } catch (Throwable ignored) {}
                }
                if (opts instanceof AutoCloseable) {
                    try { ((AutoCloseable) opts).close(); } catch (Exception ignored) {}
                }
                BUSY.set(false);
            }
        }, "MmStemSeparate").start();
    }

    static String failureMessage(Throwable error) {
        Throwable why = error instanceof java.lang.reflect.InvocationTargetException && error.getCause() != null
                ? error.getCause() : error;
        if (why instanceof OutOfMemoryError) return "Không đủ bộ nhớ để tách bài này. Hãy thử một bài ngắn hơn.";
        if (why instanceof java.io.FileNotFoundException || why instanceof SecurityException)
            return "Không đọc được tệp. Hãy chọn lại bài trên máy.";
        if (error instanceof java.lang.reflect.InvocationTargetException)
            return "Không chạy được mô hình tách nhạc. Kiểm tra mô hình Demucs 4 lớp.";
        return why.getMessage() != null ? why.getMessage() : "Tách nhạc cụ AI thất bại.";
    }

    /** Giải mã tệp nhạc bằng MediaCodec và resample tuyến tính về 44.1 kHz stereo float32. */
    private static float[] decodeToStereo44k(Context ctx, String path) throws Exception {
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
            if (trackIdx < 0 || fmt == null) return null;
            ex.selectTrack(trackIdx);
            int srcSr = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE);
            int srcCh = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
            dec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME));
            dec.configure(fmt, null, null, 0);
            dec.start();

            // Đệm tạm PCM stereo gốc
            float[] buf = new float[srcSr * 2 * 30];
            int count = 0;
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            boolean inDone = false, outDone = false;
            int idleTries = 0;
            while (!outDone) {
                if (CANCEL.get()) throw new InterruptedException("Đã hủy tách nhạc cụ.");
                boolean progressed = false;
                if (!inDone) {
                    int inIdx = dec.dequeueInputBuffer(10000);
                    if (inIdx >= 0) {
                        ByteBuffer ib = dec.getInputBuffer(inIdx);
                        int n = ex.readSampleData(ib, 0);
                        if (n < 0) {
                            dec.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inDone = true;
                        } else {
                            dec.queueInputBuffer(inIdx, 0, n, ex.getSampleTime(), 0);
                            ex.advance();
                        }
                    }
                }
                int outIdx = dec.dequeueOutputBuffer(info, 10000);
                if (outIdx >= 0) {
                    progressed = true;
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outDone = true;
                    if (info.size > 0) {
                        ByteBuffer ob = dec.getOutputBuffer(outIdx);
                        ob.position(info.offset);
                        ob.limit(info.offset + info.size);
                        ob.order(ByteOrder.LITTLE_ENDIAN);
                        int samples = info.size / 2;
                        int frames = samples / Math.max(1, srcCh);
                        if (count + frames * 2 > buf.length) {
                            int newLen = Math.max(buf.length * 2, count + frames * 2 + 65536);
                            float[] next = new float[newLen];
                            System.arraycopy(buf, 0, next, 0, count);
                            buf = next;
                        }
                        for (int f = 0; f < frames; f++) {
                            float l = ob.getShort() / 32768f;
                            float r = (srcCh >= 2) ? (ob.getShort() / 32768f) : l;
                            for (int extra = 2; extra < srcCh; extra++) ob.getShort();
                            buf[count++] = l;
                            buf[count++] = r;
                        }
                    }
                    dec.releaseOutputBuffer(outIdx, false);
                } else if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    progressed = true;
                    MediaFormat of = dec.getOutputFormat();
                    if (of.containsKey(MediaFormat.KEY_SAMPLE_RATE)) srcSr = of.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                    if (of.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) srcCh = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                }
                if (progressed) idleTries = 0;
                else if (++idleTries > 2000) throw new Exception("Bộ giải mã âm thanh không phản hồi.");
            }
            int srcFrames = count / 2;
            if (srcSr == MODEL_SR) {
                float[] exact = new float[srcFrames * 2];
                System.arraycopy(buf, 0, exact, 0, exact.length);
                return exact;
            }
            int dstFrames = (int) Math.round((double) srcFrames * MODEL_SR / srcSr);
            float[] resampled = new float[dstFrames * 2];
            double ratio = (double) srcSr / MODEL_SR;
            for (int i = 0; i < dstFrames; i++) {
                double pos = i * ratio;
                int i0 = (int) pos;
                int i1 = Math.min(srcFrames - 1, i0 + 1);
                float frac = (float) (pos - i0);
                resampled[i * 2] = buf[i0 * 2] + frac * (buf[i1 * 2] - buf[i0 * 2]);
                resampled[i * 2 + 1] = buf[i0 * 2 + 1] + frac * (buf[i1 * 2 + 1] - buf[i0 * 2 + 1]);
            }
            return resampled;
        } finally {
            try { if (dec != null) { dec.stop(); dec.release(); } } catch (Throwable ignored) {}
            try { ex.release(); } catch (Throwable ignored) {}
        }
    }

    /** Accumulate overlap on the next pass, not in four full-length stereo arrays. */
    static final class StemWriter implements java.io.Closeable {
        private final File root;
        private final int total, outFrames;
        private final File[] pending = new File[4];
        private final float[][] last = new float[4][2];
        private final ByteBuffer buffer = ByteBuffer.allocate(65536).order(ByteOrder.LITTLE_ENDIAN);
        private int written;

        StemWriter(File root, int total) throws java.io.IOException {
            this.root = root;
            this.total = total;
            outFrames = (int) Math.round((double) total * OUT_SR / MODEL_SR);
            try {
                for (int i = 0; i < 4; i++) pending[i] = File.createTempFile(STEM_FILES[i], ".part", root);
            } catch (java.io.IOException e) {
                close();
                throw e;
            }
        }

        void write(float[][] stems, float[] weights, int first, int count) throws java.io.IOException {
            final int end = first + count;
            final double ratio = (double) MODEL_SR / OUT_SR;
            int next = written;
            for (int layer = 0; layer < 4; layer++) {
                float[] st = stems[layer];
                for (int i = 0; i < count; i++) {
                    float ws = weights[i];
                    if (ws > 1e-6f) {
                        st[i * 2] /= ws;
                        st[i * 2 + 1] /= ws;
                    }
                }
                // Delay the last fraction of a sample until the next block's first frame.
                next = written;
                try (FileOutputStream out = new FileOutputStream(pending[layer], true)) {
                    buffer.clear();
                    while (next < outFrames) {
                        double pos = next * ratio;
                        int left = Math.min(total - 1, (int) pos);
                        int right = Math.min(total - 1, left + 1);
                        if (right >= end) break;
                        float frac = (float) (pos - left);
                        int i0 = (left - first) * 2;
                        int i1 = (right - first) * 2;
                        for (int ch = 0; ch < 2; ch++) {
                            float v = i0 < 0 ? last[layer][ch] : st[i0 + ch];
                            buffer.putFloat(v + frac * (st[i1 + ch] - v));
                        }
                        if (!buffer.hasRemaining()) {
                            out.write(buffer.array(), 0, buffer.position());
                            buffer.clear();
                        }
                        next++;
                    }
                    if (buffer.position() > 0) out.write(buffer.array(), 0, buffer.position());
                }
                last[layer][0] = st[count * 2 - 2];
                last[layer][1] = st[count * 2 - 1];
                shift(st, count * 2);
            }
            shift(weights, count);
            written = next;
        }

        private static void shift(float[] data, int count) {
            int tail = data.length - count;
            System.arraycopy(data, count, data, 0, tail);
            java.util.Arrays.fill(data, tail, data.length, 0f);
        }

        void finish() throws java.io.IOException {
            for (File f : pending) {
                if (written != outFrames || f.length() != outFrames * 8L)
                    throw new java.io.IOException("Chưa ghi đủ âm thanh đã tách.");
            }
            File marker = new File(root, ".ready");
            // A previous interrupted or externally damaged cache may still have
            // a marker. A complete cache was already returned by hasStems().
            if (marker.exists() && !marker.delete())
                throw new java.io.IOException("Không cập nhật được trạng thái nhạc cụ.");
            for (int i = 0; i < 4; i++) {
                if (!pending[i].renameTo(new File(root, STEM_FILES[i])))
                    throw new java.io.IOException("Không lưu được lớp nhạc cụ.");
            }
            if (!marker.createNewFile()) throw new java.io.IOException("Không xác nhận được bản đã tách.");
        }

        public void close() {
            for (File f : pending) if (f != null && f.exists()) f.delete();
        }
    }

    private static String sha1Hex(String s) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            byte[] d = md.digest(s.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format(Locale.US, "%02x", b & 0xff));
            return sb.toString();
        } catch (Throwable ignored) {
            return String.valueOf(s.hashCode());
        }
    }

    private static String sha256File(File f) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new BufferedInputStream(new FileInputStream(f), 65536)) {
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
        }
        byte[] d = md.digest();
        StringBuilder sb = new StringBuilder();
        for (byte b : d) sb.append(String.format(Locale.US, "%02x", b & 0xff));
        return sb.toString();
    }

    private static long deleteRecursive(File f) {
        if (f == null || !f.exists()) return 0L;
        long freed = 0L;
        if (f.isDirectory()) {
            File[] children = f.listFiles();
            if (children != null) {
                for (File c : children) freed += deleteRecursive(c);
            }
        } else {
            freed = f.length();
        }
        f.delete();
        return freed;
    }
}
