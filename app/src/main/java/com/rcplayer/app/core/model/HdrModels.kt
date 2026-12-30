package com.rcplayer.app.core.model

enum class HdrFormat(val label: String) {
    SDR("SDR"),
    HDR10("HDR10"),
    HDR10_PLUS("HDR10+"),
    HLG("HLG"),
    DOLBY_VISION("Dolby Vision"),
}

enum class HdrModePreference(val label: String) {
    AUTO("Auto"),

    /**
     * Legacy persisted value from older builds; resolved as [AUTO].
     */
    HDR_PASSTHROUGH("Auto"),

    /** Requests real-time SDR-to-HLG decoder output when supported, with an SDR GPU fallback. */
    HDR_REMASTER("HDR Remaster"),

    /**
     * Legacy persisted value from older builds; resolved as [HDR_REMASTER] so existing users
     * who picked "SDR Tone-Map" now get the SDR remaster on SDR video and untouched HDR.
     */
    SDR_TONE_MAP("HDR Remaster");

    /** Maps persisted legacy enum names onto the two current modes. */
    fun normalized(): HdrModePreference = when (this) {
        HDR_PASSTHROUGH -> AUTO
        SDR_TONE_MAP -> HDR_REMASTER
        else -> this
    }
}

data class DeviceHdrCapabilities(
    val displaySupportedFormats: Set<HdrFormat> = emptySet(),
    val decoderSupportedFormats: Set<HdrFormat> = emptySet(),
    val maxLuminanceNits: Float? = null,
) {
    val effectiveSupportedHdrFormats: Set<HdrFormat>
        get() = (displaySupportedFormats intersect decoderSupportedFormats) - HdrFormat.SDR

    val supportsAnyHdr: Boolean
        get() = effectiveSupportedHdrFormats.isNotEmpty()
}

data class HdrUiState(
    val activeFormat: HdrFormat,
    val selectedPreference: HdrModePreference,
    val availablePreferences: List<HdrModePreference>,
    val statusBadge: String,
    val deviceSupportsHdr: Boolean,
    val supportedFormats: Set<HdrFormat> = emptySet(),
    /** True when the remaster is rendering as confirmed HLG or through the SDR fallback shader. */
    val remasterActive: Boolean = false,
) {
    companion object {
        fun sdrFallback(): HdrUiState = HdrUiState(
            activeFormat = HdrFormat.SDR,
            selectedPreference = HdrModePreference.AUTO,
            availablePreferences = listOf(HdrModePreference.AUTO, HdrModePreference.HDR_REMASTER),
            statusBadge = "SDR VIDEO",
            deviceSupportsHdr = false,
            supportedFormats = emptySet(),
        )
    }
}
