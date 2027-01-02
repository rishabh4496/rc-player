package com.rcplayer.app.player.ffmpeg

import android.util.Log

/** The native FFmpeg libraries built by ffmpeg/build-ffmpeg.sh. */
object FfmpegLibrary {
    private val loaded: Boolean by lazy {
        // Loading this one loads the FFmpeg libraries it links against.
        runCatching { System.loadLibrary("rcffmpeg") }
            .onFailure { Log.e("FfmpegLibrary", "FFmpeg is not available", it) }
            .isSuccess
    }

    @JvmStatic
    fun isAvailable(): Boolean = loaded

    @get:JvmStatic
    val version: String by lazy { ffmpegGetVersion() }

    @get:JvmStatic
    val inputBufferPaddingSize: Int by lazy { ffmpegGetInputBufferPaddingSize() }

    @JvmStatic
    fun hasDecoder(name: String?): Boolean = name != null && loaded && ffmpegHasDecoder(name)

    @JvmStatic
    private external fun ffmpegGetVersion(): String

    @JvmStatic
    private external fun ffmpegGetInputBufferPaddingSize(): Int

    @JvmStatic
    private external fun ffmpegHasDecoder(codecName: String): Boolean
}
