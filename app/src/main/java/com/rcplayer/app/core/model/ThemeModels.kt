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
    GLASSMORPHISM("Glassmorphism", "Frosted panels, floating dock, colour glow"),
    LIQUID_GLASS("Liquid Glass", "Clear capsules with bright lens edges"),
    MATERIAL("Material 3", "Tonal surfaces, expressive pill shapes"),
    ONE_UI("One UI", "Big headers, grouped cards, easy reach"),
    HYPER_OS("HyperOS", "Large soft cards and a calm light header"),
    CUPERTINO("Cupertino", "Grouped lists, large titles, hairlines"),
    AMOLED_OBSIDIAN("AMOLED Minimal", "Pure black, no boxes, lowest power"),
    CYBER_HUD("Cyber HUD", "Cut corners, grid, mono telemetry"),
    CINEMA_THEATER("Cinema", "Top tabs, poster wall, marquee type"),
    NEUMORPHISM("Neumorphism", "Soft raised and pressed controls"),
    ;

    companion object {
        /** Saved styles from earlier releases map to their closest current look. */
        fun fromStored(name: String?, default: RcUiStyle): RcUiStyle = when (name) {
            "PRISMATIC" -> LIQUID_GLASS
            "NEBULA_DEPTH", "HOLOGRAM" -> GLASSMORPHISM
            "THERMAL_WAVE" -> MATERIAL
            "MINIMAL_CLEAN" -> CUPERTINO
            "MONOLITH" -> AMOLED_OBSIDIAN
            "TITANIUM_CONSOLE", "SYNTHWAVE" -> CYBER_HUD
            "ANALOG_REEL" -> CINEMA_THEATER
            else -> entries.firstOrNull { it.name == name } ?: default
        }
    }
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

enum class GestureSensitivity(
    val label: String,
    val sweepDurationMs: Long,
    val defaultPercent: Int,
) {
    LOW("Fine (50%)", 45_000L, 50),
    NORMAL("Balanced (100%)", 90_000L, 100),
    HIGH("Fast (200%)", 180_000L, 200),
    ;

    companion object {
        fun nearestForPercent(percent: Int): GestureSensitivity = when {
            percent <= 70 -> LOW
            percent >= 150 -> HIGH
            else -> NORMAL
        }
    }
}

data class PlayerSettings(
    val themeId: RcThemeId = RcThemeId.OLED_BLACK,
    val uiStyle: RcUiStyle = RcUiStyle.CINEMA_THEATER,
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
    val matchRefreshRate: Boolean = false,
    val decoderMode: DecoderMode = DecoderMode.AUTO,
    val ffmpegVideoDecoderEnabled: Boolean = true,
    val ffmpegAudioDecoderEnabled: Boolean = true,
    val ffmpegReaderFallbackEnabled: Boolean = true,
    val engineLoggingEnabled: Boolean = false,
    val eqPreset: EqPreset = EqPreset.FLAT,
    val eqBandLevelsMb: List<Int> = EqPreset.FLAT.bandLevelsMb,
    val audioBoostDb: Int = 0,
    val audioDelayMs: Int = 0,
    val subtitleDelayMs: Int = 0,
    val subtitleTextColorArgb: Long = 0xFFFFFFFFL,
    val subtitleBgOpacity: Float = 0.55f,
    val subtitleEdgeOutline: Boolean = true,
    val subtitleVerticalOffsetFraction: Float = 0.08f,
    val homeFolderViewEnabled: Boolean = false,
    val browserSortField: BrowserSortField? = null,
    val browserSortOrder: BrowserSortOrder = BrowserSortOrder.ASCENDING,
    val librarySortField: BrowserSortField? = null,
    val librarySortOrder: BrowserSortOrder = BrowserSortOrder.ASCENDING,
    val networkSortField: BrowserSortField? = null,
    val networkSortOrder: BrowserSortOrder = BrowserSortOrder.ASCENDING,
    val libraryGroupMode: BrowserGroupMode = BrowserGroupMode.NONE,
    val libraryViewMode: BrowserViewMode = BrowserViewMode.ADAPTIVE,
    val gesturesEnabled: Boolean = true,
    val resizeMode: ResizeMode = ResizeMode.FIT,
    val brightnessGestureEnabled: Boolean = true,
    val volumeGestureEnabled: Boolean = true,
    val volumeBoostGestureEnabled: Boolean = true,
    val seekGestureEnabled: Boolean = true,
    val doubleTapSeekEnabled: Boolean = true,
    val pinchZoomEnabled: Boolean = true,
    val longPressSpeedEnabled: Boolean = true,
    val doubleTapSeekSeconds: Int = 10,
    val longPressSpeed: Float = 2.0f,
    val seekSensitivity: GestureSensitivity = GestureSensitivity.NORMAL,
    val seekSensitivityPercent: Int = 100,
    val tmdbArtworkEnabled: Boolean = false,
)
