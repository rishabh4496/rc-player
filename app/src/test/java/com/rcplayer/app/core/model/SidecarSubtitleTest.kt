package com.rcplayer.app.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SidecarSubtitleTest {
    @Test
    fun matchesSameNameIgnoringCase() {
        assertEquals("movie.SRT", findSidecar("Movie.mkv", listOf("other.srt", "movie.SRT")))
    }

    @Test
    fun prefersExactNameOverLanguageTagThenFormatOrder() {
        val names = listOf("Movie.en.srt", "Movie.vtt", "Movie.ass")
        assertEquals("Movie.ass", findSidecar("Movie.mp4", names))
    }

    @Test
    fun acceptsShortLanguageTag() {
        assertEquals("Movie.fr.srt", findSidecar("Movie.mp4", listOf("Movie.fr.srt", "Movie.pt-BR.srt")))
    }

    @Test
    fun recognizesPgsSidecars() {
        assertEquals(true, isSubtitleFile("Movie.en.SUP"))
        assertEquals("Movie.sup", findSidecar("Movie.mkv", listOf("Movie.sup")))
    }

    @Test
    fun ignoresOtherVideosAndOtherFiles() {
        val names = listOf("Movie 2.srt", "Movie.Part.Two.Extended.srt", "Movie.nfo", "Movie.mp4")
        assertNull(findSidecar("Movie.mp4", names))
    }

    @Test
    fun attachesSidecarsToVideosAndHidesSubtitleFiles() {
        val listing = listOf(
            NetworkEntry("d", "Movie.srt", "d/Movie.srt", true),
            NetworkEntry("v", "Movie.mp4", "d/Movie.mp4", false),
            NetworkEntry("s", "Movie.srt", "d/Movie.srt", false),
            NetworkEntry("x", "Alone.mkv", "d/Alone.mkv", false),
        )
        val result = attachSidecars(listing, { it.isDirectory }, { it.name }) { video, subtitle ->
            video.copy(sidecarPath = subtitle.fullPath)
        }
        assertEquals(listOf("d", "v", "x"), result.map { it.id })
        assertEquals(listOf(null, "d/Movie.srt", null), result.map { it.sidecarPath })
    }
}
