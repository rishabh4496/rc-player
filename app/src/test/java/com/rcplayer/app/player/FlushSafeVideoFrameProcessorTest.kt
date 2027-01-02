package com.rcplayer.app.player

import androidx.media3.common.VideoFrameProcessor
import java.lang.reflect.Proxy
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FlushSafeVideoFrameProcessorTest {
    private val glExecutor = Executors.newSingleThreadExecutor()
    private val rejecting = AtomicBoolean(false)
    private val calls = mutableListOf<String>()

    /** Flushing Media3's processor starts by rejecting frames until the next one is registered. */
    private val delegate = Proxy.newProxyInstance(
        VideoFrameProcessor::class.java.classLoader,
        arrayOf(VideoFrameProcessor::class.java),
    ) { _, method, _ ->
        calls += method.name
        if (method.name == "flush") rejecting.set(true)
        if (method.returnType == Boolean::class.javaPrimitiveType) true else null
    } as VideoFrameProcessor

    private val processor = FlushSafeVideoFrameProcessor(delegate, glExecutor)

    @After
    fun stopThread() {
        glExecutor.shutdownNow()
    }

    @Test
    fun workQueuedBeforeASeekCannotUndoItsFlush() {
        // What registering a frame queues: accept frames again, behind whatever is being drawn.
        glExecutor.execute {
            Thread.sleep(100)
            rejecting.set(false)
        }

        processor.flush()
        glExecutor.submit {}.get()

        assertTrue(rejecting.get())
    }

    @Test
    fun everythingElseGoesToMedia3AndReleaseEndsTheThread() {
        processor.registerInputFrame()
        processor.release()

        assertEquals(listOf("registerInputFrame", "release"), calls)
        assertTrue(glExecutor.isShutdown)
    }
}
