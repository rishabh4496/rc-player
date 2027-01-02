#ifndef NEXTPLAYER_FFCOMMON_H
#define NEXTPLAYER_FFCOMMON_H

#include <jni.h>
#include <android/log.h>

extern "C" {
#include <libavcodec/avcodec.h>
#include "libswresample/swresample.h"
};

#define LOG_TAG "ffmpeg_jni"
#define LOGE(...) \
  ((void)__android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__))
#define ERROR_STRING_BUFFER_LENGTH 256


/**
 * Releases the specified context.
 */
void releaseContext(AVCodecContext *context);

/** Converts decoded audio to the format the player was told about, whatever the stream does later. */
struct Resampler {
    SwrContext *swr = nullptr;
    AVChannelLayout outLayout{};
    AVChannelLayout inLayout{};
    int outRate = 0;
    int inRate = 0;
    int inFormat = -1;

    int prepare(const AVFrame *frame, AVSampleFormat outFormat);
    void reset();

    ~Resampler();
};

/** Order of the integers CodecParams.toIntArray() hands over from Kotlin. */
enum CodecParam {
    PARAM_WIDTH, PARAM_HEIGHT, PARAM_SAMPLE_RATE, PARAM_CHANNELS,
    PARAM_BLOCK_ALIGN, PARAM_BIT_RATE, PARAM_CODEC_TAG, PARAM_BITS_PER_SAMPLE, PARAM_COUNT
};

/**
 * Copies the container's codec setup and extradata into a context that is not open yet. Many older
 * codecs (WMA, RealAudio, ADPCM, MS-MPEG4, Indeo) cannot open or decode without these.
 */
bool configureContext(JNIEnv *env, AVCodecContext *context, jbyteArray extraData, jintArray params);

/**
* Returns the AVCodec with the specified name, or NULL if it is not available.
*/
AVCodec *getCodecByName(JNIEnv *env, jstring codecName);

/**
 * Outputs a log message describing the avcodec error number.
 */
void logError(const char *functionName, int errorNumber);

#endif //NEXTPLAYER_FFCOMMON_H
