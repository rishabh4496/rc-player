package com.rcplayer.app.data.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LocalSubtitleSidecarTest {
    @Test
    fun resolvesVideoFolderRelativeToGrantedTree() {
        assertEquals("Show/Season 1", localFolderPathWithinTree("Movies", "Movies/Show/Season 1/"))
        assertEquals("", localFolderPathWithinTree("Movies/Show", "Movies/Show"))
    }

    @Test
    fun rejectsFoldersOutsideGrantedTree() {
        assertNull(localFolderPathWithinTree("Movies/Show", "Movies/Other"))
        assertNull(localFolderPathWithinTree("Movies/Show", "Movies/Showcase"))
    }
}
