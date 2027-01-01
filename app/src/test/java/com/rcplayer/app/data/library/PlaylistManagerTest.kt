package com.rcplayer.app.data.library

import com.rcplayer.app.core.model.MediaSourceType
import com.rcplayer.app.core.model.PlaybackQueue
import com.rcplayer.app.core.model.VideoItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaylistManagerTest {
    private val local = VideoItem("a", "A", "content://a", MediaSourceType.LOCAL)
    private val remote = VideoItem("b", "B", "smb://host/b", MediaSourceType.SMB)
    private val last = local.copy(id = "c", uri = "content://c")
    private val changes = mutableListOf<VideoItem?>()
    private val manager = PlaylistManager { changes.add(it) }

    @Test fun mixedQueueRemainsNavigableAfterFailure() {
        manager.setQueue(listOf(local, remote, last), -5)
        assertNull(manager.previous())
        assertEquals(remote, manager.next())
        manager.markItemFailed("b", "offline")
        assertEquals(mapOf("b" to "offline"), manager.queueFlow.value.failedItemReasons)
        manager.clearItemFailed("b")
        assertEquals(emptyMap<String, String>(), manager.queueFlow.value.failedItemReasons)
        manager.markItemFailed("b", "offline")
        assertEquals(last, manager.peekNext())
        assertEquals(last, manager.next())
        assertNull(manager.next())
        assertEquals(remote, manager.previous())
        assertEquals(local, manager.selectIndex(0))
        assertNull(manager.selectIndex(3))
        assertEquals(local, manager.queueFlow.value.currentItem)
        manager.setQueue(listOf(local, remote), 99)
        assertEquals(PlaybackQueue(listOf(local, remote), 1), manager.queueFlow.value)
    }

    @Test fun notifiesPrefetchAfterQueueAndSelectionChanges() {
        manager.enqueue(local)
        assertEquals(local, manager.queueFlow.value.currentItem)
        manager.enqueue(remote)
        manager.setQueue(listOf(local, remote, last))
        manager.next()
        manager.previous()
        manager.selectIndex(2)
        manager.removeAt(2)
        assertEquals(listOf(null, remote, remote, last, remote, null, null), changes)
    }

    @Test fun removalPreservesSelectionOrPicksNearestRemainingItem() {
        manager.setQueue(listOf(local, remote, last), 1)
        manager.removeAt(-1)
        manager.removeAt(3)
        manager.removeAt(0)
        assertEquals(remote, manager.queueFlow.value.currentItem)
        manager.markItemFailed("b", "deleted")
        manager.removeAt(0)
        assertEquals(PlaybackQueue(listOf(last), 0), manager.queueFlow.value)
        manager.removeAt(0)
        assertEquals(PlaybackQueue(), manager.queueFlow.value)
        manager.setQueue(emptyList(), 99)
        assertEquals(-1, manager.queueFlow.value.currentIndex)
    }
}

class LibraryMergeTest {
    @Test fun refreshRetainsImportsAndMergesHistoryWithoutDuplicates() {
        val a = VideoItem("a", "A", "content://a", MediaSourceType.LOCAL)
        val b = a.copy(id = "b", uri = "content://b")
        val played = a.copy(lastPositionMs = 10, lastPlayedEpochMs = 42)
        val result = mergeLibrary(listOf(a), listOf(a, b), listOf(played), mapOf("a" to 20L, "b" to 30L))
        assertEquals(listOf(played.copy(lastPositionMs = 20), b.copy(lastPositionMs = 30)), result)
    }

    @Test fun mediaDocumentVideoIdsMatchMediaStoreIds() {
        assertEquals(
            42L,
            mediaStoreVideoIdForDocument(
                "com.android.providers.media.documents",
                "video:42",
            ),
        )
        assertNull(mediaStoreVideoIdForDocument("com.android.externalstorage.documents", "primary:Movies/a.mp4"))
        assertNull(mediaStoreVideoIdForDocument("com.android.providers.media.documents", "image:42"))
        assertNull(mediaStoreVideoIdForDocument("com.android.providers.media.documents", "video:not-a-number"))
    }

    @Test fun externalStorageDocumentIdsResolveToTheirContainingFolder() {
        assertEquals(
            "Movies/RCPlayerSamples/",
            externalStorageRelativePathForDocument(
                "com.android.externalstorage.documents",
                "primary:Movies/RCPlayerSamples/clip.mp4",
            ),
        )
        assertNull(externalStorageRelativePathForDocument("com.android.externalstorage.documents", "primary:clip.mp4"))
        assertNull(externalStorageRelativePathForDocument("com.android.providers.media.documents", "primary:Movies/clip.mp4"))
    }

    @Test fun pickedDocumentMergeKeepsScannedMetadataWithoutDuplicate() {
        val scanned = VideoItem(
            id = "content://media/external/video/media/42",
            title = "clip.mp4",
            uri = "content://media/external/video/media/42",
            sourceType = MediaSourceType.LOCAL,
            durationMs = 15_000,
            sizeBytes = 4_096,
            dateAddedEpochMs = 100,
        )
        val picked = scanned.copy(
            uri = "content://com.android.providers.media.documents/document/video%3A42",
            durationMs = 0,
            dateAddedEpochMs = 200,
        )

        val result = mergeLibrary(listOf(scanned), listOf(picked), emptyList(), emptyMap())

        assertEquals(listOf(scanned), result)
    }
}
