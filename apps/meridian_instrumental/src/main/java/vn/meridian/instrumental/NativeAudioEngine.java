package vn.meridian.instrumental;

import android.content.Context;
import android.os.Build;

import java.io.File;
import java.util.Arrays;

/**
 * STRICT FAIL-FAST bridge to the native C++17 Streaming Multi-Layer Audio Engine (libmeridian_instrumental.so).
 * ZERO silent Java fallback.
 */
public final class NativeAudioEngine {
    public static final String LIB_NAME = "meridian_instrumental";
    public static final String SO_FILE_NAME = "libmeridian_instrumental.so";

    public static final int INST_GRAND_PIANO = 0;
    public static final int INST_ELECTRIC_PIANO = 1;
    public static final int INST_ACOUSTIC_GUITAR = 2;
    public static final int INST_STRINGS_PAD = 3;
    public static final int INST_WARM_BASS = 4;
    public static final int INST_DRUM_KIT = 5;
    public static final int INST_DRUM_808 = 17;
    public static final int INST_DRUM_909 = 18;
    public static final int INST_DRUM_LOFI = 19;
    public static final int INST_SYNTH_PAD = 20;
    public static final int INST_SYNTH_PLUCK = 21;
    public static final int INST_SYNTH_FM = 22;
    public static final int INST_DRUM_TRAP = 23;
    public static final int INST_SUB_REESE = 24;
    public static final int INST_TRAP_BRASS = 25;

    public static final String[] BUILTIN_NAMES = {
            "Grand Piano",
            "Electric Piano",
            "Acoustic Guitar",
            "Strings / Pad",
            "Warm Bass",
            "Bộ Trống Acoustic",
            "Sáo trúc mô phỏng","Đàn bầu mô phỏng","Đàn tranh mô phỏng","Đàn nhị mô phỏng",
            "Đàn nguyệt mô phỏng","Guitar phím lõm mô phỏng","Trống và phách mô phỏng",
            "Bass 808","Synth dẫn","Nhiễu chuyển đoạn","Mưa nhẹ mô phỏng",
            "Trống điện tử TR-808","Trống điện tử TR-909","Trống Lo-Fi / Boom-Bap",
            "Synth Pad Ấm (Juno)","Synth Pluck / Supersaw EDM","Synth FM Bell / E-Perc",
            "Trống Trap / Rap / Phonk","Bass Reese / Sub EDM","Synth Brass / Trap Hit"
    };

    public static final class NativeEngineMissingException extends IllegalStateException {
        public NativeEngineMissingException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    private static volatile boolean nativeLoaded;
    private static volatile String lastLoadError = "";

    private NativeAudioEngine() {}

    public static synchronized void requireLoaded(Context ctx) {
        if (nativeLoaded) return;

        StringBuilder searched = new StringBuilder();
        Throwable firstError = null;

        try {
            System.loadLibrary(LIB_NAME);
            nativeLoaded = true;
            lastLoadError = "";
            return;
        } catch (Throwable t) {
            firstError = t;
            searched.append("System.loadLibrary(\"").append(LIB_NAME).append("\"): ").append(t.getMessage()).append('\n');
        }

        if (ctx != null) {
            try {
                Class<?> pm = Class.forName("com.google.android.accessibility.talkback.appstore.PluginManager");
                java.lang.reflect.Method m = pm.getMethod("activePluginDir", Context.class, String.class);
                Object res = m.invoke(null, ctx, InstrumentalPlugin.PLUGIN_ID);
                if (res instanceof File) {
                    String[] abis = (Build.SUPPORTED_ABIS != null && Build.SUPPORTED_ABIS.length > 0)
                            ? Build.SUPPORTED_ABIS
                            : new String[]{"arm64-v8a", "armeabi-v7a"};
                    for (String abi : abis) {
                        File[] candidates = {
                                new File((File) res, "jniLibs/" + abi + "/" + SO_FILE_NAME),
                                new File((File) res, "lib/" + abi + "/" + SO_FILE_NAME)
                        };
                        for (File so : candidates) {
                            searched.append("Checked: ").append(so.getAbsolutePath())
                                    .append(so.isFile() ? " [EXISTS]" : " [MISSING]").append('\n');
                            if (so.isFile()) {
                                System.load(so.getAbsolutePath());
                                nativeLoaded = true;
                                lastLoadError = "";
                                return;
                            }
                        }
                    }
                }
            } catch (Throwable t) {
                searched.append("PluginDir lookup error: ").append(t.getMessage()).append('\n');
            }
        }

        String abisStr = "unknown";
        try {
            if (Build.SUPPORTED_ABIS != null) abisStr = Arrays.toString(Build.SUPPORTED_ABIS);
        } catch (Throwable ignored) {}

        String msg = "KHÔNG TÌM THẤY THƯ VIỆN NHÂN ÂM THANH C++ (" + SO_FILE_NAME + ").\n"
                + "Ứng dụng không chạy chế độ lùi về Java.\n"
                + "ABI thiết bị: " + abisStr + "\n"
                + "Cách khắc phục cho người build: chạy apps/meridian_instrumental/build_native.sh "
                + "(hoặc bật bước biên dịch NDK trong .github/workflows/build-plugins.yml) để đóng gói "
                + "src/main/jniLibs/<abi>/" + SO_FILE_NAME + " vào tệp .mpk.\n"
                + "Chi tiết tìm kiếm:\n" + searched;
        lastLoadError = msg;
        throw new NativeEngineMissingException(msg, firstError);
    }

    public static boolean isNativeLoaded() { return nativeLoaded; }
    public static String getLastLoadError() { return lastLoadError; }
    public static String engineLabel() { return "C++17 Streaming Native"; }

    private static void checkLoaded() {
        if (!nativeLoaded) {
            throw new NativeEngineMissingException(
                    "Nhân âm thanh C++ (" + SO_FILE_NAME + ") chưa được nạp. Hãy gọi NativeAudioEngine.requireLoaded() trước.", null);
        }
    }

    public static long createEngine(int sampleRate) {
        checkLoaded();
        return nativeCreateEngine(sampleRate);
    }

    public static void destroyEngine(long handle) {
        if (handle != 0L && nativeLoaded) nativeDestroyEngine(handle);
    }

    public static void clearVoices(long handle) {
        checkLoaded();
        nativeClearVoices(handle);
    }

    public static void clearSampleCache(long handle) {
        checkLoaded();
        nativeClearSampleCache(handle);
    }

    public static boolean hasSample(long handle, int sampleId) {
        checkLoaded();
        return nativeHasSample(handle, sampleId);
    }

    public static void uploadSample(long handle, int sampleId, short[] pcm, int sampleRate) {
        checkLoaded();
        nativeUploadSample(handle, sampleId, pcm, sampleRate);
    }

    public static void scheduleBuiltInVoice(long handle, long startFrame, long numFrames,
                                            int midiNote, int velocity, int instrumentType,
                                            float gain, float pan, double bendSemitones) {
        checkLoaded();
        nativeScheduleBuiltInVoice(handle, startFrame, numFrames, midiNote, velocity,
                instrumentType, gain, pan, bendSemitones);
    }

    public static void scheduleSampleVoice(long handle, int sampleId, long startFrame, long numFrames,
                                           double pitchRatio, int loopMode, int loopStart, int loopEnd,
                                           float attackSec, float decaySec, float sustainLevel, float releaseSec,
                                           float gain, float pan, double bendSemitones) {
        checkLoaded();
        nativeScheduleSampleVoice(handle, sampleId, startFrame, numFrames, pitchRatio,
                loopMode, loopStart, loopEnd, attackSec, decaySec, sustainLevel, releaseSec,
                gain, pan, bendSemitones);
    }

    public static void prepareTimeline(long handle) {
        checkLoaded();
        nativePrepareTimeline(handle);
    }

    public static void setMasterFx(long handle, float masterGain, float reverbWet,
                                   float delayWet, float delayTimeSec, float delayFeedback) {
        checkLoaded();
        nativeSetMasterFx(handle, masterGain, reverbWet, delayWet, delayTimeSec, delayFeedback);
    }

    public static void renderChunk(long handle, long startFrame, int numFrames, short[] outPcm16Stereo) {
        checkLoaded();
        nativeRenderChunk(handle, startFrame, numFrames, outPcm16Stereo);
    }

    public static void renderChunk24(long handle, long startFrame, int numFrames, int[] outPcm24Stereo) {
        checkLoaded();
        nativeRenderChunk24(handle, startFrame, numFrames, outPcm24Stereo);
    }

    public static long openWavWriter(File file, int sampleRate, int bitsPerSample) {
        checkLoaded();
        return nativeOpenWavWriter(file.getAbsolutePath(), sampleRate, bitsPerSample);
    }

    public static boolean writeWavChunk(long wavHandle, short[] pcm16Stereo, int numShorts) {
        checkLoaded();
        return nativeWriteWavChunk(wavHandle, pcm16Stereo, numShorts);
    }

    public static boolean writeWav24Chunk(long wavHandle, int[] pcm24Stereo, int numInts) {
        checkLoaded();
        return nativeWriteWav24Chunk(wavHandle, pcm24Stereo, numInts);
    }

    public static boolean closeWavWriter(long wavHandle) {
        checkLoaded();
        return nativeCloseWavWriter(wavHandle);
    }

    public static long openFlacWriter(File file, int sampleRate, int bitsPerSample) {
        checkLoaded();
        return nativeOpenFlacWriter(file.getAbsolutePath(), sampleRate, bitsPerSample);
    }

    public static boolean writeFlacChunk16(long flacHandle, short[] pcm16Stereo, int numFrames) {
        checkLoaded();
        return nativeWriteFlacChunk16(flacHandle, pcm16Stereo, numFrames);
    }

    public static boolean closeFlacWriter(long flacHandle) {
        checkLoaded();
        return nativeCloseFlacWriter(flacHandle);
    }

    // ---- JNI declarations ----
    static native void expression(long h,int art,int vib,int trem,int rate);
    static native void expressionEx(long h,int bendShape,double slideSemis);
    static native void bus(long h,int[] fx);
    static native void markBusDrum(long h);
    private static native long nativeCreateEngine(int sampleRate);
    private static native void nativeDestroyEngine(long handle);
    private static native void nativeClearVoices(long handle);
    private static native void nativeClearSampleCache(long handle);
    private static native boolean nativeHasSample(long handle, int sampleId);
    private static native void nativeUploadSample(long handle, int sampleId, short[] pcm, int sampleRate);
    private static native void nativeScheduleBuiltInVoice(long handle, long startFrame, long numFrames,
                                                          int midiNote, int velocity, int instrumentType,
                                                          float gain, float pan, double bendSemitones);
    private static native void nativeScheduleSampleVoice(long handle, int sampleId, long startFrame, long numFrames,
                                                         double pitchRatio, int loopMode, int loopStart, int loopEnd,
                                                         float attackSec, float decaySec, float sustainLevel,
                                                         float releaseSec, float gain, float pan, double bendSemitones);
    private static native void nativePrepareTimeline(long handle);
    private static native void nativeSetMasterFx(long handle, float masterGain, float reverbWet,
                                                 float delayWet, float delayTimeSec, float delayFeedback);
    private static native void nativeRenderChunk(long handle, long startFrame, int numFrames, short[] outPcm16Stereo);
    private static native void nativeRenderChunk24(long handle, long startFrame, int numFrames, int[] outPcm24Stereo);
    private static native long nativeOpenWavWriter(String path, int sampleRate, int bitsPerSample);
    private static native boolean nativeWriteWavChunk(long wavHandle, short[] pcm16Stereo, int numShorts);
    private static native boolean nativeWriteWav24Chunk(long wavHandle, int[] pcm24Stereo, int numInts);
    private static native boolean nativeCloseWavWriter(long wavHandle);
    private static native long nativeOpenFlacWriter(String path, int sampleRate, int bitsPerSample);
    private static native boolean nativeWriteFlacChunk16(long flacHandle, short[] pcm16Stereo, int numFrames);
    private static native boolean nativeCloseFlacWriter(long flacHandle);
}
