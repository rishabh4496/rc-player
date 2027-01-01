package com.rcplayer.app.platform

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RefreshRateTest {
    private val phone = listOf(
        ScreenMode(1, 1080, 2400, 60f),
        ScreenMode(2, 1080, 2400, 90f),
        ScreenMode(3, 1080, 2400, 120f),
        ScreenMode(4, 1440, 3200, 48f),
    )
    private val tv = listOf(
        ScreenMode(1, 3840, 2160, 60f),
        ScreenMode(2, 3840, 2160, 23.976f),
        ScreenMode(3, 3840, 2160, 24f),
        ScreenMode(4, 3840, 2160, 50f),
    )

    @Test
    fun picksTheLowestRateThatDividesEvenlyAtTheCurrentResolution() {
        assertEquals(3, refreshModeFor(phone, phone[0], 24f))
        assertEquals(3, refreshModeFor(phone, phone[0], 23.976f))
        assertEquals(1, refreshModeFor(phone, phone[2], 30f))
        assertEquals(2, refreshModeFor(phone, phone[0], 45f))
    }

    @Test
    fun prefersTheClosestFilmRateOnTelevisions() {
        assertEquals(2, refreshModeFor(tv, tv[0], 23.976f))
        assertEquals(3, refreshModeFor(tv, tv[0], 24f))
        assertEquals(4, refreshModeFor(tv, tv[0], 25f))
    }

    @Test
    fun leavesTheScreenAloneWhenNothingFits() {
        assertNull(refreshModeFor(tv, tv[0], 0f))
        assertNull(refreshModeFor(phone, phone[0], 25f))
    }
}
