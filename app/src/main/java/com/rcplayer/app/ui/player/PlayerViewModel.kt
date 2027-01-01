package com.rcplayer.app.ui.player

import com.rcplayer.app.core.contracts.*
import com.rcplayer.app.core.model.*
import com.rcplayer.app.data.network.cast.DlnaCastController
import com.rcplayer.app.data.network.cast.DlnaCastState
import com.rcplayer.app.data.network.cast.DlnaRenderer
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

data class PlayerUiState(
    val playback: PlaybackState,
    val queue: PlaybackQueue,
    val scrubPreviewEnabled: Boolean = false,
    val scrubPositionMs: Long? = null,
    val scrubPreviewBytes: ByteArray? = null,
    val isControlsLocked: Boolean = false,
    val isQueueDrawerOpen: Boolean = false,
    val upNextThumbnail: ByteArray? = null,
    val installedAiModels: List<AiModelStatus> = emptyList(),
    val activeAiModelId: String? = null,
    val aiStrengthPercent: Int = 80,
    val hdrRemasterStrengthPercent: Int = 75,
    val sleepTimerRemainingSec: Int? = null,
    val sleepTimerDurationMinutes: Int? = null,
    val sleepTimerEndOfVideo: Boolean = false,
    val isSpeedBoosted: Boolean = false,
    val subtitleSize: SubtitleSizePreset = SubtitleSizePreset.MEDIUM,
    val backgroundAudioEnabled: Boolean = false,
    val subtitleStyle: SubtitleStyleConfig = SubtitleStyleConfig(),
    val onlineSubtitles: List<OnlineSubtitleCandidate> = emptyList(),
    val isSearchingSubtitles: Boolean = false,
    val subtitleSearchError: String? = null,
    val gesturesEnabled: Boolean = true,
    val gestureSettings: PlayerSettings = PlayerSettings(),
)

class PlayerViewModel(
    private val playbackEngine: PlaybackEngine,
    private val playlistController: PlaylistController,
    private val thumbnailProvider: ThumbnailProvider,
    private val settingsStore: SettingsStore,
    private val scope: CoroutineScope,
    private val aiModelManager: AiModelManager? = null,
    private val onlineSubtitleService: OnlineSubtitleSearchService? = null,
    private val castController: DlnaCastController? = null,
) {
    companion object {
        val speeds = listOf(.5f, .75f, 1f, 1.25f, 1.5f, 2f)
    }

    private val state = MutableStateFlow(PlayerUiState(playbackEngine.stateFlow.value, playlistController.queueFlow.value))
    val uiState = state.asStateFlow()
    val castState: StateFlow<DlnaCastState> = castController?.state ?: MutableStateFlow(DlnaCastState())
    /** Where playback is: the TV's position while casting, otherwise the phone's. */
    val positionMs: StateFlow<Long> = if (castController == null) playbackEngine.positionMsFlow else
        combine(playbackEngine.positionMsFlow, castState) { local, cast -> if (cast.isCasting) cast.positionMs else local }
            .stateIn(scope, SharingStarted.Eagerly, playbackEngine.positionMsFlow.value)
    private val sessionBrightnessState = MutableStateFlow<Float?>(null)
    val sessionBrightness: StateFlow<Float?> = sessionBrightnessState.asStateFlow()
    private val zoomScaleState = MutableStateFlow(1f)
    val zoomScale: StateFlow<Float> = zoomScaleState.asStateFlow()
    private val panOffsetState = MutableStateFlow(0f to 0f)
    val panOffset: StateFlow<Pair<Float, Float>> = panOffsetState.asStateFlow()
    private var sleepTimerJob: Job? = null
    private var preBoostSpeed = playbackEngine.stateFlow.value.speed
    private var sharpnessPersistJob: Job? = null
    private var aiStrengthPersistJob: Job? = null
    private var comparisonScrollVertical = false
    @Volatile private var externalSubtitleItemId: String? =
        playbackEngine.stateFlow.value.currentItem?.id?.takeIf { playbackEngine.stateFlow.value.externalSubtitleUri != null }
    @Volatile private var lastObservedExternalSubtitleUri: String? =
        playbackEngine.stateFlow.value.externalSubtitleUri
    @Volatile private var subtitleDisabledItemId: String? = null
    @Volatile private var lastCastSubtitle: Pair<String, String?>? = null

    init {
        castController?.setPlaybackCompletionHandler(::advanceCastQueue)
        scope.launch {
            playbackEngine.stateFlow.collect { playback ->
                val id = playback.currentItem?.id
                val reason = playback.errorMessage
                val queue = playlistController.queueFlow.value
                val previousId = state.value.playback.currentItem?.id
                if (previousId != id) {
                    subtitleDisabledItemId = null
                    if (playback.externalSubtitleUri != null && playback.externalSubtitleUri != lastObservedExternalSubtitleUri) {
                        externalSubtitleItemId = id
                    }
                } else if (playback.externalSubtitleUri != lastObservedExternalSubtitleUri) {
                    externalSubtitleItemId = id.takeIf { playback.externalSubtitleUri != null }
                    if (playback.externalSubtitleUri != null) subtitleDisabledItemId = null
                }
                lastObservedExternalSubtitleUri = playback.externalSubtitleUri
                if (previousId != null && previousId != id && previousId in queue.failedItemReasons) {
                    playlistController.clearItemFailed(previousId)
                }
                if (id != null && reason != null && queue.currentItem?.id == id &&
                    queue.failedItemReasons[id] != reason
                ) {
                    playlistController.markItemFailed(id, reason)
                } else if (id != null && reason == null && id in queue.failedItemReasons) {
                    // Retry or selecting a previously failed item removes the stale row warning.
                    playlistController.clearItemFailed(id)
                }
                val shouldFinishEndOfVideoTimer = state.value.sleepTimerEndOfVideo && (
                    playback.currentItem?.id != state.value.playback.currentItem?.id ||
                        playback.currentItem == null ||
                        (playback.durationMs > 0L && playback.positionMs >= playback.durationMs && !playback.isPlaying)
                    )
                if (shouldFinishEndOfVideoTimer) {
                    if (playback.isPlaying) playbackEngine.playPause()
                    sleepTimerJob?.cancel()
                }
                state.update {
                    val itemChanged = playback.currentItem?.id != it.playback.currentItem?.id
                    val playbackForUi = if (itemChanged) playback else playback.copy(positionMs = it.playback.positionMs)
                    if (itemChanged) {
                        it.copy(
                            playback = playbackForUi,
                            scrubPositionMs = null,
                            scrubPreviewBytes = null,
                            sleepTimerEndOfVideo = if (shouldFinishEndOfVideoTimer) false else it.sleepTimerEndOfVideo,
                            sleepTimerDurationMinutes = if (shouldFinishEndOfVideoTimer) null else it.sleepTimerDurationMinutes,
                        )
                    } else it.copy(
                        playback = playbackForUi,
                        sleepTimerEndOfVideo = if (shouldFinishEndOfVideoTimer) false else it.sleepTimerEndOfVideo,
                        sleepTimerDurationMinutes = if (shouldFinishEndOfVideoTimer) null else it.sleepTimerDurationMinutes,
                    )
                }
            }
        }
        scope.launch {
            var onTv: DlnaCastState? = null
            castState.collect { cast ->
                if (cast.isCasting && !cast.isConnecting) {
                    onTv = cast
                } else if (!cast.isCasting && !cast.isConnecting) {
                    onTv?.let(::continueOnPhone)
                    onTv = null
                    lastCastSubtitle = null
                }
            }
        }
        scope.launch { playbackEngine.stateFlow.collect(::keepPlaybackOnTv) }
        val modelsSource = aiModelManager?.modelsFlow ?: MutableStateFlow(emptyList())
        scope.launch {
            combine(settingsStore.settingsFlow, modelsSource) { settings, models ->
                val installed = models.filter { it.isInstalled }
                val validActiveId = if (settings.aiAlwaysOn) {
                    settings.activeAiModelId?.takeIf { id -> installed.any { it.spec.id == id } }
                } else {
                    null
                }
                Triple(settings, installed, validActiveId)
            }.distinctUntilChanged().collect { (settings, installed, validActiveId) ->
                state.update {
                    val scrubChanged = it.scrubPreviewEnabled != settings.scrubPreviewEnabled
                    it.copy(
                        scrubPreviewEnabled = settings.scrubPreviewEnabled,
                        scrubPreviewBytes = if (scrubChanged) null else it.scrubPreviewBytes,
                        installedAiModels = installed,
                        activeAiModelId = validActiveId,
                        aiStrengthPercent = settings.aiStrengthPercent,
                        hdrRemasterStrengthPercent = settings.hdrRemasterStrengthPercent,
                        subtitleSize = settings.subtitleSize,
                        backgroundAudioEnabled = settings.backgroundAudioEnabled,
                        subtitleStyle = SubtitleStyleConfig(
                            sizePreset = settings.subtitleSize,
                            textColorArgb = settings.subtitleTextColorArgb,
                            backgroundOpacity = settings.subtitleBgOpacity,
                            edgeOutline = settings.subtitleEdgeOutline,
                            bottomPaddingFraction = settings.subtitleVerticalOffsetFraction,
                        ),
                        gesturesEnabled = settings.gesturesEnabled,
                        gestureSettings = settings,
                    )
                }
            }
        }
        scope.launch {
            playlistController.queueFlow.onEach { queue ->
                state.update { previous ->
                    val thumbnail = previous.upNextThumbnail.takeIf { queue.nextItem == previous.queue.nextItem }
                    previous.copy(queue = queue, upNextThumbnail = thumbnail)
                }
            }.map { it.nextItem }.distinctUntilChanged().collectLatest { next ->
                if (next != null) {
                    val bytes = optionalImage { thumbnailProvider.getThumbnail(next) }
                    state.update { if (it.queue.nextItem == next) it.copy(upNextThumbnail = bytes) else it }
                }
            }
        }
        scope.launch {
            state.map { if (it.scrubPreviewEnabled && it.scrubPositionMs != null) it.playback.currentItem else null }
                .distinctUntilChanged().collectLatest { item ->
                    if (item == null) return@collectLatest
                    // Finish a frame during a continuous drag, skipping intermediate positions.
                    state.map { it.scrubPositionMs }.filterNotNull().distinctUntilChanged().collectLatest { position ->
                        val bytes = optionalImage { thumbnailProvider.getScrubFrame(item, position) }
                        state.update {
                            if (it.playback.currentItem == item && it.scrubPreviewEnabled && it.scrubPositionMs != null)
                                it.copy(scrubPreviewBytes = bytes) else it
                        }
                    }
                }
        }
    }

    private suspend fun optionalImage(load: suspend () -> ByteArray?): ByteArray? = try {
        load().also { currentCoroutineContext().ensureActive() }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    fun togglePlayPause() {
        if (castState.value.isCasting) castController?.togglePlayback() else playbackEngine.playPause()
    }
    fun pausePlayback() {
        if (!castState.value.isCasting) playbackEngine.pause()
    }
    fun stopPlayback() {
        stopSpeedBoost()
        sleepTimerJob?.cancel()
        stopCasting()
        playbackEngine.stopPlayback()
        state.update {
            it.copy(
                scrubPositionMs = null,
                scrubPreviewBytes = null,
                sleepTimerRemainingSec = null,
                sleepTimerDurationMinutes = null,
                sleepTimerEndOfVideo = false,
                isQueueDrawerOpen = false,
            )
        }
    }
    fun seekTo(positionMs: Long) {
        if (castState.value.isCasting) castController?.seekTo(positionMs) else playbackEngine.seekTo(positionMs)
    }
    fun seekBy(deltaMs: Long) {
        if (castState.value.isCasting) castController?.seekTo(castState.value.positionMs + deltaMs)
        else playbackEngine.seekBy(deltaMs)
    }

    fun scanCastDevices() = castController?.scan()

    fun castTo(renderer: DlnaRenderer) {
        val playback = playbackEngine.stateFlow.value
        val video = playback.currentItem ?: return
        playbackEngine.pause()
        val subtitleUri = resolveCastSubtitleUri(video, playback)
        lastCastSubtitle = video.id to subtitleUri
        castController?.cast(renderer, video, playbackEngine.positionMsFlow.value, subtitleUri)
    }

    /** While casting the TV is the screen: a new queue item goes to it and the phone stays silent. */
    private fun keepPlaybackOnTv(playback: PlaybackState) {
        val cast = castState.value
        if (!cast.isCasting && !cast.isConnecting) return
        val renderer = cast.renderer ?: return
        val video = playback.currentItem ?: return
        val subtitleUri = resolveCastSubtitleUri(video, playback)
        if (video.id != cast.itemId) {
            playbackEngine.pause()
            lastCastSubtitle = video.id to subtitleUri
            castController?.cast(renderer, video, playback.positionMs, subtitleUri)
        } else {
            if (playback.isPlaying) playbackEngine.pause()
            syncCastSubtitle(playback)
        }
    }

    private fun syncCastSubtitle(playback: PlaybackState = playbackEngine.stateFlow.value) {
        val cast = castState.value
        if (!cast.isCasting || cast.isConnecting) return
        val renderer = cast.renderer ?: return
        val video = playback.currentItem ?: return
        if (video.id != cast.itemId) return
        val subtitleUri = resolveCastSubtitleUri(video, playback)
        val tracked = lastCastSubtitle
        if (tracked != null && tracked.first == video.id && subtitleUri != tracked.second) {
            lastCastSubtitle = video.id to subtitleUri
            castController?.cast(renderer, video, cast.positionMs, subtitleUri)
        }
    }

    private fun advanceCastQueue(renderer: DlnaRenderer, completedItemId: String?): Boolean {
        val cast = castState.value
        if (!cast.isCasting || cast.renderer != renderer) return false
        val queue = playlistController.queueFlow.value
        val current = queue.currentItem ?: return false
        if (completedItemId != null && current.id != completedItemId) return false
        val nextIndex = nextCastQueueIndex(queue, playbackEngine.stateFlow.value.repeatMode) ?: return false
        val nextVideo = queue.items.getOrNull(nextIndex) ?: return false
        val subtitleUri = resolveCastSubtitleUri(nextVideo, playbackEngine.stateFlow.value)
        lastCastSubtitle = nextVideo.id to subtitleUri
        castController?.cast(renderer, nextVideo, 0L, subtitleUri)
        playlistController.selectIndex(nextIndex)
        playbackEngine.selectQueueIndex(nextIndex)
        playbackEngine.pause()
        return true
    }

    private fun nextCastQueueIndex(queue: PlaybackQueue, repeatMode: RepeatMode): Int? = when {
        queue.items.isEmpty() || queue.currentIndex !in queue.items.indices -> null
        repeatMode == RepeatMode.ONE -> queue.currentIndex
        queue.hasNext -> queue.currentIndex + 1
        repeatMode == RepeatMode.ALL -> 0
        else -> null
    }

    private fun resolveCastSubtitleUri(video: VideoItem, playback: PlaybackState?): String? {
        if (subtitleDisabledItemId == video.id) return null
        val matching = playback?.takeIf { it.currentItem?.id == video.id }
        if (matching != null && matching.subtitleTracks.isNotEmpty() && matching.subtitleTracks.none { it.selected }) {
            return null
        }
        val external = matching?.externalSubtitleUri?.takeIf { externalSubtitleItemId == video.id }
        return external ?: video.subtitleUri
    }

    private fun continueOnPhone(cast: DlnaCastState) {
        if (playbackEngine.stateFlow.value.currentItem?.id != cast.itemId) return
        // A position at the very end would only finish the video again.
        if (cast.positionMs > 0 && (cast.durationMs <= 0 || cast.positionMs < cast.durationMs - 5_000)) {
            playbackEngine.seekTo(cast.positionMs)
        }
    }

    fun toggleCastPlayback() = castController?.togglePlayback()
    fun seekCastTo(positionMs: Long) = castController?.seekTo(positionMs)
    fun stopCasting() {
        lastCastSubtitle = null
        castController?.stop()
    }

    fun onScrubPreview(positionMs: Long) {
        updateScrub(positionMs)
    }

    fun beginScrub() {
        val castPosition = castState.value.takeIf { it.isCasting }?.positionMs
        if (castPosition == null) playbackEngine.beginScrub()
        val livePosition = castPosition ?: playbackEngine.positionMsFlow.value.coerceAtLeast(0L)
        state.update { it.copy(scrubPositionMs = livePosition, scrubPreviewBytes = null) }
    }

    fun updateScrub(positionMs: Long) {
        if (!castState.value.isCasting) playbackEngine.updateScrub(positionMs)
        state.update { it.copy(scrubPositionMs = positionMs.coerceAtLeast(0L)) }
    }

    fun cancelScrub() {
        if (!castState.value.isCasting) playbackEngine.cancelScrub()
        state.update { it.copy(scrubPositionMs = null, scrubPreviewBytes = null) }
    }

    fun onScrubFinished(positionMs: Long) {
        finishScrub(positionMs)
    }

    fun finishScrub(positionMs: Long) {
        if (castState.value.isCasting) castController?.seekTo(positionMs) else playbackEngine.endScrub(positionMs)
        state.update { it.copy(scrubPositionMs = null, scrubPreviewBytes = null) }
    }

    fun setSessionBrightness(value: Float?) {
        sessionBrightnessState.value = value?.coerceIn(0.01f, 1f)
    }

    fun setZoomPan(scale: Float, panX: Float, panY: Float) {
        val boundedScale = scale.coerceIn(1f, 4f)
        zoomScaleState.value = boundedScale
        panOffsetState.value = if (boundedScale == 1f) Pair(0f, 0f) else Pair(panX, panY)
    }

    fun resetZoomPan() = setZoomPan(1f, 0f, 0f)

    fun playNext() = playbackEngine.next()
    fun playPrevious() = playbackEngine.previous()

    fun selectQueueIndex(index: Int) {
        if (index !in playlistController.queueFlow.value.items.indices) return
        state.update { it.copy(isQueueDrawerOpen = false) }
        playbackEngine.selectQueueIndex(index)
    }

    fun cycleResizeMode() {
        // ZOOM renders like FILL; it stays for the pinch gesture but is skipped here.
        val modes = ResizeMode.entries - ResizeMode.ZOOM
        playbackEngine.setResizeMode(modes[(modes.indexOf(playbackEngine.stateFlow.value.resizeMode) + 1) % modes.size])
    }

    fun setResizeMode(mode: ResizeMode) = playbackEngine.setResizeMode(mode)

    fun cycleSpeed() = setSpeed(speeds[(speeds.indexOf(playbackEngine.stateFlow.value.speed) + 1) % speeds.size])
    fun setSpeed(speed: Float) = playbackEngine.setSpeed(speed)

    fun setSleepTimerMinutes(minutes: Int?) {
        sleepTimerJob?.cancel()
        if (minutes == null) {
            state.update {
                it.copy(sleepTimerRemainingSec = null, sleepTimerDurationMinutes = null, sleepTimerEndOfVideo = false)
            }
            return
        }
        val durationMinutes = minutes.coerceIn(1, Int.MAX_VALUE / 60)
        val remaining = durationMinutes * 60
        state.update {
            it.copy(
                sleepTimerRemainingSec = remaining,
                sleepTimerDurationMinutes = durationMinutes,
                sleepTimerEndOfVideo = false,
            )
        }
        sleepTimerJob = scope.launch {
            while (true) {
                delay(1_000)
                val next = (state.value.sleepTimerRemainingSec ?: break) - 1
                if (next <= 0) {
                    if (playbackEngine.stateFlow.value.isPlaying) playbackEngine.playPause()
                    state.update {
                        it.copy(sleepTimerRemainingSec = null, sleepTimerDurationMinutes = null, sleepTimerEndOfVideo = false)
                    }
                    break
                }
                state.update { it.copy(sleepTimerRemainingSec = next) }
            }
        }
    }

    fun setSleepTimerEndOfVideo() {
        sleepTimerJob?.cancel()
        val playback = playbackEngine.stateFlow.value
        val alreadyEnded = playback.currentItem == null ||
            (playback.durationMs > 0L && playback.positionMs >= playback.durationMs && !playback.isPlaying)
        if (alreadyEnded) {
            if (playback.isPlaying) playbackEngine.playPause()
            state.update {
                it.copy(sleepTimerRemainingSec = null, sleepTimerDurationMinutes = null, sleepTimerEndOfVideo = false)
            }
        } else {
            state.update {
                it.copy(sleepTimerRemainingSec = null, sleepTimerDurationMinutes = null, sleepTimerEndOfVideo = true)
            }
        }
    }

    fun startSpeedBoost(speed: Float = 2.0f) {
        if (!state.value.isSpeedBoosted) preBoostSpeed = playbackEngine.stateFlow.value.speed
        playbackEngine.setSpeed(speed.coerceIn(1f, 4f))
        state.update { it.copy(isSpeedBoosted = true) }
    }

    fun stopSpeedBoost() {
        if (!state.value.isSpeedBoosted) return
        playbackEngine.setSpeed(preBoostSpeed)
        state.update { it.copy(isSpeedBoosted = false) }
    }

    fun cycleRepeatMode() {
        val modes = RepeatMode.entries
        val nextIndex = (playbackEngine.stateFlow.value.repeatMode.ordinal + 1) % modes.size
        setRepeatMode(modes[nextIndex])
    }

    fun setRepeatMode(mode: RepeatMode) = playbackEngine.setRepeatMode(mode)

    fun setAudioBoostDb(db: Int) {
        val bounded = db.coerceIn(0, 15)
        playbackEngine.setAudioBoostDb(bounded)
        scope.launch { settingsStore.setAudioBoostDb(bounded) }
    }

    fun setComparisonMode(mode: ComparisonMode) = playbackEngine.setComparisonMode(mode)

    fun setAbLoopStart() = playbackEngine.setAbLoop(playbackEngine.stateFlow.value.positionMs, null)

    fun setAbLoopEnd() {
        val playback = playbackEngine.stateFlow.value
        val start = playback.abLoopStartMs ?: return
        if (playback.positionMs > start) playbackEngine.setAbLoop(start, playback.positionMs)
    }

    fun clearAbLoop() = playbackEngine.setAbLoop(null, null)

    fun setSubtitleSize(preset: SubtitleSizePreset) {
        scope.launch { settingsStore.setSubtitleSize(preset) }
    }

    fun setBackgroundAudioEnabled(enabled: Boolean) {
        scope.launch { settingsStore.setBackgroundAudioEnabled(enabled) }
    }

    fun setDecoderMode(mode: DecoderMode) {
        playbackEngine.setDecoderMode(mode)
        scope.launch { settingsStore.setDecoderMode(mode) }
    }

    fun selectEqPreset(preset: EqPreset) {
        playbackEngine.setEqPreset(preset, preset.bandLevelsMb)
        scope.launch { settingsStore.setEqPreset(preset, preset.bandLevelsMb) }
    }

    fun setEqBand(bandIndex: Int, levelMb: Int) {
        if (bandIndex !in 0..4) return
        val currentLevels = playbackEngine.stateFlow.value.eqBandLevelsMb
        val levels = (0..4).map { index ->
            if (index == bandIndex) levelMb.coerceIn(-600, 600)
            else currentLevels.getOrElse(index) { 0 }.coerceIn(-600, 600)
        }
        playbackEngine.setEqPreset(EqPreset.CUSTOM, levels)
        scope.launch { settingsStore.setEqPreset(EqPreset.CUSTOM, levels) }
    }

    fun adjustAudioDelay(deltaMs: Int) {
        setAudioDelay((playbackEngine.stateFlow.value.audioDelayMs.toLong() + deltaMs).coerceIn(-5_000L, 5_000L).toInt())
    }

    fun resetAudioDelay() = setAudioDelay(0)

    private fun setAudioDelay(delayMs: Int) {
        val bounded = delayMs.coerceIn(-5_000, 5_000)
        playbackEngine.setAudioDelayMs(bounded)
        scope.launch { settingsStore.setAudioDelayMs(bounded) }
    }

    fun adjustSubtitleDelay(deltaMs: Int) {
        setSubtitleDelay((playbackEngine.stateFlow.value.subtitleDelayMs.toLong() + deltaMs).coerceIn(-5_000L, 5_000L).toInt())
    }

    fun resetSubtitleDelay() = setSubtitleDelay(0)

    private fun setSubtitleDelay(delayMs: Int) {
        val bounded = delayMs.coerceIn(-5_000, 5_000)
        playbackEngine.setSubtitleDelayMs(bounded)
        scope.launch { settingsStore.setSubtitleDelayMs(bounded) }
    }

    fun updateSubtitleStyle(
        textColorArgb: Long,
        bgOpacity: Float,
        edgeOutline: Boolean,
        verticalOffsetFraction: Float,
    ) {
        val opacity = bgOpacity.coerceIn(0f, 1f)
        val offset = verticalOffsetFraction.coerceIn(0f, 1f)
        state.update {
            it.copy(subtitleStyle = it.subtitleStyle.copy(
                textColorArgb = textColorArgb,
                backgroundOpacity = opacity,
                edgeOutline = edgeOutline,
                bottomPaddingFraction = offset,
            ))
        }
        scope.launch {
            settingsStore.setSubtitleStyle(textColorArgb, opacity, edgeOutline, offset)
        }
    }

    fun searchOnlineSubtitles(query: String, language: String = "en") {
        val service = onlineSubtitleService
        if (service == null) {
            state.update { it.copy(subtitleSearchError = "Online subtitle search is unavailable.") }
            return
        }
        scope.launch {
            state.update { it.copy(isSearchingSubtitles = true, subtitleSearchError = null, onlineSubtitles = emptyList()) }
            try {
                service.search(query, language)
                    .onSuccess { candidates -> state.update { it.copy(onlineSubtitles = candidates) } }
                    .onFailure { error -> state.update { it.copy(subtitleSearchError = error.message ?: "Subtitle search failed.") } }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                state.update { it.copy(subtitleSearchError = error.message ?: "Subtitle search failed.") }
            } finally {
                state.update { it.copy(isSearchingSubtitles = false) }
            }
        }
    }

    fun applyOnlineSubtitle(candidate: OnlineSubtitleCandidate) {
        val service = onlineSubtitleService
        if (service == null) {
            state.update { it.copy(subtitleSearchError = "Online subtitle downloads are unavailable.") }
            return
        }
        scope.launch {
            state.update { it.copy(subtitleSearchError = null) }
            try {
                service.downloadToCache(candidate)
                    .onSuccess { file -> loadExternalSubtitle(file.toURI().toString()) }
                    .onFailure { error -> state.update { it.copy(subtitleSearchError = error.message ?: "Subtitle download failed.") } }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                state.update { it.copy(subtitleSearchError = error.message ?: "Subtitle download failed.") }
            }
        }
    }

    fun loadExternalSubtitle(uri: String) {
        subtitleDisabledItemId = null
        externalSubtitleItemId = playbackEngine.stateFlow.value.currentItem?.id
        playbackEngine.loadExternalSubtitle(uri)
    }
    fun selectAudioTrack(option: TrackOption) = playbackEngine.selectAudioTrack(option)
    fun selectSubtitleTrack(option: TrackOption?) {
        val currentId = playbackEngine.stateFlow.value.currentItem?.id
        subtitleDisabledItemId = if (option == null) currentId else null
        playbackEngine.selectSubtitleTrack(option)
        syncCastSubtitle()
    }
    fun setHdrPreference(pref: HdrModePreference) {
        playbackEngine.setHdrPreference(pref)
        scope.launch { settingsStore.setDefaultHdrPreference(pref) }
    }
    fun setHdrRemasterStrength(percent: Int) {
        val bounded = percent.coerceIn(0, 100)
        playbackEngine.setHdrRemasterStrength(bounded)
        scope.launch { settingsStore.setHdrRemasterStrengthPercent(bounded) }
    }
    fun selectAiModel(modelId: String?) {
        if (modelId == null) {
            scope.launch { settingsStore.setActiveAiModelId(null) }
            return
        }
        if (state.value.installedAiModels.any { it.spec.id == modelId }) {
            scope.launch {
                settingsStore.setAiAlwaysOn(true)
                settingsStore.setActiveAiModelId(modelId)
            }
        }
    }
    fun setAiStrength(percent: Int) {
        val bounded = percent.coerceIn(0, 100)
        aiStrengthPersistJob?.cancel()
        aiStrengthPersistJob = scope.launch {
            delay(250)
            settingsStore.setAiStrengthPercent(bounded)
        }
    }

    fun setAiStrengthPercent(percent: Int) = setAiStrength(percent)
    fun setPlayerPanelOpen(open: Boolean) = playbackEngine.setVideoEffectsBypassedByUi(open)
    fun setVividEnabled(enabled: Boolean) {
        scope.launch { settingsStore.setVividEnabled(enabled) }
    }
    fun setSharpenEnabled(enabled: Boolean) {
        scope.launch { settingsStore.setSharpenEnabled(enabled) }
    }
    fun setSharpnessPercent(percent: Int) {
        val bounded = percent.coerceIn(0, 100)
        val playback = playbackEngine.stateFlow.value
        playbackEngine.setVideoEnhancements(
            playback.vividEnabled,
            playback.sharpenEnabled,
            bounded,
            playback.upscaleEnabled,
        )
        sharpnessPersistJob?.cancel()
        sharpnessPersistJob = scope.launch {
            delay(250)
            settingsStore.setSharpnessPercent(bounded)
        }
    }

    fun commitSharpnessPercent(percent: Int = playbackEngine.stateFlow.value.sharpnessPercent) {
        sharpnessPersistJob?.cancel()
        val bounded = percent.coerceIn(0, 100)
        scope.launch { settingsStore.setSharpnessPercent(bounded) }
    }
    fun setUpscaleEnabled(enabled: Boolean) {
        scope.launch { settingsStore.setUpscaleEnabled(enabled) }
    }
    fun setComparisonDivider(position: Float) = playbackEngine.setComparisonDivider(position.coerceIn(0f, 1f))
    fun setComparisonDividerY(position: Float) = playbackEngine.setComparisonDividerY(position.coerceIn(0f, 1f))
    fun toggleComparisonScrollAxis() {
        comparisonScrollVertical = !comparisonScrollVertical
        playbackEngine.setComparisonScrollVertical(comparisonScrollVertical)
    }
    fun toggleGesturesEnabled() {
        val enabled = !state.value.gesturesEnabled
        state.update { it.copy(gesturesEnabled = enabled, gestureSettings = it.gestureSettings.copy(gesturesEnabled = enabled)) }
        scope.launch { settingsStore.setGesturesEnabled(enabled) }
    }
    fun retryPlayback() = playbackEngine.retryCurrent()

    fun toggleControlsLock() {
        state.update { it.copy(isControlsLocked = !it.isControlsLocked, isQueueDrawerOpen = false) }
    }

    fun toggleQueueDrawer() {
        state.update { if (it.isControlsLocked) it else it.copy(isQueueDrawerOpen = !it.isQueueDrawerOpen) }
    }
}
