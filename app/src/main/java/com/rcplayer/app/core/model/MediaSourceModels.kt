package com.rcplayer.app.core.model

enum class MediaSourceType {
    LOCAL,
    SMB,
    NETWORK,
}

data class VideoItem(
    val id: String,
    val title: String,
    val uri: String,
    val sourceType: MediaSourceType,
    val durationMs: Long = 0L,
    val sizeBytes: Long = 0L,
    val resolutionLabel: String? = null,
    val isHdrCandidate: Boolean = false,
    val folderPath: String? = null,
    val smbShareId: String? = null,
    val lastPositionMs: Long = 0L,
    val lastPlayedEpochMs: Long = 0L,
    val dateAddedEpochMs: Long = 0L,
    val subtitleUri: String? = null,
    val dateModifiedEpochMs: Long = 0L,
)

data class SmbShareConfig(
    val id: String,
    val displayName: String,
    val host: String,
    val shareName: String,
    val username: String = "",
    val password: String = "",
    val domain: String = "",
    val port: Int = 445,
)

sealed interface SmbError {
    data object AuthFailed : SmbError
    data object HostUnreachable : SmbError
    data object ShareNotFound : SmbError
    data class AccessDenied(val share: String) : SmbError
    data object GuestRefused : SmbError
    data class ShareListFailed(val detail: String) : SmbError
    data class Disconnected(val detail: String) : SmbError
    data class Unknown(val detail: String) : SmbError

    fun toUserMessage(): String = when (this) {
        AuthFailed -> "SMB authentication failed. Check the username and password (for a Windows PC use the account password, not the PIN)."
        HostUnreachable -> "SMB host unreachable. Verify IP address and Wi-Fi connection."
        ShareNotFound -> "SMB share not found on server. Verify the share name."
        is AccessDenied -> "Signed in, but this account has no permission to open '$share'."
        GuestRefused -> "This computer does not allow guest access. Tap Edit login and enter a username and password."
        is ShareListFailed -> "Signed in, but the server would not list its shares ($detail). Tap Edit login, open Advanced options and type a share name."
        is Disconnected -> "SMB connection dropped: $detail"
        is Unknown -> "SMB error: $detail"
    }
}

class SmbOperationException(
    val error: SmbError,
    cause: Throwable? = null,
    status: String? = null,
) : Exception(error.toUserMessage() + status?.let { " [$it]" }.orEmpty(), cause)

data class SmbEntry(
    val name: String,
    val fullPath: String,
    val isDirectory: Boolean,
    val sizeBytes: Long = 0L,
    val itemCountHint: Int? = null,
    val sidecarPath: String? = null,
    val dateModifiedEpochMs: Long = 0L,
)

data class PlaybackQueue(
    val items: List<VideoItem> = emptyList(),
    val currentIndex: Int = -1,
    val failedItemReasons: Map<String, String> = emptyMap(),
) {
    val currentItem: VideoItem?
        get() = items.getOrNull(currentIndex)

    val nextItem: VideoItem?
        get() = if (currentIndex in items.indices && currentIndex + 1 < items.size) {
            items[currentIndex + 1]
        } else {
            null
        }

    val hasNext: Boolean
        get() = currentIndex in items.indices && currentIndex + 1 < items.size

    val hasPrevious: Boolean
        get() = currentIndex > 0 && items.isNotEmpty()
}

/**
 * How the picture is sized on screen. The first four are cycled by the Resize button; the rest
 * reshape the picture to a fixed [ratio].
 */
enum class ResizeMode(val label: String, val shortLabel: String, val ratio: Float? = null) {
    FIT("Fit to screen", "Fit"),
    STRETCH("Stretch", "Stretch"),
    CROP("Crop", "Crop"),
    ORIGINAL("100% (original size)", "100%"),
    RATIO_1_1("1:1", "1:1", 1f),
    RATIO_4_3("4:3", "4:3", 4f / 3f),
    RATIO_16_9("16:9", "16:9", 16f / 9f),
    RATIO_18_9("18:9", "18:9", 2f),
    RATIO_21_9("21:9", "21:9", 21f / 9f),
    RATIO_235_1("2.35:1", "2.35:1", 2.35f),
}

enum class ComparisonMode(val label: String) {
    OFF("Off"),
    SPLIT_VERTICAL("Split"),
    SIDE_BY_SIDE("Side-by-Side"),
    SCROLL_SWIPE("Scroll"),
    QUAD_VIEW("Quad"),
}

data class ComparisonRenderState(
    val mode: ComparisonMode = ComparisonMode.OFF,
    val dividerX: Float = 0.5f,
    val dividerY: Float = 0.5f,
    val scrollVertical: Boolean = false,
    val zoomScale: Float = 1f,
    val panX: Float = 0f,
    val panY: Float = 0f,
    val quadLabels: List<String> = listOf("Original", "CAS Detail", "Vivid HDR", "AI Model"),
)

data class ChapterMarker(
    val title: String,
    val startMs: Long,
    val endMs: Long = 0L,
)

data class TrackOption(
    val groupIndex: Int,
    val trackIndex: Int,
    val label: String,
    val language: String? = null,
    val selected: Boolean = false,
    val isBitmapSubtitle: Boolean = false,
)

enum class RepeatMode(val label: String) {
    OFF("Off"),
    ONE("Repeat 1"),
    ALL("Repeat All"),
}

enum class SubtitleSizePreset(val label: String, val textSizeSp: Float) {
    SMALL("Small", 14f),
    MEDIUM("Medium", 18f),
    LARGE("Large", 22f),
    EXTRA_LARGE("XL", 26f),
}

data class MediaStatsInfo(
    val videoCodec: String? = null,
    val width: Int = 0,
    val height: Int = 0,
    val outputWidth: Int = 0,
    val outputHeight: Int = 0,
    val frameRate: Float = 0f,
    val videoBitrateKbps: Int = 0,
    val audioCodec: String? = null,
    val audioChannels: Int = 0,
    val audioSampleRateHz: Int = 0,
    val colorSpace: String? = null,
    val droppedFrames: Long = 0L,
    val renderedFrames: Long = 0L,
    val networkBandwidthKbps: Int = 0,
    val shaderPassMs: Float? = null,
)

enum class DecoderMode(val label: String) {
    AUTO("Auto (HW+)"),
    HARDWARE("HW Only"),
    SOFTWARE_FFMPEG("Software"),
}

enum class EqPreset(val label: String, val bandLevelsMb: List<Int>) {
    FLAT("Flat", listOf(0, 0, 0, 0, 0)),
    CINEMA("Cinema", listOf(350, 150, 0, 200, 300)),
    VOICE("Voice", listOf(-200, 150, 450, 350, 100)),
    BASS("Bass", listOf(500, 300, 0, 50, 100)),
    NIGHT("Night EQ", listOf(-150, 100, 300, 200, -100)),
    CUSTOM("Custom", listOf(0, 0, 0, 0, 0)),
}

data class SubtitleStyleConfig(
    val sizePreset: SubtitleSizePreset = SubtitleSizePreset.MEDIUM,
    val textColorArgb: Long = 0xFFFFFFFFL,
    val backgroundOpacity: Float = 0.55f,
    val edgeOutline: Boolean = true,
    val bottomPaddingFraction: Float = 0.08f,
)

data class OnlineSubtitleCandidate(
    val id: String,
    val title: String,
    val language: String,
    val format: String,
    val downloadUrl: String,
    val sourceName: String,
)

data class PlaybackState(
    val currentItem: VideoItem? = null,
    /** The playing entry's place in the queue, or -1. The same video can be queued twice. */
    val currentQueueIndex: Int = -1,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val speed: Float = 1.0f,
    val resizeMode: ResizeMode = ResizeMode.FIT,
    val audioTracks: List<TrackOption> = emptyList(),
    val subtitleTracks: List<TrackOption> = emptyList(),
    val hdrUiState: HdrUiState = HdrUiState.sdrFallback(),
    val errorMessage: String? = null,
    val isNextPrefetched: Boolean = false,
    val activeAiModelId: String? = null,
    val aiStatusBadge: String = "AI · OFF",
    val aiErrorMessage: String? = null,
    val aiInferenceSlow: Boolean = false,
    /** Name of the shader enhancing live in place of a neural model that is too slow, or null. */
    val aiStandInName: String? = null,
    val vividEnabled: Boolean = false,
    val sharpenEnabled: Boolean = false,
    val sharpnessPercent: Int = 50,
    val upscaleEnabled: Boolean = false,
    /** 0 disables comparison; otherwise the divider position from 0 (left) through 1 (right). */
    val comparisonDivider: Float = 0f,
    val comparisonMode: ComparisonMode = ComparisonMode.OFF,
    val comparisonDividerY: Float = 0.5f,
    val quadVariantLabels: List<String> = listOf("Original", "CAS Detail", "Vivid+Detail", "AI Model"),
    val enhancementsBlockedReason: String? = null,
    val chapters: List<ChapterMarker> = emptyList(),
    val isScrubbing: Boolean = false,
    val audioEffectsSupported: Boolean = true,
    val audioBoostApplied: Boolean = true,
    val repeatMode: RepeatMode = RepeatMode.OFF,
    /** Counts the pauses made by [com.rcplayer.app.core.contracts.PlaybackEngine.setPauseAtEndOfItem]. */
    val itemEndPauses: Int = 0,
    val audioBoostDb: Int = 0,
    val abLoopStartMs: Long? = null,
    val abLoopEndMs: Long? = null,
    val mediaStats: MediaStatsInfo = MediaStatsInfo(),
    val externalSubtitleUri: String? = null,
    val decoderMode: DecoderMode = DecoderMode.AUTO,
    val activeDecoderLabel: String = "HW+",
    val spatialAudioSupported: Boolean = false,
    val spatialAudioActive: Boolean = false,
    val eqPreset: EqPreset = EqPreset.FLAT,
    val eqBandLevelsMb: List<Int> = EqPreset.FLAT.bandLevelsMb,
    val audioDelayMs: Int = 0,
    val subtitleDelayMs: Int = 0,
)
