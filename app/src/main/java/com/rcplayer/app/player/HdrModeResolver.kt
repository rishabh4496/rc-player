package com.rcplayer.app.player

import com.rcplayer.app.core.model.DeviceHdrCapabilities
import com.rcplayer.app.core.model.HdrFormat
import com.rcplayer.app.core.model.HdrModePreference
import com.rcplayer.app.core.model.HdrUiState

/** Pure HDR output policy shared by playback and its unit tests. */
class HdrModeResolver {
    fun shouldRequestSdrOutput(
        device: DeviceHdrCapabilities,
        trackFormat: HdrFormat,
        requested: HdrModePreference,
        apiLevel: Int,
    ): Boolean {
        if (trackFormat == HdrFormat.SDR || apiLevel < SDR_CONVERSION_API) return false
        return requested == HdrModePreference.SDR_TONE_MAP ||
            trackFormat !in device.effectiveSupportedHdrFormats
    }

    fun resolve(
        device: DeviceHdrCapabilities,
        trackFormat: HdrFormat,
        requested: HdrModePreference,
        apiLevel: Int = SDR_CONVERSION_API,
        decodedOutputFormat: HdrFormat? = null,
    ): HdrUiState {
        // Keep HDR_PASSTHROUGH readable from older settings, but it has Auto semantics.
        val selected = if (requested == HdrModePreference.HDR_PASSTHROUGH) {
            HdrModePreference.AUTO
        } else {
            requested
        }
        val preferences = listOf(HdrModePreference.AUTO, HdrModePreference.SDR_TONE_MAP)
        if (trackFormat == HdrFormat.SDR) {
            return HdrUiState(
                activeFormat = HdrFormat.SDR,
                selectedPreference = selected,
                availablePreferences = preferences,
                statusBadge = "SDR VIDEO",
                deviceSupportsHdr = device.supportsAnyHdr,
                supportedFormats = device.effectiveSupportedHdrFormats,
            )
        }

        val requestSdr = shouldRequestSdrOutput(device, trackFormat, selected, apiLevel)
        val outputSupportedByDisplay = decodedOutputFormat == null || decodedOutputFormat == HdrFormat.SDR ||
            decodedOutputFormat in device.displaySupportedFormats
        val output = when {
            decodedOutputFormat != null && !outputSupportedByDisplay -> HdrFormat.SDR
            decodedOutputFormat != null -> decodedOutputFormat
            requestSdr -> HdrFormat.SDR
            trackFormat in device.effectiveSupportedHdrFormats -> trackFormat
            else -> HdrFormat.SDR
        }
        val badge = when {
            decodedOutputFormat == HdrFormat.SDR && selected == HdrModePreference.SDR_TONE_MAP -> "SDR TONE-MAPPED"
            decodedOutputFormat == HdrFormat.SDR -> "SDR OUTPUT"
            decodedOutputFormat != null && !outputSupportedByDisplay ->
                "${decodedOutputFormat.label} DECODED · SDR OUTPUT UNCONFIRMED"
            decodedOutputFormat != null && selected == HdrModePreference.SDR_TONE_MAP ->
                "${decodedOutputFormat.label} · TONE-MAP UNSUPPORTED"
            decodedOutputFormat != null -> "${decodedOutputFormat.label} · ACTIVE"
            selected == HdrModePreference.SDR_TONE_MAP && apiLevel < SDR_CONVERSION_API ->
                "${trackFormat.label} · TONE-MAP UNAVAILABLE"
            requestSdr -> "SDR CONVERSION · WAITING"
            output != HdrFormat.SDR -> "${output.label} · ACTIVE"
            else -> "SDR FALLBACK · ${trackFormat.label} UNCONFIRMED"
        }
        return HdrUiState(
            activeFormat = output,
            selectedPreference = selected,
            availablePreferences = preferences,
            statusBadge = badge,
            deviceSupportsHdr = output != HdrFormat.SDR && output in device.displaySupportedFormats,
            supportedFormats = device.effectiveSupportedHdrFormats,
        )
    }

    companion object {
        const val SDR_CONVERSION_API = 31
    }
}
