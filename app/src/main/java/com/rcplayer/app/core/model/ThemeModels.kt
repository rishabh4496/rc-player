package com.rcplayer.app.core.model

enum class RcThemeId(val displayName: String) {
    PULSE("Pulse"),
    AURORA("Aurora"),
    EMBER("Ember"),
    OLED_BLACK("OLED"),
    GLACIER("Glacier"),
}

enum class RcUiStyle(
    val displayName: String,
    val subtitle: String,
) {
    GLASSMORPHISM("Glassmorphism", "Frosted glass layers & luminous borders"),
    AMOLED_OBSIDIAN("AMOLED Dark", "Pitch-black #000000 & crisp neon hairlines"),
    CYBER_HUD("Cyber HUD", "Sharp telemetry bevels & compact grid"),
    CINEMA_THEATER("Cinema Theater", "Poster-first wide cards & deep vignette"),
    MINIMAL_CLEAN("Minimal Clean", "Quiet matte surfaces & refined spacing"),
}

enum class OrientationPreference(val label: String) {
    AUTO("Auto"),
    PORTRAIT("Portrait"),
    LANDSCAPE("Landscape"),
}

enum class AlwaysMode(val label: String) {
    ALWAYS_ON("Always On"),
    ALWAYS_OFF("Always Off"),
}

data class PlayerSettings(
    val themeId: RcThemeId = RcThemeId.PULSE,
    val uiStyle: RcUiStyle = RcUiStyle.GLASSMORPHISM,
    val orientationPreference: OrientationPreference = OrientationPreference.AUTO,
    val defaultHdrPreference: HdrModePreference = HdrModePreference.AUTO,
    val sdrAlwaysOn: Boolean = true,
    val aiAlwaysOn: Boolean = true,
    val smbPrefetchEnabled: Boolean = true,
    val scrubPreviewEnabled: Boolean = true,
    val activeAiModelId: String? = null,
    val aiStrengthPercent: Int = 80,
    val subtitleSize: SubtitleSizePreset = SubtitleSizePreset.MEDIUM,
    val backgroundAudioEnabled: Boolean = false,
)
