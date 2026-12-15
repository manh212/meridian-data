package com.ngocnhi.meridianmusic;

/**
 * Cầu nối JNI giải mã FFmpeg (APE, DSD, AC3, DTS, WavPack...) ra PCM float32 stereo 48 kHz
 * để đi chung ống dẫn MmSonicPitch + MmSpatialDsp (Steam Audio 4.8.1 + BRIR + AutoEQ).
 */
public final class MmFfPcmNative {
    private MmFfPcmNative() {}

    public static boolean isAvailable() {
        if (!MmSpatialNative.isAvailable()) return false;
        try {
            return nativeIsAvailable();
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static native boolean nativeIsAvailable();
    public static native long nativeOpen(String path);
    public static native int nativeGetSampleRate(long handle);
    public static native long nativeGetDurationMs(long handle);
    public static native int nativeReadFloat(long handle, float[] outStereoInterleaved, int maxFrames);
    public static native void nativeSeekMs(long handle, long ms);
    public static native void nativeClose(long handle);
}
