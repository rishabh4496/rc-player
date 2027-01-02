cmake_minimum_required(VERSION 3.22.1)
project(rcplayer_ncnn LANGUAGES CXX)

if(NOT DEFINED NCNN_SDK_ROOT)
    message(FATAL_ERROR "NCNN_SDK_ROOT must point to the extracted Tencent NCNN Android SDK")
endif()

set(NCNN_CONFIG_DIR "${NCNN_SDK_ROOT}/${ANDROID_ABI}/lib/cmake/ncnn")
if(NOT EXISTS "${NCNN_CONFIG_DIR}/ncnnConfig.cmake")
    message(FATAL_ERROR "NCNN config not found at ${NCNN_CONFIG_DIR}")
endif()
include("${NCNN_CONFIG_DIR}/ncnnConfig.cmake")

add_library(rcplayer_ncnn SHARED ncnn_jni.cpp)
target_compile_features(rcplayer_ncnn PRIVATE cxx_std_17)
target_link_libraries(rcplayer_ncnn PRIVATE ncnn android log)

# --- FFmpeg fallback decoders and container reader ---
if(NOT DEFINED FFMPEG_ROOT)
    message(FATAL_ERROR "FFMPEG_ROOT must point to the output of ffmpeg/build-ffmpeg.sh")
endif()

set(FFMPEG_LIBRARIES avfilter avformat avcodec swresample swscale avutil)
foreach(name ${FFMPEG_LIBRARIES})
    add_library(${name} SHARED IMPORTED)
    set_target_properties(${name} PROPERTIES IMPORTED_LOCATION "${FFMPEG_ROOT}/lib/${ANDROID_ABI}/lib${name}.so")
endforeach()

add_library(rcffmpeg SHARED
    ffmpeg/ffaudio.cpp
    ffmpeg/ffcommon.cpp
    ffmpeg/ffextractor.cpp
    ffmpeg/ffmain.cpp
    ffmpeg/ffvideo.cpp)
target_compile_features(rcffmpeg PRIVATE cxx_std_17)
target_include_directories(rcffmpeg PRIVATE "${FFMPEG_ROOT}/include/${ANDROID_ABI}")
target_link_libraries(rcffmpeg PRIVATE ${FFMPEG_LIBRARIES} android log z)
