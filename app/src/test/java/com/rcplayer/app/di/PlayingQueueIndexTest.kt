package com.rcplayer.app.di

import com.rcplayer.app.core.model.MediaSourceType
import com.rcplayer.app.core.model.VideoItem
import org.junit.Assert.assertEquals
import org.junit.Test

class PlayingQueueIndexTest {
    private val queue = listOf("a", "b", "a").map { VideoItem(it, it, "file:///$it", MediaSourceType.LOCAL) }

    @Test fun theSecondCopyOfAVideoStaysSelected() {
        assertEquals(2, playingQueueIndex(queue, currentIndex = 1, activeId = "a", playingIndex = 2))
        assertEquals(2, playingQueueIndex(queue, currentIndex = 2, activeId = "a", playingIndex = -1))
    }

    @Test fun aStalePlayerIndexFallsBackToTheVideoId() {
        assertEquals(1, playingQueueIndex(queue, currentIndex = 0, activeId = "b", playingIndex = 2))
        assertEquals(-1, playingQueueIndex(queue, currentIndex = 0, activeId = "z", playingIndex = 0))
    }
}
