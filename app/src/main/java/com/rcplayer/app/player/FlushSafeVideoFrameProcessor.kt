@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.rcplayer.app.player

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.ColorInfo
import androidx.media3.common.DebugViewProvider
import androidx.media3.common.VideoFrameProcessor
import androidx.media3.common.util.Util
import androidx.media3.effect.DefaultVideoFrameProcessor
import java.util.concurrent.Executor
import java.util.concurrent.ExecutorService

/**
 * Media3 queues "accept frames again" on the GL thread for every frame it registers. A seek first
 * tells the effect pipeline to reject frames and only then cancels queued tasks, so one that is
 * already running can undo the rejection. A frame from before the seek is then counted against one
 * from after it, and playback stops with a NoSuchElementException in ExternalTextureManager.
 * Letting the GL thread finish what is queued before flushing leaves nothing that can undo it.
 * Frames are registered and flushed on the same thread, so no new task can arrive in between.
 */
internal class FlushSafeVideoFrameProcessor(
    private val delegate: VideoFrameProcessor,
    private val glExecutor: ExecutorService,
) : VideoFrameProcessor by delegate {
    override fun flush() {
        try {
            glExecutor.submit {}.get()
        } catch (_: InterruptedException) {
            // The flush below sees the interrupt and reports it.
            Thread.currentThread().interrupt()
        }
        delegate.flush()
    }

    override fun release() {
        try {
            delegate.release()
        } finally {
            glExecutor.shutdown()
        }
    }
}

/** Media3's own processor, on a GL thread this app can wait for. */
internal class FlushSafeVideoFrameProcessorFactory : VideoFrameProcessor.Factory {
    override fun create(
        context: Context,
        debugViewProvider: DebugViewProvider,
        outputColorInfo: ColorInfo,
        renderFramesAutomatically: Boolean,
        listenerExecutor: Executor,
        listener: VideoFrameProcessor.Listener,
    ): VideoFrameProcessor {
        val glExecutor = Util.newSingleThreadExecutor(GL_THREAD_NAME)
        val processor = try {
            DefaultVideoFrameProcessor.Factory.Builder()
                .setExecutorService(glExecutor)
                .build()
                .create(
                    context,
                    debugViewProvider,
                    outputColorInfo,
                    renderFramesAutomatically,
                    listenerExecutor,
                    listener,
                )
        } catch (error: Throwable) {
            glExecutor.shutdown()
            throw error
        }
        return FlushSafeVideoFrameProcessor(processor, glExecutor)
    }

    private companion object {
        const val GL_THREAD_NAME = "RcVideoEffects"
    }
}
