package com.rcplayer.app.data.library

import com.rcplayer.app.core.model.MediaSourceType
import com.rcplayer.app.core.model.VideoItem
import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryPersistenceCodecTest {
    @Test
    fun videoSnapshotsRoundTripAndIgnoreCorruptEntries() {
        val video = VideoItem(
            id = "content://provider/video|7",
            title = "A video\nwith a name",
            uri = "content://provider/video|7",
            sourceType = MediaSourceType.SMB,
            durationMs = 92_000L,
            sizeBytes = 12_345L,
            resolutionLabel = "1920x1080",
            isHdrCandidate = true,
            folderPath = "Movies/Folder|One",
            smbShareId = "share-1",
            lastPositionMs = 18_000L,
            lastPlayedEpochMs = 1_700_000_000_000L,
        )
        val encoded = LibraryPersistenceCodec.encodeVideoItems(listOf(video)) + "\ninvalid"

        assertEquals(listOf(video), LibraryPersistenceCodec.decodeVideoItems(encoded))
    }

    @Test
    fun importedUrisRoundTrip() {
        val uris = listOf("content://provider/a", "content://provider/path%20with%20space")

        assertEquals(uris, LibraryPersistenceCodec.decodeStringList(LibraryPersistenceCodec.encodeStringList(uris)))
    }
}
