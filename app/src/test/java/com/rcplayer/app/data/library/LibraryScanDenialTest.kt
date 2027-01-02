package com.rcplayer.app.data.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class LibraryScanDenialTest {
    @Test
    fun aSuccessfulScanReturnsItsVideosWithoutADenial() {
        val (videos, denied) = scanAllowingDenial { listOf("a.mp4", "b.mkv") }

        assertEquals(listOf("a.mp4", "b.mkv"), videos)
        assertNull(denied)
    }

    @Test
    fun aDeniedScanGivesNoVideosAndKeepsTheDenialForTheScreen() {
        val failure = SecurityException("READ_MEDIA_VIDEO denied")

        val (videos, denied) = scanAllowingDenial<String> { throw failure }

        assertEquals(emptyList<String>(), videos)
        assertSame(failure, denied)
    }
}
