package com.rcplayer.app.data.smb

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class SmbPrefetchCacheTest {
    @Test fun capsEntriesAtFourMiBAndEvictsLeastRecentlyUsedAboveEightMiB() = runBlocking {
        val cache = SmbPrefetchCache()
        val cap = 4 * 1024 * 1024
        val first = FakeHandle(6_000_000)
        assertTrue(cache.prefetch("a") { first })
        assertEquals(cap, first.bytesRead)
        assertEquals(1, first.closes)
        assertEquals(6_000_000L, cache.cachedLength("a"))
        assertTrue(cache.prefetch("b") { FakeHandle(cap.toLong()) })
        assertTrue(cache.hasCachedPrefix("b"))
        assertEquals(1, cache.readCached("a", cap - 1L, ByteArray(2), 0, 2))
        assertEquals(0, cache.readCached("a", cap.toLong(), ByteArray(2), 0, 2))
        assertTrue(cache.prefetch("c") { FakeHandle(1) })
        assertFalse(cache.hasCachedPrefix("b"))
        assertTrue(cache.hasCachedPrefix("a"))
        assertTrue(cache.hasCachedPrefix("c"))
        cache.clear()
        assertNull(cache.cachedLength("a"))
    }

    @Test fun failedPrefetchClosesFileAndPublishesNothing() = runBlocking {
        val handle = FakeHandle().apply { fail = true }
        val cache = SmbPrefetchCache()
        assertFalse(cache.prefetch("a") { handle })
        assertFalse(cache.hasCachedPrefix("a"))
        assertEquals(1, handle.closes)
    }
}
