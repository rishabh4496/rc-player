#include <jni.h>
#include <android/log.h>
#include <net.h>
#include <gpu.h>

#include "ncnn_tile_geometry.h"

#include <algorithm>
#include <atomic>
#include <chrono>
#include <cstdint>
#include <cstring>
#include <memory>
#include <mutex>
#include <string>
#include <vector>

namespace {

constexpr char kLogTag[] = "RCPlayerNCNN";

struct Engine {
    ncnn::Net net;
    bool owns_gpu_reference = false;
    bool using_gpu = false;
    std::atomic<bool> cancel_requested{false};
    uint64_t processed_frames = 0;
    std::string param_path;
    std::string weights_path;
    std::string input_blob;
    std::string output_blob;
    int scale = 2;
    int tile_padding = 12;
    int output_crop = 0;
    int tile_size = 128;
};

std::mutex gpu_mutex;
int gpu_reference_count = 0;

void throw_java(JNIEnv* env, const char* message) {
    jclass exception = env->FindClass("java/lang/IllegalStateException");
    if (exception != nullptr) env->ThrowNew(exception, message);
}

std::string from_java(JNIEnv* env, jstring value) {
    if (value == nullptr) return {};
    const char* chars = env->GetStringUTFChars(value, nullptr);
    if (chars == nullptr) return {};
    std::string result(chars);
    env->ReleaseStringUTFChars(value, chars);
    return result;
}

bool acquire_gpu() {
    std::lock_guard<std::mutex> lock(gpu_mutex);
    if (gpu_reference_count == 0 && ncnn::create_gpu_instance() != 0) return false;
    if (ncnn::get_gpu_count() <= 0) {
        if (gpu_reference_count == 0) ncnn::destroy_gpu_instance();
        return false;
    }
    ++gpu_reference_count;
    return true;
}

void release_gpu() {
    std::lock_guard<std::mutex> lock(gpu_mutex);
    if (gpu_reference_count <= 0) return;
    --gpu_reference_count;
    if (gpu_reference_count == 0) ncnn::destroy_gpu_instance();
}

bool load_model(Engine& engine, const std::string& param_path, const std::string& weights_path, bool use_gpu) {
    engine.net.clear();
    engine.net.opt.use_vulkan_compute = use_gpu;
    engine.net.opt.num_threads = use_gpu ? 4 : 2;
    if (use_gpu) engine.net.set_vulkan_device(ncnn::get_gpu_device(0));
    const bool loaded = engine.net.load_param(param_path.c_str()) == 0 &&
        engine.net.load_model(weights_path.c_str()) == 0;
    engine.using_gpu = loaded && use_gpu;
    return loaded;
}

void destroy_engine(Engine* engine) {
    if (engine == nullptr) return;
    engine->net.clear();
    if (engine->owns_gpu_reference) release_gpu();
    delete engine;
}

bool process_frame(
    Engine& engine,
    const unsigned char* rgba_input,
    int width,
    int height,
    unsigned char* rgba_output
) {
    const int scale = engine.scale;
    const int output_width = width * scale;
    const int output_height = height * scale;
    const float input_norm[3] = {1.f / 255.f, 1.f / 255.f, 1.f / 255.f};
    const float output_norm[3] = {255.f, 255.f, 255.f};
    std::vector<unsigned char> tile_rgba;
    std::vector<unsigned char> padded_rgba;
    const int tile_padding = engine.tile_padding;
    const int tile_size = engine.tile_size;
    tile_rgba.reserve(static_cast<size_t>(tile_size + 2 * tile_padding) *
                      (tile_size + 2 * tile_padding) * scale * scale * 4u);

    for (int y = 0; y < height; y += tile_size) {
        for (int x = 0; x < width; x += tile_size) {
            if (engine.cancel_requested.load(std::memory_order_relaxed)) return false;
            const int center_x1 = std::min(x + tile_size, width);
            const int center_y1 = std::min(y + tile_size, height);
            const int center_width = center_x1 - x;
            const int center_height = center_y1 - y;
            const int source_x0 = engine.output_crop > 0 ? x - tile_padding : std::max(0, x - tile_padding);
            const int source_y0 = engine.output_crop > 0 ? y - tile_padding : std::max(0, y - tile_padding);
            const int unaligned_source_x1 = engine.output_crop > 0
                ? center_x1 + tile_padding
                : std::min(width, center_x1 + tile_padding);
            const int unaligned_source_y1 = engine.output_crop > 0
                ? center_y1 + tile_padding
                : std::min(height, center_y1 + tile_padding);
            const int unaligned_source_width = unaligned_source_x1 - source_x0;
            const int unaligned_source_height = unaligned_source_y1 - source_y0;
            const int source_width = engine.output_crop > 0
                ? rcplayer::alignNcnnInputDimension(unaligned_source_width, scale)
                : unaligned_source_width;
            const int source_height = engine.output_crop > 0
                ? rcplayer::alignNcnnInputDimension(unaligned_source_height, scale)
                : unaligned_source_height;

            ncnn::Mat tile;
            if (engine.output_crop > 0) {
                padded_rgba.resize(static_cast<size_t>(source_width) * source_height * 4u);
                for (int tile_y = 0; tile_y < source_height; ++tile_y) {
                    const int source_y = std::clamp(source_y0 + tile_y, 0, height - 1);
                    for (int tile_x = 0; tile_x < source_width; ++tile_x) {
                        const int source_x = std::clamp(source_x0 + tile_x, 0, width - 1);
                        const size_t src = (static_cast<size_t>(source_y) * width + source_x) * 4u;
                        const size_t dst = (static_cast<size_t>(tile_y) * source_width + tile_x) * 4u;
                        std::memcpy(padded_rgba.data() + dst, rgba_input + src, 4u);
                    }
                }
                tile = ncnn::Mat::from_pixels(
                    padded_rgba.data(), ncnn::Mat::PIXEL_RGBA2RGB, source_width, source_height);
            } else {
                tile = ncnn::Mat::from_pixels_roi(
                    rgba_input,
                    ncnn::Mat::PIXEL_RGBA2RGB,
                    width,
                    height,
                    source_x0,
                    source_y0,
                    source_width,
                    source_height
                );
            }
            if (tile.empty()) return false;
            tile.substract_mean_normalize(nullptr, input_norm);

            ncnn::Extractor extractor = engine.net.create_extractor();
            extractor.set_light_mode(true);
            if (extractor.input(engine.input_blob.c_str(), tile) != 0) return false;
            ncnn::Mat enhanced;
            if (extractor.extract(engine.output_blob.c_str(), enhanced) != 0 || enhanced.empty()) return false;
            const int expected_width = source_width * scale - engine.output_crop * scale * 2;
            const int expected_height = source_height * scale - engine.output_crop * scale * 2;
            if (enhanced.w != expected_width || enhanced.h != expected_height || enhanced.c != 3) {
                __android_log_print(ANDROID_LOG_ERROR, kLogTag, "Unexpected model output %dx%dx%d for tile %dx%d",
                                    enhanced.w, enhanced.h, enhanced.c, source_width, source_height);
                return false;
            }
            enhanced.substract_mean_normalize(nullptr, output_norm);
            tile_rgba.resize(static_cast<size_t>(enhanced.w) * enhanced.h * 4u);
            enhanced.to_pixels(tile_rgba.data(), ncnn::Mat::PIXEL_RGB2RGBA);

            const int crop_x = engine.output_crop > 0
                ? (tile_padding - engine.output_crop) * scale
                : (x - source_x0) * scale;
            const int crop_y = engine.output_crop > 0
                ? (tile_padding - engine.output_crop) * scale
                : (y - source_y0) * scale;
            const int copy_width = center_width * scale;
            const int copy_height = center_height * scale;
            const size_t copy_bytes = static_cast<size_t>(copy_width) * 4u;
            for (int row = 0; row < copy_height; ++row) {
                const size_t src = (static_cast<size_t>(crop_y + row) * enhanced.w + crop_x) * 4u;
                const size_t dst = (static_cast<size_t>(y * scale + row) * output_width + x * scale) * 4u;
                std::memcpy(rgba_output + dst, tile_rgba.data() + src, copy_bytes);
            }
        }
    }
    return true;
}

}  // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_com_rcplayer_app_player_ai_NcnnNative_create(
    JNIEnv* env,
    jobject,
    jstring param_path,
    jstring weights_path,
    jint scale_factor,
    jstring input_blob,
    jstring output_blob,
    jint tile_padding,
    jint output_crop,
    jint tile_size,
    jboolean prefer_vulkan
) {
    const std::string param = from_java(env, param_path);
    const std::string weights = from_java(env, weights_path);
    const std::string input_name = from_java(env, input_blob);
    const std::string output_name = from_java(env, output_blob);
    if (param.empty() || weights.empty() || input_name.empty() || output_name.empty() ||
        scale_factor < 2 || scale_factor > 4 || tile_padding < 0 || tile_padding > 64 ||
        output_crop < 0 || output_crop > tile_padding || tile_size < 64 || tile_size > 512) {
        throw_java(env, "NCNN model configuration is invalid");
        return 0;
    }

    auto* engine = new Engine();
    engine->param_path = param;
    engine->weights_path = weights;
    engine->input_blob = input_name;
    engine->output_blob = output_name;
    engine->scale = scale_factor;
    engine->tile_padding = tile_padding;
    engine->output_crop = output_crop;
    engine->tile_size = tile_size;
    if (prefer_vulkan == JNI_TRUE && acquire_gpu()) {
        engine->owns_gpu_reference = true;
        if (load_model(*engine, param, weights, true)) {
            __android_log_print(ANDROID_LOG_INFO, kLogTag, "NCNN model ready on Vulkan");
            return reinterpret_cast<jlong>(engine);
        }
        __android_log_print(ANDROID_LOG_WARN, kLogTag, "Vulkan model load failed; retrying with NCNN CPU");
        engine->net.clear();
        release_gpu();
        engine->owns_gpu_reference = false;
    }
    if (load_model(*engine, param, weights, false)) {
        __android_log_print(ANDROID_LOG_INFO, kLogTag, "NCNN model ready on CPU%s",
                            prefer_vulkan == JNI_TRUE ? " fallback" : " (stable playback mode)");
        return reinterpret_cast<jlong>(engine);
    }

    destroy_engine(engine);
    throw_java(env, "NCNN could not load the model on Vulkan or CPU");
    return 0;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_rcplayer_app_player_ai_NcnnNative_process(
    JNIEnv* env,
    jobject,
    jlong handle,
    jobject input_buffer,
    jint width,
    jint height,
    jobject output_buffer
) {
    auto* engine = reinterpret_cast<Engine*>(handle);
    auto* input = static_cast<unsigned char*>(env->GetDirectBufferAddress(input_buffer));
    auto* output = static_cast<unsigned char*>(env->GetDirectBufferAddress(output_buffer));
    const jlong input_capacity = env->GetDirectBufferCapacity(input_buffer);
    const jlong output_capacity = env->GetDirectBufferCapacity(output_buffer);
    if (engine == nullptr || input == nullptr || output == nullptr || width <= 0 || height <= 0) return JNI_FALSE;

    const jlong expected_input = static_cast<jlong>(width) * height * 4;
    const jlong expected_output = expected_input * engine->scale * engine->scale;
    if (input_capacity < expected_input || output_capacity < expected_output) return JNI_FALSE;
    const auto start = std::chrono::steady_clock::now();
    bool success = process_frame(*engine, input, width, height, output);
    if (!success && !engine->cancel_requested.load(std::memory_order_relaxed) && engine->using_gpu) {
        __android_log_print(ANDROID_LOG_WARN, kLogTag, "Vulkan inference failed; retrying the frame with NCNN CPU");
        engine->net.clear();
        if (engine->owns_gpu_reference) {
            release_gpu();
            engine->owns_gpu_reference = false;
        }
        if (load_model(*engine, engine->param_path, engine->weights_path, false)) {
            success = process_frame(*engine, input, width, height, output);
        }
    }
    if (success) ++engine->processed_frames;
    if (success && (engine->processed_frames <= 5 || engine->processed_frames % 60 == 0)) {
        const auto elapsed_ms = std::chrono::duration_cast<std::chrono::milliseconds>(
            std::chrono::steady_clock::now() - start).count();
        __android_log_print(ANDROID_LOG_INFO, kLogTag, "NCNN frame %llu: %dx%d in %lld ms (%s)",
                            static_cast<unsigned long long>(engine->processed_frames), width, height,
                            static_cast<long long>(elapsed_ms), engine->using_gpu ? "Vulkan" : "CPU");
    }
    return success ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT void JNICALL
Java_com_rcplayer_app_player_ai_NcnnNative_cancel(JNIEnv*, jobject, jlong handle) {
    auto* engine = reinterpret_cast<Engine*>(handle);
    if (engine != nullptr) engine->cancel_requested.store(true, std::memory_order_relaxed);
}

extern "C" JNIEXPORT void JNICALL
Java_com_rcplayer_app_player_ai_NcnnNative_destroy(JNIEnv*, jobject, jlong handle) {
    destroy_engine(reinterpret_cast<Engine*>(handle));
}
