package com.rcplayer.app.platform

import com.rcplayer.app.core.model.OrientationPreference

internal enum class PlayerOrientationRequest {
    UNSPECIFIED,
    PORTRAIT,
    LANDSCAPE_SENSOR,
}

/** The orientation preference is about playback, so it never locks the library or settings. */
internal fun playerOrientationRequest(
    preference: OrientationPreference,
    playerVisible: Boolean,
): PlayerOrientationRequest = if (!playerVisible) {
    PlayerOrientationRequest.UNSPECIFIED
} else {
    when (preference) {
        OrientationPreference.AUTO -> PlayerOrientationRequest.UNSPECIFIED
        OrientationPreference.PORTRAIT -> PlayerOrientationRequest.PORTRAIT
        OrientationPreference.LANDSCAPE -> PlayerOrientationRequest.LANDSCAPE_SENSOR
    }
}
