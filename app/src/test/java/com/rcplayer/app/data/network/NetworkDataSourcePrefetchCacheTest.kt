package com.rcplayer.app.data.network

import androidx.media3.datasource.DataSource
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkDataSourcePrefetchCacheTest {
    @Test fun failedSourceIsThrottledPerUriThenRetriedAfterCooldown() = runBlocking {
        var nowMs = 0L
        var attempts = 0
        val cache = NetworkDataSourcePrefetchCache(
            failureCooldownMs = 30_000L,
            nowMs = { nowMs },
        )
        val unavailable = DataSource.Factory {
            attempts++
            error("offline")
        }

        assertFalse(cache.prefetch("http://server/video.mp4", unavailable))
        assertFalse(cache.prefetch("http://server/video.mp4", unavailable))
        assertEquals(1, attempts)

        nowMs = 30_001L
        assertFalse(cache.prefetch("http://server/video.mp4", unavailable))
        assertEquals(2, attempts)
    }

    @Test fun timeoutWaitingForMutexDoesNotPoisonWaitingUriCooldown() = runBlocking {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val cache = NetworkDataSourcePrefetchCache(timeoutMs = 150L, failureCooldownMs = 60_000L)
        val blockingFactory = DataSource.Factory {
            started.countDown()
            release.await(2, TimeUnit.SECONDS)
            error("done")
        }
        var secondAttempts = 0
        val secondFactory = DataSource.Factory {
            secondAttempts++
            error("offline")
        }

        val firstJob = async(Dispatchers.IO) { cache.prefetch("http://server/a.mp4", blockingFactory) }
        assertTrue(started.await(2, TimeUnit.SECONDS))
        assertFalse(cache.prefetch("http://server/b.mp4", secondFactory))
        assertEquals(0, secondAttempts)
        release.countDown()
        firstJob.await()

        // Waiting URI was never attempted, so it must NOT be blocked by failure cooldown.
        assertFalse(cache.prefetch("http://server/b.mp4", secondFactory))
        assertEquals(1, secondAttempts)
    }

    @Test fun cancelledPrefetchDoesNotPoisonUriCooldown() = runBlocking {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val cache = NetworkDataSourcePrefetchCache(timeoutMs = 5_000L, failureCooldownMs = 60_000L)
        var attempts = 0
        val factory = DataSource.Factory {
            attempts++
            started.countDown()
            release.await(2, TimeUnit.SECONDS)
            error("interrupted")
        }

        val job = launch(Dispatchers.IO) {
            try {
                cache.prefetch("http://server/cancel.mp4", factory)
            } catch (_: CancellationException) {
            }
        }
        assertTrue(started.await(2, TimeUnit.SECONDS))
        delay(20L)
        job.cancel()
        release.countDown()
        job.join()
        assertEquals(1, attempts)

        // Cancelled attempt must not enter cooldown; retry runs immediately.
        cache.prefetch("http://server/cancel.mp4", factory)
        assertEquals(2, attempts)
    }
}
