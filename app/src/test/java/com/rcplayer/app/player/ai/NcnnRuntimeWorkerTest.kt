package com.rcplayer.app.player.ai

import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class NcnnRuntimeWorkerTest {
    @Test fun runtimeTasksAreSerializedOnOneThread() {
        val firstStarted = CountDownLatch(1)
        val releaseFirst = CountDownLatch(1)
        val secondStarted = CountDownLatch(1)
        val activeTasks = AtomicInteger(0)
        val maxActiveTasks = AtomicInteger(0)
        val workerThreads = CopyOnWriteArrayList<Thread>()

        NcnnRuntimeWorker.execute {
            workerThreads += Thread.currentThread()
            maxActiveTasks.updateAndGet { maxOf(it, activeTasks.incrementAndGet()) }
            firstStarted.countDown()
            try {
                check(releaseFirst.await(2, TimeUnit.SECONDS))
            } finally {
                activeTasks.decrementAndGet()
            }
        }

        assertTrue(firstStarted.await(2, TimeUnit.SECONDS))
        NcnnRuntimeWorker.execute {
            workerThreads += Thread.currentThread()
            maxActiveTasks.updateAndGet { maxOf(it, activeTasks.incrementAndGet()) }
            activeTasks.decrementAndGet()
            secondStarted.countDown()
        }

        assertFalse(secondStarted.await(100, TimeUnit.MILLISECONDS))
        releaseFirst.countDown()
        assertTrue(secondStarted.await(2, TimeUnit.SECONDS))
        assertEquals(1, maxActiveTasks.get())
        assertEquals(2, workerThreads.size)
        assertSame(workerThreads[0], workerThreads[1])
    }
}
