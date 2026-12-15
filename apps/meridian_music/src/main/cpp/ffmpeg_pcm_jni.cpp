// Giải mã FFmpeg 4.2.2 (LIBAVFORMAT_58 / LIBAVCODEC_58 / LIBSWRESAMPLE_3 / LIBAVUTIL_56)
// ra PCM float32 stereo 48 kHz qua dlopen/dlsym để đi chung ống dẫn DSP (MmSpatialDsp + MmSonicPitch).
// Nạp trực tiếp các thư viện .so đã đóng gói trong jniLibs/arm64-v8a/, không cần header FFmpeg ngoài.
#include <jni.h>
#include <android/log.h>
#include <dlfcn.h>
#include <cstddef>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <algorithm>
#include <vector>
#include <mutex>

#define FFLOGI(...) __android_log_print(ANDROID_LOG_INFO, "MmFfPcm", __VA_ARGS__)
#define FFLOGE(...) __android_log_print(ANDROID_LOG_ERROR, "MmFfPcm", __VA_ARGS__)

namespace {

static constexpr int AVMEDIA_TYPE_AUDIO = 1;
static constexpr int AV_SAMPLE_FMT_FLT = 3; // interleaved float32
static constexpr uint64_t AV_CH_LAYOUT_STEREO = 3ULL;
static constexpr int64_t AV_NOPTS_VALUE = INT64_MIN;
static constexpr int AVSEEK_FLAG_BACKWARD = 1;
static constexpr int OUT_SR = 48000;
static constexpr int AVERROR_EAGAIN = -11;
static constexpr int AVERROR_EOF_VAL = -541478725; // FFERRTAG('E','O','F',' ')

// Khớp đúng ABI FFmpeg 4.2.2 (arm64-v8a / 64-bit) đã kiểm chứng trong jniLibs/arm64-v8a/
struct AVRational { int num; int den; };

struct AVStreamHead42 {
    int index;
    int id;
    void* codec; // AVCodecContext* (FFmpeg 4.2.2 LIBAVFORMAT_58)
    void* priv_data;
    AVRational time_base;
    int64_t start_time;
    int64_t duration;
};

struct AVFormatContextHead42 {
    const void* av_class;
    void* iformat;
    void* oformat;
    void* priv_data;
    void* pb;
    int ctx_flags;
    unsigned int nb_streams;
    AVStreamHead42** streams;
    char filename[1024];
    char* url;
    int64_t start_time;
    int64_t duration; // AV_TIME_BASE (microseconds)
};

struct AVPacketHead42 {
    void* buf;
    int64_t pts;
    int64_t dts;
    uint8_t* data;
    int size;
    int stream_index;
};

struct AVFrameHead42 {
    uint8_t* data[8];
    int linesize[8];
    uint8_t** extended_data;
    int width;
    int height;
    int nb_samples;
    int format;
};

struct FfSyms {
    void* libAvFormat = nullptr;
    void* libAvCodec = nullptr;
    void* libSwResample = nullptr;
    void* libAvUtil = nullptr;
    bool loaded = false;

    int (*avformat_open_input)(void**, const char*, void*, void**) = nullptr;
    int (*avformat_find_stream_info)(void*, void**) = nullptr;
    int (*av_find_best_stream)(void*, int, int, int, void**, int) = nullptr;
    int (*av_read_frame)(void*, void*) = nullptr;
    int (*av_seek_frame)(void*, int, int64_t, int) = nullptr;
    void (*avformat_close_input)(void**) = nullptr;

    int (*avcodec_open2)(void*, const void*, void**) = nullptr;
    int (*avcodec_send_packet)(void*, const void*) = nullptr;
    int (*avcodec_receive_frame)(void*, void*) = nullptr;
    void (*avcodec_flush_buffers)(void*) = nullptr;

    void* (*av_packet_alloc)() = nullptr;
    void (*av_packet_unref)(void*) = nullptr;
    void (*av_packet_free)(void**) = nullptr;

    void* (*av_frame_alloc)() = nullptr;
    void (*av_frame_unref)(void*) = nullptr;
    void (*av_frame_free)(void**) = nullptr;
    int (*av_frame_get_channels)(const void*) = nullptr;
    int (*av_frame_get_sample_rate)(const void*) = nullptr;
    int64_t (*av_frame_get_channel_layout)(const void*) = nullptr;
    int64_t (*av_get_default_channel_layout)(int) = nullptr;
    int64_t (*av_rescale_q)(int64_t, AVRational, AVRational) = nullptr;

    void* (*swr_alloc_set_opts)(void*, int64_t, int, int, int64_t, int, int, int, void*) = nullptr;
    int (*swr_init)(void*) = nullptr;
    int (*swr_convert)(void*, uint8_t**, int, const uint8_t**, int) = nullptr;
    void (*swr_free)(void**) = nullptr;

    // Resolve in the plugin namespace only. The host also embeds FFmpegKit,
    // whose ABI is not compatible with these FFmpeg 4.2.2 struct layouts.
    bool init() {
        static std::once_flag once;
        std::call_once(once, [this] { loadSymbols(); });
        return loaded;
    }

    bool loadSymbols() {
        libAvUtil = dlopen("libavutil.so", RTLD_NOW | RTLD_LOCAL);
        libSwResample = dlopen("libswresample.so", RTLD_NOW | RTLD_LOCAL);
        libAvCodec = dlopen("libavcodec.so", RTLD_NOW | RTLD_LOCAL);
        libAvFormat = dlopen("libavformat.so", RTLD_NOW | RTLD_LOCAL);
        if (!libAvUtil || !libSwResample || !libAvCodec || !libAvFormat) {
            FFLOGE("Khong nap duoc thu vien FFmpeg .so");
            return false;
        }
        auto matches = [](void* lib, const char* symbol, unsigned expectedMajor) {
            auto version = reinterpret_cast<unsigned (*)()>(dlsym(lib, symbol));
            return version && (version() >> 16) == expectedMajor;
        };
        if (!matches(libAvUtil, "avutil_version", 56) ||
            !matches(libSwResample, "swresample_version", 3) ||
            !matches(libAvCodec, "avcodec_version", 58) ||
            !matches(libAvFormat, "avformat_version", 58)) {
            FFLOGE("Incompatible FFmpeg ABI for legacy PCM");
            return false;
        }
        auto load = [](void* lib, const char* name) -> void* { return dlsym(lib, name); };
        avformat_open_input = reinterpret_cast<decltype(avformat_open_input)>(load(libAvFormat, "avformat_open_input"));
        avformat_find_stream_info = reinterpret_cast<decltype(avformat_find_stream_info)>(load(libAvFormat, "avformat_find_stream_info"));
        av_find_best_stream = reinterpret_cast<decltype(av_find_best_stream)>(load(libAvFormat, "av_find_best_stream"));
        av_read_frame = reinterpret_cast<decltype(av_read_frame)>(load(libAvFormat, "av_read_frame"));
        av_seek_frame = reinterpret_cast<decltype(av_seek_frame)>(load(libAvFormat, "av_seek_frame"));
        avformat_close_input = reinterpret_cast<decltype(avformat_close_input)>(load(libAvFormat, "avformat_close_input"));

        avcodec_open2 = reinterpret_cast<decltype(avcodec_open2)>(load(libAvCodec, "avcodec_open2"));
        avcodec_send_packet = reinterpret_cast<decltype(avcodec_send_packet)>(load(libAvCodec, "avcodec_send_packet"));
        avcodec_receive_frame = reinterpret_cast<decltype(avcodec_receive_frame)>(load(libAvCodec, "avcodec_receive_frame"));
        avcodec_flush_buffers = reinterpret_cast<decltype(avcodec_flush_buffers)>(load(libAvCodec, "avcodec_flush_buffers"));

        av_packet_alloc = reinterpret_cast<decltype(av_packet_alloc)>(load(libAvCodec, "av_packet_alloc"));
        av_packet_unref = reinterpret_cast<decltype(av_packet_unref)>(load(libAvCodec, "av_packet_unref"));
        av_packet_free = reinterpret_cast<decltype(av_packet_free)>(load(libAvCodec, "av_packet_free"));

        av_frame_alloc = reinterpret_cast<decltype(av_frame_alloc)>(load(libAvUtil, "av_frame_alloc"));
        av_frame_unref = reinterpret_cast<decltype(av_frame_unref)>(load(libAvUtil, "av_frame_unref"));
        av_frame_free = reinterpret_cast<decltype(av_frame_free)>(load(libAvUtil, "av_frame_free"));
        av_frame_get_channels = reinterpret_cast<decltype(av_frame_get_channels)>(load(libAvUtil, "av_frame_get_channels"));
        av_frame_get_sample_rate = reinterpret_cast<decltype(av_frame_get_sample_rate)>(load(libAvUtil, "av_frame_get_sample_rate"));
        av_frame_get_channel_layout = reinterpret_cast<decltype(av_frame_get_channel_layout)>(load(libAvUtil, "av_frame_get_channel_layout"));
        av_get_default_channel_layout = reinterpret_cast<decltype(av_get_default_channel_layout)>(load(libAvUtil, "av_get_default_channel_layout"));
        av_rescale_q = reinterpret_cast<decltype(av_rescale_q)>(load(libAvUtil, "av_rescale_q"));

        swr_alloc_set_opts = reinterpret_cast<decltype(swr_alloc_set_opts)>(load(libSwResample, "swr_alloc_set_opts"));
        swr_init = reinterpret_cast<decltype(swr_init)>(load(libSwResample, "swr_init"));
        swr_convert = reinterpret_cast<decltype(swr_convert)>(load(libSwResample, "swr_convert"));
        swr_free = reinterpret_cast<decltype(swr_free)>(load(libSwResample, "swr_free"));

        loaded = (avformat_open_input && avformat_find_stream_info && av_find_best_stream &&
                  av_read_frame && av_seek_frame && avformat_close_input &&
                  avcodec_open2 && avcodec_send_packet && avcodec_receive_frame &&
                  av_packet_alloc && av_packet_unref && av_packet_free &&
                  av_frame_alloc && av_frame_unref && av_frame_free &&
                  av_frame_get_channels && av_frame_get_sample_rate && av_frame_get_channel_layout &&
                  av_get_default_channel_layout &&
                  swr_alloc_set_opts && swr_init && swr_convert && swr_free);
        return loaded;
    }
};

static FfSyms gFf;

struct FfPcmSession {
    void* fmtCtx = nullptr;
    void* codecCtx = nullptr; // owned by fmtCtx->streams[audioStreamIdx]
    void* swrCtx = nullptr;
    void* pkt = nullptr;
    void* frame = nullptr;
    int audioStreamIdx = -1;
    int swrInSr = 0;
    int swrInFmt = -1;
    int64_t swrInLayout = 0;
    int64_t durationMs = 0;
    int64_t curMs = 0;
    std::vector<float> fifo;
    size_t fifoReadPos = 0;
    std::vector<float> tmpOut;
    bool eof = false;

    ~FfPcmSession() {
        if (swrCtx && gFf.swr_free) gFf.swr_free(&swrCtx);
        if (frame && gFf.av_frame_free) gFf.av_frame_free(&frame);
        if (pkt && gFf.av_packet_free) gFf.av_packet_free(&pkt);
        if (fmtCtx && gFf.avformat_close_input) gFf.avformat_close_input(&fmtCtx);
    }

    bool ensureSwr(int inSr, int inFmt, int inCh, int64_t inLayout) {
        if (inLayout == 0 && inCh > 0) {
            inLayout = gFf.av_get_default_channel_layout(inCh);
        }
        if (inSr <= 0 || inFmt < 0 || inLayout == 0) return false;
        if (swrCtx && swrInSr == inSr && swrInFmt == inFmt && swrInLayout == inLayout) {
            return true;
        }
        if (swrCtx) gFf.swr_free(&swrCtx);
        swrCtx = gFf.swr_alloc_set_opts(
                nullptr,
                static_cast<int64_t>(AV_CH_LAYOUT_STEREO), AV_SAMPLE_FMT_FLT, OUT_SR,
                inLayout, inFmt, inSr,
                0, nullptr);
        if (!swrCtx || gFf.swr_init(swrCtx) < 0) {
            if (swrCtx) gFf.swr_free(&swrCtx);
            return false;
        }
        swrInSr = inSr;
        swrInFmt = inFmt;
        swrInLayout = inLayout;
        return true;
    }

    bool decodeMore() {
        if (eof) return false;
        // Dọn đầu fifo nếu đã đọc nhiều
        if (fifoReadPos > 0) {
            if (fifoReadPos >= fifo.size()) {
                fifo.clear();
                fifoReadPos = 0;
            } else if (fifoReadPos > 16384) {
                fifo.erase(fifo.begin(), fifo.begin() + static_cast<ptrdiff_t>(fifoReadPos));
                fifoReadPos = 0;
            }
        }

        while (fifo.size() - fifoReadPos < 4096) {
            int ret = gFf.avcodec_receive_frame(codecCtx, frame);
            if (ret == 0) {
                auto* fh = reinterpret_cast<AVFrameHead42*>(frame);
                int nb = fh->nb_samples;
                int fmt = fh->format;
                int inSr = gFf.av_frame_get_sample_rate(frame);
                int inCh = gFf.av_frame_get_channels(frame);
                int64_t inLayout = gFf.av_frame_get_channel_layout(frame);
                if (nb > 0 && ensureSwr(inSr, fmt, inCh, inLayout)) {
                    int maxOut = static_cast<int>((static_cast<int64_t>(nb) * OUT_SR) / std::max(1, inSr)) + 64;
                    if (static_cast<int>(tmpOut.size()) < maxOut * 2) {
                        tmpOut.resize(static_cast<size_t>(maxOut) * 2);
                    }
                    uint8_t* outPlanes[1] = { reinterpret_cast<uint8_t*>(tmpOut.data()) };
                    const uint8_t** inPlanes = const_cast<const uint8_t**>(
                            fh->extended_data ? fh->extended_data : fh->data);
                    int got = gFf.swr_convert(swrCtx, outPlanes, maxOut, inPlanes, nb);
                    if (got > 0) {
                        fifo.insert(fifo.end(), tmpOut.begin(), tmpOut.begin() + static_cast<ptrdiff_t>(got) * 2);
                        curMs += (static_cast<int64_t>(got) * 1000LL) / OUT_SR;
                    }
                }
                gFf.av_frame_unref(frame);
                continue;
            }
            if (ret == AVERROR_EOF_VAL) {
                eof = true;
                break;
            }
            // Cần đọc thêm packet từ container
            int readRc = gFf.av_read_frame(fmtCtx, pkt);
            if (readRc < 0) {
                // Flush decoder
                gFf.avcodec_send_packet(codecCtx, nullptr);
                eof = true;
                break;
            }
            auto* ph = reinterpret_cast<AVPacketHead42*>(pkt);
            if (ph->stream_index == audioStreamIdx) {
                gFf.avcodec_send_packet(codecCtx, pkt);
            }
            gFf.av_packet_unref(pkt);
        }
        return (fifo.size() > fifoReadPos);
    }
};

} // namespace

extern "C" {

JNIEXPORT jboolean JNICALL
Java_com_ngocnhi_meridianmusic_MmFfPcmNative_nativeIsAvailable(JNIEnv*, jclass) {
    return gFf.init() ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jlong JNICALL
Java_com_ngocnhi_meridianmusic_MmFfPcmNative_nativeOpen(JNIEnv* env, jclass, jstring pathJ) {
    if (!pathJ || !gFf.init()) return 0;
    const char* path = env->GetStringUTFChars(pathJ, nullptr);
    if (!path) return 0;

    auto* s = new FfPcmSession();
    int rc = gFf.avformat_open_input(&s->fmtCtx, path, nullptr, nullptr);
    env->ReleaseStringUTFChars(pathJ, path);
    if (rc < 0 || !s->fmtCtx) {
        delete s;
        return 0;
    }
    if (gFf.avformat_find_stream_info(s->fmtCtx, nullptr) < 0) {
        delete s;
        return 0;
    }
    void* decoder = nullptr;
    s->audioStreamIdx = gFf.av_find_best_stream(s->fmtCtx, AVMEDIA_TYPE_AUDIO, -1, -1, &decoder, 0);
    if (s->audioStreamIdx < 0 || !decoder) {
        delete s;
        return 0;
    }
    auto* fch = reinterpret_cast<AVFormatContextHead42*>(s->fmtCtx);
    if (static_cast<unsigned int>(s->audioStreamIdx) >= fch->nb_streams || !fch->streams) {
        delete s;
        return 0;
    }
    AVStreamHead42* st = fch->streams[s->audioStreamIdx];
    if (!st || !st->codec) {
        delete s;
        return 0;
    }
    s->codecCtx = st->codec;
    if (fch->duration > 0 && fch->duration != AV_NOPTS_VALUE) {
        s->durationMs = fch->duration / 1000LL;
    }
    s->pkt = gFf.av_packet_alloc();
    s->frame = gFf.av_frame_alloc();
    if (!s->pkt || !s->frame) {
        delete s;
        return 0;
    }
    if (gFf.avcodec_open2(s->codecCtx, decoder, nullptr) < 0) {
        delete s;
        return 0;
    }
    return reinterpret_cast<jlong>(s);
}

JNIEXPORT jint JNICALL
Java_com_ngocnhi_meridianmusic_MmFfPcmNative_nativeGetSampleRate(JNIEnv*, jclass, jlong) {
    return OUT_SR;
}

JNIEXPORT jlong JNICALL
Java_com_ngocnhi_meridianmusic_MmFfPcmNative_nativeGetDurationMs(JNIEnv*, jclass, jlong handle) {
    auto* s = reinterpret_cast<FfPcmSession*>(handle);
    return s ? s->durationMs : 0;
}

JNIEXPORT jint JNICALL
Java_com_ngocnhi_meridianmusic_MmFfPcmNative_nativeReadFloat(
        JNIEnv* env, jclass, jlong handle, jfloatArray outArr, jint maxFrames) {
    auto* s = reinterpret_cast<FfPcmSession*>(handle);
    if (!s || !outArr || maxFrames <= 0) return -1;
    if (s->fifoReadPos >= s->fifo.size()) {
        if (!s->decodeMore()) return -1;
    }
    size_t availFrames = (s->fifo.size() - s->fifoReadPos) / 2;
    if (availFrames == 0) return -1;
    int take = static_cast<int>(std::min<size_t>(availFrames, static_cast<size_t>(maxFrames)));
    if (take > 0) {
        env->SetFloatArrayRegion(outArr, 0, take * 2, s->fifo.data() + s->fifoReadPos);
        s->fifoReadPos += static_cast<size_t>(take) * 2;
    }
    return take;
}

JNIEXPORT void JNICALL
Java_com_ngocnhi_meridianmusic_MmFfPcmNative_nativeSeekMs(JNIEnv*, jclass, jlong handle, jlong ms) {
    auto* s = reinterpret_cast<FfPcmSession*>(handle);
    if (!s || !s->fmtCtx) return;
    int64_t ts = ms * 1000LL;
    gFf.av_seek_frame(s->fmtCtx, -1, ts, AVSEEK_FLAG_BACKWARD);
    if (s->codecCtx && gFf.avcodec_flush_buffers) gFf.avcodec_flush_buffers(s->codecCtx);
    s->fifo.clear();
    s->fifoReadPos = 0;
    s->eof = false;
    s->curMs = ms;
}

JNIEXPORT void JNICALL
Java_com_ngocnhi_meridianmusic_MmFfPcmNative_nativeClose(JNIEnv*, jclass, jlong handle) {
    auto* s = reinterpret_cast<FfPcmSession*>(handle);
    delete s;
}

} // extern "C"
