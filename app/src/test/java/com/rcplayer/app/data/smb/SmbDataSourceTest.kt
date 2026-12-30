package com.rcplayer.app.data.smb

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

internal class FakeHandle(override val length: Long = 10) : SmbFileHandle {
    var closes = 0
    var fail = false
    var bytesRead = 0
    override fun readAt(offset: Long, buffer: ByteArray, destOffset: Int, length: Int): Int {
        check(closes == 0)
        if (fail) throw IOException("lost connection")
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
    private val handles = mutableListOf<FakeHandle>()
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
        assertTrue(handles.all { it.closes == 1 })
    }

    @Test fun servesOpeningBytesFromPrefetchCacheBeforeOpeningSocket() = runBlocking {
        assertTrue(cache.prefetch(uri) { FakeHandle() })
        assertEquals(9L, stream.open(uri, 1, -1))
        assertEquals(3, stream.read(buffer, 0, 9))
        assertTrue(handles.isEmpty())
        assertEquals(6, stream.read(buffer, 3, 6))
        assertArrayEquals(ByteArray(9) { (it + 1).toByte() }, buffer.copyOf(9))
        stream.close()
        assertEquals(1, handles.single().closes)
    }

    @Test fun closesHandleOnMidStreamFailure() {
        stream.open(uri, 0, -1)
        stream.read(buffer, 0, 1)
        handles.single().fail = true
        assertThrows(IOException::class.java) { stream.read(buffer, 0, 1) }
        assertEquals(1, handles.single().closes)
        stream.close()
        assertEquals(1, handles.single().closes)
    }
}
