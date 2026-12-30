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
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackException.*
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.rcplayer.app.core.contracts.HdrCapabilityChecker
import com.rcplayer.app.core.contracts.PlaybackEngine
import com.rcplayer.app.core.model.AiModelSpec
import com.rcplayer.app.core.model.DecoderMode
import com.rcplayer.app.core.model.EqPreset
import com.rcplayer.app.core.model.HdrFormat
import com.rcplayer.app.core.model.HdrModePreference
import com.rcplayer.app.core.model.PlaybackState
import com.rcplayer.app.core.model.MediaStatsInfo
import com.rcplayer.app.core.model.RepeatMode
import com.rcplayer.app.core.model.ResizeMode
import com.rcplayer.app.core.model.SmbOperationException
import com.rcplayer.app.core.model.TrackOption
import com.rcplayer.app.core.model.VideoItem
import com.rcplayer.app.player.ai.EnhanceEffect
import com.rcplayer.app.player.ai.MpvMultiPassGlEffect
import com.rcplayer.app.player.ai.MpvShaderParser
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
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
    private val hdrPreference = AtomicReference(HdrModePreference.AUTO)
    private val decodedHdrOutput = AtomicReference<HdrFormat?>(null)
    private var videoFormat = HdrFormat.SDR
    private var queue = emptyList<VideoItem>()
    private var activeAiToken: Any? = null
    private var requestedAiModel: AiModelSpec? = null
    private var aiEffect: MpvMultiPassGlEffect? = null
    private var aiErrorMessage: String? = null
    private val appContext = context.applicationContext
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
    private var vividEnabled = false
    private var sharpenEnabled = false
    private var sharpnessPercent = 70
    private var upscaleEnabled = false
    private var appliedEffectSignature = VideoEffectPlan()
    private val state = MutableStateFlow(
        PlaybackState(
            hdrUiState = resolver.resolve(device, videoFormat, preference, Build.VERSION.SDK_INT),
            decoderMode = decoderMode,
        ),
    )
    override val stateFlow = state.asStateFlow()

    private val renderersFactory = object : AudioDelayRenderersFactory(context, audioDelayMs::get) {
        override fun getCodecAdapterFactory(): MediaCodecAdapter.Factory = HdrMediaCodecAdapterFactory(
            delegate = super.getCodecAdapterFactory(),
            device = device,
            preferenceProvider = hdrPreference::get,
            apiLevel = Build.VERSION.SDK_INT,
        ) { source, output ->
            runOnPlayerThread {
                if (source == videoFormat && decodedHdrOutput.get() != output) {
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
            DefaultLoadControl.Builder().setBufferDurationsMs(15_000, 45_000, 1_000, 2_000).build(),
        )
        .build()

    private val handler = Handler(exoPlayer.applicationLooper)
    private fun runOnPlayerThread(block: () -> Unit) {
        if (released) return
        if (Looper.myLooper() == exoPlayer.applicationLooper) {
            if (!released) block()
        } else {
            handler.post { if (!released) block() }
        }
    }

    private val progress = object : Runnable {
        override fun run() {
            updateProgress()
            if (exoPlayer.isPlaying || exoPlayer.playbackState == Player.STATE_BUFFERING) {
                handler.postDelayed(this, 500)
            }
        }
    }

    init {
        updateSpatialAudio()
        audioEffects.onAudioSessionIdChanged(exoPlayer.audioSessionId)
        exoPlayer.addListener(object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                handler.removeCallbacks(progress)
                progress.run()
            }

            override fun onTracksChanged(tracks: Tracks) {
                updateTracks(tracks)
                updateMediaStats()
                updateSpatialAudio()
                updateVideoEffects()
            }

            override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
                updateMediaStats(videoSize.width, videoSize.height)
            }

            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                audioEffects.onAudioSessionIdChanged(audioSessionId)
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                state.update { it.copy(abLoopStartMs = null, abLoopEndMs = null) }
            }

            override fun onPlayerError(error: PlaybackException) {
                state.update {
                    it.copy(errorMessage = formatPlaybackError(error.errorCode, error.cause?.message, error))
                }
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
        })
    }

    private fun updateSpatialAudio() {
        val (supported, active) = AudioEffectsController.inspectSpatialAudio(appContext)
        state.update { it.copy(spatialAudioSupported = supported, spatialAudioActive = active) }
    }

    private fun syncState() {
        val index = exoPlayer.currentMediaItemIndex
        val next = queue.getOrNull(index + 1)
        state.update {
            it.copy(
                currentItem = queue.getOrNull(index),
                isPlaying = exoPlayer.isPlaying,
                isBuffering = exoPlayer.playbackState == Player.STATE_BUFFERING,
                positionMs = exoPlayer.currentPosition.coerceAtLeast(0),
                durationMs = exoPlayer.duration.coerceAtLeast(0),
                speed = exoPlayer.playbackParameters.speed,
                isNextPrefetched = next != null && isNextPrefetchedProvider(next.uri),
            )
        }
    }

    private fun updateProgress() {
        computeAbLoopSeekTarget(
            exoPlayer.currentPosition.coerceAtLeast(0),
            state.value.abLoopStartMs,
            state.value.abLoopEndMs,
        )?.let(exoPlayer::seekTo)
        syncState()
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
            colorSpace = video?.let { format ->
                when (decodedHdrOutput.get() ?: format.hdrFormat()) {
                    HdrFormat.SDR -> "SDR"
                    HdrFormat.HDR10 -> "PQ HDR10"
                    HdrFormat.HDR10_PLUS -> "PQ HDR10"
                    HdrFormat.HLG -> "HLG"
                    HdrFormat.DOLBY_VISION -> "Dolby Vision"
                }
            },
        )
        state.update { it.copy(mediaStats = stats) }
    }

    private fun Format.codecLabel(): String? = codecs?.takeIf { it.isNotBlank() }
        ?: sampleMimeType?.takeIf { it.isNotBlank() }

    private fun updateTracks(tracks: Tracks) {
        val audio = mutableListOf<TrackOption>()
        val subtitles = mutableListOf<TrackOption>()
        videoFormat = HdrFormat.SDR
        tracks.groups.forEachIndexed { groupIndex, group ->
            for (index in 0 until group.length) {
                val format = group.getTrackFormat(index)
                val selected = group.isTrackSelected(index)
                if (group.type == C.TRACK_TYPE_VIDEO && selected) videoFormat = format.hdrFormat()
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
        decodedHdrOutput.set(null)
        state.update { it.copy(audioTracks = audio, subtitleTracks = subtitles) }
        refreshHdrUiState()
    }

    private fun refreshHdrUiState() {
        val hdrUiState = resolver.resolve(
            device = device,
            trackFormat = videoFormat,
            requested = preference,
            apiLevel = Build.VERSION.SDK_INT,
            decodedOutputFormat = decodedHdrOutput.get(),
        )
        state.update { it.copy(hdrUiState = hdrUiState) }
    }

    private fun Format.hdrFormat() = when {
        sampleMimeType == MimeTypes.VIDEO_DOLBY_VISION -> HdrFormat.DOLBY_VISION
        colorInfo?.colorTransfer == C.COLOR_TRANSFER_ST2084 -> HdrFormat.HDR10
        colorInfo?.colorTransfer == C.COLOR_TRANSFER_HLG -> HdrFormat.HLG
        else -> HdrFormat.SDR
    }

    override fun loadQueue(items: List<VideoItem>, startIndex: Int, startPositionMs: Long) = runOnPlayerThread {
        queue = items.toList()
        state.update { it.copy(errorMessage = null) }
        if (queue.isEmpty()) {
            exoPlayer.stop()
            exoPlayer.clearMediaItems()
            syncState()
            return@runOnPlayerThread
        }
        val mediaItems = queue.map { MediaItem.Builder().setMediaId(it.id).setUri(it.uri).build() }
        exoPlayer.setMediaItems(mediaItems, startIndex.coerceIn(queue.indices), startPositionMs.coerceAtLeast(0))
        exoPlayer.prepare()
        exoPlayer.play()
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

    override fun seekTo(positionMs: Long) = runOnPlayerThread {
        val duration = exoPlayer.duration.takeIf { it != C.TIME_UNSET } ?: Long.MAX_VALUE
        exoPlayer.seekTo(positionMs.coerceIn(0, duration))
    }

    override fun seekBy(deltaMs: Long) = runOnPlayerThread { seekTo(exoPlayer.currentPosition + deltaMs) }
    override fun next() = runOnPlayerThread { selectQueueIndex(exoPlayer.currentMediaItemIndex + 1) }
    override fun previous() = runOnPlayerThread { selectQueueIndex(exoPlayer.currentMediaItemIndex - 1) }

    override fun selectQueueIndex(index: Int) = runOnPlayerThread {
        if (index !in queue.indices) return@runOnPlayerThread
        state.update { it.copy(errorMessage = null) }
        exoPlayer.seekToDefaultPosition(index)
        if (exoPlayer.playbackState == Player.STATE_IDLE) exoPlayer.prepare()
        exoPlayer.play()
    }

    override fun retryCurrent() = runOnPlayerThread {
        if (queue.isEmpty()) return@runOnPlayerThread
        state.update { it.copy(errorMessage = null) }
        exoPlayer.prepare()
        exoPlayer.play()
    }

    override fun setSpeed(speed: Float) = runOnPlayerThread { exoPlayer.setPlaybackSpeed(speed) }

    override fun setRepeatMode(mode: RepeatMode) = runOnPlayerThread {
        exoPlayer.repeatMode = repeatModeToPlayerMode(mode)
        state.update { it.copy(repeatMode = mode) }
    }

    override fun setAudioBoostDb(db: Int) = runOnPlayerThread {
        val clamped = clampAudioBoostDb(db)
        state.update { it.copy(audioBoostDb = clamped) }
        audioEffects.setAudioBoostDb(clamped)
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
        exoPlayer.prepare()
        exoPlayer.playWhenReady = shouldPlay
    }

    override fun setEqPreset(preset: EqPreset, bandLevelsMb: List<Int>) = runOnPlayerThread {
        val levels = bandLevelsMb.take(5).let { it + List(5 - it.size) { 0 } }
        audioEffects.setEqPreset(preset, levels)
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
        val subtitle = MediaItem.SubtitleConfiguration.Builder(Uri.parse(uri))
            .setMimeType(mimeType?.takeIf { it.isNotBlank() } ?: inferSubtitleMimeType(uri))
            .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
            .build()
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
        val effective = if (preference == HdrModePreference.HDR_PASSTHROUGH) {
            HdrModePreference.AUTO
        } else {
            preference
        }
        if (this.preference == effective) return@runOnPlayerThread
        this.preference = effective
        hdrPreference.set(effective)
        decodedHdrOutput.set(null)
        refreshHdrUiState()
        if (videoFormat != HdrFormat.SDR) restartCurrentPlayback()
    }

    override fun setAiEnhancement(model: AiModelSpec?, shaderSource: String?, strengthPercent: Int) = runOnPlayerThread {
        aiStrength.set(strengthPercent.coerceIn(0, 100) / 100f)
        aiErrorMessage = null
        if (model == null) {
            requestedAiModel = null
            aiEffect = null
            activeAiToken = null
            updateVideoEffects()
            return@runOnPlayerThread
        }
        if (shaderSource.isNullOrBlank()) {
            requestedAiModel = null
            aiEffect = null
            activeAiToken = null
            aiErrorMessage = "Installed shader file for ${model.shortName} could not be read."
            updateVideoEffects()
            return@runOnPlayerThread
        }
        if (requestedAiModel?.id == model.id && aiEffect != null) {
            updateVideoEffects()
            return@runOnPlayerThread
        }

        val parsed = runCatching { MpvShaderParser.parse(shaderSource) }.getOrElse { err ->
            requestedAiModel = null
            aiEffect = null
            activeAiToken = null
            aiErrorMessage = "Shader parse error: ${err.message ?: err.javaClass.simpleName}"
            updateVideoEffects()
            return@runOnPlayerThread
        }
        val token = Any()
        requestedAiModel = model
        activeAiToken = token
        aiEffect = MpvMultiPassGlEffect(
            modelSpec = model,
            parsedShader = parsed,
            strengthProvider = { aiStrength.get() },
            splitProvider = { comparisonDivider.get() },
            onRuntimeError = { message ->
                runOnPlayerThread {
                    if (activeAiToken !== token) return@runOnPlayerThread
                    requestedAiModel = null
                    aiEffect = null
                    activeAiToken = null
                    aiErrorMessage = message
                    updateVideoEffects()
                }
            },
        )
        updateVideoEffects()
    }

    override fun setVideoEnhancements(
        vividEnabled: Boolean,
        sharpenEnabled: Boolean,
        sharpnessPercent: Int,
        upscaleEnabled: Boolean,
    ) = runOnPlayerThread {
        this.vividEnabled = vividEnabled
        this.sharpenEnabled = sharpenEnabled
        this.sharpnessPercent = sharpnessPercent.coerceIn(0, 100)
        this.upscaleEnabled = upscaleEnabled
        vividAmount.set(if (vividEnabled) VIVID_AMOUNT else 0f)
        sharpnessAmount.set(if (sharpenEnabled) this.sharpnessPercent / 100f else 0f)
        updateVideoEffects()
    }

    override fun setComparisonDivider(position: Float) = runOnPlayerThread {
        comparisonDivider.set(position.coerceIn(0f, 1f))
        updateVideoEffects()
    }

    private fun updateVideoEffects() {
        val hdrBlocked = videoFormat != HdrFormat.SDR
        val plan = VideoEffectPolicy.resolve(
            videoFormat = videoFormat,
            aiModelId = aiEffect?.modelSpec?.id,
            vividEnabled = vividEnabled,
            sharpenEnabled = sharpenEnabled,
            upscaleEnabled = upscaleEnabled,
            comparisonDivider = comparisonDivider.get(),
        )
        val activeAi = aiEffect.takeIf { plan.aiModelId != null }
        if (!VideoEffectPolicy.needsRebuild(appliedEffectSignature, plan)) {
            updateEnhancementState(hdrBlocked)
            return
        }

        val effects = buildList<androidx.media3.common.Effect> {
            if (activeAi != null) add(activeAi)
            if (plan.attachEnhance) {
                add(
                    EnhanceEffect(
                        upscale = plan.upscale,
                        sharpness = { sharpnessAmount.get() },
                        vivid = { vividAmount.get() },
                        split = { comparisonDivider.get() },
                    ),
                )
            }
        }
        if (applyVideoEffectsSafely(effects)) {
            appliedEffectSignature = plan
        } else {
            appliedEffectSignature = VideoEffectPlan()
            requestedAiModel = null
            aiEffect = null
            activeAiToken = null
            aiErrorMessage = "GPU video effects are unavailable on this device."
        }
        updateEnhancementState(hdrBlocked)
    }

    private fun updateEnhancementState(hdrBlocked: Boolean) {
        val model = requestedAiModel
        val active = model != null && aiEffect != null && !hdrBlocked &&
            appliedEffectSignature.aiModelId == model.id
        state.update {
            it.copy(
                activeAiModelId = model?.id.takeIf { active },
                aiStatusBadge = when {
                    hdrBlocked && model != null -> "AI · HDR VIDEO"
                    active -> "AI · ${model?.shortName} · ${(aiStrength.get() * 100).toInt()}%"
                    else -> "AI · OFF"
                },
                aiErrorMessage = aiErrorMessage,
                vividEnabled = vividEnabled,
                sharpenEnabled = sharpenEnabled,
                sharpnessPercent = sharpnessPercent,
                upscaleEnabled = upscaleEnabled,
                comparisonDivider = comparisonDivider.get(),
                enhancementsBlockedReason = if (hdrBlocked) {
                    "Vivid, Sharpen, Upscale and AI are disabled on HDR source video to keep its decoder output untouched."
                } else {
                    null
                },
            )
        }
    }

    private fun restartCurrentPlayback() {
        if (queue.isEmpty()) return
        val index = exoPlayer.currentMediaItemIndex.takeIf { it in queue.indices } ?: return
        val position = exoPlayer.currentPosition.coerceAtLeast(0L)
        val shouldPlay = exoPlayer.playWhenReady
        exoPlayer.stop()
        exoPlayer.seekTo(index, position)
        exoPlayer.prepare()
        exoPlayer.playWhenReady = shouldPlay
    }
    private fun applyVideoEffectsSafely(effects: List<androidx.media3.common.Effect>): Boolean {
        val wasLoaded = queue.isNotEmpty() && exoPlayer.playbackState != Player.STATE_IDLE
        val resumeIndex = exoPlayer.currentMediaItemIndex
        val resumePos = exoPlayer.currentPosition.coerceAtLeast(0L)
        val shouldPlay = exoPlayer.playWhenReady
        return try {
            exoPlayer.setVideoEffects(effects)
            if (wasLoaded && resumeIndex in queue.indices) {
                exoPlayer.stop()
                exoPlayer.seekTo(resumeIndex, resumePos)
                exoPlayer.prepare()
                exoPlayer.playWhenReady = shouldPlay
            }
            true
        } catch (_: Exception) {
            runCatching {
                exoPlayer.setVideoEffects(emptyList())
                if (wasLoaded && resumeIndex in queue.indices) {
                    exoPlayer.seekTo(resumeIndex, resumePos)
                    exoPlayer.prepare()
                    exoPlayer.playWhenReady = shouldPlay
                }
            }
            false
        }
    }

    override fun release() = runOnPlayerThread {
        released = true
        activeAiToken = null
        handler.removeCallbacks(progress)
        audioEffects.release()
        exoPlayer.release()
    }

    private companion object {
        const val VIVID_AMOUNT = 1.0f
    }
}
