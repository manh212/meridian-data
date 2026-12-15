package com.ngocnhi.meridianmusic;

import java.util.Arrays;

/**
 * Bộ đổi Tốc độ (0.5x–3.0x) và Cao độ (0.5x–2.0x / -12..+12 nửa cung) độc lập bằng thuật toán:
 * - WSOLA (Waveform Similarity Overlap-Add — chuẩn Sonic) với dò chu kỳ cơ bản AMDF (40–400 Hz)
 *   giúp tăng/giảm tốc độ giọng nói & âm nhạc không bị méo tiếng hay giật pha, vượt qua giới hạn 2.0x của HAL Android.
 * - Cubic Hermite (Catmull-Rom) Resampling kết hợp WSOLA bù thời gian (speed / pitch)
 *   để dịch cao độ (pitch) hoàn toàn độc lập với tốc độ phát.
 */
public final class MmSonicPitch {

    private int sampleRate = 48000;
    private float speed = 1.0f;
    private float pitch = 1.0f;

    // Tham số WSOLA theo tần số lấy mẫu
    private int minPeriod;
    private int maxPeriod;
    private int maxRequired;

    // Bộ đệm đầu vào / trung gian / đầu ra (stereo interleaved float)
    private float[] inBuf = new float[0];
    private int inFrames = 0;

    private float[] wsolaBuf = new float[0];
    private int wsolaFrames = 0;

    private float[] outBuf = new float[0];
    private int outFrames = 0;

    // Trạng thái nội suy Cubic Hermite cho Pitch Resampling
    private double resamplePos = 0.0;

    public MmSonicPitch() {
        configure(48000);
    }

    public void configure(int sr) {
        this.sampleRate = Math.max(8000, sr);
        this.minPeriod = Math.max(16, this.sampleRate / 400); // 400 Hz
        this.maxPeriod = Math.max(minPeriod + 16, this.sampleRate / 65); // 65 Hz
        this.maxRequired = maxPeriod * 2;
        reset();
    }

    public void setSpeed(float s) {
        this.speed = Math.max(0.5f, Math.min(3.0f, s));
    }

    public void setPitch(float p) {
        this.pitch = Math.max(0.5f, Math.min(2.0f, p));
    }

    public void setSemitones(float semitones) {
        float clamped = Math.max(-12f, Math.min(12f, semitones));
        setPitch((float) Math.pow(2.0, clamped / 12.0));
    }

    public float getSpeed() {
        return speed;
    }

    public float getPitch() {
        return pitch;
    }

    public static float semitonesFromPitch(float pitch) {
        return (float) (12.0 * Math.log(Math.max(0.5f, pitch)) / Math.log(2.0));
    }

    public boolean isBypass() {
        return Math.abs(speed - 1.0f) < 0.005f && Math.abs(pitch - 1.0f) < 0.005f;
    }

    public void reset() {
        inFrames = 0;
        wsolaFrames = 0;
        outFrames = 0;
        resamplePos = 0.0;
    }

    /** Nạp một khối PCM stereo interleaved float vào bộ xử lý. */
    public void write(float[] stereoInterleaved, int frames) {
        if (frames <= 0 || stereoInterleaved == null) return;
        if (isBypass()) {
            appendOut(stereoInterleaved, 0, frames);
            return;
        }
        inBuf = ensureCap(inBuf, (inFrames + frames) * 2);
        System.arraycopy(stereoInterleaved, 0, inBuf, inFrames * 2, frames * 2);
        inFrames += frames;
        processPipeline();
    }

    /** Số frame stereo đã sẵn sàng để đọc ra. */
    public int availableFrames() {
        return outFrames;
    }

    /** Đọc tối đa maxFrames frame stereo đã xử lý ra dst. */
    public int read(float[] dst, int maxFrames) {
        int take = Math.min(outFrames, maxFrames);
        if (take <= 0) return 0;
        System.arraycopy(outBuf, 0, dst, 0, take * 2);
        int rem = outFrames - take;
        if (rem > 0) {
            System.arraycopy(outBuf, take * 2, outBuf, 0, rem * 2);
        }
        outFrames = rem;
        return take;
    }

    private void processPipeline() {
        // Hệ số WSOLA = speed / pitch; sau đó resample theo pitch -> tổng tốc độ = (speed/pitch) * pitch = speed, cao độ = pitch!
        float wsolaSpeed = speed / pitch;

        // Bước 1: Time-scale bằng WSOLA (AMDF pitch-synchronous overlap-add)
        if (Math.abs(wsolaSpeed - 1.0f) < 0.005f) {
            appendWsola(inBuf, 0, inFrames);
            inFrames = 0;
        } else {
            int pos = 0;
            while (inFrames - pos >= maxRequired) {
                int period = findPitchPeriodAmdf(inBuf, pos);
                int newFrames;
                if (wsolaSpeed > 1.0f) {
                    // Tăng tốc: bỏ bớt 1 chu kỳ bằng overlap-add đồng pha
                    int skip;
                    if (wsolaSpeed >= 2.0f) {
                        skip = Math.round(period / (wsolaSpeed - 1.0f));
                    } else {
                        skip = period;
                    }
                    int copyLen = Math.max(1, Math.min(period, skip));
                    if (pos + period + copyLen > inFrames) break;
                    overlapAdd(inBuf, pos, pos + period, copyLen);
                    // Nếu tốc độ nằm giữa 1x..2x, chép thêm phần nguyên vẹn để đạt đúng tỷ lệ trung bình
                    int extra = (wsolaSpeed < 2.0f)
                            ? Math.max(0, Math.round(period * (2.0f - wsolaSpeed) / (wsolaSpeed - 1.0f)))
                            : 0;
                    int availExtra = Math.min(extra, Math.max(0, inFrames - (pos + period + copyLen)));
                    if (availExtra > 0) {
                        appendWsola(inBuf, pos + period + copyLen, availExtra);
                    }
                    pos += period + copyLen + availExtra;
                } else {
                    // Giảm tốc (< 1.0x): nhân đôi 1 chu kỳ bằng overlap-add đồng pha
                    int insertLen = (wsolaSpeed < 0.5f)
                            ? Math.round(period * wsolaSpeed / (1.0f - wsolaSpeed))
                            : period;
                    insertLen = Math.max(1, Math.min(period, insertLen));
                    if (pos + period + insertLen > inFrames) break;
                    appendWsola(inBuf, pos, period);
                    overlapAdd(inBuf, pos + period, pos, insertLen);
                    newFrames = (wsolaSpeed >= 0.5f)
                            ? Math.max(0, Math.round(period * (2.0f * wsolaSpeed - 1.0f) / (1.0f - wsolaSpeed)))
                            : 0;
                    int availNew = Math.min(newFrames, Math.max(0, inFrames - (pos + insertLen)));
                    if (availNew > 0) {
                        appendWsola(inBuf, pos + insertLen, availNew);
                    }
                    pos += insertLen + availNew;
                }
            }
            if (pos > 0) {
                int rem = inFrames - pos;
                if (rem > 0) System.arraycopy(inBuf, pos * 2, inBuf, 0, rem * 2);
                inFrames = rem;
            }
        }

        // Bước 2: Pitch Resampling bằng nội suy Cubic Hermite (Catmull-Rom)
        if (Math.abs(pitch - 1.0f) < 0.005f) {
            if (wsolaFrames > 0) {
                appendOut(wsolaBuf, 0, wsolaFrames);
                wsolaFrames = 0;
            }
            return;
        }
        if (wsolaFrames < 4) return;
        double step = pitch;
        int limit = wsolaFrames - 2;
        int est = Math.max(16, (int) ((limit - resamplePos) / step) + 4);
        outBuf = ensureCap(outBuf, (outFrames + est) * 2);
        while (resamplePos < limit) {
            int i1 = (int) resamplePos;
            int i0 = Math.max(0, i1 - 1);
            int i2 = Math.min(wsolaFrames - 1, i1 + 1);
            int i3 = Math.min(wsolaFrames - 1, i1 + 2);
            float t = (float) (resamplePos - i1);

            outBuf[outFrames * 2] = cubicHermite(
                    wsolaBuf[i0 * 2], wsolaBuf[i1 * 2], wsolaBuf[i2 * 2], wsolaBuf[i3 * 2], t);
            outBuf[outFrames * 2 + 1] = cubicHermite(
                    wsolaBuf[i0 * 2 + 1], wsolaBuf[i1 * 2 + 1], wsolaBuf[i2 * 2 + 1], wsolaBuf[i3 * 2 + 1], t);
            outFrames++;
            resamplePos += step;
        }
        int consumed = Math.max(0, ((int) resamplePos) - 1);
        if (consumed > 0 && consumed <= wsolaFrames) {
            int rem = wsolaFrames - consumed;
            if (rem > 0) System.arraycopy(wsolaBuf, consumed * 2, wsolaBuf, 0, rem * 2);
            wsolaFrames = rem;
            resamplePos -= consumed;
        }
    }

    /** Dò chu kỳ cơ bản bằng hàm sai phân trung bình AMDF (tối ưu tốc độ với bước nhảy decimation 2). */
    private int findPitchPeriodAmdf(float[] buf, int frameOff) {
        int bestPeriod = minPeriod;
        float minDiff = Float.MAX_VALUE;
        int step = sampleRate >= 44100 ? 2 : 1;
        for (int period = minPeriod; period <= maxPeriod; period += step) {
            float diff = 0f;
            int samples = Math.min(period, maxPeriod);
            for (int i = 0; i < samples; i += step) {
                int idxA = (frameOff + i) * 2;
                int idxB = (frameOff + period + i) * 2;
                float mA = 0.5f * (buf[idxA] + buf[idxA + 1]);
                float mB = 0.5f * (buf[idxB] + buf[idxB + 1]);
                diff += Math.abs(mA - mB);
            }
            float norm = diff / Math.max(1, samples);
            if (norm < minDiff) {
                minDiff = norm;
                bestPeriod = period;
            }
        }
        return bestPeriod;
    }

    /** Trộn chéo tuyến tính 2 đoạn đồng pha vào wsolaBuf. */
    private void overlapAdd(float[] buf, int offDown, int offUp, int len) {
        wsolaBuf = ensureCap(wsolaBuf, (wsolaFrames + len) * 2);
        float inv = 1.0f / Math.max(1, len);
        for (int i = 0; i < len; i++) {
            float wUp = i * inv;
            float wDown = 1.0f - wUp;
            int a = (offDown + i) * 2;
            int b = (offUp + i) * 2;
            int d = (wsolaFrames + i) * 2;
            wsolaBuf[d] = buf[a] * wDown + buf[b] * wUp;
            wsolaBuf[d + 1] = buf[a + 1] * wDown + buf[b + 1] * wUp;
        }
        wsolaFrames += len;
    }

    private void appendWsola(float[] src, int srcFrameOff, int frames) {
        if (frames <= 0) return;
        wsolaBuf = ensureCap(wsolaBuf, (wsolaFrames + frames) * 2);
        System.arraycopy(src, srcFrameOff * 2, wsolaBuf, wsolaFrames * 2, frames * 2);
        wsolaFrames += frames;
    }

    private void appendOut(float[] src, int srcFrameOff, int frames) {
        if (frames <= 0) return;
        outBuf = ensureCap(outBuf, (outFrames + frames) * 2);
        System.arraycopy(src, srcFrameOff * 2, outBuf, outFrames * 2, frames * 2);
        outFrames += frames;
    }

    private static float cubicHermite(float y0, float y1, float y2, float y3, float t) {
        float c0 = y1;
        float c1 = 0.5f * (y2 - y0);
        float c2 = y0 - 2.5f * y1 + 2.0f * y2 - 0.5f * y3;
        float c3 = 0.5f * (y3 - y0) + 1.5f * (y1 - y2);
        return ((c3 * t + c2) * t + c1) * t + c0;
    }

    private static float[] ensureCap(float[] arr, int needed) {
        if (arr.length >= needed) return arr;
        int next = Math.max(needed, Math.max(4096, arr.length * 2));
        return Arrays.copyOf(arr, next);
    }
}
