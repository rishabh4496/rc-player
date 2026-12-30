package com.rcplayer.app.player

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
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
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.rcplayer.app.core.contracts.HdrCapabilityChecker
import com.rcplayer.app.core.contracts.PlaybackEngine
import com.rcplayer.app.core.model.AiModelSpec
import com.rcplayer.app.core.model.HdrFormat
import com.rcplayer.app.core.model.HdrModePreference
import com.rcplayer.app.core.model.PlaybackState
import com.rcplayer.app.core.model.ResizeMode
import com.rcplayer.app.core.model.SmbOperationException
import com.rcplayer.app.core.model.TrackOption
import com.rcplayer.app.core.model.VideoItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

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

@OptIn(UnstableApi::class)
class RcPlaybackEngine(
    context: Context,
    smbDataSourceFactory: DataSource.Factory,
    hdrChecker: HdrCapabilityChecker,
    private val isNextPrefetchedProvider: (String?) -> Boolean = { false },
) : PlaybackEngine {
    private val device = hdrChecker.inspectDeviceCapabilities()
    private val resolver = HdrModeResolver()
    private var preference = HdrModePreference.AUTO
    private var videoFormat = HdrFormat.SDR
    private var queue = emptyList<VideoItem>()
    private val state = MutableStateFlow(
        PlaybackState(hdrUiState = resolver.resolve(device, videoFormat, preference)),
    )
    override val stateFlow = state.asStateFlow()

    val exoPlayer: ExoPlayer = ExoPlayer.Builder(context)
        .setMediaSourceFactory(
            DefaultMediaSourceFactory(
                RoutingDataSourceFactory(smbDataSourceFactory, DefaultDataSource.Factory(context)),
            ),
        )
        .setLoadControl(
            DefaultLoadControl.Builder().setBufferDurationsMs(15_000, 45_000, 1_000, 2_000).build(),
        )
        .build()

    private val handler = Handler(exoPlayer.applicationLooper)
    private fun runOnPlayerThread(block: () -> Unit) {
        if (Looper.myLooper() == exoPlayer.applicationLooper) {
            block()
        } else {
            handler.post(block)
        }
    }

    private val progress = object : Runnable {
        override fun run() {
            syncState()
            if (exoPlayer.isPlaying || exoPlayer.playbackState == Player.STATE_BUFFERING) {
                handler.postDelayed(this, 500)
            }
        }
    }

    init {
        exoPlayer.addListener(object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                handler.removeCallbacks(progress)
                progress.run()
            }

            override fun onTracksChanged(tracks: Tracks) {
                updateTracks(tracks)
            }

            override fun onPlayerError(error: PlaybackException) {
                state.update {
                    it.copy(errorMessage = formatPlaybackError(error.errorCode, error.cause?.message, error))
                }
            }
        })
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
        state.update {
            it.copy(
                audioTracks = audio,
                subtitleTracks = subtitles,
                hdrUiState = resolver.resolve(device, videoFormat, preference),
            )
        }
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
        this.preference = preference
        state.update { it.copy(hdrUiState = resolver.resolve(device, videoFormat, preference)) }
    }

    override fun setAiEnhancement(model: AiModelSpec?, shaderSource: String?, strengthPercent: Int) = runOnPlayerThread {
        val clamped = strengthPercent.coerceIn(0, 100)
        if (model == null || shaderSource.isNullOrBlank()) {
            exoPlayer.setVideoEffects(emptyList())
            state.update {
                it.copy(
                    activeAiModelId = null,
                    aiStatusBadge = "AI · OFF",
                    aiErrorMessage = null,
                )
            }
        } else {
            state.update {
                it.copy(
                    activeAiModelId = model.id,
                    aiStatusBadge = "AI · ${model.shortName} · ${clamped}%",
                    aiErrorMessage = null,
                )
            }
        }
    }

    override fun release() = runOnPlayerThread {
        handler.removeCallbacks(progress)
        exoPlayer.release()
    }
}
