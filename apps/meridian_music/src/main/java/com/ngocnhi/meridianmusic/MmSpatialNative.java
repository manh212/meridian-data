package com.ngocnhi.meridianmusic;

/**
 * Cầu nối JNI trực tiếp tới Steam Audio 4.8.1 (libphonon.so + libmeridian_spatial.so)
 * được port nguyên bản từ realtime_spatial_jni.cpp và multi_object_spatial_jni.cpp của MediaTool.
 */
public final class MmSpatialNative {
    private static volatile boolean checked = false;
    private static volatile boolean loaded = false;

    public static boolean isAvailable() {
        if (!checked) {
            synchronized (MmSpatialNative.class) {
                if (!checked) {
                    try {
                        System.loadLibrary("phonon");
                        System.loadLibrary("meridian_spatial");
                        loaded = true;
                    } catch (Throwable ignored) {
                        loaded = false;
                    }
                    checked = true;
                }
            }
        }
        return loaded;
    }

    // --- Phiên đơn (Toàn bản nhạc + BRIR + Acoustic Room + Headphone EQ) ---
    public static native long nativeCreateSession(int sampleRate, int frameSize, String sofaPath, String brirPath);

    public static native void nativeUpdateParams(
            long handle,
            boolean enabled,
            float widthPercent,
            float elevationDeg,
            float azimuthDeg,
            float distanceM,
            int roomPreset,
            float roomWet,
            boolean preserveBass,
            int hoaOrder
    );

    public static native void nativeSetHeadphoneEq(
            long handle,
            float preampDb,
            int[] types,
            float[] freqs,
            float[] gains,
            float[] qs
    );

    public static native void nativeProcessInterleaved(
            long handle,
            float[] inputArray,
            float[] outputArray,
            int numFrames
    );

    public static native void nativeResetSession(long handle);

    public static native void nativeDestroySession(long handle);

    // --- Phiên đa lớp (Sân khấu Đa lớp 3D: 4 nhạc cụ đặt vào tọa độ phòng riêng) ---
    public static native long nativeCreateMultiSession(int sampleRate, int frameSize, int numObjects, String sofaPath);

    public static native void nativeUpdateMultiGlobalParams(
            long handle,
            boolean enabled,
            int roomPreset,
            float roomWet,
            boolean preserveBass,
            int hoaOrder
    );

    public static native void nativeUpdateMultiObjectParams(
            long handle,
            int objIndex,
            float widthPercent,
            float elevationDeg,
            float azimuthDeg,
            float distanceM,
            float gainDb,
            boolean muted,
            boolean solo
    );

    public static native void nativeSetMultiHeadphoneEq(
            long handle,
            float preampDb,
            int[] types,
            float[] freqs,
            float[] gains,
            float[] qs
    );

    public static native void nativeProcessMultiInterleaved(
            long handle,
            float[] objectInputsFlat,
            float[] outputArray,
            int numFrames
    );

    public static native void nativeResetMultiSession(long handle);

    public static native void nativeDestroyMultiSession(long handle);
}
