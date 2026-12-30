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
    HDR_PASSTHROUGH("Auto"),
    SDR_TONE_MAP("SDR Tone-Map"),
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
) {
    companion object {
        fun sdrFallback(): HdrUiState = HdrUiState(
            activeFormat = HdrFormat.SDR,
            selectedPreference = HdrModePreference.AUTO,
            availablePreferences = listOf(HdrModePreference.AUTO, HdrModePreference.SDR_TONE_MAP),
            statusBadge = "SDR VIDEO",
            deviceSupportsHdr = false,
            supportedFormats = emptySet(),
        )
    }
}
