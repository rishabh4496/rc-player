package com.rcplayer.app.player

import com.rcplayer.app.core.model.DeviceHdrCapabilities
import com.rcplayer.app.core.model.HdrFormat
import com.rcplayer.app.core.model.HdrModePreference
import com.rcplayer.app.core.model.HdrUiState

class HdrModeResolver {
    fun resolve(
        device: DeviceHdrCapabilities,
        trackFormat: HdrFormat,
        requested: HdrModePreference,
    ): HdrUiState {
        if (!device.supportsAnyHdr) return HdrUiState.sdrFallback()

        val supported = device.effectiveSupportedHdrFormats
        val toneMap = requested == HdrModePreference.SDR_TONE_MAP
        val active = !toneMap && trackFormat in supported
        return HdrUiState(
            activeFormat = if (active) trackFormat else HdrFormat.SDR,
            selectedPreference = requested,
            availablePreferences = HdrModePreference.entries,
            statusBadge = when {
                toneMap -> "SDR TONE-MAP"
                active -> "${trackFormat.label} · ACTIVE"
                trackFormat != HdrFormat.SDR -> "SDR FALLBACK · ${trackFormat.label} UNSUPPORTED"
                else -> "HDR READY · SDR VIDEO"
            },
            deviceSupportsHdr = true,
            supportedFormats = supported,
        )
    }
}
