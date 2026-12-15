package com.ngocnhi.meridianmusic;

import android.content.Context;

/**
 * Bộ xử lý DSP phòng thu & âm thanh không gian 3D thống nhất cho Meridian Music:
 * - Ưu tiên 100% lõi native Steam Audio 4.8.1 (libphonon.so + libmeridian_spatial.so) cho cả
 *   Full-Mix (BRIR / HOA bậc 2-3 / HRTF / SOFA) và Multi-Object (4 tệp stem thực do AI Demucs tách).
 * - Không còn bộ tách nhạc cụ thủ công theo tần số.
 * - Tích hợp Bảo vệ tiếng xì nền (MmHissProtection) chỉ trên nhánh 3D (đường dry giữ nguyên).
 * - Tích hợp Tăng âm lượng (preGainDb) ngay trước Soft-Knee Peak Limiter -1.0 dBFS.
 * - Fallback toán học Java (LR4 120 Hz, Soft-Knee Limiter -1.0 dBFS, 10-band AutoEQ, phòng âm học)
 *   khi chưa có thư viện native.
 */
public final class MmSpatialDsp {

    private final Context ctx;
    private volatile MmSpatialConfig cfg = new MmSpatialConfig();
    private int sampleRate = 48000;
    private int blockSize = 512;

    // Native Steam Audio sessions
    private long nativeSingle = 0L;
    private long nativeMulti = 0L;
    private String loadedBrir = "";
    private String loadedSofa = "";
    private int loadedEqPreset = -1;
    private String loadedEqPath = "";
    private int loadedHissMode = -1;
    private boolean sessionDirty = true;

    // Bảo vệ tiếng xì nền (chỉ nhánh 3D wet)
    private final MmHissProtection hissProtector = new MmHissProtection();

    // Java DSP fallback state (khi không có .so native)
    private final Lr4Filter lrLowL = new Lr4Filter(), lrLowR = new Lr4Filter();
    private final Lr4Filter lrHighL = new Lr4Filter(), lrHighR = new Lr4Filter();
    private MmHeadphoneEq.BiquadStereo[] eqBiquads = new MmHeadphoneEq.BiquadStereo[0];
    private float eqPreampGain = 1f;

    // Delay lines cho ITD & Early Reflections / Reverb (Java fallback)
    private static final int MAX_DELAY = 8192;
    private final float[] dlL = new float[MAX_DELAY];
    private final float[] dlR = new float[MAX_DELAY];
    private int dlPos = 0;

    // 4 Comb + 2 Allpass cho mô phỏng 3 phòng âm học (Java fallback)
    private static final int[] COMB_LEN = {1557, 1617, 1491, 1422};
    private final float[][] combBufL = new float[4][];
    private final float[][] combBufR = new float[4][];
    private final int[] combIdx = new int[4];
    private final float[] combLpL = new float[4];
    private final float[] combLpR = new float[4];

    // Trạng thái bộ đệm tạm
    private float[] tmpDry = new float[0];
    private float[] tmpWet = new float[0];
    private float[] tmpMultiIn = new float[0];
    private float[] tmpOut = new float[0];

    // Soft-Knee Peak Limiter -1.0 dBFS
    private float limEnv = 0f;

    public MmSpatialDsp(Context ctx) {
        this.ctx = (ctx != null && ctx.getApplicationContext() != null) ? ctx.getApplicationContext() : ctx;
        for (int i = 0; i < 4; i++) {
            combBufL[i] = new float[COMB_LEN[i]];
            combBufR[i] = new float[COMB_LEN[i] + 23];
        }
    }

    public synchronized void configure(int sr, int framesPerBlock, MmSpatialConfig config) {
        boolean srChanged = (sr != this.sampleRate || framesPerBlock != this.blockSize);
        this.sampleRate = Math.max(8000, sr);
        this.blockSize = Math.max(128, framesPerBlock);
        this.cfg = config != null ? config.copy() : new MmSpatialConfig();

        if (srChanged) {
            lrLowL.setupLowpass(this.sampleRate, 120.0);
            lrLowR.setupLowpass(this.sampleRate, 120.0);
            lrHighL.setupHighpass(this.sampleRate, 120.0);
            lrHighR.setupHighpass(this.sampleRate, 120.0);
            sessionDirty = true;
        }
        if (srChanged || loadedHissMode != this.cfg.hissProtection) {
            hissProtector.configure(this.sampleRate, this.cfg.hissProtection);
            loadedHissMode = this.cfg.hissProtection;
        }
        syncEqAndNative();
    }

    public synchronized void updateConfig(MmSpatialConfig config) {
        this.cfg = config != null ? config.copy() : new MmSpatialConfig();
        if (loadedHissMode != this.cfg.hissProtection) {
            hissProtector.configure(this.sampleRate, this.cfg.hissProtection);
            loadedHissMode = this.cfg.hissProtection;
        }
        syncEqAndNative();
    }

    private void syncEqAndNative() {
        MmHeadphoneEq.Profile eqProf = MmHeadphoneEq.resolve(cfg.headphoneEqPreset, cfg.customEqPath);
        if (loadedEqPreset != cfg.headphoneEqPreset || !safeEq(loadedEqPath, cfg.customEqPath) || sessionDirty) {
            loadedEqPreset = cfg.headphoneEqPreset;
            loadedEqPath = cfg.customEqPath != null ? cfg.customEqPath : "";
            eqPreampGain = (float) Math.pow(10.0, eqProf.preampDb / 20.0);
            eqBiquads = new MmHeadphoneEq.BiquadStereo[eqProf.bands.size()];
            for (int i = 0; i < eqProf.bands.size(); i++) {
                eqBiquads[i] = new MmHeadphoneEq.BiquadStereo(eqProf.bands.get(i), sampleRate);
            }
        }

        if (!MmSpatialNative.isAvailable()) return;

        String brir = cfg.resolveBrirPath(ctx);
        String sofa = cfg.customSofaPath != null ? cfg.customSofaPath : "";
        boolean needRecreate = sessionDirty || !safeEq(brir, loadedBrir) || !safeEq(sofa, loadedSofa);

        if (needRecreate) {
            destroyNative();
            loadedBrir = brir;
            loadedSofa = sofa;
            sessionDirty = false;
            try {
                nativeSingle = MmSpatialNative.nativeCreateSession(sampleRate, blockSize, sofa, brir);
                nativeMulti = MmSpatialNative.nativeCreateMultiSession(sampleRate, blockSize, MmSpatialConfig.LAYER_COUNT, sofa);
            } catch (Throwable ignored) {
                nativeSingle = 0L;
                nativeMulti = 0L;
            }
        }

        if (nativeSingle != 0L) {
            MmSpatialNative.nativeSetHeadphoneEq(
                    nativeSingle, eqProf.isActive() ? eqProf.preampDb : 0f,
                    eqProf.isActive() ? eqProf.typesArray() : new int[0],
                    eqProf.isActive() ? eqProf.freqsArray() : new float[0],
                    eqProf.isActive() ? eqProf.gainsArray() : new float[0],
                    eqProf.isActive() ? eqProf.qsArray() : new float[0]);
        }
        if (nativeMulti != 0L) {
            MmSpatialNative.nativeSetMultiHeadphoneEq(
                    nativeMulti, eqProf.isActive() ? eqProf.preampDb : 0f,
                    eqProf.isActive() ? eqProf.typesArray() : new int[0],
                    eqProf.isActive() ? eqProf.freqsArray() : new float[0],
                    eqProf.isActive() ? eqProf.gainsArray() : new float[0],
                    eqProf.isActive() ? eqProf.qsArray() : new float[0]);
        }
    }

    public synchronized void reset() {
        lrLowL.reset();
        lrLowR.reset();
        lrHighL.reset();
        lrHighR.reset();
        hissProtector.reset();
        for (MmHeadphoneEq.BiquadStereo b : eqBiquads) b.reset();
        java.util.Arrays.fill(dlL, 0f);
        java.util.Arrays.fill(dlR, 0f);
        dlPos = 0;
        for (int i = 0; i < 4; i++) {
            java.util.Arrays.fill(combBufL[i], 0f);
            java.util.Arrays.fill(combBufR[i], 0f);
            combIdx[i] = 0;
            combLpL[i] = combLpR[i] = 0f;
        }
        limEnv = 0f;
        if (nativeSingle != 0L) MmSpatialNative.nativeResetSession(nativeSingle);
        if (nativeMulti != 0L) MmSpatialNative.nativeResetMultiSession(nativeMulti);
    }

    public synchronized void release() {
        destroyNative();
    }

    private void destroyNative() {
        if (nativeSingle != 0L) {
            try { MmSpatialNative.nativeDestroySession(nativeSingle); } catch (Throwable ignored) {}
            nativeSingle = 0L;
        }
        if (nativeMulti != 0L) {
            try { MmSpatialNative.nativeDestroyMultiSession(nativeMulti); } catch (Throwable ignored) {}
            nativeMulti = 0L;
        }
    }

    /**
     * Xử lý một khối PCM stereo interleaved float (Full-Mix 3D / BRIR / AutoEQ / Boost pre-gain).
     */
    public synchronized void process(float[] inInterleaved, float[] outInterleaved, int frames, double playTimeSec) {
        if (frames <= 0) return;
        MmSpatialConfig c = this.cfg;
        ensureBuffers(frames);

        if (!c.enabled) {
            // Chỉ chạy EQ tham số 10 băng tần + Pre-gain + Soft-Knee Limiter
            System.arraycopy(inInterleaved, 0, outInterleaved, 0, frames * 2);
            applyHeadphoneEqJava(outInterleaved, frames);
            applyPreGainAndLimiter(outInterleaved, frames, c.preGainDb);
            return;
        }

        // Lưu nhánh gốc (dry) để đảm bảo HissProtection không bao giờ chạm vào đường dry
        System.arraycopy(inInterleaved, 0, tmpDry, 0, frames * 2);

        float[] pose = new float[3];
        c.evaluateTrajectory((float) playTimeSec, pose);
        float az = pose[0], el = pose[1], dist = pose[2];

        if (nativeSingle != 0L) {
            MmSpatialNative.nativeUpdateParams(
                    nativeSingle, true,
                    c.widthPercent, el, az, dist,
                    c.roomPreset, c.roomWet, c.preserveBass,
                    c.hoaOrder
            );
            float[] natIn = inInterleaved;
            if (c.stereoMode == MmSpatialConfig.STEREO_SHARED) {
                for (int i = 0; i < frames; i++) {
                    float m = 0.5f * (inInterleaved[i * 2] + inInterleaved[i * 2 + 1]);
                    tmpOut[i * 2] = m;
                    tmpOut[i * 2 + 1] = m;
                }
                natIn = tmpOut;
            } else if (c.stereoMode == MmSpatialConfig.STEREO_DUAL_OBJECT) {
                float dualScale = Math.max(0.5f, Math.min(1.5f, (c.widthPercent / 100f) * 1.15f));
                for (int i = 0; i < frames; i++) {
                    float mid = 0.5f * (inInterleaved[i * 2] + inInterleaved[i * 2 + 1]);
                    float side = 0.5f * (inInterleaved[i * 2] - inInterleaved[i * 2 + 1]) * dualScale;
                    tmpOut[i * 2] = mid + side;
                    tmpOut[i * 2 + 1] = mid - side;
                }
                natIn = tmpOut;
            }
            MmSpatialNative.nativeProcessInterleaved(nativeSingle, natIn, tmpWet, frames);
            hissProtector.processWetInPlace(tmpWet, frames);
            // Nếu có đường dry, áp EQ cho đường dry giống nhánh wet trước khi trộn
            if (c.spatialBlend < 0.999f) {
                applyHeadphoneEqJava(tmpDry, frames);
            }
            blendDryWet(tmpDry, tmpWet, outInterleaved, frames, c.spatialBlend);
            applyPreGainAndLimiter(outInterleaved, frames, c.preGainDb);
            return;
        }

        // Java DSP Fallback (khi chưa có native .so)
        processSingleJava(inInterleaved, tmpWet, frames, c, az, el, dist);
        hissProtector.processWetInPlace(tmpWet, frames);
        blendDryWet(tmpDry, tmpWet, outInterleaved, frames, c.spatialBlend);
        applyHeadphoneEqJava(outInterleaved, frames);
        applyPreGainAndLimiter(outInterleaved, frames, c.preGainDb);
    }

    /**
     * Xử lý đồng bộ 4 tệp stem PCM thực do mô hình AI Demucs tách ra (0 ms lệch pha):
     * obj0 = Vocals, obj1 = Drums, obj2 = Bass, obj3 = Other (mỗi mảng dài frames * 2 stereo interleaved).
     */
    public synchronized void processMultiStems(
            float[] obj0, float[] obj1, float[] obj2, float[] obj3,
            float[] outInterleaved, int frames, double playTimeSec) {
        if (frames <= 0) return;
        MmSpatialConfig c = this.cfg;
        ensureBuffers(frames);

        // Tính đường dry (tổng hợp có tính Mute/Solo/Gain) để bảo toàn đường dry khi áp HissProtection & blend
        boolean anySolo = false;
        for (int i = 0; i < MmSpatialConfig.LAYER_COUNT; i++) {
            if (c.layers[i].solo) { anySolo = true; break; }
        }
        float[][] objs = {obj0, obj1, obj2, obj3};
        float[] layerGains = new float[4];
        for (int i = 0; i < 4; i++) {
            MmSpatialConfig.LayerPose lp = c.layers[i];
            boolean active = anySolo ? lp.solo : !lp.muted;
            layerGains[i] = active ? (float) Math.pow(10.0, lp.gainDb / 20.0) : 0f;
        }
        for (int f = 0; f < frames * 2; f++) {
            tmpDry[f] = obj0[f] * layerGains[0] + obj1[f] * layerGains[1]
                    + obj2[f] * layerGains[2] + obj3[f] * layerGains[3];
        }

        if (!c.enabled) {
            System.arraycopy(tmpDry, 0, outInterleaved, 0, frames * 2);
            applyHeadphoneEqJava(outInterleaved, frames);
            applyPreGainAndLimiter(outInterleaved, frames, c.preGainDb);
            return;
        }

        if (nativeMulti != 0L) {
            MmSpatialNative.nativeUpdateMultiGlobalParams(
                    nativeMulti, true, c.roomPreset, c.roomWet, c.preserveBass, c.hoaOrder);
            for (int i = 0; i < MmSpatialConfig.LAYER_COUNT; i++) {
                MmSpatialConfig.LayerPose lp = c.layers[i];
                MmSpatialNative.nativeUpdateMultiObjectParams(
                        nativeMulti, i,
                        lp.widthPercent, lp.elevationDeg, lp.azimuthDeg, lp.distanceM,
                        lp.gainDb, lp.muted, lp.solo);
            }
            // Ghép 4 stem vào mảng [obj0 | obj1 | obj2 | obj3] theo đúng hợp đồng multi_object_spatial_jni.cpp
            int stride = frames * 2;
            System.arraycopy(obj0, 0, tmpMultiIn, 0, stride);
            System.arraycopy(obj1, 0, tmpMultiIn, stride, stride);
            System.arraycopy(obj2, 0, tmpMultiIn, stride * 2, stride);
            System.arraycopy(obj3, 0, tmpMultiIn, stride * 3, stride);

            MmSpatialNative.nativeProcessMultiInterleaved(nativeMulti, tmpMultiIn, tmpWet, frames);
            hissProtector.processWetInPlace(tmpWet, frames);
            if (c.spatialBlend < 0.999f) {
                applyHeadphoneEqJava(tmpDry, frames);
            }
            blendDryWet(tmpDry, tmpWet, outInterleaved, frames, c.spatialBlend);
            applyPreGainAndLimiter(outInterleaved, frames, c.preGainDb);
            return;
        }

        // Java Multi-Object Fallback (trên 4 stem AI thực, đặt từng đối tượng vào vị trí riêng + LR4 + Reverb)
        java.util.Arrays.fill(tmpWet, 0, frames * 2, 0f);
        for (int layer = 0; layer < 4; layer++) {
            float g = layerGains[layer];
            if (g <= 1e-5f) continue;
            MmSpatialConfig.LayerPose lp = c.layers[layer];
            float azRad = (float) Math.toRadians(lp.azimuthDeg);
            float pan = (float) Math.sin(azRad);
            float gL = (float) Math.sqrt(0.5 * (1.0 - pan)) * g;
            float gR = (float) Math.sqrt(0.5 * (1.0 + pan)) * g;
            float distAtt = 1f / Math.max(0.8f, lp.distanceM * 0.72f);
            float w = lp.widthPercent / 100f;
            float[] src = objs[layer];
            for (int f = 0; f < frames; f++) {
                float l = src[f * 2];
                float r = src[f * 2 + 1];
                float mid = 0.5f * (l + r);
                float side = 0.5f * (l - r) * w;
                tmpWet[f * 2] += (mid + side) * gL * distAtt;
                tmpWet[f * 2 + 1] += (mid - side) * gR * distAtt;
            }
        }
        if (c.roomPreset != MmSpatialConfig.ROOM_OFF && c.roomWet > 0.01f) {
            applySimpleRoomJava(tmpWet, frames, c.roomPreset, c.roomWet);
        }
        hissProtector.processWetInPlace(tmpWet, frames);
        blendDryWet(tmpDry, tmpWet, outInterleaved, frames, c.spatialBlend);
        applyHeadphoneEqJava(outInterleaved, frames);
        applyPreGainAndLimiter(outInterleaved, frames, c.preGainDb);
    }

    private void processSingleJava(float[] in, float[] out, int frames, MmSpatialConfig c,
                                   float azDeg, float elDeg, float distM) {
        float width = c.widthPercent / 100f;
        float distAtt = 1f / (1f + 0.25f * Math.max(0f, distM - 1f));
        float azRad = (float) Math.toRadians(azDeg);
        float pan = (float) Math.sin(azRad);
        float itdSamples = Math.abs(pan) * 0.00065f * sampleRate;
        int itdL = pan > 0 ? Math.round(itdSamples) : 0;
        int itdR = pan < 0 ? Math.round(itdSamples) : 0;
        float ildL = (float) Math.sqrt(0.5 * (1.0 - 0.65 * pan));
        float ildR = (float) Math.sqrt(0.5 * (1.0 + 0.65 * pan));
        float elShelf = 1f + (elDeg / 45f) * 0.12f;

        for (int i = 0; i < frames; i++) {
            float inL = in[i * 2];
            float inR = in[i * 2 + 1];

            float lowL = 0f, lowR = 0f, hiL = inL, hiR = inR;
            if (c.preserveBass) {
                lowL = lrLowL.process(inL);
                lowR = lrLowR.process(inR);
                hiL = lrHighL.process(inL);
                hiR = lrHighR.process(inR);
            }

            float sL, sR;
            if (c.stereoMode == MmSpatialConfig.STEREO_SHARED) {
                float mono = 0.5f * (hiL + hiR);
                sL = mono;
                sR = mono;
            } else if (c.stereoMode == MmSpatialConfig.STEREO_DUAL_OBJECT) {
                float mid = 0.5f * (hiL + hiR);
                float side = 0.5f * (hiL - hiR) * Math.max(0.4f, width * 1.15f);
                sL = mid + side;
                sR = mid - side;
            } else {
                float mid = 0.5f * (hiL + hiR);
                float side = 0.5f * (hiL - hiR) * width;
                sL = mid + side;
                sR = mid - side;
            }

            dlL[dlPos] = sL;
            dlR[dlPos] = sR;
            float dL = dlL[(dlPos - itdL + MAX_DELAY) & (MAX_DELAY - 1)];
            float dR = dlR[(dlPos - itdR + MAX_DELAY) & (MAX_DELAY - 1)];
            dlPos = (dlPos + 1) & (MAX_DELAY - 1);

            out[i * 2] = lowL + dL * ildL * distAtt * elShelf;
            out[i * 2 + 1] = lowR + dR * ildR * distAtt * elShelf;
        }

        if (c.roomPreset != MmSpatialConfig.ROOM_OFF && c.roomWet > 0.01f) {
            applySimpleRoomJava(out, frames, c.roomPreset, c.roomWet);
        }
    }

    private void applySimpleRoomJava(float[] buf, int frames, int roomPreset, float roomWet) {
        float fb = roomPreset == MmSpatialConfig.ROOM_CONCERT ? 0.84f
                : roomPreset == MmSpatialConfig.ROOM_LIVING ? 0.72f : 0.58f;
        float damp = roomPreset == MmSpatialConfig.ROOM_CONCERT ? 0.25f : 0.42f;
        float wet = Math.max(0f, Math.min(0.65f, roomWet));
        for (int i = 0; i < frames; i++) {
            float inL = buf[i * 2];
            float inR = buf[i * 2 + 1];
            float accL = 0f, accR = 0f;
            for (int c = 0; c < 4; c++) {
                int idx = combIdx[c];
                float oL = combBufL[c][idx];
                float oR = combBufR[c][idx % combBufR[c].length];
                combLpL[c] = oL * (1f - damp) + combLpL[c] * damp;
                combLpR[c] = oR * (1f - damp) + combLpR[c] * damp;
                combBufL[c][idx] = inL + combLpL[c] * fb;
                combBufR[c][idx % combBufR[c].length] = inR + combLpR[c] * fb;
                combIdx[c] = (idx + 1) % combBufL[c].length;
                accL += oL;
                accR += oR;
            }
            buf[i * 2] = inL * (1f - wet * 0.4f) + accL * 0.25f * wet;
            buf[i * 2 + 1] = inR * (1f - wet * 0.4f) + accR * 0.25f * wet;
        }
    }

    private void blendDryWet(float[] dry, float[] wet, float[] out, int frames, float blend) {
        float w = Math.max(0f, Math.min(1f, blend));
        float d = 1f - w;
        for (int i = 0; i < frames * 2; i++) {
            out[i] = dry[i] * d + wet[i] * w;
        }
    }

    private void applyHeadphoneEqJava(float[] buf, int frames) {
        if (eqBiquads.length == 0 && Math.abs(eqPreampGain - 1f) < 1e-4f) return;
        for (int i = 0; i < frames; i++) {
            float l = buf[i * 2] * eqPreampGain;
            float r = buf[i * 2 + 1] * eqPreampGain;
            for (MmHeadphoneEq.BiquadStereo b : eqBiquads) {
                l = b.processL(l);
                r = b.processR(r);
            }
            buf[i * 2] = l;
            buf[i * 2 + 1] = r;
        }
    }

    /** Áp dụng tiền khuếch đại Tăng âm lượng (preGainDb) + Soft-Knee Peak Limiter ở -1.0 dBFS. */
    private void applyPreGainAndLimiter(float[] buf, int frames, float preGainDb) {
        float preGain = Math.abs(preGainDb) > 0.05f ? (float) Math.pow(10.0, preGainDb / 20.0) : 1f;
        final float thresh = 0.8912509f; // -1.0 dBFS
        final float knee = 0.08f;
        final float relCoeff = (float) Math.exp(-1.0 / (0.06 * sampleRate));
        for (int i = 0; i < frames; i++) {
            float l = buf[i * 2] * preGain;
            float r = buf[i * 2 + 1] * preGain;
            float pk = Math.max(Math.abs(l), Math.abs(r));
            if (pk > limEnv) limEnv = pk;
            else limEnv = limEnv * relCoeff + pk * (1f - relCoeff);

            float gain = 1f;
            if (limEnv > thresh - knee) {
                if (limEnv < thresh + knee) {
                    float over = limEnv - (thresh - knee);
                    float soft = thresh - knee + over - (over * over) / (4f * knee);
                    gain = soft / Math.max(1e-6f, limEnv);
                } else {
                    gain = thresh / Math.max(1e-6f, limEnv);
                }
            }
            buf[i * 2] = clampSample(l * gain);
            buf[i * 2 + 1] = clampSample(r * gain);
        }
    }

    private void ensureBuffers(int frames) {
        int n2 = frames * 2;
        if (tmpDry.length < n2) tmpDry = new float[n2];
        if (tmpWet.length < n2) tmpWet = new float[n2];
        if (tmpOut.length < n2) tmpOut = new float[n2];
        if (tmpMultiIn.length < n2 * MmSpatialConfig.LAYER_COUNT) {
            tmpMultiIn = new float[n2 * MmSpatialConfig.LAYER_COUNT];
        }
    }

    private static float clampSample(float x) {
        return x > 0.99f ? 0.99f : (x < -0.99f ? -0.99f : x);
    }

    private static boolean safeEq(String a, String b) {
        if (a == null) return b == null || b.isEmpty();
        return a.equals(b == null ? "" : b);
    }

    /** Linkwitz-Riley bậc 4 (2 tầng Butterworth bậc 2 nối tiếp tại 120 Hz). */
    private static final class Lr4Filter {
        private double b0 = 1, b1 = 0, b2 = 0, a1 = 0, a2 = 0;
        private double z1a, z2a, z1b, z2b;

        void setupLowpass(double sr, double fc) {
            double w0 = 2.0 * Math.PI * fc / sr;
            double c = Math.cos(w0), s = Math.sin(w0);
            double alpha = s / Math.sqrt(2.0);
            double a0 = 1.0 + alpha;
            b0 = ((1.0 - c) * 0.5) / a0;
            b1 = (1.0 - c) / a0;
            b2 = ((1.0 - c) * 0.5) / a0;
            a1 = (-2.0 * c) / a0;
            a2 = (1.0 - alpha) / a0;
        }

        void setupHighpass(double sr, double fc) {
            double w0 = 2.0 * Math.PI * fc / sr;
            double c = Math.cos(w0), s = Math.sin(w0);
            double alpha = s / Math.sqrt(2.0);
            double a0 = 1.0 + alpha;
            b0 = ((1.0 + c) * 0.5) / a0;
            b1 = (-(1.0 + c)) / a0;
            b2 = ((1.0 + c) * 0.5) / a0;
            a1 = (-2.0 * c) / a0;
            a2 = (1.0 - alpha) / a0;
        }

        float process(float x) {
            double y1 = b0 * x + z1a;
            z1a = b1 * x - a1 * y1 + z2a;
            z2a = b2 * x - a2 * y1;
            double y2 = b0 * y1 + z1b;
            z1b = b1 * y1 - a1 * y2 + z2b;
            z2b = b2 * y1 - a2 * y2;
            return (float) y2;
        }

        void reset() {
            z1a = z2a = z1b = z2b = 0;
        }
    }
}
