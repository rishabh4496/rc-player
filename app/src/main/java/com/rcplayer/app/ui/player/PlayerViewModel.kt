package com.rcplayer.app.ui.player

import com.rcplayer.app.core.contracts.*
import com.rcplayer.app.core.model.*
import com.rcplayer.app.data.network.cast.DlnaCastController
import com.rcplayer.app.data.network.cast.DlnaCastState
import com.rcplayer.app.data.network.cast.DlnaRenderer
import kotlin.math.abs
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

data class PlayerUiState(
    val playback: PlaybackState,
    val queue: PlaybackQueue,
    val scrubPreviewEnabled: Boolean = false,
    val scrubPositionMs: Long? = null,
    val scrubOriginMs: Long? = null,
    val scrubPreviewBytes: ByteArray? = null,
    /** A forward or back control is held down and the picture is running through the video. */
    val isHoldSeeking: Boolean = false,
    /** The person is seeking, or just was: only the timeline stays on screen. */
    val isSeeking: Boolean = false,
    /** The scrub wants a thumbnail over the timeline; a swipe or a hold shows its frames on the video. */
    val scrubThumbnails: Boolean = true,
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
    /** The last search finished and matched nothing. */
    val subtitleSearchEmpty: Boolean = false,
    val downloadingSubtitleId: String? = null,
    val gesturesEnabled: Boolean = true,
    val gestureSettings: PlayerSettings = PlayerSettings(),
    val comparisonScrollVertical: Boolean = false,
)

private const val AUDIO_SAVE_DEBOUNCE_MS = 250L
internal const val HOLD_SEEK_INTERVAL_MS = 200L
private const val HOLD_SEEK_END_MARGIN_MS = 1_000L
/** How long the timeline stays by itself after the last seek. */
internal const val SEEK_VIEW_LINGER_MS = 1_200L

class PlayerViewModel(
    private val playbackEngine: PlaybackEngine,
    private val playlistController: PlaylistController,
    private val thumbnailProvider: ThumbnailProvider,
    private val settingsStore: SettingsStore,
    private val scope: CoroutineScope,
    private val aiModelManager: AiModelManager? = null,
    private val onlineSubtitleService: OnlineSubtitleSearchService? = null,
    private val castController: DlnaCastController? = null,
    private val localSubtitleSidecarProvider: suspend (VideoItem) -> String? = { null },
) {
    companion object {
        /** The one list of speeds, shared by the speed panel and the keyboard. */
        val speeds = listOf(.5f, .75f, 1f, 1.25f, 1.5f, 2f, 3f, 4f)
    }

    internal val keyboard = PlayerKeyboard()

    private val state = MutableStateFlow(PlayerUiState(playbackEngine.stateFlow.value, playlistController.queueFlow.value))
    val uiState = state.asStateFlow()
    val castState: StateFlow<DlnaCastState> = castController?.state ?: MutableStateFlow(DlnaCastState())
    /**
     * Where the timeline stands: the phone's position, or while casting the TV's. A TV is only sent
     * the seek at the end of a scrub, so until then the timeline shows where the scrub has got to.
     */
    val positionMs: StateFlow<Long> = if (castController == null) playbackEngine.positionMsFlow else
        combine(playbackEngine.positionMsFlow, castState, state.map { it.scrubPositionMs }) { local, cast, scrub ->
            if (cast.isCasting) scrub ?: cast.positionMs else local
        }.stateIn(scope, SharingStarted.Eagerly, playbackEngine.positionMsFlow.value)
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
    private var subtitleSearchJob: Job? = null
    private var subtitleDownloadJob: Job? = null
    private var localSubtitleLookupJob: Job? = null
    private var subtitleSearchGeneration = 0L
    private var comparisonScrollVertical = false
    @Volatile private var externalSubtitleItemId: String? =
        playbackEngine.stateFlow.value.currentItem?.id?.takeIf { playbackEngine.stateFlow.value.externalSubtitleUri != null }
    @Volatile private var lastObservedExternalSubtitleUri: String? =
        playbackEngine.stateFlow.value.externalSubtitleUri
    @Volatile private var subtitleDisabledItemId: String? = null
    @Volatile private var subtitleExplicitlySelectedItemId: String? = null
    @Volatile private var lastCastSubtitle: Pair<String, String?>? = null
    @Volatile private var castSubtitleOverride: Pair<String, String?>? = null
    @Volatile private var castSidecarSelection: Triple<String, TrackOption, String>? = null

    init {
        castController?.setPlaybackCompletionHandler(::advanceCastQueue)
        scope.launch {
            settingsStore.settingsFlow.map { it.resizeMode }.distinctUntilChanged().collect(playbackEngine::setResizeMode)
        }
        scope.launch {
            state.map { it.sleepTimerEndOfVideo }.distinctUntilChanged().collect(playbackEngine::setPauseAtEndOfItem)
        }
        scope.launch {
            playbackEngine.stateFlow.collect { playback ->
                val id = playback.currentItem?.id
                val reason = playback.errorMessage
                val queue = playlistController.queueFlow.value
                val previousId = state.value.playback.currentItem?.id
                if (previousId != id) {
                    // Pinch zoom belongs to the video it was made on.
                    resetZoomPan()
                    subtitleSearchGeneration++
                    subtitleSearchJob?.cancel()
                    subtitleDownloadJob?.cancel()
                    localSubtitleLookupJob?.cancel()
                    subtitleDisabledItemId = null
                    subtitleExplicitlySelectedItemId = null
                    castSubtitleOverride = null
                    castSidecarSelection = null
                    if (playback.externalSubtitleUri != null && playback.externalSubtitleUri != lastObservedExternalSubtitleUri) {
                        externalSubtitleItemId = id
                    }
                    playback.currentItem?.takeIf { it.sourceType == MediaSourceType.LOCAL && it.subtitleUri == null }?.let { item ->
                        localSubtitleLookupJob = scope.launch {
                            val uri = runCatching { localSubtitleSidecarProvider(item) }.getOrNull() ?: return@launch
                            if (playbackEngine.stateFlow.value.currentItem?.id == item.id &&
                                playbackEngine.stateFlow.value.externalSubtitleUri == null &&
                                subtitleDisabledItemId != item.id &&
                                subtitleExplicitlySelectedItemId != item.id
                            ) {
                                loadExternalSubtitle(uri)
                            }
                        }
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
                    playback.itemEndPauses != state.value.playback.itemEndPauses ||
                        playback.currentItem == null ||
                        (playback.durationMs > 0L && playback.positionMs >= playback.durationMs && !playback.isPlaying)
                    )
                if (shouldFinishEndOfVideoTimer) {
                    pauseForSleepTimer()
                    sleepTimerJob?.cancel()
                }
                state.update {
                    val itemChanged = playback.currentItem?.id != it.playback.currentItem?.id
                    val playbackForUi = if (itemChanged) playback else playback.copy(positionMs = it.playback.positionMs)
                    if (itemChanged) {
                        it.copy(
                            playback = playbackForUi,
                            scrubPositionMs = null,
                            scrubOriginMs = null,
                            scrubPreviewBytes = null,
                            isHoldSeeking = false,
                            isSeeking = false,
                            onlineSubtitles = emptyList(),
                            isSearchingSubtitles = false,
                            subtitleSearchError = null,
                            subtitleSearchEmpty = false,
                            downloadingSubtitleId = null,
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
            // Without a thumbnail on screen, fetching one would only compete with the player's decoder.
            state.map { if (it.scrubPreviewEnabled && it.scrubThumbnails && it.scrubPositionMs != null) it.playback.currentItem else null }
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
        holdSeekJob?.cancel()
        holdSeekJob = null
        seekViewJob?.cancel()
        sleepTimerJob?.cancel()
        stopCasting()
        playbackEngine.stopPlayback()
        // A lock, zoom or brightness override belongs to this viewing, not the next video.
        resetZoomPan()
        setSessionBrightness(null)
        state.update {
            it.copy(
                isControlsLocked = false,
                scrubPositionMs = null,
                scrubOriginMs = null,
                scrubPreviewBytes = null,
                isHoldSeeking = false,
                isSeeking = false,
                sleepTimerRemainingSec = null,
                sleepTimerDurationMinutes = null,
                sleepTimerEndOfVideo = false,
                isQueueDrawerOpen = false,
            )
        }
    }
    fun seekTo(positionMs: Long) {
        stopHoldSeek()
        enterSeekView()
        if (castState.value.isCasting) castController?.seekTo(positionMs) else playbackEngine.seekTo(positionMs)
        settleSeekView()
    }
    fun seekBy(deltaMs: Long) {
        stopHoldSeek()
        enterSeekView()
        if (castState.value.isCasting) castController?.seekTo(castState.value.positionMs + deltaMs)
        else playbackEngine.seekBy(deltaMs)
        settleSeekView()
    }

    private var seekViewJob: Job? = null

    private fun enterSeekView() {
        seekViewJob?.cancel()
        state.update { it.copy(isSeeking = true) }
    }

    private fun settleSeekView() {
        seekViewJob?.cancel()
        seekViewJob = scope.launch {
            delay(SEEK_VIEW_LINGER_MS)
            state.update { it.copy(isSeeking = false) }
        }
    }

    /** A tap asks for the controls back before the seek view has run out. */
    fun endSeekView() {
        seekViewJob?.cancel()
        state.update { it.copy(isSeeking = false) }
    }

    private var holdSeekJob: Job? = null
    private var holdSeekForward = true
    private var holdSeekElapsedMs = 0L

    /**
     * Runs through the video with progressive acceleration until [stopHoldSeek], drawing each
     * picture on the way. Starts gentle and speeds up the longer the key or button is held,
     * scaled by the user's seek sensitivity setting.
     */
    fun startHoldSeek(forward: Boolean) {
        val reversingDirection = holdSeekJob?.isActive == true && holdSeekForward != forward
        holdSeekForward = forward
        if (reversingDirection) {
            holdSeekElapsedMs = 0L
            return
        }
        if (holdSeekJob?.isActive == true || state.value.playback.currentItem == null) return
        holdSeekJob = null
        holdSeekElapsedMs = 0L
        state.update { it.copy(isHoldSeeking = true) }
        beginScrub(thumbnails = false)
        var target = state.value.scrubPositionMs ?: return
        var lastDirection = holdSeekForward
        holdSeekJob = scope.launch {
            var firstTick = true
            // Null once the video has changed under the hold.
            while (state.value.scrubPositionMs != null) {
                if (holdSeekForward != lastDirection) {
                    lastDirection = holdSeekForward
                    holdSeekElapsedMs = 0L
                } else if (!firstTick) {
                    holdSeekElapsedMs += HOLD_SEEK_INTERVAL_MS
                }
                firstTick = false
                val cast = castState.value
                val duration = if (cast.isCasting) cast.durationMs else state.value.playback.durationMs
                val sensitivityPercent = state.value.gestureSettings.seekSensitivityPercent
                val step = PlayerGestureMath.holdSeekStepMs(
                    elapsedHoldMs = holdSeekElapsedMs,
                    sensitivityPercent = sensitivityPercent,
                    durationMs = duration,
                )
                target = if (holdSeekForward) {
                    // Stop just short of the end, so letting go does not skip to the next video.
                    val end = if (duration > 0) duration - HOLD_SEEK_END_MARGIN_MS else Long.MAX_VALUE
                    minOf(target + step, maxOf(end, target))
                } else {
                    maxOf(target - step, 0L)
                }
                updateScrub(target)
                delay(HOLD_SEEK_INTERVAL_MS)
            }
        }
    }

    /** Lands on the exact position reached. Safe to call when nothing is held. */
    fun stopHoldSeek() {
        val job = holdSeekJob ?: return
        holdSeekJob = null
        holdSeekElapsedMs = 0L
        job.cancel()
        if (!state.value.isHoldSeeking) return
        state.value.scrubPositionMs?.let(::finishScrub)
        state.update { it.copy(isHoldSeeking = false) }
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
            castController?.cast(renderer, video, 0L, subtitleUri)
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
        // The TV just finished the video the sleep timer was waiting for. The phone's own player is
        // paused while casting, so nothing else would notice and the queue would carry on.
        if (state.value.sleepTimerEndOfVideo) {
            sleepTimerJob?.cancel()
            state.update { it.copy(sleepTimerEndOfVideo = false, sleepTimerDurationMinutes = null) }
            return false
        }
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
        castSubtitleOverride?.takeIf { it.first == video.id }?.let { return it.second }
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
    fun dismissCastError() { castController?.dismissError() }
    fun seekCastTo(positionMs: Long) = castController?.seekTo(positionMs)
    fun stopCasting() {
        lastCastSubtitle = null
        castController?.stop()
    }

    fun onScrubPreview(positionMs: Long) {
        updateScrub(positionMs)
    }

    fun beginScrub(thumbnails: Boolean = true) {
        stopHoldSeek()
        enterSeekView()
        val castPosition = castState.value.takeIf { it.isCasting }?.positionMs
        if (castPosition == null) playbackEngine.beginScrub()
        val livePosition = castPosition ?: playbackEngine.positionMsFlow.value.coerceAtLeast(0L)
        state.update {
            it.copy(scrubPositionMs = livePosition, scrubOriginMs = livePosition, scrubPreviewBytes = null,
                scrubThumbnails = thumbnails)
        }
    }

    fun updateScrub(positionMs: Long) {
        if (!castState.value.isCasting) playbackEngine.updateScrub(positionMs)
        state.update { it.copy(scrubPositionMs = positionMs.coerceAtLeast(0L)) }
    }

    fun cancelScrub() {
        if (!castState.value.isCasting) playbackEngine.cancelScrub()
        state.update { it.copy(scrubPositionMs = null, scrubOriginMs = null, scrubPreviewBytes = null) }
        settleSeekView()
    }

    fun onScrubFinished(positionMs: Long) {
        finishScrub(positionMs)
    }

    fun finishScrub(positionMs: Long) {
        if (castState.value.isCasting) castController?.seekTo(positionMs) else playbackEngine.endScrub(positionMs)
        state.update { it.copy(scrubPositionMs = null, scrubOriginMs = null, scrubPreviewBytes = null) }
        settleSeekView()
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

    /**
     * Steps through the four MX-style modes; from a fixed ratio it goes back to Fit. With
     * [includeRatios] it steps through every size, for input that cannot long-press the button.
     */
    fun cycleResizeMode(includeRatios: Boolean = false) {
        val modes = ResizeMode.entries.filter { includeRatios || it.ratio == null }
        setResizeMode(modes[(modes.indexOf(playbackEngine.stateFlow.value.resizeMode) + 1) % modes.size])
    }

    fun setResizeMode(mode: ResizeMode) {
        playbackEngine.setResizeMode(mode)
        // A chosen size stays for the next video and the next start of the app.
        scope.launch { settingsStore.setResizeMode(mode) }
    }

    fun cycleSpeed() = setSpeed(speeds[(speeds.indexOf(playbackEngine.stateFlow.value.speed) + 1) % speeds.size])
    fun setSpeed(speed: Float) {
        // The TV plays at its own speed; changing the paused player here would only surprise later.
        if (castState.value.isCasting) return
        // A speed picked during a hold replaces the boost, so releasing must not undo it.
        if (state.value.isSpeedBoosted) state.update { it.copy(isSpeedBoosted = false) }
        playbackEngine.setSpeed(speed)
    }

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
                    pauseForSleepTimer()
                    state.update {
                        it.copy(sleepTimerRemainingSec = null, sleepTimerDurationMinutes = null, sleepTimerEndOfVideo = false)
                    }
                    break
                }
                state.update { it.copy(sleepTimerRemainingSec = next) }
            }
        }
    }

    // Pauses outright: a buffering video is not "playing" yet, and a cast one plays on the TV.
    private fun pauseForSleepTimer() {
        val cast = castState.value
        if (cast.isCasting && cast.isPlaying) castController?.togglePlayback()
        playbackEngine.pause()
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
        if (castState.value.isCasting) return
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

    private var boostSave: kotlinx.coroutines.Job? = null
    private var eqSave: kotlinx.coroutines.Job? = null

    fun setAudioBoostDb(db: Int) {
        val bounded = db.coerceIn(0, 15)
        playbackEngine.setAudioBoostDb(bounded)
        // Saved once the slider settles: each write is fed back to the player, and late ones from
        // earlier in the drag pulled the thumb backwards.
        boostSave?.cancel()
        boostSave = scope.launch {
            delay(AUDIO_SAVE_DEBOUNCE_MS)
            settingsStore.setAudioBoostDb(bounded)
        }
    }

    fun setComparisonMode(mode: ComparisonMode) = playbackEngine.setComparisonMode(mode)

    /** The state's position only moves on player events, so A and B are read from the player. */
    private fun positionNow(): Long {
        val playback = playbackEngine.stateFlow.value
        return playback.currentItem?.let { playbackEngine.livePositionMs(it.id) } ?: playback.positionMs
    }

    // The loop is run by the player on this device, so it cannot be set against what a TV is playing.
    fun setAbLoopStart() {
        if (!castState.value.isCasting) playbackEngine.setAbLoop(positionNow(), null)
    }

    fun setAbLoopEnd() {
        if (castState.value.isCasting) return
        val playback = playbackEngine.stateFlow.value
        val start = playback.abLoopStartMs ?: return
        val end = positionNow()
        if (end > start) playbackEngine.setAbLoop(start, end)
    }

    fun clearAbLoop() = playbackEngine.setAbLoop(null, null)

    fun setSubtitleSize(preset: SubtitleSizePreset) {
        scope.launch { settingsStore.setSubtitleSize(preset) }
    }

    fun setSeekSensitivityPercent(percent: Int) {
        val clamped = percent.coerceIn(
            PlayerGestureMath.MIN_SEEK_SENSITIVITY_PERCENT,
            PlayerGestureMath.MAX_SEEK_SENSITIVITY_PERCENT,
        )
        state.update {
            it.copy(
                gestureSettings = it.gestureSettings.copy(
                    seekSensitivityPercent = clamped,
                    seekSensitivity = GestureSensitivity.nearestForPercent(clamped),
                ),
            )
        }
        scope.launch { settingsStore.setSeekSensitivityPercent(clamped) }
    }

    fun setBackgroundAudioEnabled(enabled: Boolean) {
        scope.launch { settingsStore.setBackgroundAudioEnabled(enabled) }
    }

    fun setDecoderMode(mode: DecoderMode) {
        playbackEngine.setDecoderMode(mode)
        scope.launch { settingsStore.setDecoderMode(mode) }
    }

    fun selectEqPreset(preset: EqPreset) {
        // A band change still waiting to be saved would land after this and bring the custom curve back.
        eqSave?.cancel()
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
        eqSave?.cancel()
        eqSave = scope.launch {
            delay(AUDIO_SAVE_DEBOUNCE_MS)
            settingsStore.setEqPreset(EqPreset.CUSTOM, levels)
        }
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

    fun previewSubtitleStyle(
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
    }

    fun commitSubtitleStyle() {
        val current = state.value.subtitleStyle
        updateSubtitleStyle(
            current.textColorArgb,
            current.backgroundOpacity,
            current.edgeOutline,
            current.bottomPaddingFraction,
        )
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
        val itemId = playbackEngine.stateFlow.value.currentItem?.id
        subtitleSearchJob?.cancel()
        val generation = ++subtitleSearchGeneration
        subtitleSearchJob = scope.launch {
            state.update {
                it.copy(isSearchingSubtitles = true, subtitleSearchError = null, subtitleSearchEmpty = false,
                    onlineSubtitles = emptyList())
            }
            try {
                service.search(query, language)
                    .onSuccess { candidates ->
                        if (generation == subtitleSearchGeneration && playbackEngine.stateFlow.value.currentItem?.id == itemId) {
                            state.update { it.copy(onlineSubtitles = candidates, subtitleSearchEmpty = candidates.isEmpty()) }
                        }
                    }
                    .onFailure { error ->
                        if (generation == subtitleSearchGeneration && playbackEngine.stateFlow.value.currentItem?.id == itemId) {
                            state.update { it.copy(subtitleSearchError = error.message ?: "Subtitle search failed.") }
                        }
                    }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (generation == subtitleSearchGeneration && playbackEngine.stateFlow.value.currentItem?.id == itemId) {
                    state.update { it.copy(subtitleSearchError = error.message ?: "Subtitle search failed.") }
                }
            } finally {
                if (generation == subtitleSearchGeneration) {
                    state.update { it.copy(isSearchingSubtitles = false) }
                }
            }
        }
    }

    fun applyOnlineSubtitle(candidate: OnlineSubtitleCandidate) {
        val service = onlineSubtitleService
        if (service == null) {
            state.update { it.copy(subtitleSearchError = "Online subtitle downloads are unavailable.") }
            return
        }
        val itemId = playbackEngine.stateFlow.value.currentItem?.id ?: return
        subtitleDownloadJob?.cancel()
        subtitleDownloadJob = scope.launch {
            state.update { it.copy(subtitleSearchError = null, downloadingSubtitleId = candidate.id) }
            try {
                service.downloadToCache(candidate)
                    .onSuccess { file ->
                        if (playbackEngine.stateFlow.value.currentItem?.id == itemId) {
                            loadExternalSubtitle(file.toURI().toString())
                        }
                    }
                    .onFailure { error ->
                        if (playbackEngine.stateFlow.value.currentItem?.id == itemId) {
                            state.update { it.copy(subtitleSearchError = error.message ?: "Subtitle download failed.") }
                        }
                    }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (playbackEngine.stateFlow.value.currentItem?.id == itemId) {
                    state.update { it.copy(subtitleSearchError = error.message ?: "Subtitle download failed.") }
                }
            } finally {
                state.update {
                    if (it.downloadingSubtitleId == candidate.id) it.copy(downloadingSubtitleId = null) else it
                }
            }
        }
    }

    fun loadExternalSubtitle(uri: String, mimeType: String? = null) {
        subtitleDisabledItemId = null
        subtitleExplicitlySelectedItemId = null
        castSubtitleOverride = null
        castSidecarSelection = null
        externalSubtitleItemId = playbackEngine.stateFlow.value.currentItem?.id
        playbackEngine.loadExternalSubtitle(uri, mimeType)
    }
    fun selectAudioTrack(option: TrackOption) = playbackEngine.selectAudioTrack(option)
    fun selectSubtitleTrack(option: TrackOption?) {
        val playback = playbackEngine.stateFlow.value
        val currentItem = playback.currentItem
        val currentId = currentItem?.id
        val sidecarUri = playback.externalSubtitleUri?.takeIf { externalSubtitleItemId == currentId }
            ?: currentItem?.subtitleUri
        val selectedTrack = playback.subtitleTracks.firstOrNull { it.selected }
        if (currentId != null && sidecarUri != null && selectedTrack != null &&
            (castSidecarSelection?.first != currentId || castSidecarSelection?.third != sidecarUri)
        ) {
            castSidecarSelection = Triple(currentId, selectedTrack, sidecarUri)
        }
        val selectedSidecarUri = if (option == null) null else castSidecarSelection
            ?.takeIf { it.first == currentId && it.second == option && it.third == sidecarUri }
            ?.third
        castSubtitleOverride = currentId?.let { it to selectedSidecarUri }
        subtitleDisabledItemId = if (option == null) currentId else null
        subtitleExplicitlySelectedItemId = currentId
        playbackEngine.selectSubtitleTrack(option)
        syncCastSubtitle(playback)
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
        state.update { it.copy(comparisonScrollVertical = comparisonScrollVertical) }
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
