package com.rcplayer.app.platform

import org.junit.Assert.assertTrue
import com.rcplayer.app.core.model.MediaSourceType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ExternalVideoTest {
    private val private = listOf("/data/user/0/com.rcplayer.app")

    @Test
    fun acceptsSharedFilesAndWebLinks() {
        assertEquals(MediaSourceType.LOCAL, externalVideoSource("content", "/video/7", private))
        assertEquals(MediaSourceType.LOCAL, externalVideoSource("file", "/storage/emulated/0/a.mp4", private))
        assertEquals(MediaSourceType.NETWORK, externalVideoSource("HTTPS", "/a.mp4", private))
    }

    @Test
    fun refusesOwnPrivateFilesAndOtherSchemes() {
        assertNull(externalVideoSource("file", "/data/user/0/com.rcplayer.app/files/x.mp4", private))
        assertNull(externalVideoSource("FILE", "/data/user/0/com.rcplayer.app", private))
        assertNull(externalVideoSource("file", "/data/user/0/com.rcplayer.app/", private))
        assertNull(externalVideoSource("file", null, private))
        for (scheme in listOf(null, "smb", "rcsftp", "android.resource", "javascript")) {
            assertNull(externalVideoSource(scheme, "/a.mp4", private))
        }
    }

    @Test
    fun readsPastedLinks() {
        assertEquals("http://host:8080/My%20Film.mp4", parseVideoLink("  http://host:8080/My Film.mp4 \n"))
        assertNull(parseVideoLink("host/film.mp4"))
        assertNull(parseVideoLink("file:///sdcard/a.mp4"))
        assertNull(parseVideoLink("https:///nohost.mp4"))
        assertNull(parseVideoLink(""))
    }

    @Test
    fun bracketsAndStrayPercentSignsAreEncodedNotRefused() {
        assertEquals("http://nas/%5BGroup%5D%20Show.mkv", parseVideoLink("http://nas/[Group] Show.mkv"))
        assertEquals("http://nas/100%25.mp4?a=%20", parseVideoLink("http://nas/100%.mp4?a=%20"))
        // The brackets around an IPv6 address belong to the host.
        assertEquals("http://[fe80::1]:8080/a%7C1.mp4", parseVideoLink("http://[fe80::1]:8080/a|1.mp4"))
        assertTrue(isM3uPlaylistLink("http://nas/[Series]/list.m3u"))
    }
}
