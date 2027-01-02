package com.rcplayer.app.player

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Metadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackException.*
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Timeline
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.DecoderCounters
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import androidx.media3.extractor.ts.TsExtractor
import androidx.media3.extractor.metadata.Chapter as Media3Chapter
import androidx.media3.extractor.metadata.id3.ChapterFrame
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import com.rcplayer.app.core.model.ChapterMarker
import com.rcplayer.app.core.model.ComparisonMode
import com.rcplayer.app.core.model.ComparisonRenderState
import com.rcplayer.app.core.contracts.HdrCapabilityChecker
import com.rcplayer.app.core.contracts.PlaybackEngine
import com.rcplayer.app.core.model.AiModelSpec
import com.rcplayer.app.core.model.AiModelRuntime
import com.rcplayer.app.core.model.DecoderMode
import com.rcplayer.app.core.model.EqPreset
import com.rcplayer.app.core.model.HdrFormat
import com.rcplayer.app.core.model.HdrModePreference
import com.rcplayer.app.core.model.HdrUiState
import com.rcplayer.app.core.model.PlaybackState
import com.rcplayer.app.core.model.MediaSourceType
import com.rcplayer.app.core.model.MediaStatsInfo
import com.rcplayer.app.core.model.RepeatMode
import com.rcplayer.app.core.model.ResizeMode
import com.rcplayer.app.core.model.SmbOperationException
import com.rcplayer.app.core.model.TrackOption
import com.rcplayer.app.core.model.VideoItem
import com.rcplayer.app.player.ai.AiHardwareOptimizer
import com.rcplayer.app.player.ai.EnhanceEffect
import com.rcplayer.app.player.ai.ComparisonGlEffect
import com.rcplayer.app.player.ai.MpvMultiPassGlEffect
import com.rcplayer.app.player.ai.MpvShaderParser
import com.rcplayer.app.player.ai.NcnnSuperResolutionGlEffect
import com.rcplayer.app.player.ai.RawFrameCaptureGlEffect
import com.rcplayer.app.player.ai.SharedRawFrameHolder
import com.rcplayer.app.player.ai.ParsedMpvShader
import com.rcplayer.app.player.ffmpeg.FfmpegCodecs
import com.rcplayer.app.player.ffmpeg.FfmpegLibrary
import com.rcplayer.app.player.ffmpeg.FfmpegMediaSourceFactory
import com.rcplayer.app.platform.isHlsLink
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

@OptIn(UnstableApi::class)
class RoutingDataSourceFactory(
    private val smbDataSourceFactory: DataSource.Factory,
    private val defaultDataSourceFactory: DataSource.Factory,
) : DataSource.Factory {
    internal fun factoryForScheme(scheme: String?): DataSource.Factory =
        if (scheme.equals("smb", ignoreCase = true)) smbDataSourceFactory else defaultDataSourceFactory

    override fun createDataSource(): DataSource = object : DataSource {
        private val listeners = mutableSetOf<TransferListener>()
        private var delegate: DataSource? = null

        override fun addTransferListener(transferListener: TransferListener) {
            if (listeners.add(transferListener)) delegate?.addTransferListener(transferListener)
        }

        override fun open(dataSpec: DataSpec): Long {
            check(delegate == null)
            val source = factoryForScheme(dataSpec.uri.scheme).createDataSource()
            delegate = source
            listeners.forEach(source::addTransferListener)
            return source.open(dataSpec)
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
            checkNotNull(delegate).read(buffer, offset, length)

        override fun getUri(): Uri? = delegate?.uri
        override fun getResponseHeaders(): Map<String, List<String>> = delegate?.responseHeaders.orEmpty()

        override fun close() {
            val source = delegate
            delegate = null
            source?.close()
        }
    }
}

fun formatPlaybackError(errorCode: Int, causeMessage: String?, cause: Throwable? = null): String {
    val smbError = cause?.let { root ->
        generateSequence(root) { it.cause }.filterIsInstance<SmbOperationException>().firstOrNull()
    }
    if (smbError != null) return smbError.error.toUserMessage()
    return when (errorCode) {
        ERROR_CODE_IO_NETWORK_CONNECTION_FAILED, ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
        ERROR_CODE_IO_BAD_HTTP_STATUS, ERROR_CODE_TIMEOUT ->
            "Connection failed. Check the network and server, then retry."
        ERROR_CODE_IO_NO_PERMISSION ->
            "Access denied. Check file permissions or share credentials and retry."
        ERROR_CODE_IO_FILE_NOT_FOUND ->
            "File not found. Check the file path or share and retry."
        ERROR_CODE_DECODER_INIT_FAILED, ERROR_CODE_DECODER_QUERY_FAILED, ERROR_CODE_DECODING_FAILED,
        ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES, ERROR_CODE_DECODING_FORMAT_UNSUPPORTED ->
            "This device could not decode the video. Try another format or skip to the next item."
        ERROR_CODE_PARSING_CONTAINER_MALFORMED, ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED ->
            "Unreadable video. Check the file for damage or skip to the next item."
        else -> when {
            causeMessage?.contains("SMB", ignoreCase = true) == true ->
                "Cannot read the SMB share. Check the network, share and credentials, then retry."
            else -> "Playback failed. Check the file or network, then retry or skip to the next item."
        }
    }
}

fun clampAudioBoostDb(db: Int): Int = db.coerceIn(0, 15)

internal fun <T> filterDecoderCandidates(
    mode: DecoderMode,
    isAudio: Boolean,
    decoders: List<T>,
    hardwareAccelerated: (T) -> Boolean,
    softwareOnly: (T) -> Boolean,
    ffmpegDecodes: Boolean,
    /** Android's decoder already failed on this track of this file. */
    failedBefore: Boolean = false,
    /** Android's own software decoder for this format is a poor substitute for hardware. */
    weakSoftwareDecoder: Boolean = false,
): List<T> {
    // Offering no Android decoder hands the track to the FFmpeg renderer.
    val useFfmpeg = ffmpegDecodes &&
        (failedBefore || (weakSoftwareDecoder && decoders.none(hardwareAccelerated)))
    return when (mode) {
        DecoderMode.AUTO -> if (useFfmpeg) emptyList() else decoders
        // Android's audio decoders are software ones, so "hardware only" applies to video alone.
        DecoderMode.HARDWARE -> when {
            !isAudio -> decoders.filter(hardwareAccelerated)
            useFfmpeg -> emptyList()
            else -> decoders
        }
        DecoderMode.SOFTWARE_FFMPEG -> if (ffmpegDecodes) emptyList() else decoders.filter(softwareOnly)
    }
}

/**
 * Android's software MPEG-4 decoder handles only the simplest profile and silently drops the
 * B-frames of DivX and Xvid files, so without a hardware decoder FFmpeg plays these.
 */
private val weakAndroidSoftwareFormats = setOf(MimeTypes.VIDEO_MP4V, MimeTypes.VIDEO_MPEG2)

/** Media3's readers, set up for broadcast recordings that start mid-picture or mix up their timing. */
@OptIn(UnstableApi::class)
private fun mediaExtractors(): DefaultExtractorsFactory = DefaultExtractorsFactory()
    .setTsExtractorFlags(
        DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES or
            DefaultTsPayloadReaderFactory.FLAG_DETECT_ACCESS_UNITS or
            DefaultTsPayloadReaderFactory.FLAG_ENABLE_HDMV_DTS_AUDIO_STREAMS,
    )
    // The duration and seek positions come from timestamps this far from either end.
    .setTsExtractorTimestampSearchBytes(10 * TsExtractor.DEFAULT_TIMESTAMP_SEARCH_BYTES)
    .setConstantBitrateSeekingEnabled(true)

/**
 * Whether Media3's reader left the file without a picture or sound it should have had. Its transport
 * and program stream readers drop streams they do not know, so those may be missing audio too.
 */
@OptIn(UnstableApi::class)
internal fun needsFfmpegReader(tracks: Tracks): Boolean {
    if (tracks.groups.isEmpty()) return false
    val unsupported = listOf(C.TRACK_TYPE_VIDEO, C.TRACK_TYPE_AUDIO).any { type ->
        tracks.containsType(type) && !tracks.isTypeSupported(type, /* allowExceedsCapabilities= */ true)
    }
    if (unsupported || !tracks.containsType(C.TRACK_TYPE_VIDEO)) return true
    val mayDropStreams = tracks.groups.any { group ->
        group.getTrackFormat(0).containerMimeType in setOf(MimeTypes.VIDEO_MP2T, MimeTypes.VIDEO_PS)
    }
    return mayDropStreams && !tracks.containsType(C.TRACK_TYPE_AUDIO)
}

private fun decoderLabel(name: String): String = when {
    name.contains("ffmpeg", ignoreCase = true) -> "SW · FFmpeg"
    name.contains("c2.android", ignoreCase = true) || name.contains("omx.google", ignoreCase = true) -> "SW · Android"
    else -> "HW+"
}

fun computeAbLoopSeekTarget(positionMs: Long, startMs: Long?, endMs: Long?): Long? {
    val start = startMs ?: return null
    val end = endMs ?: return null
    return start.takeIf { it >= 0 && end > it && positionMs >= end }
}

fun inferSubtitleMimeType(uri: String, contentMimeType: String? = null): String {
    val path = uri.substringBefore('?').substringBefore('#')
    val byExtension = when (path.substringAfterLast('.', "").lowercase()) {
        "vtt" -> MimeTypes.TEXT_VTT
        "ass", "ssa" -> MimeTypes.TEXT_SSA
        "sup" -> MimeTypes.APPLICATION_PGS
        "srt" -> MimeTypes.APPLICATION_SUBRIP
        else -> null
    }
    return byExtension ?: when (contentMimeType?.substringBefore(';')?.trim()?.lowercase()) {
        "text/vtt" -> MimeTypes.TEXT_VTT
        "text/x-ssa", "text/x-ass", "application/x-ass" -> MimeTypes.TEXT_SSA
        "application/pgs", "application/x-pgs" -> MimeTypes.APPLICATION_PGS
        else -> MimeTypes.APPLICATION_SUBRIP
    }
}

internal fun resetSubtitleTrackSelection(parameters: TrackSelectionParameters): TrackSelectionParameters =
    parameters.buildUpon()
        .clearOverridesOfType(C.TRACK_TYPE_TEXT)
        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
        .build()

internal fun resetSubtitleSelectionWhileBackgrounded(parameters: TrackSelectionParameters): TrackSelectionParameters =
    parameters.buildUpon()
        .clearOverridesOfType(C.TRACK_TYPE_TEXT)
        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
        .build()

internal fun shouldRestartPlaybackForSubtitleDelay(
    externalSubtitleUri: String?,
    hasMediaItemSubtitles: Boolean,
): Boolean = externalSubtitleUri != null || hasMediaItemSubtitles

internal fun clampSeekPosition(positionMs: Long, durationMs: Long): Long {
    val upperBound = durationMs.takeIf { it != C.TIME_UNSET && it > 0L } ?: Long.MAX_VALUE
    return positionMs.coerceIn(0L, upperBound)
}

internal fun shouldSettleExactSeek(
    pendingTargetMs: Long?,
    currentPositionMs: Long,
    thresholdMs: Long = 1_000L,
    expectedAdvanceMs: Long = 0L,
): Boolean = pendingTargetMs != null &&
    kotlin.math.abs(currentPositionMs - (pendingTargetMs + expectedAdvanceMs.coerceAtLeast(0L))) > thresholdMs

internal fun shouldResetPerItemPlaybackState(
    previousItemId: String?,
    nextItemId: String?,
    transitionReason: Int,
): Boolean = previousItemId != nextItemId ||
    transitionReason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO ||
    transitionReason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK

fun repeatModeToPlayerMode(mode: RepeatMode): Int = when (mode) {
    RepeatMode.OFF -> Player.REPEAT_MODE_OFF
    RepeatMode.ONE -> Player.REPEAT_MODE_ONE
    RepeatMode.ALL -> Player.REPEAT_MODE_ALL
}

internal fun clampPlaybackSpeed(speed: Float): Float =
    if (speed.isFinite()) speed.coerceIn(0.25f, 4.0f) else 1.0f

/**
 * NCNN models judge a result's age in video time, so when playback is faster a healthy one looks too
 * slow and gets replaced. They wait for normal speed. GPU shaders keep running at any speed and skip
 * the frames they cannot finish in time.
 */
internal fun enhancementPausedForSpeed(speed: Float, runtime: AiModelRuntime?): Boolean =
    runtime == AiModelRuntime.NCNN && speed > 1.0f

internal fun reapplyPlaybackSpeed(requestedSpeed: Float, apply: (Float) -> Unit) {
    apply(clampPlaybackSpeed(requestedSpeed))
}

@androidx.annotation.OptIn(UnstableApi::class)
internal fun chapterMarkersFromMetadata(metadata: Metadata): List<ChapterMarker> =
    (0 until metadata.length())
        .mapNotNull { metadata[it] as? Media3Chapter }
        .mapNotNull { chapter ->
            val start = chapter.startTimeMs
            if (start < 0L) return@mapNotNull null
            val title = chapter.title?.value?.takeIf { it.isNotBlank() }
                ?: (chapter as? ChapterFrame)?.let { frame ->
                    (0 until frame.subFrameCount)
                        .mapNotNull { frame.getSubFrame(it) as? TextInformationFrame }
                        .firstOrNull { it.id == "TIT2" }
                        ?.value
                        ?.takeIf { it.isNotBlank() }
                }
                ?: (chapter as? ChapterFrame)?.chapterId?.takeIf { it.isNotBlank() }
                ?: "Chapter"
            ChapterMarker(
                title = title,
                startMs = start,
                endMs = chapter.endTimeMs.takeIf { it > start } ?: 0L,
            )
        }
        .distinctBy { it.startMs }
        .sortedBy { it.startMs }

@androidx.annotation.OptIn(UnstableApi::class)
internal fun decoderFrameCounts(counters: DecoderCounters): Pair<Long, Long> {
    counters.ensureUpdated()
    return counters.droppedBufferCount.toLong() to counters.renderedOutputBufferCount.toLong()
}

internal fun bandwidthEstimateKbps(bitrateEstimate: Long): Int =
    (bitrateEstimate.coerceAtLeast(0L) / 1_000L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()

@OptIn(UnstableApi::class)
internal fun buildMediaMetadata(item: VideoItem): MediaMetadata {
    val subtitle = listOfNotNull(item.resolutionLabel, item.sourceType.name)
        .joinToString(" · ")
        .ifBlank { "RC Player" }
    return MediaMetadata.Builder()
        .setTitle(item.title)
        .setDisplayTitle(item.title)
        .setArtist(subtitle)
        .setSubtitle(item.sourceType.name)
        .setMediaType(MediaMetadata.MEDIA_TYPE_VIDEO)
        .build()
}

internal fun computeAccumulatedSeekTarget(
    currentPositionMs: Long,
    pendingTargetMs: Long?,
    deltaMs: Long,
    durationMs: Long,
): Long {
    val base = (pendingTargetMs ?: currentPositionMs).coerceAtLeast(0L)
    val raw = base + deltaMs
    return if (durationMs > 0L) raw.coerceIn(0L, durationMs) else raw.coerceAtLeast(0L)
}

internal class VideoEffectGenerationState {
    var currentGeneration: Long = 0L
        private set

    var appliedPlan: VideoEffectPlan = VideoEffectPlan()
        private set

    var firstFrameDrawn: Boolean = false
        private set

    private var blockedFailedPlan: VideoEffectPlan? = null

    fun isCurrentGeneration(generation: Long): Boolean = generation == currentGeneration

    fun isBlockedFailedPlan(plan: VideoEffectPlan): Boolean =
        plan.hasEffects && blockedFailedPlan == plan

    fun clearFailedPlan() {
        blockedFailedPlan = null
    }

    fun beginRebuild(plan: VideoEffectPlan): Long {
        currentGeneration += 1L
        appliedPlan = plan
        firstFrameDrawn = false
        if (blockedFailedPlan != plan) {
            blockedFailedPlan = null
        }
        return currentGeneration
    }

    fun onApplyFailed(generation: Long, failedPlan: VideoEffectPlan): Boolean {
        if (generation != currentGeneration) return false
        currentGeneration += 1L
        appliedPlan = VideoEffectPlan()
        firstFrameDrawn = false
        blockedFailedPlan = failedPlan.takeIf { it.hasEffects }
        return true
    }

    fun onFirstFrameDrawn(generation: Long, videoFormat: HdrFormat): Boolean {
        if (generation != currentGeneration) return false
        if (!appliedPlan.hasEffects || videoFormat != HdrFormat.SDR) return false
        if (firstFrameDrawn) return false
        firstFrameDrawn = true
        return true
    }

    fun onAiRuntimeError(generation: Long): VideoEffectPlan? {
        if (generation != currentGeneration || appliedPlan.aiModelId == null) return null
        val failedPlan = appliedPlan
        currentGeneration += 1L
        firstFrameDrawn = false
        return failedPlan
    }

    fun onEnhanceRuntimeError(generation: Long): VideoEffectPlan? {
        if (generation != currentGeneration || !appliedPlan.attachEnhance) return null
        val failedPlan = appliedPlan
        currentGeneration += 1L
        appliedPlan = VideoEffectPlan()
        firstFrameDrawn = false
        blockedFailedPlan = failedPlan.takeIf { it.hasEffects }
        return failedPlan
    }

    fun resetFirstFrameConfirmation(): Boolean {
        if (!firstFrameDrawn) return false
        firstFrameDrawn = false
        return true
    }

    fun invalidate() {
        currentGeneration += 1L
        appliedPlan = VideoEffectPlan()
        firstFrameDrawn = false
        blockedFailedPlan = null
    }

    fun isAiActive(videoFormat: HdrFormat, requestedAiModelId: String?): Boolean =
        videoFormat == HdrFormat.SDR &&
            requestedAiModelId != null &&
            appliedPlan.aiModelId == requestedAiModelId &&
            firstFrameDrawn

    fun isRemasterActive(videoFormat: HdrFormat, remasterStrength: Float): Boolean =
        videoFormat == HdrFormat.SDR &&
            appliedPlan.remaster &&
            firstFrameDrawn &&
            remasterStrength > 0f

    fun applyToHdrUiState(
        resolved: HdrUiState,
        videoFormat: HdrFormat,
        remasterStrength: Float,
    ): HdrUiState {
        if (videoFormat != HdrFormat.SDR) {
            return resolved.copy(remasterActive = false)
        }
        val generatedHlgOutput = resolved.activeFormat == HdrFormat.HLG &&
            resolved.statusBadge.contains("SDR TO HLG", ignoreCase = true) && resolved.remasterActive
        val sdrShaderRemasterActive = resolved.activeFormat == HdrFormat.SDR &&
            resolved.remasterActive && isRemasterActive(videoFormat, remasterStrength)
        val remasterActive = generatedHlgOutput || sdrShaderRemasterActive
        return resolved.copy(
            remasterActive = remasterActive,
            statusBadge = when {
                generatedHlgOutput -> resolved.statusBadge
                sdrShaderRemasterActive -> "SDR · HDR REMASTER"
                else -> "SDR VIDEO"
            },
        )
    }
}

internal data class ActiveVideoTrackIdentity(
    val mediaItemIndex: Int,
    val mediaId: String?,
    val groupIndex: Int,
    val trackIndex: Int,
    val format: Format,
)

internal fun shouldResetDecodedHdrOutput(
    previousVideoTrack: ActiveVideoTrackIdentity?,
    currentVideoTrack: ActiveVideoTrackIdentity?,
    previousVideoFormat: HdrFormat = HdrFormat.SDR,
    currentVideoFormat: HdrFormat = HdrFormat.SDR,
): Boolean = when {
    currentVideoTrack == null -> true
    previousVideoTrack == null -> previousVideoFormat != currentVideoFormat
    else -> previousVideoTrack != currentVideoTrack
}

internal fun shouldReloadPlaybackForVideoEffects(
    hasQueue: Boolean,
    playbackState: Int,
    forceRecover: Boolean,
): Boolean = hasQueue && (playbackState != Player.STATE_IDLE || forceRecover)

@OptIn(UnstableApi::class)
internal fun isVideoEffectPlaybackError(error: PlaybackException?): Boolean {
    if (error == null) return false
    return error.errorCode == ERROR_CODE_VIDEO_FRAME_PROCESSOR_INIT_FAILED ||
        error.errorCode == ERROR_CODE_VIDEO_FRAME_PROCESSING_FAILED ||
        generateSequence<Throwable>(error) { it.cause }.any { it is VideoFrameProcessingException }
}

@OptIn(UnstableApi::class)
internal fun buildVideoEffectChain(
    plan: VideoEffectPlan,
    aiModel: AiModelSpec?,
    parsedAiShader: ParsedMpvShader?,
    aiStrengthProvider: () -> Float,
    sharpnessProvider: () -> Float,
    vividProvider: () -> Float,
    remasterProvider: () -> Float,
    onAiRuntimeError: (String) -> Unit,
    onEnhanceRuntimeError: (String) -> Unit,
    onFinalEffectFirstFrameDrawn: () -> Unit,
    nativeModelFiles: List<String> = emptyList(),
    onAiInferenceTooSlow: () -> Unit = {},
    comparisonHolder: SharedRawFrameHolder? = null,
    comparisonStateProvider: () -> ComparisonRenderState = { ComparisonRenderState() },
    casSharpnessProvider: () -> Float = { 0.45f },
    onShaderPassMs: ((Float) -> Unit)? = null,
    bypassProvider: () -> Boolean = { false },
    totalRamMbProvider: () -> Long = { 8192L },
    sourceFpsProvider: () -> Float = { 0f },
    onShaderOverloaded: () -> Unit = {},
    playbackSpeedProvider: () -> Float = { 0f },
    lateFramesProvider: () -> Int = { 0 },
): List<androidx.media3.common.Effect> {
    // Before/after views are drawn only by ComparisonGlEffect. The enhancement shaders keep their own
    // split turned off: fed the comparison divider, they went on showing half the picture untouched
    // after the view was turned off, because the divider keeps its last position.
    val noBuiltInSplit = { 0f }
    val activeAiModel = aiModel?.takeIf { model ->
        plan.aiModelId != null && when (model.runtime) {
            AiModelRuntime.GLSL_SHADER -> parsedAiShader != null
            AiModelRuntime.NCNN -> nativeModelFiles.size == 2
        }
    }
    val activeAiShader = parsedAiShader.takeIf { activeAiModel != null }
    val attachAi = activeAiModel != null
    val aiIsFinalEffect = attachAi && !plan.attachEnhance
    val ncnnAiIsAttached = attachAi && activeAiModel?.runtime == AiModelRuntime.NCNN

    return buildList {
        comparisonHolder?.let { add(RawFrameCaptureGlEffect(it)) }
        if (attachAi) {
            val model = checkNotNull(activeAiModel)
            if (model.runtime == AiModelRuntime.NCNN) {
                add(
                    NcnnSuperResolutionGlEffect(
                        modelSpec = model,
                        paramPath = nativeModelFiles[0],
                        weightsPath = nativeModelFiles[1],
                        strengthProvider = aiStrengthProvider,
                        splitProvider = noBuiltInSplit,
                        onRuntimeError = onAiRuntimeError,
                        onInferenceTooSlow = onAiInferenceTooSlow,
                        externalComparisonManaged = comparisonHolder != null,
                        // NCNN is asynchronous. The downstream EnhanceEffect can draw immediately
                        // before NCNN has produced a fresh frame, so only NCNN can confirm AI active.
                        onFirstFrameDrawn = onFinalEffectFirstFrameDrawn,
                        bypassProvider = bypassProvider,
                        totalRamMbProvider = totalRamMbProvider,
                    ),
                )
            } else {
                add(
                    MpvMultiPassGlEffect(
                        modelSpec = model,
                        parsedShader = checkNotNull(activeAiShader),
                        strengthProvider = aiStrengthProvider,
                        onRuntimeError = onAiRuntimeError,
                        splitProvider = noBuiltInSplit,
                        externalComparisonManaged = comparisonHolder != null,
                        onFirstFrameDrawn = if (aiIsFinalEffect) onFinalEffectFirstFrameDrawn else null,
                        bypassProvider = bypassProvider,
                        totalRamMbProvider = totalRamMbProvider,
                        sourceFpsProvider = sourceFpsProvider,
                        onOverloaded = onShaderOverloaded,
                        playbackSpeedProvider = playbackSpeedProvider,
                        lateFramesProvider = lateFramesProvider,
                    ),
                )
            }
        }
        if (plan.attachEnhance) {
            add(
                EnhanceEffect(
                    upscale = plan.upscale,
                    sharpness = sharpnessProvider,
                    vivid = vividProvider,
                    split = noBuiltInSplit,
                    remaster = { if (plan.remaster) remasterProvider() else 0f },
                    onRuntimeError = onEnhanceRuntimeError,
                    onFirstFrameDrawn = if (ncnnAiIsAttached) null else onFinalEffectFirstFrameDrawn,
                    externalComparisonManaged = comparisonHolder != null,
                    bypassProvider = bypassProvider,
                ),
            )
        }
        comparisonHolder?.let { holder ->
            add(
                ComparisonGlEffect(
                    holder = holder,
                    stateProvider = comparisonStateProvider,
                    casSharpnessProvider = casSharpnessProvider,
                    onShaderPassMs = onShaderPassMs,
                ),
            )
        }
    }
}

@OptIn(UnstableApi::class)
class RcPlaybackEngine(
    context: Context,
    smbDataSourceFactory: DataSource.Factory,
    hdrChecker: HdrCapabilityChecker,
    private val isNextPrefetchedProvider: (String?) -> Boolean = { false },
    customMediaDataSourceFactory: DataSource.Factory? = null,
    private val engineLogger: PlaybackEngineLogger = PlaybackEngineLogger(),
) : PlaybackEngine {
    private val device = hdrChecker.inspectDeviceCapabilities()
    private val resolver = HdrModeResolver()
    @Volatile
    private var preference = HdrModePreference.AUTO
    private val hdrRemasterAmount = AtomicReference(0.75f)
    private val decodedHdrOutput = AtomicReference<HdrFormat?>(null)
    private var videoFormat = HdrFormat.SDR
    private var activeVideoTrack: ActiveVideoTrackIdentity? = null
    private var lastErrorWasVideoEffect = false
    private var queue = emptyList<VideoItem>()
    @Volatile
    private var requestedAiModel: AiModelSpec? = null
    private var parsedAiShader: ParsedMpvShader? = null
    @Volatile
    private var requestedNativeModelFiles: List<String> = emptyList()
    private var aiErrorMessage: String? = null
    private var aiInferenceSlow = false
    private var liveStandIn: Pair<AiModelSpec, ParsedMpvShader>? = null
    /** Set after the selected neural model misses realtime; it stays set until another model is chosen. */
    private var standInActive = false
    /** Read by the GL thread. */
    @Volatile
    private var requestedSpeed: Float = 1.0f
    /** The speed the video is advancing at, zero when it is not. Read by the GL thread. */
    @Volatile
    private var advancingSpeed = 0f
    /** The player's count of frames that missed their time on screen. Read by the GL thread. */
    @Volatile
    private var lateFrames = 0
    private var videoEffectsPipelineInitialized = false
    private var backgrounded = false
    private var hostVisible = true
    /** Frames per second the video needs right now, read by the GL thread; 0 while not judgeable. */
    @Volatile
    private var judgedFps = 0f
    private var disabledTrackTypesInForeground: Set<Int> = emptySet()
    private val appContext = context.applicationContext
    private val totalRamMb = AiHardwareOptimizer.detectTotalRamMb(appContext)
    private val fastPassthroughActive = AtomicBoolean(false)
    private val audioEffects = AudioEffectsController(appContext)
    private val audioDelayMs = AtomicInteger(0)
    private val subtitleDelayMs = AtomicInteger(0)
    @Volatile
    private var decoderMode = DecoderMode.AUTO
    @Volatile
    private var ffmpegVideoEnabled = true
    @Volatile
    private var ffmpegAudioEnabled = true
    @Volatile
    private var ffmpegReaderEnabled = true
    private val fallbacks = PlaybackFallbacks()
    /** The current item's fallback, read by the codec selector on the playback thread. */
    @Volatile
    private var itemFallback = PlaybackFallback()
    /** FFmpeg is decoding the picture, which the GPU effects cannot be applied to. */
    private var softwareDecoding = false
    private var silentSinceMs = 0L
    @Volatile
    private var released: Boolean = false
    private val aiStrength = AtomicReference(0.8f)
    private val vividAmount = AtomicReference(0f)
    private val sharpnessAmount = AtomicReference(0f)
    private val comparisonDivider = AtomicReference(0f)
    private val comparisonRenderState = AtomicReference(ComparisonRenderState())
    private val rawFrameHolder = SharedRawFrameHolder()
    private val shaderPassMs = AtomicReference<Float?>(null)
    private val chaptersByStartMs = linkedMapOf<Long, ChapterMarker>()
    private var outputWidth = 0
    private var outputHeight = 0
    private var droppedVideoFrames = 0L
    private var renderedVideoFrames = 0L
    private var networkBandwidthKbps = 0
    private var lastStatsRefreshMs = 0L
    private var vividEnabled = false
    private var sharpenEnabled = false
    private var sharpnessPercent = 70
    private var upscaleEnabled = false
    private val effectState = VideoEffectGenerationState()
    private val _positionMsFlow = MutableStateFlow(0L)
    override val positionMsFlow = _positionMsFlow.asStateFlow()
    private val state = MutableStateFlow(
        PlaybackState(
            hdrUiState = resolver.resolve(device, videoFormat, preference, Build.VERSION.SDK_INT),
            decoderMode = decoderMode,
        ),
    )
    override val stateFlow = state.asStateFlow()

    override fun livePositionMs(itemId: String): Long? =
        exoPlayer.currentPosition.coerceAtLeast(0L).takeIf { exoPlayer.currentMediaItem?.mediaId == itemId }

    private val renderersFactory = object : AudioDelayRenderersFactory(
        context,
        audioDelayMs::get,
        { decoderMode != DecoderMode.HARDWARE && ffmpegVideoEnabled },
        { ffmpegAudioEnabled },
    ) {
        override fun getCodecAdapterFactory(): MediaCodecAdapter.Factory = HdrMediaCodecAdapterFactory(
            delegate = super.getCodecAdapterFactory(),
            device = device,
            apiLevel = Build.VERSION.SDK_INT,
            preferenceProvider = {
                resolver.preferenceForDecoder(
                    requested = preference,
                    ncnnModelSelected = requestedAiModel?.runtime == AiModelRuntime.NCNN &&
                        requestedNativeModelFiles.size == 2,
                )
            },
        ) { source, output, requestHlg ->
            runOnPlayerThread {
                val requestStillMatches = source != HdrFormat.SDR || requestHlg == resolver.shouldRequestSdrToHlg(
                    device = device,
                    trackFormat = source,
                    requested = preference,
                    apiLevel = Build.VERSION.SDK_INT,
                )
                if (source == videoFormat && requestStillMatches && decodedHdrOutput.get() != output) {
                    decodedHdrOutput.set(output)
                    refreshHdrUiState()
                    updateMediaStats()
                }
            }
        }
    }.apply {
        setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
        setEnableDecoderFallback(true)
        setMediaCodecSelector(MediaCodecSelector { mimeType, requiresSecureDecoder, requiresTunneling ->
            val decoders = MediaCodecUtil.getDecoderInfos(mimeType, requiresSecureDecoder, requiresTunneling)
            val isAudio = mimeType.startsWith("audio/")
            val ffmpegAllowedForTrack = if (isAudio) ffmpegAudioEnabled else ffmpegVideoEnabled
            filterDecoderCandidates(
                decoderMode,
                isAudio,
                decoders,
                MediaCodecInfo::hardwareAccelerated,
                MediaCodecInfo::softwareOnly,
                ffmpegDecodes = !requiresSecureDecoder &&
                    ffmpegAllowedForTrack &&
                    FfmpegLibrary.hasDecoder(FfmpegCodecs.decoderFor(mimeType)),
                failedBefore = if (isAudio) itemFallback.softwareAudio else itemFallback.softwareVideo,
                weakSoftwareDecoder = mimeType in weakAndroidSoftwareFormats,
            )
        })
    }

    private val dataSources = customMediaDataSourceFactory
        ?: RoutingDataSourceFactory(smbDataSourceFactory, DefaultDataSource.Factory(context))
    private val subtitleParsers = DelayAwareSubtitleParserFactory(subtitleDelayMs::get)

    val exoPlayer: ExoPlayer = ExoPlayer.Builder(context, renderersFactory)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .build(),
            true,
        )
        // Unplugging headphones or losing Bluetooth pauses instead of switching to the speaker.
        .setHandleAudioBecomingNoisy(true)
        .setMediaSourceFactory(
            FallbackMediaSourceFactory(
                DefaultMediaSourceFactory(dataSources, mediaExtractors())
                    .setSubtitleParserFactory(subtitleParsers),
                FfmpegMediaSourceFactory(dataSources, subtitleParsers),
                fallbacks,
                { ffmpegReaderEnabled },
            ),
        )
        .setLoadControl(
            DefaultLoadControl.Builder()
                .setBufferDurationsMs(20_000, 50_000, 600, 1_800)
                .setTargetBufferBytes(64 * 1024 * 1024)
                .setPrioritizeTimeOverSizeThresholds(true)
                .setBackBuffer(15_000, false)
                .build(),
        )
        .build()

    private val handler = Handler(exoPlayer.applicationLooper)
    private var scrubbing = false
    private var scrubOriginMs = 0L
    private var pendingScrubPositionMs = 0L
    private var lastScrubSeekMs = 0L
    private var pendingTapSeekTargetMs: Long? = null
    private var pendingTapSeekExpiresAtMs: Long = 0L
    private var lastTapSeekDispatchMs: Long = 0L
    private var pendingExternalSubtitleId: String? = null
    private val clearTapSeekTarget: Runnable = Runnable {
        val settleTarget = pendingTapSeekTargetMs
        pendingTapSeekTargetMs = null
        pendingTapSeekExpiresAtMs = 0L
        if (!scrubbing) {
            val expectedAdvanceMs = if (exoPlayer.isPlaying) {
                val elapsedMs = (android.os.SystemClock.elapsedRealtime() - lastTapSeekDispatchMs).coerceAtLeast(0L)
                (elapsedMs * exoPlayer.playbackParameters.speed.coerceAtLeast(1f)).toLong()
            } else {
                0L
            }
            if (shouldSettleExactSeek(
                    pendingTargetMs = settleTarget,
                    currentPositionMs = exoPlayer.currentPosition.coerceAtLeast(0L),
                    thresholdMs = TAP_SEEK_EXACT_SETTLE_THRESHOLD_MS,
                    expectedAdvanceMs = expectedAdvanceMs,
                )
            ) {
                exoPlayer.setSeekParameters(SeekParameters.EXACT)
                seekToPlayerPosition(checkNotNull(settleTarget))
                handler.postDelayed(clearTapSeekTarget, TAP_SEEK_ACCUMULATION_WINDOW_MS)
            } else {
                exoPlayer.setSeekParameters(SeekParameters.DEFAULT)
            }
        }
        publishPosition()
        syncState()
    }
    private val clearFastPassthrough = Runnable {
        if (!scrubbing) {
            fastPassthroughActive.set(false)
        }
    }
    private fun triggerFastSeekPassthrough() {
        fastPassthroughActive.set(true)
        handler.removeCallbacks(clearFastPassthrough)
        handler.postDelayed(clearFastPassthrough, SEEK_PASSTHROUGH_SETTLE_MS)
    }
    private val dispatchTapSeek = Runnable {
        val target = pendingTapSeekTargetMs ?: return@Runnable
        seekToPlayerPosition(target)
        lastTapSeekDispatchMs = android.os.SystemClock.elapsedRealtime()
    }
    private val scrubSeek = Runnable {
        if (scrubbing) {
            seekToPlayerPosition(pendingScrubPositionMs)
            lastScrubSeekMs = android.os.SystemClock.elapsedRealtime()
        }
    }

    private fun runOnPlayerThread(block: () -> Unit) {
        if (released) return
        if (Looper.myLooper() == exoPlayer.applicationLooper) {
            if (!released) block()
        } else {
            handler.post { if (!released) block() }
        }
    }

    // Paused buffering needs no position polling; player events already report state changes.
    private fun needsProgressUpdates() = exoPlayer.isPlaying ||
        (exoPlayer.playWhenReady && exoPlayer.playbackState == Player.STATE_BUFFERING)

    private val progress = object : Runnable {
        override fun run() {
            updateProgress()
            if (needsProgressUpdates()) {
                handler.postDelayed(this, POSITION_REFRESH_INTERVAL_MS)
            }
        }
    }

    init {
        updateSpatialAudio()
        updateAudioEffectsState(audioEffects.onAudioSessionIdChanged(exoPlayer.audioSessionId))
        exoPlayer.addListener(object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                if (events.contains(Player.EVENT_TIMELINE_CHANGED) ||
                    events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION) ||
                    events.contains(Player.EVENT_TRACKS_CHANGED) ||
                    events.contains(Player.EVENT_PLAYBACK_STATE_CHANGED) ||
                    events.contains(Player.EVENT_PLAY_WHEN_READY_CHANGED) ||
                    events.contains(Player.EVENT_IS_PLAYING_CHANGED) ||
                    events.contains(Player.EVENT_PLAYBACK_SUPPRESSION_REASON_CHANGED) ||
                    events.contains(Player.EVENT_PLAYER_ERROR) ||
                    events.contains(Player.EVENT_POSITION_DISCONTINUITY) ||
                    events.contains(Player.EVENT_PLAYBACK_PARAMETERS_CHANGED) ||
                    events.contains(Player.EVENT_VIDEO_SIZE_CHANGED) ||
                    events.contains(Player.EVENT_IS_LOADING_CHANGED)
                ) {
                    syncState()
                }
                publishPosition()
                scheduleProgress()
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) {
                    state.update { it.copy(itemEndPauses = it.itemEndPauses + 1) }
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                // Some files Media3 plays it cannot seek in (FLV without an index); FFmpeg can.
                if (playbackState == Player.STATE_READY && !exoPlayer.isCurrentMediaItemSeekable &&
                    !exoPlayer.isCurrentMediaItemLive
                ) {
                    tryFallback(PlaybackFailure.CONTAINER)
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
                if (recoverUnplayableTracks(tracks)) return
                updateTracks(tracks)
                replaceChaptersFromTracks(tracks)
                updateMediaStats()
                updateSpatialAudio()
                if (!backgrounded) updateVideoEffects()
            }

            override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
                outputWidth = videoSize.width.coerceAtLeast(0)
                outputHeight = videoSize.height.coerceAtLeast(0)
                updateMediaStats(videoSize.width, videoSize.height)
            }

            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                updateAudioEffectsState(audioEffects.onAudioSessionIdChanged(audioSessionId))
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                val previousItemId = state.value.currentItem?.id
                val nextItemId = mediaItem?.mediaId
                if (previousItemId != nextItemId) {
                    pendingExternalSubtitleId = null
                    resetSubtitleTrackSelection()
                    state.update {
                        it.copy(externalSubtitleUri = null, subtitleTracks = emptyList(), errorMessage = null)
                    }
                }
                if (scrubbing) finishScrubbing()
                dropPendingTapSeek()
                // A before/after view does not follow Next, Previous or auto-advance to another video.
                val movedOn = reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK ||
                    reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO
                if (movedOn && comparisonRenderState.get().mode != ComparisonMode.OFF) {
                    setComparisonMode(ComparisonMode.OFF)
                }
                if (shouldResetPerItemPlaybackState(previousItemId, nextItemId, reason)) {
                    chaptersByStartMs.clear()
                    state.update { it.copy(abLoopStartMs = null, abLoopEndMs = null, chapters = emptyList()) }
                }
                reapplyRequestedSpeed()
                publishPosition()
                // The decoder for this item was picked while the previous one still decided the choice.
                if (useFallbackOf(nextItemId) && reason != Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) {
                    reloadQueue(exoPlayer.currentMediaItemIndex, exoPlayer.currentPosition)
                }
                if (backgrounded) applyWakeMode(currentQueueItem())
                if (aiInferenceSlow && !standInActive) {
                    aiErrorMessage = null
                    aiInferenceSlow = false
                    updateVideoEffects(forceRecover = true)
                }
            }

            override fun onMetadata(metadata: Metadata) {
                mergeChapters(metadata)
            }

            override fun onPlayerError(error: PlaybackException) {
                val isVideoEffectError = isVideoEffectPlaybackError(error)
                val inAudio = (error as? ExoPlaybackException)?.let {
                    it.type == ExoPlaybackException.TYPE_RENDERER && MimeTypes.isAudio(it.rendererFormat?.sampleMimeType)
                } == true
                if (!isVideoEffectError && tryFallback(playbackFailure(error.errorCode, inAudio), error)) return
                lastErrorWasVideoEffect = isVideoEffectError
                if (isVideoEffectError && effectState.resetFirstFrameConfirmation()) {
                    updateEnhancementState(videoFormat != HdrFormat.SDR)
                }
                val formattedError = formatPlaybackError(error.errorCode, error.cause?.message, error)
                engineLogger.error(
                    "Playback",
                    "Error ${error.errorCodeName} (${error.errorCode}): ${error.cause?.message ?: formattedError}",
                )
                state.update {
                    it.copy(errorMessage = formattedError)
                }
                syncState()
            }
        })
        exoPlayer.addAnalyticsListener(object : AnalyticsListener {
            override fun onAudioDecoderInitialized(
                eventTime: AnalyticsListener.EventTime,
                decoderName: String,
                initializedTimestampMs: Long,
                initializationDurationMs: Long,
            ) {
                engineLogger.info("Audio", "Decoder $decoderName ready (${initializationDurationMs} ms)")
            }

            override fun onVideoDecoderInitialized(
                eventTime: AnalyticsListener.EventTime,
                decoderName: String,
                initializedTimestampMs: Long,
                initializationDurationMs: Long,
            ) {
                val label = decoderLabel(decoderName)
                engineLogger.info("Video", "Decoder $decoderName [$label] ready (${initializationDurationMs} ms)")
                state.update { it.copy(activeDecoderLabel = label) }
                runOnPlayerThread { setSoftwareDecoding(decoderName.startsWith("ffmpeg")) }
            }

            override fun onVideoEnabled(eventTime: AnalyticsListener.EventTime, counters: DecoderCounters) {
                runOnPlayerThread { updateVideoDecoderCounters(counters) }
            }

            override fun onVideoDisabled(eventTime: AnalyticsListener.EventTime, counters: DecoderCounters) {
                runOnPlayerThread { updateVideoDecoderCounters(counters) }
            }

            override fun onBandwidthEstimate(
                eventTime: AnalyticsListener.EventTime,
                totalLoadTimeMs: Int,
                totalBytesLoaded: Long,
                bitrateEstimate: Long,
            ) {
                runOnPlayerThread {
                    networkBandwidthKbps = bandwidthEstimateKbps(bitrateEstimate)
                    updateMediaStats()
                }
            }
        })
        syncState()
    }

    /** Plays the failed item again with the next reader or decoder. False when nothing is left. */
    private fun tryFallback(
        failure: PlaybackFailure?,
        error: PlaybackException? = null,
        /** Goes back this far, over the part that was heard without being seen. */
        rewindMs: Long = 0L,
    ): Boolean {
        if (failure == null || !FfmpegLibrary.isAvailable()) return false
        // A decoder that reads ahead can fail on the next item while this one is still showing.
        val failedPeriod = (error as? ExoPlaybackException)?.mediaPeriodId?.periodUid
        val timeline = exoPlayer.currentTimeline
        val index = failedPeriod
            ?.takeIf { timeline.getIndexOfPeriod(it) != C.INDEX_UNSET }
            ?.let { timeline.getPeriodByUid(it, Timeline.Period()).windowIndex }
            ?: exoPlayer.currentMediaItemIndex
        if (index !in 0 until exoPlayer.mediaItemCount) return false
        val mediaId = exoPlayer.getMediaItemAt(index).mediaId
        if (!fallbacks.advance(
                mediaId = mediaId,
                failure = failure,
                softwareVideoAllowed = decoderMode != DecoderMode.HARDWARE && ffmpegVideoEnabled,
                softwareAudioAllowed = ffmpegAudioEnabled,
                ffmpegReaderAllowed = ffmpegReaderEnabled,
            )
        ) {
            return false
        }
        val currentIndex = exoPlayer.currentMediaItemIndex
        val currentFailed = index == currentIndex || currentIndex !in 0 until exoPlayer.mediaItemCount
        val activeFallback = fallbacks.of(mediaId)
        Log.i("RcPlayback", "Retrying after $failure with $activeFallback (currentFailed=$currentFailed)")
        engineLogger.fallback(
            "Fallback",
            "Retrying after $failure -> reader=${activeFallback.ffmpegReader}, swVideo=${activeFallback.softwareVideo}, swAudio=${activeFallback.softwareAudio}",
        )
        if (currentFailed) {
            useFallbackOf(mediaId)
            val position = if (index == currentIndex) exoPlayer.currentPosition - rewindMs else 0L
            reloadQueue(index, position)
        } else {
            // A preloaded next item failed: keep the current item playing from its position while
            // rebuilding the queue so the next item uses its newly advanced fallback when reached.
            useFallbackOf(exoPlayer.getMediaItemAt(currentIndex).mediaId)
            reloadQueue(currentIndex, exoPlayer.currentPosition)
        }
        return true
    }

    /** Makes this item's fallback the one in force. True when that changes which decoders are offered. */
    private fun useFallbackOf(mediaId: String?): Boolean {
        val previous = itemFallback
        itemFallback = fallbacks.of(mediaId)
        return previous.softwareVideo != itemFallback.softwareVideo ||
            previous.softwareAudio != itemFallback.softwareAudio
    }

    /** Builds every source and picks every decoder again; replaceMediaItem would keep the old source. */
    private fun reloadQueue(index: Int, positionMs: Long) {
        val shouldPlay = exoPlayer.playWhenReady
        val items = List(exoPlayer.mediaItemCount, exoPlayer::getMediaItemAt)
        exoPlayer.setMediaItems(items, index, positionMs.coerceAtLeast(0L))
        reapplyRequestedSpeed()
        exoPlayer.prepare()
        exoPlayer.playWhenReady = shouldPlay
    }

    /** True when the item is being reopened because of the tracks it offered. */
    private fun recoverUnplayableTracks(tracks: Tracks): Boolean {
        if (backgrounded || !needsFfmpegReader(tracks)) return false
        if (tryFallback(PlaybackFailure.NO_PLAYABLE_TRACK)) return true
        if (decoderMode == DecoderMode.HARDWARE && tracks.containsType(C.TRACK_TYPE_VIDEO) &&
            !tracks.isTypeSupported(C.TRACK_TYPE_VIDEO, true)
        ) {
            state.update {
                it.copy(errorMessage = "This video needs software decoding. Set Decoder to Auto.")
            }
        }
        return false
    }

    private fun setSoftwareDecoding(software: Boolean) {
        if (softwareDecoding == software) return
        softwareDecoding = software
        // Back on a hardware decoder, the effects are built again so they report in afresh.
        updateVideoEffects(forceRebuild = !software && effectState.appliedPlan.hasEffects)
    }

    private fun updateSpatialAudio() {
        val (supported, active) = AudioEffectsController.inspectSpatialAudio(appContext)
        state.update { it.copy(spatialAudioSupported = supported, spatialAudioActive = active) }
    }

    private fun updateAudioEffectsState(status: AudioEffectsStatus) {
        state.update {
            it.copy(
                audioEffectsSupported = status.eqApplied || status.boostApplied,
                audioBoostApplied = status.boostApplied,
            )
        }
    }

    private fun scheduleProgress() {
        handler.removeCallbacks(progress)
        if (needsProgressUpdates()) {
            handler.postDelayed(progress, POSITION_REFRESH_INTERVAL_MS)
        }
    }

    private fun publishPosition(positionMs: Long = exoPlayer.currentPosition.coerceAtLeast(0L)) {
        val displayed = pendingTapSeekTargetMs?.takeIf {
            android.os.SystemClock.elapsedRealtime() < pendingTapSeekExpiresAtMs
        } ?: positionMs
        _positionMsFlow.value = displayed.coerceAtLeast(0L)
    }

    private fun reapplyRequestedSpeed() {
        reapplyPlaybackSpeed(requestedSpeed, exoPlayer::setPlaybackSpeed)
    }

    private fun syncState() {
        advancingSpeed = if (exoPlayer.isPlaying) exoPlayer.playbackParameters.speed else 0f
        val index = exoPlayer.currentMediaItemIndex
        val next = queue.getOrNull(index + 1)
        val rawPosition = exoPlayer.currentPosition.coerceAtLeast(0L)
        val position = pendingTapSeekTargetMs?.takeIf {
            android.os.SystemClock.elapsedRealtime() < pendingTapSeekExpiresAtMs
        } ?: rawPosition
        _positionMsFlow.value = position
        state.update {
            it.copy(
                currentItem = currentQueueItem(),
                currentQueueIndex = exoPlayer.currentMediaItemIndex,
                isPlaying = exoPlayer.isPlaying,
                isBuffering = exoPlayer.playbackState == Player.STATE_BUFFERING,
                positionMs = position,
                durationMs = exoPlayer.duration.coerceAtLeast(0),
                speed = exoPlayer.playbackParameters.speed,
                isNextPrefetched = next != null && isNextPrefetchedProvider(next.uri),
            )
        }
    }

    /**
     * What is wrong when the sound plays but not one picture comes out, or null while all is well.
     * A broadcast without full key frames does this in two ways: Media3's reader holds every
     * picture back waiting for one, or the hardware decoder takes the pictures and never answers.
     */
    private fun missingPicture(counters: DecoderCounters): PlaybackFailure? {
        // The dropped count includes input thrown away to catch up, which is no sign of life.
        val decoded = counters.renderedOutputBufferCount + counters.skippedOutputBufferCount +
            counters.droppedBufferCount - counters.droppedInputBufferCount
        if (decoded > 0 || !exoPlayer.isPlaying || backgrounded || !hostVisible) {
            silentSinceMs = 0L
            return null
        }
        val now = android.os.SystemClock.elapsedRealtime()
        if (silentSinceMs == 0L) silentSinceMs = now
        return when {
            now - silentSinceMs <= SILENT_VIDEO_TIMEOUT_MS -> null
            counters.queuedInputBufferCount == 0 -> PlaybackFailure.NO_PLAYABLE_TRACK
            !softwareDecoding -> PlaybackFailure.DECODER
            else -> null
        }
    }

    private fun updateProgress() {
        exoPlayer.videoDecoderCounters?.let {
            it.ensureUpdated()
            lateFrames = it.droppedBufferCount
            val missing = missingPicture(it)
            val unseenMs = android.os.SystemClock.elapsedRealtime() - silentSinceMs
            if (missing != null && tryFallback(missing, rewindMs = unseenMs)) {
                silentSinceMs = 0L
                return
            }
        }
        judgedFps = exoPlayer.videoFormat?.frameRate
            ?.takeIf { it > 0f && exoPlayer.isPlaying && exoPlayer.playbackParameters.speed <= 1.01f }
            ?.let { it * exoPlayer.playbackParameters.speed }
            ?: 0f
        val position = exoPlayer.currentPosition.coerceAtLeast(0L)
        publishPosition(position)
        val loopTarget = computeAbLoopSeekTarget(
            position,
            state.value.abLoopStartMs,
            state.value.abLoopEndMs,
        )
        if (loopTarget != null) {
            exoPlayer.seekTo(loopTarget)
            syncState()
        }

        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastStatsRefreshMs >= STATS_REFRESH_INTERVAL_MS) {
            lastStatsRefreshMs = now
            updateMediaStats()
            if (state.value.abLoopStartMs != null || state.value.abLoopEndMs != null) syncState()
        }
    }

    private fun updateVideoDecoderCounters(counters: DecoderCounters) {
        val (dropped, rendered) = decoderFrameCounts(counters)
        droppedVideoFrames = dropped
        renderedVideoFrames = rendered
        updateMediaStats()
    }

    private fun mergeChapters(metadata: Metadata) {
        val markers = chapterMarkersFromMetadata(metadata)
        if (markers.isEmpty()) return
        markers.forEach { chaptersByStartMs[it.startMs] = it }
        publishChapters()
    }

    private fun replaceChaptersFromTracks(tracks: Tracks) {
        val discovered = tracks.groups.flatMap { group ->
            (0 until group.length).flatMap { index ->
                group.getTrackFormat(index).metadata?.let(::chapterMarkersFromMetadata).orEmpty()
            }
        }
        if (discovered.isEmpty()) return
        chaptersByStartMs.clear()
        discovered.forEach { chaptersByStartMs[it.startMs] = it }
        publishChapters()
    }

    private fun publishChapters() {
        state.update { it.copy(chapters = chaptersByStartMs.values.sortedBy { chapter -> chapter.startMs }) }
    }

    private fun updateMediaStats(videoWidth: Int? = null, videoHeight: Int? = null) {
        val video = exoPlayer.videoFormat
        val audio = exoPlayer.audioFormat
        // Counted while playing, not only when the video decoder starts and stops.
        exoPlayer.videoDecoderCounters?.let(::decoderFrameCounts)?.let { (dropped, rendered) ->
            droppedVideoFrames = dropped
            renderedVideoFrames = rendered
        }
        val stats = MediaStatsInfo(
            videoCodec = video?.codecLabel(),
            width = video?.width?.takeIf { it > 0 } ?: (videoWidth ?: 0).coerceAtLeast(0),
            height = video?.height?.takeIf { it > 0 } ?: (videoHeight ?: 0).coerceAtLeast(0),
            frameRate = video?.frameRate?.takeIf { it > 0f } ?: 0f,
            videoBitrateKbps = video?.bitrate?.takeIf { it > 0 }?.div(1_000) ?: 0,
            audioCodec = audio?.codecLabel(),
            audioChannels = audio?.channelCount?.takeIf { it > 0 } ?: 0,
            audioSampleRateHz = audio?.sampleRate?.takeIf { it > 0 } ?: 0,
            outputWidth = outputWidth.takeIf { it > 0 } ?: (videoWidth ?: 0).coerceAtLeast(0),
            outputHeight = outputHeight.takeIf { it > 0 } ?: (videoHeight ?: 0).coerceAtLeast(0),
            droppedFrames = droppedVideoFrames,
            renderedFrames = renderedVideoFrames,
            networkBandwidthKbps = networkBandwidthKbps,
            shaderPassMs = shaderPassMs.get(),
            colorSpace = video?.let { format ->
                when (decodedHdrOutput.get() ?: format.hdrFormat().takeIf { it == HdrFormat.SDR }) {
                    HdrFormat.SDR -> "SDR"
                    HdrFormat.HDR10 -> "PQ HDR10"
                    HdrFormat.HDR10_PLUS -> "PQ HDR10"
                    HdrFormat.HLG -> "HLG"
                    HdrFormat.DOLBY_VISION -> "Dolby Vision"
                    null -> "HDR source · output unconfirmed"
                }
            },
        )
        state.update { if (it.mediaStats == stats) it else it.copy(mediaStats = stats) }
    }

    private fun Format.codecLabel(): String? = codecs?.takeIf { it.isNotBlank() }
        ?: sampleMimeType?.takeIf { it.isNotBlank() }

    fun setHostVisible(visible: Boolean) = runOnPlayerThread { hostVisible = visible }

    /** Newly loaded media starts by itself only on screen, or while background audio is carrying on. */
    private fun autoPlayAllowed() = hostVisible || backgrounded

    /**
     * While only audio can be heard, stop decoding picture and subtitles, which also lets the
     * audio move to the low-power path, and hold a wake lock so playback does not stall.
     */
    fun setBackgrounded(value: Boolean) = runOnPlayerThread {
        if (backgrounded == value) return@runOnPlayerThread
        backgrounded = value
        val hidden = listOf(C.TRACK_TYPE_VIDEO, C.TRACK_TYPE_TEXT, C.TRACK_TYPE_IMAGE)
        val parameters = exoPlayer.trackSelectionParameters
        if (value) disabledTrackTypesInForeground = parameters.disabledTrackTypes
        val builder = parameters.buildUpon()
        hidden.forEach { builder.setTrackTypeDisabled(it, value || it in disabledTrackTypesInForeground) }
        val current = state.value
        val offload = value && canOffloadAudio(
            requestedSpeed, current.audioDelayMs, current.audioBoostDb, current.eqBandLevelsMb,
        )
        builder.setAudioOffloadPreferences(
            TrackSelectionParameters.AudioOffloadPreferences.Builder()
                .setAudioOffloadMode(
                    if (offload) {
                        TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_ENABLED
                    } else {
                        TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_DISABLED
                    },
                )
                .build(),
        )
        exoPlayer.trackSelectionParameters = builder.build()
        applyWakeMode(current.currentItem)
    }

    private fun applyWakeMode(item: VideoItem?) {
        val streaming = item?.let { it.sourceType != MediaSourceType.LOCAL } == true
        exoPlayer.setWakeMode(
            when {
                !backgrounded -> C.WAKE_MODE_NONE
                streaming -> C.WAKE_MODE_NETWORK
                else -> C.WAKE_MODE_LOCAL
            },
        )
    }

    private fun updateTracks(tracks: Tracks) {
        val audio = mutableListOf<TrackOption>()
        val subtitles = mutableListOf<TrackOption>()
        var matchedPendingSubtitle: TrackOption? = null
        val pendingSubId = pendingExternalSubtitleId
        val previousVideoFormat = videoFormat
        val previousVideoTrack = activeVideoTrack
        var nextVideoFormat = HdrFormat.SDR
        var nextVideoTrack: ActiveVideoTrackIdentity? = null
        val mediaItemIndex = exoPlayer.currentMediaItemIndex
        val mediaId = exoPlayer.currentMediaItem?.mediaId
        tracks.groups.forEachIndexed { groupIndex, group ->
            for (index in 0 until group.length) {
                val format = group.getTrackFormat(index)
                val selected = group.isTrackSelected(index)
                if (group.type == C.TRACK_TYPE_VIDEO && selected) {
                    nextVideoFormat = format.hdrFormat()
                    nextVideoTrack = ActiveVideoTrackIdentity(
                        mediaItemIndex = mediaItemIndex,
                        mediaId = mediaId,
                        groupIndex = groupIndex,
                        trackIndex = index,
                        format = format,
                    )
                }
                val options = when (group.type) {
                    C.TRACK_TYPE_AUDIO -> audio
                    C.TRACK_TYPE_TEXT -> subtitles
                    else -> continue
                }
                if (!group.isTrackSupported(index)) continue
                val option = TrackOption(
                    groupIndex, index,
                    format.label ?: format.language ?: "Track ${options.size + 1}",
                    format.language, selected,
                    isBitmapSubtitle = group.type == C.TRACK_TYPE_TEXT &&
                        (format.sampleMimeType == MimeTypes.APPLICATION_PGS ||
                            format.codecs?.split(',')?.any { it.trim() == MimeTypes.APPLICATION_PGS } == true),
                )
                options += option
                if (group.type == C.TRACK_TYPE_TEXT && pendingSubId != null && format.id == pendingSubId) {
                    matchedPendingSubtitle = option
                }
            }
        }
        // No picture is selected in the background; that must not read as "this video is SDR".
        if (backgrounded) {
            state.update { it.copy(audioTracks = audio) }
            return
        }
        if (matchedPendingSubtitle != null) {
            pendingExternalSubtitleId = null
            selectTrack(C.TRACK_TYPE_TEXT, matchedPendingSubtitle)
        }
        videoFormat = nextVideoFormat
        activeVideoTrack = nextVideoTrack
        if (shouldResetDecodedHdrOutput(previousVideoTrack, nextVideoTrack, previousVideoFormat, nextVideoFormat)) {
            decodedHdrOutput.set(null)
        }
        state.update { it.copy(audioTracks = audio, subtitleTracks = subtitles) }
        refreshHdrUiState()
    }

    private fun resolveEffectiveHdrUiState(): HdrUiState {
        val resolved = resolver.resolve(
            device = device,
            trackFormat = videoFormat,
            requested = preference,
            apiLevel = Build.VERSION.SDK_INT,
            decodedOutputFormat = decodedHdrOutput.get(),
        )
        return effectState.applyToHdrUiState(
            resolved = resolved,
            videoFormat = videoFormat,
            remasterStrength = hdrRemasterAmount.get(),
        )
    }

    private fun refreshHdrUiState() {
        val hdrUiState = resolveEffectiveHdrUiState()
        state.update { it.copy(hdrUiState = hdrUiState) }
    }

    private fun Format.hdrFormat() = when {
        sampleMimeType == MimeTypes.VIDEO_DOLBY_VISION -> HdrFormat.DOLBY_VISION
        colorInfo?.colorTransfer == C.COLOR_TRANSFER_ST2084 -> HdrFormat.HDR10
        colorInfo?.colorTransfer == C.COLOR_TRANSFER_HLG -> HdrFormat.HLG
        else -> HdrFormat.SDR
    }

    override fun loadQueue(items: List<VideoItem>, startIndex: Int, startPositionMs: Long) = runOnPlayerThread {
        if (scrubbing) finishScrubbing()
        dropPendingTapSeek()
        queue = items.toList()
        pendingExternalSubtitleId = null
        resetSubtitleTrackSelection()
        state.update { it.copy(externalSubtitleUri = null, subtitleTracks = emptyList()) }
        activeVideoTrack = null
        decodedHdrOutput.set(null)
        // A before/after view belongs to the video it was opened on. Newly opened videos start without it.
        comparisonRenderState.updateAndGet { it.copy(mode = ComparisonMode.OFF) }
        chaptersByStartMs.clear()
        state.update {
            it.copy(
                comparisonMode = ComparisonMode.OFF,
                abLoopStartMs = null,
                abLoopEndMs = null,
                chapters = emptyList(),
            )
        }
        if (aiInferenceSlow && !standInActive) {
            aiErrorMessage = null
            aiInferenceSlow = false
        }
        lastErrorWasVideoEffect = false
        effectState.clearFailedPlan()
        state.update { it.copy(errorMessage = null) }
        if (queue.isEmpty()) {
            if (effectState.resetFirstFrameConfirmation()) {
                updateEnhancementState(videoFormat != HdrFormat.SDR)
            }
            exoPlayer.stop()
            exoPlayer.clearMediaItems()
            updateVideoEffects()
            syncState()
            return@runOnPlayerThread
        }
        val mediaItems = queue.map(::toMediaItem)
        val startItem = queue[startIndex.coerceIn(queue.indices)]
        useFallbackOf(startItem.id)
        engineLogger.info(
            "Source",
            "Load '${startItem.title}' (${startItem.sourceType.name}) · mode=${decoderMode.label}, ffVid=$ffmpegVideoEnabled, ffAud=$ffmpegAudioEnabled, ffDemux=$ffmpegReaderEnabled",
        )
        exoPlayer.setMediaItems(mediaItems, startIndex.coerceIn(queue.indices), startPositionMs.coerceAtLeast(0))
        updateVideoEffects()
        reapplyRequestedSpeed()
        publishPosition(startPositionMs)
        exoPlayer.prepare()
        exoPlayer.playWhenReady = autoPlayAllowed()
        syncState()
    }

    private fun toMediaItem(item: VideoItem): MediaItem = MediaItem.Builder()
        .setMediaId(item.id)
        .setUri(item.uri)
        .setMediaMetadata(buildMediaMetadata(item))
        // Links ending in .m3u8 are named as HLS so Media3 uses its HLS source.
        .setMimeType(MimeTypes.APPLICATION_M3U8.takeIf { isHlsLink(item.uri) })
        .setSubtitleConfigurations(listOfNotNull(item.subtitleUri?.let { subtitleConfiguration(it) }))
        .build()

    /**
     * Swaps the entries around the playing one, so adding to or removing from the queue does not
     * reload it. Returns false when that is impossible and the queue has to be loaded from scratch.
     */
    override fun updateQueue(items: List<VideoItem>): Boolean {
        if (android.os.Looper.myLooper() != exoPlayer.applicationLooper) return false
        val playingId = exoPlayer.currentMediaItem?.mediaId ?: return false
        val oldIndex = exoPlayer.currentMediaItemIndex
        val newIndex = if (items.getOrNull(oldIndex)?.id == playingId) {
            oldIndex
        } else {
            items.indexOfFirst { it.id == playingId }
        }
        if (newIndex < 0) return false
        queue = items.toList()
        exoPlayer.removeMediaItems(oldIndex + 1, exoPlayer.mediaItemCount)
        exoPlayer.removeMediaItems(0, oldIndex)
        exoPlayer.addMediaItems(0, queue.subList(0, newIndex).map(::toMediaItem))
        exoPlayer.addMediaItems(queue.subList(newIndex + 1, queue.size).map(::toMediaItem))
        syncState()
        return true
    }

    /** The queue entry being played. Looked up by id too, as the indexes move while the queue is edited. */
    private fun currentQueueItem(): VideoItem? {
        val playingId = exoPlayer.currentMediaItem?.mediaId
        val atIndex = queue.getOrNull(exoPlayer.currentMediaItemIndex)
        return atIndex?.takeIf { it.id == playingId } ?: queue.firstOrNull { it.id == playingId } ?: atIndex
    }

    override fun playPause() = runOnPlayerThread {
        when {
            exoPlayer.playerError != null -> retryCurrent()
            exoPlayer.playbackState == Player.STATE_ENDED -> selectQueueIndex(exoPlayer.currentMediaItemIndex)
            exoPlayer.playWhenReady -> exoPlayer.pause()
            else -> exoPlayer.play()
        }
    }

    override fun pause() = runOnPlayerThread { exoPlayer.pause() }

    override fun stopPlayback() = runOnPlayerThread {
        handler.removeCallbacks(progress)
        handler.removeCallbacks(scrubSeek)
        handler.removeCallbacks(dispatchTapSeek)
        handler.removeCallbacks(clearTapSeekTarget)
        handler.removeCallbacks(clearFastPassthrough)
        fastPassthroughActive.set(false)
        pendingTapSeekTargetMs = null
        pendingTapSeekExpiresAtMs = 0L
        pendingExternalSubtitleId = null
        if (scrubbing) {
            scrubbing = false
            exoPlayer.setScrubbingModeEnabled(false)
        }
        exoPlayer.setSeekParameters(SeekParameters.DEFAULT)
        exoPlayer.pause()
        exoPlayer.stop()
        exoPlayer.clearMediaItems()
        queue = emptyList()
        activeVideoTrack = null
        decodedHdrOutput.set(null)
        chaptersByStartMs.clear()
        lastErrorWasVideoEffect = false
        requestedSpeed = 1.0f
        exoPlayer.setPlaybackSpeed(1.0f)
        comparisonRenderState.updateAndGet { it.copy(mode = ComparisonMode.OFF) }
        effectState.resetFirstFrameConfirmation()
        videoFormat = HdrFormat.SDR
        _positionMsFlow.value = 0L
        state.update {
            it.copy(
                currentItem = null,
                currentQueueIndex = -1,
                isPlaying = false,
                isBuffering = false,
                isScrubbing = false,
                positionMs = 0L,
                durationMs = 0L,
                speed = 1.0f,
                comparisonMode = ComparisonMode.OFF,
                errorMessage = null,
                abLoopStartMs = null,
                abLoopEndMs = null,
                chapters = emptyList(),
                audioTracks = emptyList(),
                subtitleTracks = emptyList(),
                externalSubtitleUri = null,
                activeDecoderLabel = PlaybackState().activeDecoderLabel,
                activeAiModelId = null,
                isNextPrefetched = false,
            )
        }
        updateVideoEffects()
        updateEnhancementState(hdrBlocked = false)
    }

    override fun seekTo(positionMs: Long) = runOnPlayerThread {
        handler.removeCallbacks(scrubSeek)
        if (scrubbing) finishScrubbing()
        handler.removeCallbacks(dispatchTapSeek)
        handler.removeCallbacks(clearTapSeekTarget)
        triggerFastSeekPassthrough()
        val clamped = clampPosition(positionMs)
        pendingTapSeekTargetMs = null
        pendingTapSeekExpiresAtMs = 0L
        exoPlayer.setSeekParameters(SeekParameters.EXACT)
        seekToPlayerPosition(clamped)
        publishPosition(clamped)
        handler.postDelayed(clearTapSeekTarget, TAP_SEEK_ACCUMULATION_WINDOW_MS)
        syncState()
    }

    override fun seekBy(deltaMs: Long) = runOnPlayerThread {
        handler.removeCallbacks(scrubSeek)
        if (scrubbing) finishScrubbing()
        triggerFastSeekPassthrough()
        val now = android.os.SystemClock.elapsedRealtime()
        val activePending = pendingTapSeekTargetMs?.takeIf { now < pendingTapSeekExpiresAtMs }
        val duration = exoPlayer.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: 0L
        val target = computeAccumulatedSeekTarget(
            currentPositionMs = exoPlayer.currentPosition.coerceAtLeast(0L),
            pendingTargetMs = activePending,
            deltaMs = deltaMs,
            durationMs = duration,
        )
        pendingTapSeekTargetMs = target
        pendingTapSeekExpiresAtMs = now + TAP_SEEK_ACCUMULATION_WINDOW_MS
        exoPlayer.setSeekParameters(SeekParameters.CLOSEST_SYNC)
        _positionMsFlow.value = target
        state.update { it.copy(positionMs = target) }
        handler.removeCallbacks(clearTapSeekTarget)
        handler.postDelayed(clearTapSeekTarget, TAP_SEEK_ACCUMULATION_WINDOW_MS)

        val elapsed = now - lastTapSeekDispatchMs
        handler.removeCallbacks(dispatchTapSeek)
        if (activePending == null || elapsed >= TAP_SEEK_COALESCE_MS) {
            dispatchTapSeek.run()
        } else {
            handler.postDelayed(dispatchTapSeek, TAP_SEEK_COALESCE_MS - elapsed)
        }
    }

    override fun beginScrub() = runOnPlayerThread {
        handler.removeCallbacks(scrubSeek)
        handler.removeCallbacks(dispatchTapSeek)
        handler.removeCallbacks(clearTapSeekTarget)
        pendingTapSeekTargetMs = null
        pendingTapSeekExpiresAtMs = 0L
        scrubOriginMs = exoPlayer.currentPosition.coerceAtLeast(0L)
        pendingScrubPositionMs = scrubOriginMs
        lastScrubSeekMs = android.os.SystemClock.elapsedRealtime()
        scrubbing = true
        fastPassthroughActive.set(true)
        handler.removeCallbacks(clearFastPassthrough)
        exoPlayer.setSeekParameters(SeekParameters.CLOSEST_SYNC)
        exoPlayer.setScrubbingModeEnabled(true)
        state.update { it.copy(isScrubbing = true) }
        publishPosition(scrubOriginMs)
    }

    override fun updateScrub(positionMs: Long) = runOnPlayerThread {
        if (!scrubbing) beginScrub()
        fastPassthroughActive.set(true)
        handler.removeCallbacks(clearFastPassthrough)
        pendingScrubPositionMs = clampPosition(positionMs)
        publishPosition(pendingScrubPositionMs)
        val elapsed = android.os.SystemClock.elapsedRealtime() - lastScrubSeekMs
        if (elapsed >= SCRUB_SEEK_INTERVAL_MS) {
            handler.removeCallbacks(scrubSeek)
            scrubSeek.run()
        } else {
            handler.removeCallbacks(scrubSeek)
            handler.postDelayed(scrubSeek, SCRUB_SEEK_INTERVAL_MS - elapsed)
        }
    }

    override fun endScrub(positionMs: Long) = runOnPlayerThread {
        if (!scrubbing) {
            seekTo(positionMs)
            return@runOnPlayerThread
        }
        handler.removeCallbacks(scrubSeek)
        pendingScrubPositionMs = clampPosition(positionMs)
        // Disable scrub mode before the final seek so ExoPlayer lands cleanly and resumes immediately.
        scrubbing = false
        exoPlayer.setScrubbingModeEnabled(false)
        exoPlayer.setSeekParameters(SeekParameters.EXACT)
        seekToPlayerPosition(pendingScrubPositionMs)
        state.update { it.copy(isScrubbing = false) }
        publishPosition(pendingScrubPositionMs)
        handler.removeCallbacks(clearTapSeekTarget)
        handler.postDelayed(clearTapSeekTarget, TAP_SEEK_ACCUMULATION_WINDOW_MS)
        handler.removeCallbacks(clearFastPassthrough)
        handler.postDelayed(clearFastPassthrough, SEEK_PASSTHROUGH_SETTLE_MS)
        syncState()
    }

    override fun cancelScrub() = runOnPlayerThread {
        if (!scrubbing) return@runOnPlayerThread
        handler.removeCallbacks(scrubSeek)
        scrubbing = false
        exoPlayer.setScrubbingModeEnabled(false)
        exoPlayer.setSeekParameters(SeekParameters.DEFAULT)
        seekToPlayerPosition(scrubOriginMs)
        state.update { it.copy(isScrubbing = false) }
        publishPosition(scrubOriginMs)
        handler.removeCallbacks(clearFastPassthrough)
        handler.postDelayed(clearFastPassthrough, SEEK_PASSTHROUGH_SETTLE_MS)
        syncState()
    }

    private fun clampPosition(positionMs: Long): Long =
        clampSeekPosition(positionMs, exoPlayer.duration)

    private fun seekToPlayerPosition(positionMs: Long) = exoPlayer.seekTo(clampPosition(positionMs))

    /** A coalesced tap seek targets one video; it must not land on whichever plays next. */
    private fun dropPendingTapSeek() {
        handler.removeCallbacks(dispatchTapSeek)
        handler.removeCallbacks(clearTapSeekTarget)
        pendingTapSeekTargetMs = null
        pendingTapSeekExpiresAtMs = 0L
    }

    private fun finishScrubbing() {
        handler.removeCallbacks(scrubSeek)
        handler.removeCallbacks(clearFastPassthrough)
        handler.postDelayed(clearFastPassthrough, SEEK_PASSTHROUGH_SETTLE_MS)
        scrubbing = false
        exoPlayer.setScrubbingModeEnabled(false)
        exoPlayer.setSeekParameters(SeekParameters.DEFAULT)
        state.update { it.copy(isScrubbing = false) }
        publishPosition()
    }

    override fun next() = runOnPlayerThread { selectQueueIndex(neighbourIndex(1)) }
    override fun previous() = runOnPlayerThread { selectQueueIndex(neighbourIndex(-1)) }

    /** With "repeat all" on, the ends of the queue join up. */
    private fun neighbourIndex(step: Int): Int {
        val target = exoPlayer.currentMediaItemIndex + step
        return if (exoPlayer.repeatMode == Player.REPEAT_MODE_ALL && queue.size > 1) {
            Math.floorMod(target, queue.size)
        } else {
            target
        }
    }

    override fun selectQueueIndex(index: Int) = runOnPlayerThread {
        if (index !in queue.indices) return@runOnPlayerThread
        dropPendingTapSeek()
        if (useFallbackOf(queue[index].id)) reloadQueue(index, 0L)
        lastErrorWasVideoEffect = false
        state.update { it.copy(errorMessage = null) }
        exoPlayer.seekToDefaultPosition(index)
        publishPosition()
        reapplyRequestedSpeed()
        if (exoPlayer.playbackState == Player.STATE_IDLE) exoPlayer.prepare()
        exoPlayer.play()
    }

    override fun retryCurrent() = runOnPlayerThread {
        if (queue.isEmpty()) return@runOnPlayerThread
        // A failed effect chain stays attached, so retrying has to build it again.
        val rebuildEffects = lastErrorWasVideoEffect
        lastErrorWasVideoEffect = false
        effectState.clearFailedPlan()
        state.update { it.copy(errorMessage = null) }
        updateVideoEffects(forceRebuild = rebuildEffects)
        reapplyRequestedSpeed()
        exoPlayer.prepare()
        exoPlayer.play()
    }

    override fun setSpeed(speed: Float) = runOnPlayerThread {
        requestedSpeed = clampPlaybackSpeed(speed)
        reapplyRequestedSpeed()
        state.update { it.copy(speed = requestedSpeed) }
        updateEnhancementState(videoFormat != HdrFormat.SDR)
    }

    override fun setPauseAtEndOfItem(enabled: Boolean) = runOnPlayerThread {
        exoPlayer.pauseAtEndOfMediaItems = enabled
    }

    override fun setRepeatMode(mode: RepeatMode) = runOnPlayerThread {
        exoPlayer.repeatMode = repeatModeToPlayerMode(mode)
        state.update { it.copy(repeatMode = mode) }
    }

    override fun setAudioBoostDb(db: Int) = runOnPlayerThread {
        val clamped = clampAudioBoostDb(db)
        state.update { it.copy(audioBoostDb = clamped) }
        updateAudioEffectsState(audioEffects.setAudioBoostDb(clamped))
    }

    override fun setDecoderMode(mode: DecoderMode) = runOnPlayerThread {
        if (decoderMode == mode) return@runOnPlayerThread
        decoderMode = mode
        engineLogger.info("Config", "Decoder mode -> ${mode.label}")
        reapplyDecoderConfiguration()
    }

    override fun setDecoderOptions(
        ffmpegVideoEnabled: Boolean,
        ffmpegAudioEnabled: Boolean,
        ffmpegReaderEnabled: Boolean,
    ) = runOnPlayerThread {
        val changed = this.ffmpegVideoEnabled != ffmpegVideoEnabled ||
            this.ffmpegAudioEnabled != ffmpegAudioEnabled ||
            this.ffmpegReaderEnabled != ffmpegReaderEnabled
        if (!changed) return@runOnPlayerThread
        this.ffmpegVideoEnabled = ffmpegVideoEnabled
        this.ffmpegAudioEnabled = ffmpegAudioEnabled
        this.ffmpegReaderEnabled = ffmpegReaderEnabled
        fallbacks.clear()
        itemFallback = PlaybackFallback()
        engineLogger.info(
            "Config",
            "FFmpeg engines -> video=$ffmpegVideoEnabled, audio=$ffmpegAudioEnabled, reader=$ffmpegReaderEnabled",
        )
        reapplyDecoderConfiguration()
    }

    private fun reapplyDecoderConfiguration() {
        lastErrorWasVideoEffect = false
        // The player is prepared again below, so the previous decoder's error no longer applies.
        state.update { it.copy(decoderMode = decoderMode, errorMessage = null) }
        if (queue.isEmpty()) return
        val index = exoPlayer.currentMediaItemIndex.takeIf { it in queue.indices } ?: return
        val position = exoPlayer.currentPosition.coerceAtLeast(0L)
        val shouldPlay = exoPlayer.playWhenReady
        exoPlayer.stop()
        exoPlayer.seekTo(index, position)
        publishPosition(position)
        reapplyRequestedSpeed()
        exoPlayer.prepare()
        exoPlayer.playWhenReady = shouldPlay
    }

    override fun setEqPreset(preset: EqPreset, bandLevelsMb: List<Int>) = runOnPlayerThread {
        val levels = bandLevelsMb.take(5).let { it + List(5 - it.size) { 0 } }
        updateAudioEffectsState(audioEffects.setEqPreset(preset, levels))
        state.update { it.copy(eqPreset = preset, eqBandLevelsMb = levels) }
    }

    override fun setAudioDelayMs(delayMs: Int) = runOnPlayerThread {
        val clamped = AudioEffectsController.clampDelayMs(delayMs)
        val changed = audioDelayMs.getAndSet(clamped) != clamped
        state.update { it.copy(audioDelayMs = clamped) }
        // The delay is put in where audio restarts, so restart it where playback already is.
        if (changed) repositionInPlace()
    }

    override fun setSubtitleDelayMs(delayMs: Int) = runOnPlayerThread {
        val clamped = AudioEffectsController.clampDelayMs(delayMs)
        val changed = subtitleDelayMs.getAndSet(clamped) != clamped
        state.update { it.copy(subtitleDelayMs = clamped) }
        if (changed) {
            val index = exoPlayer.currentMediaItemIndex
            if (index in queue.indices && exoPlayer.currentMediaItem != null) {
                val hasMediaItemSubtitles =
                    !exoPlayer.currentMediaItem?.localConfiguration?.subtitleConfigurations.isNullOrEmpty()
                if (shouldRestartPlaybackForSubtitleDelay(state.value.externalSubtitleUri, hasMediaItemSubtitles)) {
                    // Standalone sidecar files are parsed once during prepare in Media3.
                    restartCurrentPlayback()
                } else {
                    // Repositioning refreshes cues already parsed ahead using the previous offset.
                    repositionInPlace()
                }
            }
        }
    }

    // A seek to exactly where the player already is does nothing, so this steps back a millisecond.
    private fun repositionInPlace() {
        val index = exoPlayer.currentMediaItemIndex
        if (index !in queue.indices || exoPlayer.currentMediaItem == null) return
        val position = exoPlayer.currentPosition.coerceAtLeast(0L)
        exoPlayer.seekTo(index, if (position > 0L) position - 1L else 1L)
    }

    override fun setAbLoop(startMs: Long?, endMs: Long?) = runOnPlayerThread {
        val start = startMs?.coerceAtLeast(0L)
        val end = endMs?.takeIf { it >= 0L && (start == null || it > start) }
        state.update { it.copy(abLoopStartMs = start, abLoopEndMs = end) }
    }

    override fun loadExternalSubtitle(uri: String, mimeType: String?) = runOnPlayerThread {
        val index = exoPlayer.currentMediaItemIndex
        val current = exoPlayer.currentMediaItem ?: return@runOnPlayerThread
        if (scrubbing) finishScrubbing()
        dropPendingTapSeek()
        val position = exoPlayer.currentPosition.coerceAtLeast(0L)
        val shouldPlay = exoPlayer.playWhenReady
        resetSubtitleTrackSelection()
        pendingExternalSubtitleId = uri
        val subtitle = subtitleConfiguration(uri, mimeType, id = uri)
        val existing = current.localConfiguration?.subtitleConfigurations.orEmpty()
            .filterNot { it.uri == subtitle.uri }
            // Only the newly chosen file stays "default", otherwise the earlier one remains selected.
            .map { it.buildUpon().setSelectionFlags(0).build() }
        val replacement = current.buildUpon()
            .setSubtitleConfigurations(existing + subtitle)
            .build()
        // replaceMediaItem updates a playing progressive source in place and drops new subtitles,
        // so the queue is set again to build a source that includes them.
        val items = List(exoPlayer.mediaItemCount) { if (it == index) replacement else exoPlayer.getMediaItemAt(it) }
        exoPlayer.setMediaItems(items, index, position)
        publishPosition(position)
        reapplyRequestedSpeed()
        exoPlayer.prepare()
        exoPlayer.playWhenReady = shouldPlay
        state.update { it.copy(externalSubtitleUri = uri) }
    }

    private fun subtitleConfiguration(uri: String, mimeType: String? = null, id: String? = null) =
        MediaItem.SubtitleConfiguration.Builder(Uri.parse(uri))
            .setMimeType(mimeType?.takeIf { it.isNotBlank() } ?: inferSubtitleMimeType(uri))
            .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
            .apply { if (id != null) setId(id) }
            .build()

    override fun setResizeMode(mode: ResizeMode) {
        state.update { it.copy(resizeMode = mode) }
    }

    override fun selectAudioTrack(option: TrackOption) = runOnPlayerThread { selectTrack(C.TRACK_TYPE_AUDIO, option) }
    override fun selectSubtitleTrack(option: TrackOption?) = runOnPlayerThread {
        pendingExternalSubtitleId = null
        selectTrack(C.TRACK_TYPE_TEXT, option)
    }

    private fun resetSubtitleTrackSelection() {
        if (backgrounded) {
            disabledTrackTypesInForeground = disabledTrackTypesInForeground - C.TRACK_TYPE_TEXT
            exoPlayer.trackSelectionParameters = resetSubtitleSelectionWhileBackgrounded(exoPlayer.trackSelectionParameters)
            return
        }
        exoPlayer.trackSelectionParameters = resetSubtitleTrackSelection(exoPlayer.trackSelectionParameters)
    }

    private fun selectTrack(type: Int, option: TrackOption?) {
        val builder = exoPlayer.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(type)
            .setTrackTypeDisabled(type, option == null)
        if (option != null) {
            val group = exoPlayer.currentTracks.groups.getOrNull(option.groupIndex) ?: return
            if (group.type != type || option.trackIndex !in 0 until group.length) return
            builder.setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, option.trackIndex))
        }
        exoPlayer.trackSelectionParameters = builder.build()
    }

    override fun setHdrPreference(preference: HdrModePreference) = runOnPlayerThread {
        val effective = resolver.normalizePreference(preference)
        if (this.preference == effective) {
            refreshHdrUiState()
            return@runOnPlayerThread
        }
        this.preference = effective
        decodedHdrOutput.set(null)
        if (videoFormat == HdrFormat.SDR) {
            renderersFactory.hlgOutputRenderer?.let { renderer ->
                exoPlayer.createMessage(renderer)
                    .setType(HlgOutputMediaCodecVideoRenderer.MESSAGE_RECONFIGURE_COLOR_TRANSFER)
                    .send()
            }
        }
        effectState.clearFailedPlan()
        // SDR tracks switch the HDR-remaster GPU effect on/off immediately.
        // HDR tracks are never modified by this preference (VideoEffectPolicy blocks them).
        updateVideoEffects()
    }

    override fun setHdrRemasterStrength(percent: Int) = runOnPlayerThread {
        hdrRemasterAmount.set(percent.coerceIn(0, 100) / 100f)
        updateVideoEffects()
    }

    override fun setAiEnhancement(model: AiModelSpec?, shaderSource: String?, strengthPercent: Int) = runOnPlayerThread {
        applyAiEnhancement(model, shaderSource, emptyList(), strengthPercent)
    }

    override fun setAiEnhancementNative(model: AiModelSpec?, modelFiles: List<String>, strengthPercent: Int) = runOnPlayerThread {
        applyAiEnhancement(model, null, modelFiles, strengthPercent)
    }

    override fun setAiLiveStandIn(model: AiModelSpec?, shaderSource: String?) = runOnPlayerThread {
        if (liveStandIn?.first?.id == model?.id) return@runOnPlayerThread
        liveStandIn = if (model != null && !shaderSource.isNullOrBlank()) {
            runCatching { model to MpvShaderParser.parse(shaderSource) }.getOrNull()
        } else {
            null
        }
        if (standInActive) {
            standInActive = liveStandIn != null
            updateVideoEffects()
        }
    }

    private fun applyAiEnhancement(
        model: AiModelSpec?,
        shaderSource: String?,
        modelFiles: List<String>,
        strengthPercent: Int,
    ) {
        if (model?.id != requestedAiModel?.id && standInActive) {
            standInActive = false
            aiErrorMessage = null
            aiInferenceSlow = false
        }
        val keepSlowPauseVisible = shouldRetainAiSlowPause(
            slowPauseIsActive = aiInferenceSlow,
            model = model,
            requestedModelId = requestedAiModel?.id,
            modelFiles = modelFiles,
            requestedModelFiles = requestedNativeModelFiles,
        )
        val strength = strengthPercent.coerceIn(0, 100) / 100f
        // Effects read the strength on every drawn frame, so a moving video needs no rebuild.
        // Only a still frame must be rebuilt to redraw with the new value.
        val redrawStill = aiStrength.getAndSet(strength) != strength && !exoPlayer.isPlaying
        if (!keepSlowPauseVisible) {
            aiErrorMessage = null
            aiInferenceSlow = false
        }
        if (model == null) {
            requestedAiModel = null
            parsedAiShader = null
            requestedNativeModelFiles = emptyList()
            effectState.clearFailedPlan()
            updateVideoEffects()
            return
        }
        if (model.runtime == AiModelRuntime.NCNN) {
            if (modelFiles.size != 2 || modelFiles.any { it.isBlank() }) {
                requestedAiModel = null
                parsedAiShader = null
                requestedNativeModelFiles = emptyList()
                aiErrorMessage = "Verified NCNN model files for ${model.shortName} are missing."
                effectState.clearFailedPlan()
                updateVideoEffects()
                return
            }
            if (requestedAiModel?.id == model.id && requestedNativeModelFiles == modelFiles) {
                updateVideoEffects(forceRebuild = redrawStill)
                return
            }
            requestedAiModel = model
            parsedAiShader = null
            requestedNativeModelFiles = modelFiles
            effectState.clearFailedPlan()
            updateVideoEffects()
            return
        }
        if (shaderSource.isNullOrBlank()) {
            requestedAiModel = null
            parsedAiShader = null
            requestedNativeModelFiles = emptyList()
            aiErrorMessage = "Installed shader file for ${model.shortName} could not be read."
            effectState.clearFailedPlan()
            updateVideoEffects()
            return
        }
        if (requestedAiModel?.id == model.id && parsedAiShader != null) {
            updateVideoEffects(forceRebuild = redrawStill)
            return
        }

        val parsed = runCatching { MpvShaderParser.parse(shaderSource) }.getOrElse { err ->
            requestedAiModel = null
            parsedAiShader = null
            requestedNativeModelFiles = emptyList()
            aiErrorMessage = "Shader parse error: ${err.message ?: err.javaClass.simpleName}"
            effectState.clearFailedPlan()
            updateVideoEffects()
            return
        }
        requestedAiModel = model
        parsedAiShader = parsed
        requestedNativeModelFiles = emptyList()
        effectState.clearFailedPlan()
        updateVideoEffects()
    }

    override fun setVideoEnhancements(
        vividEnabled: Boolean,
        sharpenEnabled: Boolean,
        sharpnessPercent: Int,
        upscaleEnabled: Boolean,
    ) = runOnPlayerThread {
        val topologyChanged = this.vividEnabled != vividEnabled ||
            this.sharpenEnabled != sharpenEnabled ||
            this.upscaleEnabled != upscaleEnabled
        this.vividEnabled = vividEnabled
        this.sharpenEnabled = sharpenEnabled
        this.sharpnessPercent = sharpnessPercent.coerceIn(0, 100)
        this.upscaleEnabled = upscaleEnabled
        vividAmount.set(if (vividEnabled) VIVID_AMOUNT else 0f)
        sharpnessAmount.set(if (sharpenEnabled) this.sharpnessPercent / 100f else 0f)
        if (topologyChanged) {
            effectState.clearFailedPlan()
        }
        updateVideoEffects()
    }

    override fun setComparisonDivider(position: Float) = runOnPlayerThread {
        val divider = position.coerceIn(0f, 1f)
        comparisonDivider.set(divider)
        comparisonRenderState.updateAndGet { it.copy(dividerX = divider) }
        state.update { it.copy(comparisonDivider = divider) }
        if (!videoEffectsPipelineInitialized && comparisonRenderState.get().mode != ComparisonMode.OFF) {
            updateVideoEffects()
        }
    }

    override fun setComparisonMode(mode: ComparisonMode) = runOnPlayerThread {
        val wasOff = comparisonRenderState.get().mode == ComparisonMode.OFF
        comparisonRenderState.updateAndGet { it.copy(mode = mode) }
        state.update { it.copy(comparisonMode = mode) }
        if (wasOff != (mode == ComparisonMode.OFF) || (!videoEffectsPipelineInitialized && mode != ComparisonMode.OFF)) {
            updateVideoEffects()
        }
    }

    override fun setComparisonDividerY(position: Float) = runOnPlayerThread {
        val divider = position.coerceIn(0f, 1f)
        comparisonRenderState.updateAndGet { it.copy(dividerY = divider) }
        state.update { it.copy(comparisonDividerY = divider) }
    }

    override fun setComparisonScrollVertical(vertical: Boolean) = runOnPlayerThread {
        comparisonRenderState.updateAndGet { it.copy(scrollVertical = vertical) }
    }

    private fun handleEffectFirstFrameDrawn(generation: Long) {
        if (effectState.onFirstFrameDrawn(generation, videoFormat)) {
            if (effectState.appliedPlan.aiModelId != null && !standInActive) {
                aiErrorMessage = null
                aiInferenceSlow = false
            }
            updateEnhancementState(videoFormat != HdrFormat.SDR)
        }
    }

    private fun handleAiEffectRuntimeError(generation: Long, message: String) {
        effectState.onAiRuntimeError(generation) ?: return
        if (standInActive) {
            // The substitute failed, not the model the user chose. Drop only the substitute.
            liveStandIn = null
            standInActive = false
            aiErrorMessage = null
            aiInferenceSlow = false
            updateVideoEffects(forceRecover = true)
            return
        }
        requestedAiModel = null
        parsedAiShader = null
        requestedNativeModelFiles = emptyList()
        aiErrorMessage = message
        aiInferenceSlow = false
        updateVideoEffects(forceRecover = true)
    }

    private fun handleAiInferenceTooSlow(generation: Long) {
        if (!effectState.isCurrentGeneration(generation) || requestedAiModel?.runtime != AiModelRuntime.NCNN) return
        effectState.resetFirstFrameConfirmation()
        val name = requestedAiModel?.shortName ?: "NCNN model"
        val standIn = liveStandIn
        aiInferenceSlow = true
        if (standIn != null) {
            standInActive = true
            aiErrorMessage = "$name is too heavy to run live on this device, so ${standIn.first.shortName} is enhancing in its place. Pick another model to change this."
            updateVideoEffects()
        } else {
            aiErrorMessage = "$name is slower than playback on this device; AI paused and the decoded video remains visible. Download a GPU shader model to keep enhancement live."
            updateEnhancementState(videoFormat != HdrFormat.SDR)
        }
    }

    private fun handleShaderOverloaded(generation: Long) {
        val requested = requestedAiModel ?: return
        if (!effectState.isCurrentGeneration(generation) || standInActive) return
        if (requested.runtime != AiModelRuntime.GLSL_SHADER) return
        // Only a lighter model is worth switching to.
        val standIn = liveStandIn?.takeIf { it.first.id != requested.id } ?: return
        effectState.resetFirstFrameConfirmation()
        standInActive = true
        aiInferenceSlow = true
        aiErrorMessage = "${requested.shortName} cannot hold this video's frame rate on this device, so ${standIn.first.shortName} is enhancing in its place. Pick another model to change this."
        updateVideoEffects()
    }

    private fun handleEnhanceEffectRuntimeError(generation: Long, message: String) {
        val failedPlan = effectState.onEnhanceRuntimeError(generation) ?: return
        if (failedPlan.aiModelId != null) {
            aiErrorMessage = message
            aiInferenceSlow = false
        }
        updateVideoEffects(forceRecover = true)
        updateEnhancementState(videoFormat != HdrFormat.SDR)
    }

    private fun clearTransientVideoEffectError() {
        lastErrorWasVideoEffect = false
        state.update { it.copy(errorMessage = null) }
    }

    private fun updateVideoEffects(
        forceRecover: Boolean = false,
        forceRebuild: Boolean = false,
    ) {
        val hdrBlocked = videoFormat != HdrFormat.SDR
        if (softwareDecoding) {
            // Effects only reach Android's decoders, so whatever is installed stays unused.
            effectState.resetFirstFrameConfirmation()
            updateEnhancementState(hdrBlocked)
            return
        }
        val standIn = activeStandIn()
        val activeModel = standIn?.first ?: requestedAiModel?.takeIf {
            if (it.runtime == AiModelRuntime.NCNN) requestedNativeModelFiles.size == 2 else parsedAiShader != null
        }
        val resolvedPlan = VideoEffectPolicy.resolve(
            videoFormat = videoFormat,
            aiModelId = activeModel?.id,
            vividEnabled = vividEnabled,
            sharpenEnabled = sharpenEnabled,
            upscaleEnabled = upscaleEnabled,
            comparisonDivider = comparisonDivider.get(),
            hdrRemasterEnabled = videoFormat == HdrFormat.SDR && preference == HdrModePreference.HDR_REMASTER,
            comparisonActive = comparisonRenderState.get().mode != ComparisonMode.OFF,
        )
        val plan = if (effectState.isBlockedFailedPlan(resolvedPlan)) {
            if (!forceRecover) {
                updateEnhancementState(hdrBlocked)
                return
            }
            VideoEffectPlan()
        } else {
            resolvedPlan
        }
        if (!forceRecover && !forceRebuild && videoEffectsPipelineInitialized &&
            !VideoEffectPolicy.needsRebuild(effectState.appliedPlan, plan)
        ) {
            updateEnhancementState(hdrBlocked)
            return
        }

        val generation = effectState.beginRebuild(plan)
        if (!VideoEffectPolicy.needsGraph(videoEffectsPipelineInitialized, plan)) {
            updateEnhancementState(hdrBlocked)
            return
        }
        val effects = buildVideoEffectChain(
            plan = plan,
            aiModel = activeModel,
            parsedAiShader = standIn?.second ?: parsedAiShader,
            aiStrengthProvider = { aiStrength.get() },
            sharpnessProvider = { sharpnessAmount.get() },
            vividProvider = { vividAmount.get() },
            remasterProvider = { hdrRemasterAmount.get() },
            onAiRuntimeError = { message ->
                runOnPlayerThread { handleAiEffectRuntimeError(generation, message) }
            },
            onAiInferenceTooSlow = {
                runOnPlayerThread { handleAiInferenceTooSlow(generation) }
            },
            onEnhanceRuntimeError = { message ->
                runOnPlayerThread { handleEnhanceEffectRuntimeError(generation, message) }
            },
            onFinalEffectFirstFrameDrawn = {
                runOnPlayerThread { handleEffectFirstFrameDrawn(generation) }
            },
            nativeModelFiles = requestedNativeModelFiles,
            comparisonHolder = if (plan.attachComparison) rawFrameHolder else null,
            comparisonStateProvider = { comparisonRenderState.get() },
            casSharpnessProvider = { sharpnessAmount.get().coerceAtLeast(0.45f) },
            onShaderPassMs = { shaderPassMs.set(it) },
            bypassProvider = {
                fastPassthroughActive.get() ||
                    enhancementPausedForSpeed(requestedSpeed, activeModel?.runtime)
            },
            playbackSpeedProvider = { advancingSpeed },
            lateFramesProvider = { lateFrames },
            totalRamMbProvider = { totalRamMb },
            sourceFpsProvider = { judgedFps },
            onShaderOverloaded = {
                runOnPlayerThread { handleShaderOverloaded(generation) }
            },
        )
        val hadVideoEffectError = lastErrorWasVideoEffect || isVideoEffectPlaybackError(exoPlayer.playerError)
        if (applyVideoEffectsSafely(effects, forceRecover = forceRecover)) {
            if (forceRecover && hadVideoEffectError) {
                clearTransientVideoEffectError()
            }
        } else {
            effectState.onApplyFailed(generation, plan)
            requestedAiModel = null
            parsedAiShader = null
            requestedNativeModelFiles = emptyList()
            aiErrorMessage = "GPU video effects are unavailable on this device."
            aiInferenceSlow = false
        }
        updateEnhancementState(hdrBlocked)
    }

    private fun updateEnhancementState(hdrBlocked: Boolean) {
        val hdrUiState = resolveEffectiveHdrUiState()
        val model = requestedAiModel
        val standIn = activeStandIn()
        val runningId = standIn?.first?.id ?: model?.id
        val active = effectState.isAiActive(videoFormat, runningId)
        state.update {
            it.copy(
                hdrUiState = hdrUiState,
                activeAiModelId = runningId.takeIf { active },
                aiStandInName = standIn?.first?.shortName.takeIf { !hdrBlocked && !softwareDecoding },
                aiStatusBadge = when {
                    softwareDecoding -> "AI · OFF"
                    !hdrBlocked && (model != null || standIn != null) &&
                        enhancementPausedForSpeed(requestedSpeed, (standIn?.first ?: model)?.runtime) -> "AI · PAUSED FOR SPEED"
                    !hdrBlocked && standIn != null -> "AI · LIVE · ${standIn.first.shortName}"
                    !hdrBlocked && model?.runtime == AiModelRuntime.NCNN && aiInferenceSlow -> "AI SLOW"
                    !hdrBlocked && model != null && aiErrorMessage != null -> "AI ERROR"
                    !hdrBlocked && model == null && aiErrorMessage != null -> "AI ERROR"
                    hdrBlocked && model != null -> "AI · HDR VIDEO"
                    active -> "AI · ${model?.shortName} · ${(aiStrength.get() * 100).toInt()}%"
                    else -> "AI · OFF"
                },
                aiErrorMessage = aiErrorMessage,
                aiInferenceSlow = aiInferenceSlow,
                vividEnabled = vividEnabled,
                sharpenEnabled = sharpenEnabled,
                sharpnessPercent = sharpnessPercent,
                upscaleEnabled = upscaleEnabled,
                comparisonDivider = comparisonDivider.get(),
                enhancementsBlockedReason = when {
                    softwareDecoding ->
                        "This video is decoded in software, so Vivid, Sharpen, Upscale, AI, Remaster and comparison are off."
                    hdrBlocked ->
                        "This track is HDR: Vivid, Sharpen, Upscale, AI and SDR→HDR Remaster stay off so the HDR source is untouched."
                    else -> null
                },
            )
        }
    }

    private fun activeStandIn(): Pair<AiModelSpec, ParsedMpvShader>? =
        liveStandIn?.takeIf { standInActive && requestedAiModel != null }

    /** Called when a prefetch lands, so the "Prefetched" label does not wait for the next player event. */
    fun refreshPrefetchState() = runOnPlayerThread { syncState() }

    private fun restartCurrentPlayback() {
        if (queue.isEmpty()) return
        val index = exoPlayer.currentMediaItemIndex.takeIf { it in queue.indices } ?: return
        val position = exoPlayer.currentPosition.coerceAtLeast(0L)
        val shouldPlay = exoPlayer.playWhenReady
        exoPlayer.stop()
        exoPlayer.seekTo(index, position)
        publishPosition(position)
        reapplyRequestedSpeed()
        exoPlayer.prepare()
        exoPlayer.playWhenReady = shouldPlay
    }
    private fun applyVideoEffectsSafely(
        effects: List<androidx.media3.common.Effect>,
        forceRecover: Boolean = false,
    ): Boolean {
        val shouldReload = shouldReloadPlaybackForVideoEffects(
            hasQueue = queue.isNotEmpty(),
            playbackState = exoPlayer.playbackState,
            forceRecover = forceRecover,
        )
        val resumeIndex = exoPlayer.currentMediaItemIndex
        val resumePos = exoPlayer.currentPosition.coerceAtLeast(0L)
        val shouldPlay = exoPlayer.playWhenReady
        return try {
            exoPlayer.setVideoEffects(effects)
            videoEffectsPipelineInitialized = true
            if (shouldReload && resumeIndex in queue.indices) {
                exoPlayer.stop()
                exoPlayer.seekTo(resumeIndex, resumePos)
                publishPosition(resumePos)
                reapplyRequestedSpeed()
                exoPlayer.prepare()
                exoPlayer.playWhenReady = shouldPlay
            }
            true
        } catch (_: Exception) {
            runCatching {
                exoPlayer.setVideoEffects(emptyList())
                videoEffectsPipelineInitialized = true
                if (shouldReload && resumeIndex in queue.indices) {
                    exoPlayer.stop()
                    exoPlayer.seekTo(resumeIndex, resumePos)
                    publishPosition(resumePos)
                    reapplyRequestedSpeed()
                    exoPlayer.prepare()
                    exoPlayer.playWhenReady = shouldPlay
                }
            }
            false
        }
    }

    override fun release() = runOnPlayerThread {
        released = true
        effectState.invalidate()
        handler.removeCallbacks(progress)
        handler.removeCallbacks(scrubSeek)
        handler.removeCallbacks(dispatchTapSeek)
        handler.removeCallbacks(clearTapSeekTarget)
        handler.removeCallbacks(clearFastPassthrough)
        fastPassthroughActive.set(false)
        pendingTapSeekTargetMs = null
        if (scrubbing) {
            runCatching { exoPlayer.setScrubbingModeEnabled(false) }
            scrubbing = false
        }
        audioEffects.release()
        exoPlayer.release()
    }

    private companion object {
        const val VIVID_AMOUNT = 1.0f
        const val SILENT_VIDEO_TIMEOUT_MS = 2_500L
        const val POSITION_REFRESH_INTERVAL_MS = 50L
        const val STATS_REFRESH_INTERVAL_MS = 1_000L
        const val SCRUB_SEEK_INTERVAL_MS = 60L
        const val TAP_SEEK_COALESCE_MS = 65L
        const val TAP_SEEK_ACCUMULATION_WINDOW_MS = 700L
        const val TAP_SEEK_EXACT_SETTLE_THRESHOLD_MS = 1_000L
        const val SEEK_PASSTHROUGH_SETTLE_MS = 280L
    }
}
