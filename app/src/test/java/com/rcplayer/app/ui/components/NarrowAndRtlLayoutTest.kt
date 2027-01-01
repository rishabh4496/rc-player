package com.rcplayer.app.ui.components

import com.rcplayer.app.core.model.BrowserViewMode
import com.rcplayer.app.ui.library.libraryColumnsFor
import org.junit.Assert.assertEquals
import org.junit.Test

class NarrowAndRtlLayoutTest {
    @Test
    fun switchThumbMirrorsInRightToLeftLayouts() {
        assertEquals(10f, switchThumbCenterX(width = 48f, height = 20f, progress = 0f, rtl = false), 0.001f)
        assertEquals(38f, switchThumbCenterX(width = 48f, height = 20f, progress = 1f, rtl = false), 0.001f)
        assertEquals(38f, switchThumbCenterX(width = 48f, height = 20f, progress = 0f, rtl = true), 0.001f)
        assertEquals(10f, switchThumbCenterX(width = 48f, height = 20f, progress = 1f, rtl = true), 0.001f)
    }

    @Test
    fun narrowWindowsGetFewerIconColumns() {
        assertEquals(1, libraryColumnsFor(BrowserViewMode.LARGE_ICONS, 250))
        assertEquals(2, libraryColumnsFor(BrowserViewMode.MEDIUM_ICONS, 250))
        assertEquals(3, libraryColumnsFor(BrowserViewMode.SMALL_ICONS, 250))
    }

    @Test
    fun phonesKeepTheirUsualIconColumns() {
        assertEquals(2, libraryColumnsFor(BrowserViewMode.LARGE_ICONS, 360))
        assertEquals(3, libraryColumnsFor(BrowserViewMode.MEDIUM_ICONS, 360))
        assertEquals(4, libraryColumnsFor(BrowserViewMode.SMALL_ICONS, 360))
    }
}
