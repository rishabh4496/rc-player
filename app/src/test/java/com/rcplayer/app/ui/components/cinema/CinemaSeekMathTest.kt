package com.rcplayer.app.ui.components.cinema

import org.junit.Assert.assertEquals
import org.junit.Test

class CinemaSeekMathTest {
    @Test
    fun positionFromXMapsEndpointsAndClamps() {
        assertEquals(0L, cinemaPositionFromX(-10f, 1_000f, 80_000L, isRtl = false))
        assertEquals(40_000L, cinemaPositionFromX(500f, 1_000f, 80_000L, isRtl = false))
        assertEquals(80_000L, cinemaPositionFromX(1_010f, 1_000f, 80_000L, isRtl = false))
    }

    @Test
    fun rtlMapsTheVisualStartToTheEndOfPlayback() {
        assertEquals(80_000L, cinemaPositionFromX(0f, 1_000f, 80_000L, isRtl = true))
        assertEquals(0L, cinemaPositionFromX(1_000f, 1_000f, 80_000L, isRtl = true))
    }

    @Test
    fun dragUsesFineScrubSensitivityWhenFingerMovesUp() {
        val normal = cinemaPositionAfterDrag(10_000L, 100f, 1_000f, 100_000L, 0f, isRtl = false)
        val fine = cinemaPositionAfterDrag(10_000L, 100f, 1_000f, 100_000L, 120f, isRtl = false)

        assertEquals(20_000L, normal)
        assertEquals(11_000L, fine)
    }

    @Test
    fun dragReversesHorizontalDirectionInRtlAndClampsToDuration() {
        assertEquals(
            40_000L,
            cinemaPositionAfterDrag(50_000L, 100f, 1_000f, 100_000L, 0f, isRtl = true),
        )
        assertEquals(
            100_000L,
            cinemaPositionAfterDrag(90_000L, 500f, 1_000f, 100_000L, 0f, isRtl = false),
        )
    }
}
