package com.rcplayer.app.ui.library

import com.rcplayer.app.core.model.MediaSourceType
import com.rcplayer.app.core.model.VideoItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ContinueWatchingCandidateTest {
    private fun video(id: String, durationMs: Long, lastPositionMs: Long) = VideoItem(
        id = id,
        title = id,
        uri = "content://media/external/video/media/$id",
        sourceType = MediaSourceType.LOCAL,
        durationMs = durationMs,
        lastPositionMs = lastPositionMs,
    )

    @Test
    fun skipsTheMostRecentVideoWhenItCountsAsWatched() {
        val finished = video("finished", durationMs = 100_000L, lastPositionMs = 95_000L)
        val partial = video("partial", durationMs = 100_000L, lastPositionMs = 40_000L)

        assertEquals(partial, continueWatchingCandidate(listOf(finished, partial)))
    }

    @Test
    fun offersAVideoWithAnUnknownDurationWhenItWasStarted() {
        val unknownLength = video("unknown", durationMs = 0L, lastPositionMs = 12_000L)

        assertEquals(unknownLength, continueWatchingCandidate(listOf(unknownLength)))
    }

    @Test
    fun offersNothingWhenNoVideoWasStarted() {
        val untouched = video("untouched", durationMs = 100_000L, lastPositionMs = 0L)

        assertNull(continueWatchingCandidate(listOf(untouched)))
    }
}
