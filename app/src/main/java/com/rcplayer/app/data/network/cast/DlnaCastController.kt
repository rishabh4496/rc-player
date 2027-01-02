package com.rcplayer.app.data.network.cast

import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.channels.Channel
import com.rcplayer.app.core.model.VideoItem
import com.rcplayer.app.data.network.server.CastMediaUrls
import java.net.URL
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class DlnaCastState(
    val isScanning: Boolean = false,
    val scanComplete: Boolean = false,
    val isConnecting: Boolean = false,
    val devices: List<DlnaRenderer> = emptyList(),
    val renderer: DlnaRenderer? = null,
    val isCasting: Boolean = false,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val errorMessage: String? = null,
    /** The queue item the TV has, or is being sent. */
    val itemId: String? = null,
) {
    val hasScanned: Boolean get() = scanComplete && !isScanning
}

fun interface CastPlaybackCompletionHandler {
    /**
     * Called when the renderer finishes playing [completedItemId].
     * Return true if the caller started a new cast session to continue the queue.
     */
    fun onPlaybackCompleted(renderer: DlnaRenderer, completedItemId: String?): Boolean
}

class DlnaCastController(
    private val scanner: () -> List<DlnaRenderer>,
    private val mediaServer: CastMediaServer,
    private val soap: DlnaSoapClient = DlnaSoapClient(),
    private val pollIntervalMs: Long = 1_500,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutableState = MutableStateFlow(DlnaCastState())
    val state = mutableState.asStateFlow()
    private var session: Job = Job().apply { complete() }
    @Volatile private var completionHandler: CastPlaybackCompletionHandler? = null

    private class Command<T>(val renderer: DlnaRenderer, val session: Job, val value: T)

    private val seeks = Channel<Command<Long>>(Channel.CONFLATED)
    private val playChanges = Channel<Command<Boolean>>(Channel.CONFLATED)

    init {
        val oneAtATime = Mutex()
        scope.launch {
            for (seek in seeks) oneAtATime.withLock {
                if (!seek.session.isCancelled) {
                    runCatching { soap.seek(seek.renderer, seek.value) }
                        .onFailure { error -> updateIfStillOn(seek) { copy(errorMessage = error.message ?: "TV seek failed") } }
                }
            }
        }
        scope.launch {
            for (change in playChanges) oneAtATime.withLock {
                if (!change.session.isCancelled) {
                    runCatching { if (change.value) soap.play(change.renderer) else soap.pause(change.renderer) }
                        .onSuccess { updateIfStillOn(change) { copy(isPlaying = change.value, errorMessage = null) } }
                        .onFailure { error ->
                            updateIfStillOn(change) {
                                copy(isPlaying = !change.value, errorMessage = error.message ?: "TV playback control failed")
                            }
                        }
                }
            }
        }
    }

    fun setPlaybackCompletionHandler(handler: CastPlaybackCompletionHandler?) {
        completionHandler = handler
    }

    fun scan() {
        if (mutableState.value.isScanning) return
        mutableState.update { it.copy(isScanning = true, scanComplete = false, devices = emptyList(), errorMessage = null) }
        scope.launch {
            try {
                val devices = scanner()
                mutableState.update { it.copy(isScanning = false, scanComplete = true, devices = devices) }
            } catch (error: Exception) {
                mutableState.update {
                    it.copy(
                        isScanning = false,
                        scanComplete = true,
                        devices = emptyList(),
                        errorMessage = error.message ?: "Could not scan this network for TVs.",
                    )
                }
            }
        }
    }

    /** Sends [video] to the TV, replacing whatever was being cast, then follows the TV until it ends. */
    @Synchronized fun cast(renderer: DlnaRenderer, video: VideoItem, positionMs: Long, subtitleUri: String?) {
        val previous = mutableState.value.renderer?.takeIf { mutableState.value.isCasting || mutableState.value.isConnecting }
        // Set at once, so a stop or a second tap straight after this one already sees the TV.
        mutableState.update {
            it.copy(
                isConnecting = true, renderer = renderer, itemId = video.id, errorMessage = null,
                positionMs = positionMs.coerceAtLeast(0), durationMs = video.durationMs,
            )
        }
        replaceSession {
            ensureActive()
            try {
                // Some TVs refuse a new address while one is playing; another TV must stop anyway.
                previous?.let { runCatching { soap.stop(it) } }
                ensureActive()
                val directVideo = directHttpUrl(video.uri)
                val directSubtitle = directHttpUrl(subtitleUri)
                val hostedSubtitleUri = subtitleUri?.takeIf { directSubtitle == null }
                val hosted = if (directVideo == null || hostedSubtitleUri != null) {
                    mediaServer.start(video.takeIf { directVideo == null }, hostedSubtitleUri, fallbackItem = video)
                } else {
                    mediaServer.stop()
                    CastMediaUrls(null, null)
                }
                val mediaUri = directVideo ?: hosted.videoUrl ?: error("No castable video URL available")
                val resolvedSubtitleUrl = directSubtitle ?: hosted.subtitleUrl
                ensureActive()
                soap.setTransportUri(renderer, mediaUri, buildDidlLite(video, mediaUri, resolvedSubtitleUrl))
                ensureActive()
                soap.play(renderer)
                publish {
                    copy(
                        isConnecting = false,
                        isCasting = true,
                        isPlaying = true,
                        positionMs = positionMs.coerceAtLeast(0),
                        durationMs = video.durationMs,
                    )
                }
                if (positionMs > 0) resume(renderer, positionMs)
                follow(renderer)
            } catch (error: Exception) {
                ensureActive()
                mediaServer.stop()
                publish {
                    copy(
                        isConnecting = false,
                        isCasting = false,
                        isPlaying = false,
                        errorMessage = error.message ?: "Could not start casting to this TV.",
                    )
                }
            }
        }
    }

    /** TVs often refuse to seek until the video has loaded, and playing from the start beats failing. */
    private suspend fun CoroutineScope.resume(renderer: DlnaRenderer, positionMs: Long) {
        repeat(SEEK_ATTEMPTS) {
            ensureActive()
            if (runCatching { soap.seek(renderer, positionMs) }.isSuccess) return
            delay(pollIntervalMs)
        }
        publish { copy(errorMessage = "The TV could not resume where you left off") }
    }

    /** Keeps the phone in step with what the TV (or its remote) is doing. */
    private suspend fun CoroutineScope.follow(renderer: DlnaRenderer) {
        var started = false
        var stopped = 0
        var unanswered = 0
        var lastPositionMs = mutableState.value.positionMs.coerceAtLeast(0L)
        var effectiveDurationMs = mutableState.value.durationMs.coerceAtLeast(0L)
        while (isActive) {
            delay(pollIntervalMs)
            val transport = runCatching { soap.getTransportState(renderer) }
            val position = runCatching { soap.getPositionInfo(renderer) }
            ensureActive()
            if (transport.isFailure && position.isFailure) {
                if (++unanswered >= UNANSWERED_LIMIT) return end("Lost the connection to the TV")
                continue
            }
            unanswered = 0
            val status = transport.getOrNull()
            val posInfo = position.getOrNull()
            if (posInfo != null) {
                if (posInfo.durationMs > 0) effectiveDurationMs = posInfo.durationMs
                if (status == "PLAYING" || status == "PAUSED_PLAYBACK" || posInfo.positionMs > 0) {
                    lastPositionMs = posInfo.positionMs
                }
            }
            if (status == "STOPPED" || status == "NO_MEDIA_PRESENT") {
                if (posInfo != null && posInfo.positionMs > 0) {
                    publish { copy(positionMs = posInfo.positionMs, durationMs = posInfo.durationMs.takeIf { it > 0 } ?: durationMs) }
                }
                // A TV reports this while it loads too, so one that has not started yet gets longer.
                if (++stopped >= if (started) STOPPED_LIMIT else LOADING_LIMIT) {
                    if (started && isEndOfVideo(lastPositionMs, effectiveDurationMs)) {
                        val completedId = mutableState.value.itemId
                        val continued = runCatching {
                            completionHandler?.onPlaybackCompleted(renderer, completedId) == true
                        }.getOrDefault(false)
                        if (continued || !isActive) return
                    }
                    return end(if (started) null else "The TV could not play this video")
                }
                continue
            }
            stopped = 0
            if (status == "PLAYING" || status == "PAUSED_PLAYBACK") {
                started = true
                publish { copy(isPlaying = status == "PLAYING") }
            }
            posInfo?.let { info ->
                publish { copy(positionMs = info.positionMs, durationMs = info.durationMs.takeIf { it > 0 } ?: durationMs) }
            }
        }
    }

    private fun isEndOfVideo(positionMs: Long, durationMs: Long): Boolean {
        if (durationMs <= 0L) return false
        val toleranceMs = minOf(END_TOLERANCE_MS, durationMs / 4)
        return positionMs >= (durationMs - toleranceMs).coerceAtLeast(0L)
    }

    private fun CoroutineScope.end(errorMessage: String?) {
        mediaServer.stop()
        publish { idle(errorMessage) }
    }

    /** The banner closes for good; a dismissal held by the screen came back whenever it was redrawn. */
    fun dismissError() = mutableState.update { it.copy(errorMessage = null) }

    @Synchronized fun togglePlayback() {
        val renderer = mutableState.value.renderer ?: return
        val shouldPlay = !mutableState.value.isPlaying
        // Shown at once, so a second tap asks for the opposite rather than the same thing again.
        mutableState.update { it.copy(isPlaying = shouldPlay) }
        playChanges.trySend(Command(renderer, session, shouldPlay))
    }

    @Synchronized fun seekTo(positionMs: Long) {
        val renderer = mutableState.value.renderer ?: return
        val target = positionMs.coerceIn(0L, mutableState.value.durationMs.takeIf { it > 0 } ?: Long.MAX_VALUE)
        mutableState.update { it.copy(positionMs = target) }
        seeks.trySend(Command(renderer, session, target))
    }

    // A TV can answer long after casting to it ended; that answer must not change what is on screen.
    private fun updateIfStillOn(command: Command<*>, change: DlnaCastState.() -> DlnaCastState) {
        mutableState.update {
            if (!command.session.isCancelled && it.renderer == command.renderer) it.change() else it
        }
    }

    @Synchronized fun stop() {
        val renderer = mutableState.value.renderer
        replaceSession {
            // Even if another cast follows at once, this TV still has to be told.
            withContext(NonCancellable) {
                if (renderer != null) runCatching { soap.stop(renderer) }
                // Stop the HTTP server on the IO scope so callers on the main thread never block.
                mediaServer.stop()
            }
        }
        mutableState.update { it.idle() }
    }

    fun close() {
        scope.cancel()
        mediaServer.stop()
    }

    /** Runs [block] once the previous session has wound down, so TV commands never overlap. */
    private fun replaceSession(block: suspend CoroutineScope.() -> Unit) {
        val previous = session
        previous.cancel()
        session = scope.launch {
            withContext(NonCancellable) { previous.join() }
            block()
        }
    }

    /** A cancelled session must not overwrite what the session replacing it reports. */
    private fun CoroutineScope.publish(change: DlnaCastState.() -> DlnaCastState) {
        mutableState.update { if (isActive) it.change() else it }
    }

    private companion object {
        const val SEEK_ATTEMPTS = 4
        const val STOPPED_LIMIT = 2
        const val LOADING_LIMIT = 10
        const val UNANSWERED_LIMIT = 8
        const val END_TOLERANCE_MS = 5_000L
    }
}

private fun directHttpUrl(value: String?): String? = value?.let { raw ->
    runCatching { URL(raw).takeIf { it.protocol in listOf("http", "https") && it.host.isNotBlank() && it.userInfo == null }?.toString() }.getOrNull()
}

/** Casting over, but the TVs that were found stay listed, ready to be picked again. */
private fun DlnaCastState.idle(errorMessage: String? = null) =
    DlnaCastState(isScanning = isScanning, scanComplete = scanComplete, devices = devices, errorMessage = errorMessage)
