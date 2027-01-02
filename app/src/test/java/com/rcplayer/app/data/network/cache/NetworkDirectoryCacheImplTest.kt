package com.rcplayer.app.data.network.cache

import com.rcplayer.app.core.model.CachedDirectoryListing
import com.rcplayer.app.core.model.NetworkEntry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class NetworkDirectoryCacheImplTest {
    @get:Rule val temp = TemporaryFolder()
    private fun files() = temp.root.walk().filter { it.extension == "json" }.toList()
    private val entries = listOf(
        NetworkEntry("1", "my \"雪\" \n\\🎞.mp4", "/a\tb", false, 5_000_000_000L,
            "https://host/a?x=\"b\"", 12345, "video/mp4", dateModifiedEpochMs = 1_700_000_000_000L),
        NetworkEntry("2", "Folder", "/Folder", true, itemCountHint = 9),
        NetworkEntry("3", "b.mp4", "/b.mp4", false, sidecarPath = "/b.srt"),
    )

    @Test fun readsListingsSavedBeforeSidecarSubtitles() = runBlocking {
        val old = listOf(NetworkEntry("2", "Folder", "/Folder", true, itemCountHint = 9))
        NetworkDirectoryCacheImpl(temp.root, clock = { 1L }).put("h", "a", old)
        val file = files().single()
        file.writeText(file.readText().replace(",9,null,0]", ",9]"))
        assertEquals(old, NetworkDirectoryCacheImpl(temp.root).get("h", "a")?.entries)
    }

    @Test fun diskRoundTripWarmsMemory() = runBlocking {
        val writer = NetworkDirectoryCacheImpl(temp.root, clock = { 42L })
        writer.put("../host", "/a", entries)
        val reader = NetworkDirectoryCacheImpl(temp.root)
        val expected = CachedDirectoryListing("../host", "/a", entries, 42L)
        assertEquals(expected, reader.get("../host", "/a"))
        assertTrue(files().single().delete())
        assertEquals(expected, reader.get("../host", "/a"))
        assertEquals(expected, writer.get("../host", "/a"))
    }

    @Test fun memoryEvictsLeastRecentlyRead() = runBlocking {
        val cache = NetworkDirectoryCacheImpl(temp.root, 2, 0)
        cache.put("h", "a", entries)
        cache.put("h", "b", entries)
        assertNotNull(cache.get("h", "a"))
        cache.put("h", "c", entries)
        assertNull(cache.get("h", "b"))
        assertNotNull(cache.get("h", "a"))
    }

    @Test fun invalidationAndClearReachBothTiers() = runBlocking {
        val cache = NetworkDirectoryCacheImpl(temp.root)
        cache.put("a", "", entries)
        cache.put("a", "/sub", entries)
        cache.put("ab", "", emptyList())
        cache.invalidateHost("a")
        for (source in listOf(cache, NetworkDirectoryCacheImpl(temp.root))) {
            assertNull(source.get("a", ""))
            assertNull(source.get("a", "/sub"))
            assertEquals(emptyList<NetworkEntry>(), source.get("ab", "")?.entries)
        }
        cache.clear()
        assertNull(cache.get("ab", ""))
        assertTrue(files().isEmpty())
    }

    @Test fun diskBudgetEvictsOldest() = runBlocking {
        var now = 10000L
        NetworkDirectoryCacheImpl(temp.root, clock = { now }).put("h", "a", entries)
        val cache = NetworkDirectoryCacheImpl(temp.root, maxDiskBytes = files().single().length()) { now }
        now += 10000
        cache.put("h", "b", entries)
        val reader = NetworkDirectoryCacheImpl(temp.root)
        assertNull(reader.get("h", "a"))
        assertEquals(entries, reader.get("h", "b")?.entries)
    }

    @Test fun corruptFileIsRemovedAndCanBeReplaced() = runBlocking {
        NetworkDirectoryCacheImpl(temp.root).put("h", "", entries)
        files().single().appendText("garbage")
        val reader = NetworkDirectoryCacheImpl(temp.root)
        assertNull(reader.get("h", ""))
        assertTrue(files().isEmpty())
        reader.put("h", "", entries)
        assertEquals(entries, NetworkDirectoryCacheImpl(temp.root).get("h", "")?.entries)
    }
}
