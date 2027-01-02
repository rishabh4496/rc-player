package com.rcplayer.app.core.model

enum class EngineLogLevel(val tag: String) {
    INFO("INFO"),
    FALLBACK("FALLBACK"),
    WARN("WARN"),
    ERROR("ERROR"),
}

data class EngineLogEntry(
    val id: Long,
    val timestampMs: Long,
    val level: EngineLogLevel,
    val category: String,
    val message: String,
)

data class HardwareCodecInfo(
    val label: String,
    val mimeType: String,
    val hardwareDecoderName: String?,
    val ffmpegAvailable: Boolean,
) {
    val hasHardware: Boolean get() = hardwareDecoderName != null
}

data class DecoderFamilyInfo(
    val id: String,
    val title: String,
    val codecsLabel: String,
    val availableCount: Int,
    val totalCount: Int,
)

/** Live summary of built-in software (FFmpeg) and device hardware decoders shown in the Lab tab. */
data class DecoderEngineSnapshot(
    val ffmpegAvailable: Boolean = false,
    val ffmpegVersion: String? = null,
    val videoFamilies: List<DecoderFamilyInfo> = emptyList(),
    val audioFamilies: List<DecoderFamilyInfo> = emptyList(),
    val supportedContainers: List<String> = DEFAULT_CONTAINERS,
    val hardwareCodecs: List<HardwareCodecInfo> = emptyList(),
) {
    val availableVideoDecoders: Int get() = videoFamilies.sumOf { it.availableCount }
    val availableAudioDecoders: Int get() = audioFamilies.sumOf { it.availableCount }

    companion object {
        val DEFAULT_CONTAINERS = listOf(
            "TS", "M2TS", "MTS", "MKV", "MP4", "AVI", "WMV", "ASF", "FLV", "VOB", "MPG", "MOV", "RM", "OGV", "MXF",
        )
    }
}
