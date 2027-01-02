package com.rcplayer.app.data.preview

import com.rcplayer.app.core.model.MediaSourceType
import com.rcplayer.app.core.model.VideoItem
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ThumbnailCacheManagerTest {
    @get:Rule val folder = TemporaryFolder()
    private val item = VideoItem("1", "video", "content://1", MediaSourceType.LOCAL)
    private var calls = 0
    private val extractor = object : FrameExtractor {
        override suspend fun extractThumbnail(item: VideoItem): ByteArray {
            calls++
            return ByteArray(8) { item.id.toByte() }
        }

        override suspend fun extractFrameAt(item: VideoItem, positionMs: Long): ByteArray {
            calls++
            return byteArrayOf((positionMs / 2000).toByte())
        }
    }

    private fun cache(memory: Int = 16, disk: Long = 24) =
        ThumbnailCacheManager(folder.root, extractor, memory, disk)

    @Test fun hitsMemoryAndSurvivesReopeningUntilCleared() = runBlocking {
        val cache = cache()
        val bytes = cache.getThumbnail(item)
        assertArrayEquals(ByteArray(8) { 1 }, bytes)
        assertArrayEquals(bytes, cache.getThumbnail(item))
        assertArrayEquals(bytes, cache().getThumbnail(item))
        assertEquals(1, calls)
        cache.clear()
        cache.getThumbnail(item)
        assertEquals(2, calls)
    }

    @Test fun changedFileVersionDoesNotReuseTheOldPreview() = runBlocking {
        val cache = cache()
        cache.getThumbnail(item)
        cache.getThumbnail(item.copy(dateModifiedEpochMs = 1L))
        assertEquals(2, calls)
    }

    @Test fun memoryEvictsLeastRecentlyUsedByByteSize() = runBlocking {
        val cache = cache(disk = 0)
        suspend fun load(id: Int) = cache.getThumbnail(item.copy(id = id.toString()))
        (1..100).forEach { load(it) }
        load(99)
        load(101)
        load(99)
        assertEquals(101, calls)
        load(100)
        assertEquals(102, calls)
    }

    @Test fun diskEvictsOldestModifiedAndStaysWithinBudget() = runBlocking {
        val cache = cache(memory = 0)
        cache.getThumbnail(item)
        val oldest = folder.root.walk().single { it.isFile }
        assertTrue(oldest.setLastModified(1000L))
        (2..100).forEach {
            cache.getThumbnail(item.copy(id = it.toString()))
            assertTrue(folder.root.walk().filter { it.isFile }.sumOf { it.length() } <= 24L)
        }
        assertFalse(oldest.exists())
        cache.getThumbnail(item)
        assertEquals(101, calls)
    }

    @Test fun reopeningWithSmallerBudgetTrimsExistingFilesOnFirstHit() = runBlocking {
        val initial = cache()
        initial.getThumbnail(item)
        initial.getThumbnail(item.copy(id = "2"))
        cache(disk = 8).getThumbnail(item)
        assertEquals(8L, folder.root.walk().filter { it.isFile }.sumOf { it.length() })
    }

    @Test fun scrubBucketsAreSeparateFromThumbnails() = runBlocking {
        val cache = cache()
        cache.getThumbnail(item)
        assertArrayEquals(byteArrayOf(0), cache.getScrubFrame(item, 50))
        assertArrayEquals(byteArrayOf(0), cache.getScrubFrame(item, 1999))
        assertArrayEquals(byteArrayOf(1), cache.getScrubFrame(item, 2000))
        assertEquals(3, calls)
    }

    @Test fun extractorExceptionsReturnNull() = runBlocking {
        var attempts = 0
        val broken = object : FrameExtractor {
            override suspend fun extractThumbnail(item: VideoItem): ByteArray {
                attempts++
                error("missing")
            }
            override suspend fun extractFrameAt(item: VideoItem, positionMs: Long): ByteArray = error("corrupt")
        }
        val cache = ThumbnailCacheManager(folder.root, broken)
        assertNull(cache.getThumbnail(item))
        assertNull(cache.getThumbnail(item))
        assertNull(cache.getScrubFrame(item, 10))
        assertEquals(1, attempts)
    }

    @Test fun failedPosterDoesNotSuppressScrubFrame() = runBlocking {
        var scrubCalls = 0
        val extractor = object : FrameExtractor {
            override suspend fun extractThumbnail(item: VideoItem): ByteArray? = null
            override suspend fun extractFrameAt(item: VideoItem, positionMs: Long): ByteArray? {
                scrubCalls++
                return byteArrayOf(7)
            }
        }
        val cache = ThumbnailCacheManager(folder.root, extractor)
        assertNull(cache.getThumbnail(item))
        assertEquals(byteArrayOf(7).toList(), cache.getScrubFrame(item, 1_000)?.toList())
        assertEquals(1, scrubCalls)
    }

    @Test fun previewCandidateCheckRejectsDirectoriesAndNonVideoExtensions() {
        assertTrue(isPreviewableVideoName("movie.MKV"))
        assertFalse(isPreviewableVideoName("poster.jpg"))
    }
}
