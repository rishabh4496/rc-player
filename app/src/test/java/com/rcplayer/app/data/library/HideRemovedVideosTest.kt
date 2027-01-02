package com.rcplayer.app.data.library

import com.rcplayer.app.core.model.MediaSourceType
import com.rcplayer.app.core.model.VideoItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class HideRemovedVideosTest {
    private fun video(id: String) = VideoItem(
        id = id,
        title = id,
        uri = "content://media/external/video/media/$id",
        sourceType = MediaSourceType.LOCAL,
    )

    @Test fun removedVideoStaysHiddenAfterRescanFindsItAgain() {
        val scanned = listOf(video("1"), video("2"))

        val visible = hideRemovedVideos(scanned, setOf("1"))

        assertEquals(listOf("2"), visible.map { it.id })
    }

    @Test fun nothingRemovedKeepsTheListUnchanged() {
        val scanned = listOf(video("1"), video("2"))

        assertSame(scanned, hideRemovedVideos(scanned, emptySet()))
    }

    @Test fun removalOfUnknownIdHidesNothing() {
        val scanned = listOf(video("1"))

        assertEquals(listOf("1"), hideRemovedVideos(scanned, setOf("9")).map { it.id })
    }
}
