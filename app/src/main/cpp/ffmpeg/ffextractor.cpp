// Container reading with FFmpeg, for files Media3's own readers cannot open. Adapted from NextLib
// (https://github.com/anilbeesetti/nextlib, GPL-3.0). All bytes come from the Java data source;
// FFmpeg is built without any protocol, so it cannot open a file or a connection on its own.
#include <jni.h>
#include <cctype>
#include <cerrno>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <vector>
#include "ffcommon.h"

extern "C" {
#include <libavformat/avformat.h>
#include <libavutil/avutil.h>
#include <libavutil/display.h>
}

namespace {
constexpr int kBufferSize = 64 * 1024;
constexpr int kMaxPacket = 32 * 1024 * 1024;
constexpr int64_t kTimeUnset = INT64_MIN + 1;

// FfmpegExtractor's track types.
constexpr int kVideo = 0;
constexpr int kAudio = 1;
constexpr int kText = 2;

struct Demuxer {
    JNIEnv *env = nullptr;
    jobject owner = nullptr;
    jmethodID readInput = nullptr;
    jmethodID seekInput = nullptr;
    jmethodID sample = nullptr;
    AVFormatContext *format = nullptr;
    AVIOContext *io = nullptr;
    AVPacket *packet = nullptr;
    std::vector<bool> used;
    int64_t startUs = 0;

    ~Demuxer() {
        av_packet_free(&packet);
        avformat_close_input(&format);
        if (io) av_freep(&io->buffer);
        avio_context_free(&io);
        env->DeleteGlobalRef(owner);
    }
};

void fail(JNIEnv *env, const char *message, int error = 0) {
    if (env->ExceptionCheck()) return;
    char detail[AV_ERROR_MAX_STRING_SIZE] = {};
    if (error) av_strerror(error, detail, sizeof(detail));
    char text[512];
    snprintf(text, sizeof(text), "%s: %s", message, detail);
    jclass type = env->FindClass("java/io/IOException");
    env->ThrowNew(type, text);
    env->DeleteLocalRef(type);
}

int readInput(void *opaque, uint8_t *buffer, int size) {
    auto *d = static_cast<Demuxer *>(opaque);
    JNIEnv *env = d->env;
    if (env->ExceptionCheck()) return AVERROR_EXTERNAL;
    jbyteArray bytes = env->NewByteArray(size);
    if (!bytes) return AVERROR(ENOMEM);
    int count = env->CallIntMethod(d->owner, d->readInput, bytes, size);
    if (!env->ExceptionCheck() && count > 0 && count <= size) {
        env->GetByteArrayRegion(bytes, 0, count, reinterpret_cast<jbyte *>(buffer));
    }
    env->DeleteLocalRef(bytes);
    if (env->ExceptionCheck()) return AVERROR_EXTERNAL;
    return count > 0 && count <= size ? count : count == -1 ? AVERROR_EOF : AVERROR(EIO);
}

int64_t seekInput(void *opaque, int64_t offset, int whence) {
    auto *d = static_cast<Demuxer *>(opaque);
    JNIEnv *env = d->env;
    if (env->ExceptionCheck()) return AVERROR_EXTERNAL;
    if (whence == AVSEEK_SIZE) {
        int64_t length = env->CallLongMethod(d->owner, d->seekInput, static_cast<jlong>(-1));
        return env->ExceptionCheck() ? AVERROR_EXTERNAL : length < 0 ? AVERROR(ENOSYS) : length;
    }
    whence &= ~AVSEEK_FORCE;
    if (whence != SEEK_SET || offset < 0) return AVERROR(ENOSYS);
    int64_t result = env->CallLongMethod(d->owner, d->seekInput, static_cast<jlong>(offset));
    return env->ExceptionCheck() ? AVERROR_EXTERNAL : result;
}

// A stream the player can show: one FFmpeg can decode, or one the platform decodes from its name.
bool usable(const AVStream *stream) {
    const AVCodecParameters *p = stream->codecpar;
    if (stream->disposition & AV_DISPOSITION_ATTACHED_PIC) return false;
    if (p->extradata_size < 0 || p->extradata_size > 1024 * 1024) return false;
    switch (p->codec_type) {
        case AVMEDIA_TYPE_VIDEO:
            return p->codec_id == AV_CODEC_ID_AV1 || avcodec_find_decoder(p->codec_id);
        case AVMEDIA_TYPE_AUDIO:
            return avcodec_find_decoder(p->codec_id);
        case AVMEDIA_TYPE_SUBTITLE:
            return p->codec_id == AV_CODEC_ID_ASS || p->codec_id == AV_CODEC_ID_SSA ||
                   p->codec_id == AV_CODEC_ID_SUBRIP || p->codec_id == AV_CODEC_ID_HDMV_PGS_SUBTITLE ||
                   p->codec_id == AV_CODEC_ID_DVD_SUBTITLE || p->codec_id == AV_CODEC_ID_DVB_SUBTITLE;
        default:
            return false;
    }
}
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_rcplayer_app_player_ffmpeg_FfmpegExtractor_nativeOpen(JNIEnv *env, jobject owner) {
    auto *d = new Demuxer();
    d->env = env;
    d->owner = env->NewGlobalRef(owner);
    jclass cls = env->GetObjectClass(owner);
    d->readInput = env->GetMethodID(cls, "readInput", "([BI)I");
    d->seekInput = env->GetMethodID(cls, "seekInput", "(J)J");
    d->sample = env->GetMethodID(cls, "onSample", "(IJJI[B)V");
    jmethodID track = env->GetMethodID(cls, "onTrack", "(IILjava/lang/String;Ljava/lang/String;[I[BLjava/lang/String;I)V");
    jmethodID videoInfo = env->GetMethodID(cls, "onVideoInfo", "(IIFFIII)V");
    jmethodID ended = env->GetMethodID(cls, "onTracksEnded", "(JZ)V");
    env->DeleteLocalRef(cls);
    if (env->ExceptionCheck()) { delete d; return 0; }

    auto *buffer = static_cast<uint8_t *>(av_malloc(kBufferSize));
    d->io = buffer ? avio_alloc_context(buffer, kBufferSize, 0, d, readInput, nullptr, seekInput) : nullptr;
    d->format = avformat_alloc_context();
    d->packet = av_packet_alloc();
    if (!d->io || !d->format || !d->packet) {
        if (!d->io) av_free(buffer);
        fail(env, "Cannot allocate FFmpeg reader");
        delete d;
        return 0;
    }
    d->format->pb = d->io;
    d->format->flags |= AVFMT_FLAG_CUSTOM_IO;
    d->format->probesize = 4 * 1024 * 1024;
    d->format->max_analyze_duration = 5 * AV_TIME_BASE;
    d->format->max_streams = 128;
    int result = avformat_open_input(&d->format, nullptr, nullptr, nullptr);
    if (result >= 0 && !env->ExceptionCheck()) result = avformat_find_stream_info(d->format, nullptr);
    if (result < 0 || env->ExceptionCheck()) {
        fail(env, "FFmpeg cannot read this container", result);
        delete d;
        return 0;
    }
    d->startUs = d->format->start_time == AV_NOPTS_VALUE ? 0 : d->format->start_time;
    d->used.resize(d->format->nb_streams, false);

    for (unsigned i = 0; i < d->format->nb_streams && !env->ExceptionCheck(); i++) {
        AVStream *stream = d->format->streams[i];
        AVCodecParameters *p = stream->codecpar;
        if (!usable(stream)) continue;
        int type = p->codec_type == AVMEDIA_TYPE_VIDEO ? kVideo
                   : p->codec_type == AVMEDIA_TYPE_AUDIO ? kAudio : kText;
        const AVCodec *decoder = type == kText ? nullptr : avcodec_find_decoder(p->codec_id);

        jint values[PARAM_COUNT] = {};
        values[PARAM_WIDTH] = p->width;
        values[PARAM_HEIGHT] = p->height;
        values[PARAM_SAMPLE_RATE] = p->sample_rate;
        values[PARAM_CHANNELS] = p->ch_layout.nb_channels;
        values[PARAM_BLOCK_ALIGN] = p->block_align;
        values[PARAM_BIT_RATE] = p->bit_rate > 0 && p->bit_rate <= INT32_MAX ? static_cast<jint>(p->bit_rate) : 0;
        values[PARAM_CODEC_TAG] = static_cast<jint>(p->codec_tag);
        values[PARAM_BITS_PER_SAMPLE] = p->bits_per_coded_sample;

        jstring codec = env->NewStringUTF(avcodec_get_name(p->codec_id));
        jstring decoderName = decoder ? env->NewStringUTF(decoder->name) : nullptr;
        jintArray params = env->NewIntArray(PARAM_COUNT);
        jbyteArray extra = env->NewByteArray(p->extradata_size);
        if (!codec || !params || !extra) break;
        env->SetIntArrayRegion(params, 0, PARAM_COUNT, values);
        if (p->extradata_size) {
            env->SetByteArrayRegion(extra, 0, p->extradata_size, reinterpret_cast<jbyte *>(p->extradata));
        }
        // Language tags are plain ASCII; anything else is not safe to hand to NewStringUTF.
        AVDictionaryEntry *language = av_dict_get(stream->metadata, "language", nullptr, 0);
        bool validLanguage = language && strnlen(language->value, 36) < 36;
        if (validLanguage) {
            for (const char *c = language->value; *c; c++) {
                if (!isalnum(static_cast<unsigned char>(*c)) && *c != '-' && *c != '_') {
                    validLanguage = false;
                    break;
                }
            }
        }
        jstring tag = validLanguage ? env->NewStringUTF(language->value) : nullptr;
        int flags = ((stream->disposition & AV_DISPOSITION_DEFAULT) ? 1 : 0) |
                    ((stream->disposition & AV_DISPOSITION_FORCED) ? 2 : 0);
        env->CallVoidMethod(owner, track, static_cast<jint>(i), type, codec, decoderName, params, extra, tag, flags);

        if (type == kVideo && !env->ExceptionCheck()) {
            const AVPacketSideData *matrix = av_packet_side_data_get(
                    p->coded_side_data, p->nb_coded_side_data, AV_PKT_DATA_DISPLAYMATRIX);
            double degrees = matrix && matrix->size >= 9 * sizeof(int32_t)
                             ? -av_display_rotation_get(reinterpret_cast<const int32_t *>(matrix->data)) : 0;
            int rotation = std::isfinite(degrees) ? (static_cast<int>(std::round(degrees)) % 360 + 360) % 360 : 0;
            AVRational aspect = av_guess_sample_aspect_ratio(d->format, stream, nullptr);
            float ratio = aspect.num > 0 && aspect.den > 0 ? static_cast<float>(av_q2d(aspect)) : 0;
            AVRational rate = av_guess_frame_rate(d->format, stream, nullptr);
            float fps = rate.num > 0 && rate.den > 0 ? static_cast<float>(av_q2d(rate)) : 0;
            env->CallVoidMethod(owner, videoInfo, static_cast<jint>(i), rotation, ratio, fps,
                                p->color_primaries, p->color_range, p->color_trc);
        }
        env->DeleteLocalRef(codec);
        if (decoderName) env->DeleteLocalRef(decoderName);
        env->DeleteLocalRef(params);
        env->DeleteLocalRef(extra);
        if (tag) env->DeleteLocalRef(tag);
        d->used[i] = true;
    }
    if (!env->ExceptionCheck()) {
        int64_t duration = d->format->duration == AV_NOPTS_VALUE ? kTimeUnset : d->format->duration;
        env->CallVoidMethod(owner, ended, static_cast<jlong>(duration),
                            static_cast<jboolean>(d->io->seekable != 0));
    }
    if (env->ExceptionCheck()) { delete d; return 0; }
    return reinterpret_cast<jlong>(d);
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_rcplayer_app_player_ffmpeg_FfmpegExtractor_nativeRead(JNIEnv *env, jobject, jlong handle) {
    auto *d = reinterpret_cast<Demuxer *>(handle);
    d->env = env;
    av_packet_unref(d->packet);
    int result = av_read_frame(d->format, d->packet);
    if (env->ExceptionCheck()) return false;
    if (result == AVERROR_EOF) return false;
    if (result < 0) { fail(env, "Cannot read the next packet", result); return false; }
    AVPacket *p = d->packet;
    if (p->size < 0 || p->size > kMaxPacket) { fail(env, "Oversized packet"); return false; }
    // Some containers add streams as they go; those were never announced, so they are skipped.
    if (p->stream_index < 0 || static_cast<size_t>(p->stream_index) >= d->used.size()) return true;
    if (!d->used[p->stream_index] || !p->size) return true;
    AVStream *stream = d->format->streams[p->stream_index];
    int64_t pts = p->pts == AV_NOPTS_VALUE ? p->dts : p->pts;
    if (pts == AV_NOPTS_VALUE) return true;
    int64_t timeUs = av_rescale_q(pts, stream->time_base, AV_TIME_BASE_Q) - d->startUs;
    jbyteArray bytes = env->NewByteArray(p->size);
    if (!bytes) return false;
    env->SetByteArrayRegion(bytes, 0, p->size, reinterpret_cast<jbyte *>(p->data));
    int64_t durationUs = av_rescale_q(p->duration, stream->time_base, AV_TIME_BASE_Q);
    env->CallVoidMethod(d->owner, d->sample, p->stream_index, static_cast<jlong>(timeUs),
                        static_cast<jlong>(durationUs), (p->flags & AV_PKT_FLAG_KEY) ? 1 : 0, bytes);
    env->DeleteLocalRef(bytes);
    return !env->ExceptionCheck();
}

extern "C" JNIEXPORT void JNICALL
Java_com_rcplayer_app_player_ffmpeg_FfmpegExtractor_nativeSeek(JNIEnv *env, jobject, jlong handle, jlong timeUs) {
    auto *d = reinterpret_cast<Demuxer *>(handle);
    d->env = env;
    int chosen = -1;
    for (unsigned i = 0; i < d->used.size(); i++) {
        if (!d->used[i]) continue;
        AVMediaType type = d->format->streams[i]->codecpar->codec_type;
        if (type == AVMEDIA_TYPE_VIDEO) { chosen = static_cast<int>(i); break; }
        if (chosen < 0 && type == AVMEDIA_TYPE_AUDIO) chosen = static_cast<int>(i);
    }
    if (chosen < 0) { fail(env, "No seekable track"); return; }
    int64_t timestamp = av_rescale_q(timeUs + d->startUs, AV_TIME_BASE_Q, d->format->streams[chosen]->time_base);
    int result = av_seek_frame(d->format, chosen, timestamp, AVSEEK_FLAG_BACKWARD);
    if (result < 0) fail(env, "Cannot seek in this container", result);
}

extern "C" JNIEXPORT void JNICALL
Java_com_rcplayer_app_player_ffmpeg_FfmpegExtractor_nativeRelease(JNIEnv *env, jobject, jlong handle) {
    auto *d = reinterpret_cast<Demuxer *>(handle);
    d->env = env;
    delete d;
}
