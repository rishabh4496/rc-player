
#include "ffcommon.h"

extern "C" {
#include <libavutil/channel_layout.h>
#include <libavutil/mem.h>
}

#define LOG_TAG "ffmpeg_jni"
#define LOGE(...) \
  ((void)__android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__))
#define ERROR_STRING_BUFFER_LENGTH 256


/**
 * Releases the specified context.
 */
int Resampler::prepare(const AVFrame *frame, AVSampleFormat outFormat) {
    if (swr && frame->sample_rate == inRate && frame->format == inFormat &&
        av_channel_layout_compare(&frame->ch_layout, &inLayout) == 0) {
        return 0;
    }
    if (!outRate) {
        outRate = frame->sample_rate;
        int result = av_channel_layout_copy(&outLayout, &frame->ch_layout);
        if (result < 0) return result;
    }
    inRate = frame->sample_rate;
    inFormat = frame->format;
    int result = av_channel_layout_copy(&inLayout, &frame->ch_layout);
    if (result < 0) return result;
    swr_free(&swr);
    result = swr_alloc_set_opts2(&swr, &outLayout, outFormat, outRate, &inLayout,
                                 static_cast<AVSampleFormat>(inFormat), inRate, 0, nullptr);
    return result < 0 ? result : swr_init(swr);
}

void Resampler::reset() {
    swr_free(&swr);
    inRate = 0;
    inFormat = -1;
    av_channel_layout_uninit(&inLayout);
}

Resampler::~Resampler() {
    swr_free(&swr);
    av_channel_layout_uninit(&inLayout);
    av_channel_layout_uninit(&outLayout);
}

bool configureContext(JNIEnv *env, AVCodecContext *context, jbyteArray extraData, jintArray params) {
    if (extraData) {
        jsize size = env->GetArrayLength(extraData);
        if (size > 0) {
            context->extradata = static_cast<uint8_t *>(av_mallocz(size + AV_INPUT_BUFFER_PADDING_SIZE));
            if (!context->extradata) return false;
            context->extradata_size = size;
            env->GetByteArrayRegion(extraData, 0, size, reinterpret_cast<jbyte *>(context->extradata));
        }
    }
    if (!params || env->GetArrayLength(params) < PARAM_COUNT) return true;
    jint value[PARAM_COUNT];
    env->GetIntArrayRegion(params, 0, PARAM_COUNT, value);
    if (context->codec_type == AVMEDIA_TYPE_VIDEO) {
        if (value[PARAM_WIDTH] > 0 && value[PARAM_HEIGHT] > 0) {
            context->width = context->coded_width = value[PARAM_WIDTH];
            context->height = context->coded_height = value[PARAM_HEIGHT];
        }
    } else {
        if (value[PARAM_SAMPLE_RATE] > 0) context->sample_rate = value[PARAM_SAMPLE_RATE];
        if (value[PARAM_CHANNELS] > 0) av_channel_layout_default(&context->ch_layout, value[PARAM_CHANNELS]);
        if (value[PARAM_BLOCK_ALIGN] > 0) context->block_align = value[PARAM_BLOCK_ALIGN];
    }
    if (value[PARAM_BIT_RATE] > 0) context->bit_rate = value[PARAM_BIT_RATE];
    if (value[PARAM_CODEC_TAG] != 0) context->codec_tag = static_cast<unsigned>(value[PARAM_CODEC_TAG]);
    if (value[PARAM_BITS_PER_SAMPLE] > 0) context->bits_per_coded_sample = value[PARAM_BITS_PER_SAMPLE];
    return true;
}

void releaseContext(AVCodecContext *context) {
    if (!context) {
        return;
    }
    delete static_cast<Resampler *>(context->opaque);
    context->opaque = nullptr;
    avcodec_free_context(&context);
}

/**
* Returns the AVCodec with the specified name, or NULL if it is not available.
*/
AVCodec *getCodecByName(JNIEnv *env, jstring codecName) {
    if (!codecName) {
        return nullptr;
    }
    const char *codecNameChars = env->GetStringUTFChars(codecName, nullptr);
    auto *codec = const_cast<AVCodec *>(avcodec_find_decoder_by_name(codecNameChars));
    env->ReleaseStringUTFChars(codecName, codecNameChars);
    return codec;
}


/**
 * Outputs a log message describing the avcodec error number.
 */
void logError(const char *functionName, int errorNumber) {
    char *buffer = (char *)malloc(ERROR_STRING_BUFFER_LENGTH * sizeof(char));
    av_strerror(errorNumber, buffer, ERROR_STRING_BUFFER_LENGTH);
    LOGE("Error in %s: %s", functionName, buffer);
    free(buffer);
}