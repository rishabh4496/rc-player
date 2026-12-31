package com.rcplayer.app.player

import com.rcplayer.app.core.model.DeviceHdrCapabilities
import com.rcplayer.app.core.model.HdrFormat
import com.rcplayer.app.core.model.HdrModePreference
import com.rcplayer.app.core.model.HdrUiState

/** Pure HDR output policy shared by playback and its unit tests. */
class HdrModeResolver {
    /**
     * Maps persisted legacy values onto the current modes. Older builds stored "SDR Tone-Map";
     * it now selects the real-time SDR-to-HLG request with an SDR GPU fallback.
     */
    fun normalizePreference(requested: HdrModePreference): HdrModePreference = requested.normalized()

    /** NCNN consumes SDR frames, so keep software remaster and skip decoder SDR→HLG. */
    fun preferenceForDecoder(requested: HdrModePreference, ncnnModelSelected: Boolean): HdrModePreference =
        if (ncnnModelSelected && normalizePreference(requested) == HdrModePreference.HDR_REMASTER) {
            HdrModePreference.AUTO
        } else {
            normalizePreference(requested)
        }

    /**
     * Only asks the decoder for an SDR output when the paired decoder + display cannot present
     * the source HDR format. HDR tracks are never rewritten just because a mode is selected.
     */
    fun shouldRequestSdrOutput(
        device: DeviceHdrCapabilities,
        trackFormat: HdrFormat,
        apiLevel: Int,
    ): Boolean {
        if (trackFormat == HdrFormat.SDR || apiLevel < SDR_CONVERSION_API) return false
        return trackFormat !in device.effectiveSupportedHdrFormats
    }

    /**
     * Requests decoder-side SDR to HLG conversion only when the user selected remaster and both
     * decoder and display advertise HLG. The decoder's output format is still checked after
     * configuration; this is only a request, never proof that conversion happened.
     */
    fun shouldRequestSdrToHlg(
        device: DeviceHdrCapabilities,
        trackFormat: HdrFormat,
        requested: HdrModePreference,
        apiLevel: Int,
    ): Boolean =
        trackFormat == HdrFormat.SDR &&
            normalizePreference(requested) == HdrModePreference.HDR_REMASTER &&
            HdrFormat.HLG in device.displaySupportedFormats &&
            HdrFormat.HLG in device.decoderSupportedFormats &&
            apiLevel >= SDR_TO_HLG_REQUEST_API

    fun resolve(
        device: DeviceHdrCapabilities,
        trackFormat: HdrFormat,
        requested: HdrModePreference,
        apiLevel: Int = SDR_CONVERSION_API,
        decodedOutputFormat: HdrFormat? = null,
    ): HdrUiState {
        val selected = normalizePreference(requested)
        val preferences = listOf(HdrModePreference.AUTO, HdrModePreference.HDR_REMASTER)
        if (trackFormat == HdrFormat.SDR) {
            val hlgOutputConfirmed = selected == HdrModePreference.HDR_REMASTER &&
                decodedOutputFormat == HdrFormat.HLG &&
                HdrFormat.HLG in device.displaySupportedFormats
            val remasterActive = selected == HdrModePreference.HDR_REMASTER
            return HdrUiState(
                activeFormat = if (hlgOutputConfirmed) HdrFormat.HLG else HdrFormat.SDR,
                selectedPreference = selected,
                availablePreferences = preferences,
                statusBadge = when {
                    hlgOutputConfirmed -> "HLG · SDR TO HLG OUTPUT"
                    remasterActive && decodedOutputFormat == HdrFormat.SDR -> "SDR · HDR REMASTER"
                    remasterActive && decodedOutputFormat == null &&
                        shouldRequestSdrToHlg(device, trackFormat, selected, apiLevel) ->
                        "SDR TO HLG · WAITING"
                    remasterActive -> "SDR · HDR REMASTER"
                    else -> "SDR VIDEO"
                },
                deviceSupportsHdr = hlgOutputConfirmed || device.supportsAnyHdr,
                supportedFormats = if (hlgOutputConfirmed) {
                    device.effectiveSupportedHdrFormats + HdrFormat.HLG
                } else {
                    device.effectiveSupportedHdrFormats
                },
                remasterActive = remasterActive,
            )
        }

        val requestSdr = shouldRequestSdrOutput(device, trackFormat, apiLevel)
        val outputSupportedByDisplay = decodedOutputFormat == null || decodedOutputFormat == HdrFormat.SDR ||
            decodedOutputFormat in device.displaySupportedFormats
        val output = when {
            decodedOutputFormat != null && !outputSupportedByDisplay -> HdrFormat.SDR
            decodedOutputFormat != null -> decodedOutputFormat
            requestSdr -> HdrFormat.SDR
            else -> HdrFormat.SDR
        }
        val badge = when {
            decodedOutputFormat == HdrFormat.SDR -> "SDR OUTPUT"
            decodedOutputFormat != null && !outputSupportedByDisplay ->
                "${decodedOutputFormat.label} DECODED · SDR OUTPUT UNCONFIRMED"
            decodedOutputFormat != null -> "${decodedOutputFormat.label} · DECODER OUTPUT"
            requestSdr -> "SDR CONVERSION · WAITING"
            else -> "${trackFormat.label} · OUTPUT UNCONFIRMED"
        }
        return HdrUiState(
            activeFormat = output,
            selectedPreference = selected,
            availablePreferences = preferences,
            statusBadge = badge,
            deviceSupportsHdr = output != HdrFormat.SDR && output in device.displaySupportedFormats,
            supportedFormats = device.effectiveSupportedHdrFormats,
            remasterActive = false,
        )
    }

    companion object {
        const val SDR_CONVERSION_API = 31
        const val SDR_TO_HLG_REQUEST_API = 31
    }
}
