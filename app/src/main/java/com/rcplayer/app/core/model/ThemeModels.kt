package com.rcplayer.app.core.model

enum class RcThemeId(val displayName: String) {
    PULSE("Pulse"),
    AURORA("Aurora"),
    EMBER("Ember"),
    OLED_BLACK("OLED"),
    GLACIER("Glacier"),
}

enum class OrientationPreference(val label: String) {
    AUTO("Auto"),
    PORTRAIT("Portrait"),
    LANDSCAPE("Landscape"),
}

data class PlayerSettings(
    val themeId: RcThemeId = RcThemeId.PULSE,
    val orientationPreference: OrientationPreference = OrientationPreference.AUTO,
    val defaultHdrPreference: HdrModePreference = HdrModePreference.AUTO,
    val smbPrefetchEnabled: Boolean = true,
    val scrubPreviewEnabled: Boolean = true,
    val activeAiModelId: String? = null,
    val aiStrengthPercent: Int = 80,
)
