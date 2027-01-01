package com.rcplayer.app.player

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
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
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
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
    mimeType: String?,
    decoders: List<T>,
    hardwareAccelerated: (T) -> Boolean,
    softwareOnly: (T) -> Boolean,
): List<T> = when (mode) {
    DecoderMode.AUTO -> decoders
    DecoderMode.HARDWARE -> decoders.filter(hardwareAccelerated)
    DecoderMode.SOFTWARE_FFMPEG -> when {
        isAudio && mimeType in ffmpegAudioMimeTypes -> emptyList()
        else -> decoders.filter(softwareOnly)
    }
}

private val ffmpegAudioMimeTypes = setOf(
    "audio/ac3", "audio/eac3", "audio/eac3-joc", "audio/vnd.dts", "audio/vnd.dts.hd",
    "audio/vnd.dts.uhd", "audio/true-hd", "audio/flac",
)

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

fun inferSubtitleMimeType(uri: String): String {
    val path = uri.substringBefore('?').substringBefore('#')
    return when (path.substringAfterLast('.', "").lowercase()) {
        "vtt" -> MimeTypes.TEXT_VTT
        "ass", "ssa" -> MimeTypes.TEXT_SSA
        else -> MimeTypes.APPLICATION_SUBRIP
    }
}

fun repeatModeToPlayerMode(mode: RepeatMode): Int = when (mode) {
    RepeatMode.OFF -> Player.REPEAT_MODE_OFF
    RepeatMode.ONE -> Player.REPEAT_MODE_ONE
    RepeatMode.ALL -> Player.REPEAT_MODE_ALL
}

internal fun clampPlaybackSpeed(speed: Float): Float =
    if (speed.isFinite()) speed.coerceIn(0.25f, 4.0f) else 1.0f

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
    splitProvider: () -> Float,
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
): List<androidx.media3.common.Effect> {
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
                        splitProvider = splitProvider,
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
                        splitProvider = splitProvider,
                        externalComparisonManaged = comparisonHolder != null,
                        onFirstFrameDrawn = if (aiIsFinalEffect) onFinalEffectFirstFrameDrawn else null,
                        bypassProvider = bypassProvider,
                        totalRamMbProvider = totalRamMbProvider,
                        sourceFpsProvider = sourceFpsProvider,
                        onOverloaded = onShaderOverloaded,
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
                    split = splitProvider,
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
) : PlaybackEngine {
    private val device = hdrChecker.inspectDeviceCapabilities()
    private val resolver = HdrModeResolver()
    private var preference = HdrModePreference.AUTO
    private val hdrRemasterAmount = AtomicReference(0.75f)
    private val decodedHdrOutput = AtomicReference<HdrFormat?>(null)
    private var videoFormat = HdrFormat.SDR
    private var activeVideoTrack: ActiveVideoTrackIdentity? = null
    private var lastErrorWasVideoEffect = false
    private var queue = emptyList<VideoItem>()
    private var requestedAiModel: AiModelSpec? = null
    private var parsedAiShader: ParsedMpvShader? = null
    private var requestedNativeModelFiles: List<String> = emptyList()
    private var aiErrorMessage: String? = null
    private var aiInferenceSlow = false
    private var liveStandIn: Pair<AiModelSpec, ParsedMpvShader>? = null
    /** Set after the selected neural model misses realtime; it stays set until another model is chosen. */
    private var standInActive = false
    private var requestedSpeed: Float = 1.0f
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
    private val playerPanelBypassActive = AtomicBoolean(false)
    private val audioEffects = AudioEffectsController(appContext)
    private val audioDelayMs = AtomicInteger(0)
    private val subtitleDelayMs = AtomicInteger(0)
    @Volatile
    private var decoderMode = DecoderMode.AUTO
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

    private val renderersFactory = object : AudioDelayRenderersFactory(context, audioDelayMs::get) {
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
            filterDecoderCandidates(
                decoderMode,
                mimeType.startsWith("audio/"),
                mimeType,
                decoders,
                MediaCodecInfo::hardwareAccelerated,
                MediaCodecInfo::softwareOnly,
            )
        })
    }

    val exoPlayer: ExoPlayer = ExoPlayer.Builder(context, renderersFactory)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .build(),
            true,
        )
        .setMediaSourceFactory(
            DefaultMediaSourceFactory(
                customMediaDataSourceFactory
                    ?: RoutingDataSourceFactory(smbDataSourceFactory, DefaultDataSource.Factory(context)),
            ).setSubtitleParserFactory(DelayAwareSubtitleParserFactory(subtitleDelayMs::get)),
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
    private val clearTapSeekTarget = Runnable {
        pendingTapSeekTargetMs = null
        if (!scrubbing) {
            exoPlayer.setSeekParameters(SeekParameters.DEFAULT)
        }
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

            override fun onTracksChanged(tracks: Tracks) {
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
                if (scrubbing) finishScrubbing()
                dropPendingTapSeek()
                chaptersByStartMs.clear()
                state.update { it.copy(abLoopStartMs = null, abLoopEndMs = null, chapters = emptyList()) }
                reapplyRequestedSpeed()
                publishPosition()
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
                lastErrorWasVideoEffect = isVideoEffectError
                if (isVideoEffectError && effectState.resetFirstFrameConfirmation()) {
                    updateEnhancementState(videoFormat != HdrFormat.SDR)
                }
                state.update {
                    it.copy(errorMessage = formatPlaybackError(error.errorCode, error.cause?.message, error))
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
                state.update { it.copy(activeDecoderLabel = decoderLabel(decoderName)) }
            }

            override fun onVideoDecoderInitialized(
                eventTime: AnalyticsListener.EventTime,
                decoderName: String,
                initializedTimestampMs: Long,
                initializationDurationMs: Long,
            ) {
                state.update { it.copy(activeDecoderLabel = decoderLabel(decoderName)) }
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
        val index = exoPlayer.currentMediaItemIndex
        val next = queue.getOrNull(index + 1)
        val rawPosition = exoPlayer.currentPosition.coerceAtLeast(0L)
        val position = pendingTapSeekTargetMs?.takeIf {
            android.os.SystemClock.elapsedRealtime() < pendingTapSeekExpiresAtMs
        } ?: rawPosition
        _positionMsFlow.value = position
        state.update {
            it.copy(
                currentItem = queue.getOrNull(index),
                isPlaying = exoPlayer.isPlaying,
                isBuffering = exoPlayer.playbackState == Player.STATE_BUFFERING,
                positionMs = position,
                durationMs = exoPlayer.duration.coerceAtLeast(0),
                speed = exoPlayer.playbackParameters.speed,
                isNextPrefetched = next != null && isNextPrefetchedProvider(next.uri),
            )
        }
    }

    private fun updateProgress() {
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
        val streaming = current.currentItem?.let { it.sourceType != MediaSourceType.LOCAL } == true
        exoPlayer.setWakeMode(
            when {
                !value -> C.WAKE_MODE_NONE
                streaming -> C.WAKE_MODE_NETWORK
                else -> C.WAKE_MODE_LOCAL
            },
        )
    }

    private fun updateTracks(tracks: Tracks) {
        val audio = mutableListOf<TrackOption>()
        val subtitles = mutableListOf<TrackOption>()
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
                options += TrackOption(
                    groupIndex, index,
                    format.label ?: format.language ?: "Track ${options.size + 1}",
                    format.language, selected,
                )
            }
        }
        // No picture is selected in the background; that must not read as "this video is SDR".
        if (backgrounded) {
            state.update { it.copy(audioTracks = audio) }
            return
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
        activeVideoTrack = null
        decodedHdrOutput.set(null)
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
            chaptersByStartMs.clear()
            publishChapters()
            syncState()
            return@runOnPlayerThread
        }
        val mediaItems = queue.map { item ->
            MediaItem.Builder()
                .setMediaId(item.id)
                .setUri(item.uri)
                .setMediaMetadata(buildMediaMetadata(item))
                // Links ending in .m3u8 are named as HLS so Media3 uses its HLS source.
                .setMimeType(MimeTypes.APPLICATION_M3U8.takeIf { isHlsLink(item.uri) })
                .setSubtitleConfigurations(listOfNotNull(item.subtitleUri?.let { subtitleConfiguration(it) }))
                .build()
        }
        exoPlayer.setMediaItems(mediaItems, startIndex.coerceIn(queue.indices), startPositionMs.coerceAtLeast(0))
        updateVideoEffects()
        reapplyRequestedSpeed()
        publishPosition(startPositionMs)
        exoPlayer.prepare()
        exoPlayer.playWhenReady = autoPlayAllowed()
        syncState()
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
        effectState.resetFirstFrameConfirmation()
        _positionMsFlow.value = 0L
        state.update {
            it.copy(
                currentItem = null,
                isPlaying = false,
                isBuffering = false,
                isScrubbing = false,
                positionMs = 0L,
                durationMs = 0L,
                errorMessage = null,
                abLoopStartMs = null,
                abLoopEndMs = null,
                chapters = emptyList(),
            )
        }
    }

    override fun seekTo(positionMs: Long) = runOnPlayerThread {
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

    private fun clampPosition(positionMs: Long): Long {
        val duration = exoPlayer.duration.takeIf { it != C.TIME_UNSET && it >= 0L } ?: Long.MAX_VALUE
        return positionMs.coerceIn(0L, duration)
    }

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

    override fun next() = runOnPlayerThread { selectQueueIndex(exoPlayer.currentMediaItemIndex + 1) }
    override fun previous() = runOnPlayerThread { selectQueueIndex(exoPlayer.currentMediaItemIndex - 1) }

    override fun selectQueueIndex(index: Int) = runOnPlayerThread {
        if (index !in queue.indices) return@runOnPlayerThread
        dropPendingTapSeek()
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
        lastErrorWasVideoEffect = false
        effectState.clearFailedPlan()
        state.update { it.copy(errorMessage = null) }
        updateVideoEffects()
        reapplyRequestedSpeed()
        exoPlayer.prepare()
        exoPlayer.play()
    }

    override fun setSpeed(speed: Float) = runOnPlayerThread {
        requestedSpeed = clampPlaybackSpeed(speed)
        reapplyRequestedSpeed()
        state.update { it.copy(speed = requestedSpeed) }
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
        state.update { it.copy(decoderMode = mode) }
        if (queue.isEmpty()) return@runOnPlayerThread
        val index = exoPlayer.currentMediaItemIndex.takeIf { it in queue.indices } ?: return@runOnPlayerThread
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
        audioDelayMs.set(clamped)
        state.update { it.copy(audioDelayMs = clamped) }
    }

    override fun setSubtitleDelayMs(delayMs: Int) = runOnPlayerThread {
        val clamped = AudioEffectsController.clampDelayMs(delayMs)
        val changed = subtitleDelayMs.getAndSet(clamped) != clamped
        state.update { it.copy(subtitleDelayMs = clamped) }
        if (changed) {
            val index = exoPlayer.currentMediaItemIndex
            if (index in queue.indices && exoPlayer.currentMediaItem != null) {
                // Repositioning refreshes cues already parsed ahead using the previous offset.
                exoPlayer.seekTo(index, exoPlayer.currentPosition.coerceAtLeast(0L))
            }
        }
    }

    override fun setAbLoop(startMs: Long?, endMs: Long?) = runOnPlayerThread {
        val start = startMs?.coerceAtLeast(0L)
        val end = endMs?.takeIf { it >= 0L && (start == null || it > start) }
        state.update { it.copy(abLoopStartMs = start, abLoopEndMs = end) }
    }

    override fun loadExternalSubtitle(uri: String, mimeType: String?) = runOnPlayerThread {
        val index = exoPlayer.currentMediaItemIndex
        val current = exoPlayer.currentMediaItem ?: return@runOnPlayerThread
        val position = exoPlayer.currentPosition.coerceAtLeast(0L)
        val shouldPlay = exoPlayer.playWhenReady
        val subtitle = subtitleConfiguration(uri, mimeType)
        val existing = current.localConfiguration?.subtitleConfigurations.orEmpty()
            .filterNot { it.uri == subtitle.uri }
        val replacement = current.buildUpon()
            .setSubtitleConfigurations(existing + subtitle)
            .build()
        exoPlayer.replaceMediaItem(index, replacement)
        exoPlayer.seekTo(index, position)
        exoPlayer.playWhenReady = shouldPlay
        state.update { it.copy(externalSubtitleUri = uri) }
    }

    private fun subtitleConfiguration(uri: String, mimeType: String? = null) =
        MediaItem.SubtitleConfiguration.Builder(Uri.parse(uri))
            .setMimeType(mimeType?.takeIf { it.isNotBlank() } ?: inferSubtitleMimeType(uri))
            .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
            .build()

    override fun setResizeMode(mode: ResizeMode) {
        state.update { it.copy(resizeMode = mode) }
    }

    override fun selectAudioTrack(option: TrackOption) = runOnPlayerThread { selectTrack(C.TRACK_TYPE_AUDIO, option) }
    override fun selectSubtitleTrack(option: TrackOption?) = runOnPlayerThread { selectTrack(C.TRACK_TYPE_TEXT, option) }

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

    override fun setVideoEffectsBypassedByUi(bypassed: Boolean) {
        playerPanelBypassActive.set(bypassed)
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
            splitProvider = { comparisonDivider.get() },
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
            bypassProvider = { fastPassthroughActive.get() || playerPanelBypassActive.get() },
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
                aiStandInName = standIn?.first?.shortName.takeIf { !hdrBlocked },
                aiStatusBadge = when {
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
                enhancementsBlockedReason = if (hdrBlocked) {
                    "This track is HDR: Vivid, Sharpen, Upscale, AI and SDR→HDR Remaster stay off so the HDR source is untouched."
                } else {
                    null
                },
            )
        }
    }

    private fun activeStandIn(): Pair<AiModelSpec, ParsedMpvShader>? =
        liveStandIn?.takeIf { standInActive && requestedAiModel != null }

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
        const val POSITION_REFRESH_INTERVAL_MS = 50L
        const val STATS_REFRESH_INTERVAL_MS = 1_000L
        const val SCRUB_SEEK_INTERVAL_MS = 60L
        const val TAP_SEEK_COALESCE_MS = 65L
        const val TAP_SEEK_ACCUMULATION_WINDOW_MS = 700L
        const val SEEK_PASSTHROUGH_SETTLE_MS = 280L
    }
}
