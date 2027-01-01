package com.rcplayer.app.player.ai

import java.nio.ByteBuffer

internal object NcnnNative {
    init {
        System.loadLibrary("rcplayer_ncnn")
    }

    external fun create(
        paramPath: String,
        weightsPath: String,
        scaleFactor: Int,
        inputBlob: String,
        outputBlob: String,
        tilePadding: Int,
        outputCrop: Int,
        tileSize: Int,
        preferVulkan: Boolean,
    ): Long
    external fun process(handle: Long, rgbaInput: ByteBuffer, width: Int, height: Int, rgbaOutput: ByteBuffer): Boolean
    external fun cancel(handle: Long)
    external fun resetCancel(handle: Long)
    external fun isCancelled(handle: Long): Boolean
    external fun destroy(handle: Long)
}
