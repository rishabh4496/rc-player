package com.rcplayer.app.platform

import java.net.URI
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistLinksTest {
    private val playlist = URI("https://media.example.com/shows/list.m3u")

    @Test
    fun recognisesHlsLinksByPathWhateverTheQueryOrCase() {
        assertTrue(isHlsLink("https://cdn.example.com/live/index.m3u8"))
        assertTrue(isHlsLink("https://cdn.example.com/live/INDEX.M3U8?token=abc#top"))
        assertTrue(isHlsLink("  https://cdn.example.com/my stream/index.m3u8  "))
        assertFalse(isHlsLink("https://cdn.example.com/list.m3u"))
        assertFalse(isHlsLink("https://cdn.example.com/film.mp4"))
        assertFalse(isHlsLink("https://cdn.example.com/playlist?format=m3u8"))
        assertFalse(isHlsLink("https://cdn.example.com/index.m3u8.mp4"))
        assertFalse(isHlsLink("not a link"))
    }

    @Test
    fun recognisesM3uLinksButNotHlsOnes() {
        assertTrue(isM3uPlaylistLink("https://media.example.com/LIST.M3U?sig=1"))
        assertFalse(isM3uPlaylistLink("https://media.example.com/list.m3u8"))
        assertFalse(isM3uPlaylistLink("https://media.example.com/film.mp4"))
    }

    @Test
    fun ignoresHeaderCommentsAndBlankLines() {
        val text = "#EXTM3U\n\n# a note\n#EXTVLCOPT:network-caching=3000\n   \npilot.mp4\n"
        val result = parseM3u(text, playlist)
        assertEquals(listOf("https://media.example.com/shows/pilot.mp4"), result.entries.map { it.uri.toString() })
        assertEquals(listOf("pilot"), result.entries.map { it.title })
        assertEquals(0, result.skipped)
    }

    @Test
    fun usesExtinfTitleForTheNextEntryOnly() {
        val result = parseM3u("#EXTINF:-1,Pilot Episode\npilot.mp4\nsecond.mp4\n", playlist).entries
        assertEquals(listOf("Pilot Episode", "second"), result.map { it.title })
    }

    @Test
    fun resolvesRelativeAndRootedPathsAgainstThePlaylist() {
        val text = """
            ../movies/one.mkv
            /abs/two.webm
            Season 2/ep 3.mp4
            dir\win.mov
            Film [2020].mp4
            https://media.example.com/direct/four.m4v
        """.trimIndent()
        val result = parseM3u(text, playlist)
        assertEquals(
            listOf(
                "https://media.example.com/movies/one.mkv",
                "https://media.example.com/abs/two.webm",
                "https://media.example.com/shows/Season%202/ep%203.mp4",
                "https://media.example.com/shows/dir/win.mov",
                "https://media.example.com/shows/Film%20%5B2020%5D.mp4",
                "https://media.example.com/direct/four.m4v",
            ),
            result.entries.map { it.uri.toString() },
        )
        assertEquals(0, result.skipped)
    }

    @Test
    fun resolvesAgainstTheRootWhenThePlaylistHasNoPath() {
        val result = parseM3u("film.mp4\n", URI("https://media.example.com"))
        assertEquals(listOf("https://media.example.com/film.mp4"), result.entries.map { it.uri.toString() })
    }

    @Test
    fun refusesInvalidEntriesWithoutStoppingTheRest() {
        val text = listOf(
            "https://other.example.com/x.mp4",
            "//other.example.com/y.mp4",
            "http://media.example.com/z.mp4",
            "https://media.example.com:8443/w.mp4",
            "https://user:secret@media.example.com/v.mp4",
            "file:///sdcard/u.mp4",
            "javascript:alert(1)",
            "notes.txt",
            "stream.php?id=4",
            "nested.m3u",
            "bad\u0001name.mp4",
            "ok.mp4",
        ).joinToString("\n")
        val result = parseM3u(text, playlist)
        assertEquals(listOf("https://media.example.com/shows/ok.mp4"), result.entries.map { it.uri.toString() })
        assertEquals(11, result.skipped)
    }

    @Test
    fun emptyAndHeaderOnlyFilesHaveNoEntries() {
        assertTrue(parseM3u("", playlist).entries.isEmpty())
        val headerOnly = parseM3u("#EXTM3U\n\n#EXTINF:-1,Nothing\n", playlist)
        assertTrue(headerOnly.entries.isEmpty())
        assertEquals(0, headerOnly.skipped)
    }

    @Test
    fun keepsFileOrderDropsRepeatsAndStripsTheByteOrderMark() {
        val result = parseM3u("\uFEFF#EXTM3U\nc.mp4\na.mp4\nb.mp4\nc.mp4\n", playlist)
        assertEquals(listOf("c", "a", "b"), result.entries.map { it.title })
        assertEquals(0, result.skipped)
    }

    @Test
    fun capsTheNumberOfQueuedEntries() {
        val text = (1..MAX_PLAYLIST_ENTRIES + 20).joinToString("\n") { "e$it.mp4" }
        val result = parseM3u(text, playlist)
        assertEquals(MAX_PLAYLIST_ENTRIES, result.entries.size)
        assertEquals(20, result.skipped)
        assertEquals("e1", result.entries.first().title)
    }

    @Test
    fun comparesOriginsByLowercaseHostSchemeAndEffectivePort() {
        assertTrue(sameOrigin(URI("https://A.example.com/x"), URI("https://a.example.com:443/y")))
        assertFalse(sameOrigin(URI("http://a.example.com/x"), URI("https://a.example.com/y")))
        assertFalse(sameOrigin(URI("http://a.example.com:8080/x"), URI("http://a.example.com/y")))
    }
}
