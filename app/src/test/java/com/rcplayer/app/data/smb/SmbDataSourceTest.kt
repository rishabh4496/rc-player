package com.rcplayer.app.data.smb

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

internal class FakeHandle(override val length: Long = 10) : SmbFileHandle {
    @Volatile
    var closes = 0
    @Volatile
    var fail = false
    @Volatile
    var bytesRead = 0
    // The producer thread keeps appending while a test reads this.
    val requestedReadLengths = CopyOnWriteArrayList<Int>()
    override fun readAt(offset: Long, buffer: ByteArray, destOffset: Int, length: Int): Int {
        check(closes == 0)
        if (fail) throw IOException("lost connection")
        requestedReadLengths += length
        if (offset >= this.length) return -1
        val count = minOf(length.toLong(), this.length - offset, 65536L).toInt()
        repeat(count) { buffer[destOffset + it] = (offset + it).toByte() }
        bytesRead += count
        return count
    }
    override fun close() { closes++ }
}

class SmbDataSourceTest {
    private val uri = "smb://nas/movie%201.mkv"
    private val cache = SmbPrefetchCache(4)
    private val handles = CopyOnWriteArrayList<FakeHandle>()
    private val adapter = FakeAdapter().apply {
        open = { path ->
            assertEquals("movie 1.mkv", path)
            FakeHandle().also { handles.add(it) }
        }
    }
    // The local Android stub returns null for Uri.parse. Exercise the stream used by Media3.
    private val stream = SmbStream({ config.takeIf { it.id == "nas" } }, adapter, cache)
    private val buffer = ByteArray(10)

    @Test fun boundedRequestReportsRequestedLengthButStopsAtFileEnd() {
        assertEquals(5L, stream.open(uri, 9, 5))
        assertEquals(1, stream.read(buffer, 0, 5))
        assertEquals(-1, stream.read(buffer, 0, 1))
        stream.close()
    }

    @Test fun invalidSeekReleasesOpenedHandle() {
        assertThrows(IOException::class.java) { stream.open(uri, 11, -1) }
        assertEquals(1, handles.single().closes)
    }

    @Test fun readsSequentialAndRandomSeekOffsetsAccurately() {
        assertEquals(10L, stream.open(uri, 0, -1))
        assertEquals(3, stream.read(buffer, 0, 3))
        assertEquals(7, stream.read(buffer, 3, 7))
        assertArrayEquals(ByteArray(10) { it.toByte() }, buffer)
        assertEquals(-1, stream.read(buffer, 0, 1))
        stream.close()
        for (position in listOf(7L, 1L, 5L)) {
            assertEquals(2L, stream.open(uri, position, 2))
            assertEquals(2, stream.read(buffer, 2, 6))
            assertEquals(position.toByte(), buffer[2])
            assertEquals(-1, stream.read(buffer, 0, 1))
            stream.close()
        }
        awaitCondition { handles.all { it.closes == 1 } }
    }

    @Test fun servesCachedPrefixWhileProducerFillsAhead() = runBlocking {
        assertTrue(cache.prefetch(uri) { FakeHandle() })
        assertEquals(9L, stream.open(uri, 1, -1))
        assertEquals(3, stream.read(buffer, 0, 9))
        assertEquals(6, stream.read(buffer, 3, 6))
        assertArrayEquals(ByteArray(9) { (it + 1).toByte() }, buffer.copyOf(9))
        stream.close()
        awaitCondition { handles.single().closes == 1 }
        assertEquals(1, handles.single().closes)
    }

    @Test fun closesHandleOnMidStreamFailure() {
        val failingHandle = FakeHandle().apply { fail = true }
        val failureStream = SmbStream({ config }, FakeAdapter().apply { open = { failingHandle } }, null)
        failureStream.open(uri, 0, -1)
        assertThrows(IOException::class.java) { failureStream.read(buffer, 0, 1) }
        awaitCondition { failingHandle.closes == 1 }
        assertEquals(1, failingHandle.closes)
        failureStream.close()
        assertEquals(1, failingHandle.closes)
    }

    @Test fun producerReadsAheadIntoTheRingBeforeConsumerRequestsTheBytes() {
        val largeHandle = FakeHandle(2L * 1024L * 1024L)
        val localAdapter = FakeAdapter().apply { open = { largeHandle } }
        val localStream = SmbStream({ config }, localAdapter, null)
        localStream.open(uri, 0, -1)

        assertEquals(1, localStream.read(ByteArray(1), 0, 1))
        awaitCondition { largeHandle.bytesRead > 1 }
        assertTrue(largeHandle.bytesRead > 1)
        localStream.close()
    }

    @Test fun producerCoalescesReadsIntoHalfMegabyteChunks() {
        val largeHandle = FakeHandle(2L * 1024L * 1024L)
        val localAdapter = FakeAdapter().apply { open = { largeHandle } }
        val localStream = SmbStream({ config }, localAdapter, null)
        localStream.open(uri, 0, -1)

        assertEquals(1, localStream.read(ByteArray(1), 0, 1))
        awaitCondition { largeHandle.requestedReadLengths.isNotEmpty() }
        assertTrue(largeHandle.requestedReadLengths.any { it >= 512 * 1024 })
        localStream.close()
    }

    @Test fun circularBufferWrapsWithoutReorderingBytes() {
        val largeHandle = FakeHandle(4_096)
        val localAdapter = FakeAdapter().apply { open = { largeHandle } }
        val localStream = SmbStream({ config }, localAdapter, null, ringBufferCapacity = 1_024, readChunkBytes = 512)
        localStream.open(uri, 0, -1)
        val actual = ByteArray(4_096)
        var offset = 0
        while (offset < actual.size) {
            offset += localStream.read(actual, offset, actual.size - offset)
        }

        assertArrayEquals(ByteArray(actual.size) { it.toByte() }, actual)
        localStream.close()
    }

    @Test fun reopeningCancelsOldGenerationWithoutWaitingForItsBlockedRead() {
        val started = CountDownLatch(1)
        val finishRead = CountDownLatch(1)
        val oldHandle = object : SmbFileHandle {
            override val length = 32L
            @Volatile var closed = false
            override fun readAt(offset: Long, buffer: ByteArray, destOffset: Int, length: Int): Int {
                started.countDown()
                finishRead.await(5, TimeUnit.SECONDS)
                if (closed) throw IOException("closed")
                buffer[destOffset] = 11
                return 1
            }
            override fun close() { closed = true }
        }
        val newHandle = FakeHandle(32)
        val localAdapter = FakeAdapter().apply {
            open = { path -> if (path == "old.mkv") oldHandle else newHandle }
        }
        val localStream = SmbStream({ config }, localAdapter, null)
        localStream.open("smb://nas/old.mkv", 0, -1)
        val oldReadStarted = CountDownLatch(1)
        val oldRead = Thread {
            oldReadStarted.countDown()
            runCatching { localStream.read(ByteArray(1), 0, 1) }
        }.apply { start() }
        assertTrue(started.await(2, TimeUnit.SECONDS))
        assertTrue(oldReadStarted.await(2, TimeUnit.SECONDS))
        awaitCondition { oldRead.state == Thread.State.WAITING || oldRead.state == Thread.State.TIMED_WAITING }

        val beforeSeek = System.nanoTime()
        localStream.open("smb://nas/new.mkv", 3, -1)
        val seekMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - beforeSeek)
        assertTrue("seek waited for old SMB read: ${seekMs}ms", seekMs < 1_000)
        oldRead.join(1_000)
        assertFalse(oldRead.isAlive)
        awaitCondition { oldHandle.closed }
        assertTrue(oldHandle.closed)
        val newBytes = ByteArray(1)
        assertEquals(1, localStream.read(newBytes, 0, 1))
        assertEquals(3.toByte(), newBytes[0])
        localStream.close()
        finishRead.countDown()
    }

    @Test fun producerClosesHandleAfterReachingEof() {
        val smallHandle = FakeHandle(10)
        val localStream = SmbStream({ config }, FakeAdapter().apply { open = { smallHandle } }, null)
        localStream.open(uri, 0, -1)
        val out = ByteArray(10)
        var read = 0
        while (read < out.size) {
            val n = localStream.read(out, read, out.size - read)
            if (n < 0) break
            read += n
        }
        awaitCondition { smallHandle.closes == 1 }
        assertEquals(1, smallHandle.closes)
        localStream.close()
        assertEquals(1, smallHandle.closes)
    }

    private fun awaitCondition(timeoutMs: Long = 2_000, condition: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        while (!condition() && System.nanoTime() < deadline) Thread.sleep(5)
        assertTrue("condition did not become true within ${timeoutMs}ms", condition())
    }
}
