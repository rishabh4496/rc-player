package com.rcplayer.app.data.library

import com.rcplayer.app.core.model.MediaSourceType
import com.rcplayer.app.core.model.VideoItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EpisodeOrderingTest {
    private fun video(id: String, title: String, durationMs: Long = 10_000L, lastPositionMs: Long = 0L) = VideoItem(
        id = id,
        title = title,
        uri = "file:///$id",
        sourceType = MediaSourceType.LOCAL,
        durationMs = durationMs,
        lastPositionMs = lastPositionMs,
    )

    @Test fun parsesStandardSeasonEpisodeFormats() {
        assertEquals(EpisodeKey("show", 1, 1), EpisodeOrdering.parseEpisodeKey("Show.S01E01.1080p.mkv"))
        assertEquals(EpisodeKey("show", 1, 2), EpisodeOrdering.parseEpisodeKey("Show.S01E02.720p.mp4"))
        assertEquals(EpisodeKey("show", 1, 10), EpisodeOrdering.parseEpisodeKey("Show.S01E10.WEB-DL.mkv"))
        assertEquals(EpisodeKey("my show", 1, 2), EpisodeOrdering.parseEpisodeKey("my_show s1e2.mkv"))
        assertEquals(EpisodeKey("dark matter", 2, 5), EpisodeOrdering.parseEpisodeKey("Dark Matter 2x05.mp4"))
        assertEquals(EpisodeKey("dark matter", 1, 5), EpisodeOrdering.parseEpisodeKey("Dark.Matter.1x05.mkv"))
    }

    @Test fun parsesEpisodeEpAndDashFormats() {
        assertEquals(EpisodeKey("frieren", 1, 12), EpisodeOrdering.parseEpisodeKey("Frieren Ep 12.mkv"))
        assertEquals(EpisodeKey("frieren", 1, 3), EpisodeOrdering.parseEpisodeKey("Frieren Episode 03 Final.mp4"))
        assertEquals(EpisodeKey("frieren", 1, 2), EpisodeOrdering.parseEpisodeKey("Frieren - 02 [1080p].mkv"))
        assertEquals(EpisodeKey("frieren", 1, 4), EpisodeOrdering.parseEpisodeKey("Frieren - 04.mkv"))
    }

    @Test fun returnsNullForNonEpisodeTitles() {
        assertNull(EpisodeOrdering.parseEpisodeKey("Inception.2010.1080p.mkv"))
        assertNull(EpisodeOrdering.parseEpisodeKey("Home Video 1920x1080.mp4"))
        assertNull(EpisodeOrdering.parseEpisodeKey("Blade Runner - 2049.mkv"))
        assertNull(EpisodeOrdering.parseEpisodeKey("Random Clip"))
    }

    @Test fun orderForNextEpisodeSortsNaturallyIncludingDoubleDigitEpisodes() {
        val ep10 = video("10", "Show.S01E10.mkv")
        val ep2 = video("2", "Show.S01E02.mkv")
        val ep1 = video("1", "Show.S01E01.mkv")
        val movie = video("m", "Movie.2024.mkv")
        val s2e1 = video("s2e1", "Show.S02E01.mkv")
        val other2 = video("o2", "Other 1x02.mkv")
        val other1 = video("o1", "Other 1x01.mkv")

        val ordered = EpisodeOrdering.orderForNextEpisode(listOf(movie, ep10, other2, ep2, s2e1, other1, ep1))

        assertEquals(
            listOf("m", "1", "2", "10", "s2e1", "o1", "o2"),
            ordered.map { it.id },
        )
    }

    @Test fun findNextEpisodeReturnsImmediateNextIncludingSeasonRollover() {
        val ep1 = video("1", "Show.S01E01.mkv")
        val ep2 = video("2", "Show.S01E02.mkv")
        val ep10 = video("10", "Show.S01E10.mkv")
        val s2e1 = video("s2e1", "Show.S02E01.mkv")
        val other = video("other", "Other.S01E03.mkv")
        val library = listOf(ep10, other, s2e1, ep1, ep2)

        assertEquals("2", EpisodeOrdering.findNextEpisode(ep1, library)?.id)
        assertEquals("10", EpisodeOrdering.findNextEpisode(ep2, library)?.id)
        assertEquals("s2e1", EpisodeOrdering.findNextEpisode(ep10, library)?.id)
        assertNull(EpisodeOrdering.findNextEpisode(s2e1, library))
        assertNull(EpisodeOrdering.findNextEpisode(video("m", "Movie.mkv"), library))
    }

    @Test fun watchProgressFractionHandlesBoundsAndZeroDuration() {
        assertEquals(0f, EpisodeOrdering.watchProgressFraction(video("1", "A", durationMs = 0L, lastPositionMs = 500L)), 0.0001f)
        assertEquals(0f, EpisodeOrdering.watchProgressFraction(video("2", "B", durationMs = 10_000L, lastPositionMs = -100L)), 0.0001f)
        assertEquals(0.25f, EpisodeOrdering.watchProgressFraction(video("3", "C", durationMs = 10_000L, lastPositionMs = 2_500L)), 0.0001f)
        assertEquals(1f, EpisodeOrdering.watchProgressFraction(video("4", "D", durationMs = 10_000L, lastPositionMs = 15_000L)), 0.0001f)
    }

    @Test fun isWatchedUsesNinetyPercentThreshold() {
        assertFalse(EpisodeOrdering.isWatched(video("1", "A", durationMs = 0L, lastPositionMs = 10_000L)))
        assertFalse(EpisodeOrdering.isWatched(video("2", "B", durationMs = 10_000L, lastPositionMs = 8_999L)))
        assertTrue(EpisodeOrdering.isWatched(video("3", "C", durationMs = 10_000L, lastPositionMs = 9_000L)))
        assertTrue(EpisodeOrdering.isWatched(video("4", "D", durationMs = 10_000L, lastPositionMs = 10_000L)))
    }
}
