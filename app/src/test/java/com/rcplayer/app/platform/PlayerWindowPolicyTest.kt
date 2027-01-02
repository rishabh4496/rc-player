package com.rcplayer.app.platform

import com.rcplayer.app.core.model.OrientationPreference
import org.junit.Assert.assertEquals
import org.junit.Test

class PlayerWindowPolicyTest {
    @Test
    fun orientationPreferenceOnlyLocksThePlayerWindow() {
        assertEquals(
            PlayerOrientationRequest.UNSPECIFIED,
            playerOrientationRequest(OrientationPreference.PORTRAIT, playerVisible = false),
        )
        assertEquals(
            PlayerOrientationRequest.UNSPECIFIED,
            playerOrientationRequest(OrientationPreference.LANDSCAPE, playerVisible = false),
        )
        assertEquals(
            PlayerOrientationRequest.PORTRAIT,
            playerOrientationRequest(OrientationPreference.PORTRAIT, playerVisible = true),
        )
        assertEquals(
            PlayerOrientationRequest.LANDSCAPE_SENSOR,
            playerOrientationRequest(OrientationPreference.LANDSCAPE, playerVisible = true),
        )
        assertEquals(
            PlayerOrientationRequest.UNSPECIFIED,
            playerOrientationRequest(OrientationPreference.AUTO, playerVisible = true),
        )
    }
}
