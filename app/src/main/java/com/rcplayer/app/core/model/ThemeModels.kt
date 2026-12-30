package com.rcplayer.app.core.model

enum class RcThemeId(val displayName: String) {
    PULSE("Pulse"),
    AURORA("Aurora"),
    EMBER("Ember"),
    OLED_BLACK("OLED"),
    GLACIER("Glacier"),
    MATERIAL_YOU("Dynamic"),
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
    val hdrRemasterStrengthPercent: Int = 75,
    val sdrAlwaysOn: Boolean = true,
    val aiAlwaysOn: Boolean = true,
    val vividEnabled: Boolean = false,
    val sharpenEnabled: Boolean = false,
    val sharpnessPercent: Int = 70,
    val upscaleEnabled: Boolean = false,
    val smbPrefetchEnabled: Boolean = true,
    val scrubPreviewEnabled: Boolean = true,
    val activeAiModelId: String? = null,
    val aiStrengthPercent: Int = 80,
    val subtitleSize: SubtitleSizePreset = SubtitleSizePreset.MEDIUM,
    val backgroundAudioEnabled: Boolean = false,
    val decoderMode: DecoderMode = DecoderMode.AUTO,
    val eqPreset: EqPreset = EqPreset.FLAT,
    val eqBandLevelsMb: List<Int> = EqPreset.FLAT.bandLevelsMb,
    val audioDelayMs: Int = 0,
    val subtitleDelayMs: Int = 0,
    val subtitleTextColorArgb: Long = 0xFFFFFFFFL,
    val subtitleBgOpacity: Float = 0.55f,
    val subtitleEdgeOutline: Boolean = true,
    val subtitleVerticalOffsetFraction: Float = 0.08f,
    val homeFolderViewEnabled: Boolean = false,
)
