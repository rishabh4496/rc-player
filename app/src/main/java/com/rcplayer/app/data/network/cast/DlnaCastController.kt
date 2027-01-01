package com.rcplayer.app.data.network.cast

import com.rcplayer.app.core.model.VideoItem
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
        val previous = mutableState.value.renderer?.takeIf { mutableState.value.isCasting }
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
                val mediaUri = directHttpUrl(video.uri) ?: mediaServer.start(video)
                ensureActive()
                soap.setTransportUri(renderer, mediaUri, buildDidlLite(video, mediaUri, directHttpUrl(subtitleUri)))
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
            if (status == "STOPPED" || status == "NO_MEDIA_PRESENT") {
                // A TV reports this while it loads too, so one that has not started yet gets longer.
                if (++stopped >= if (started) STOPPED_LIMIT else LOADING_LIMIT) {
                    return end(if (started) null else "The TV could not play this video")
                }
                continue
            }
            stopped = 0
            if (status == "PLAYING" || status == "PAUSED_PLAYBACK") {
                started = true
                publish { copy(isPlaying = status == "PLAYING") }
            }
            position.getOrNull()?.let { info ->
                publish { copy(positionMs = info.positionMs, durationMs = info.durationMs.takeIf { it > 0 } ?: durationMs) }
            }
        }
    }

    private fun CoroutineScope.end(errorMessage: String?) {
        mediaServer.stop()
        publish { DlnaCastState(errorMessage = errorMessage) }
    }

    fun togglePlayback() {
        val renderer = mutableState.value.renderer ?: return
        val shouldPlay = !mutableState.value.isPlaying
        scope.launch {
            runCatching { if (shouldPlay) soap.play(renderer) else soap.pause(renderer) }
                .onSuccess { mutableState.update { it.copy(isPlaying = shouldPlay, errorMessage = null) } }
                .onFailure { error -> mutableState.update { it.copy(errorMessage = error.message ?: "TV playback control failed") } }
        }
    }

    fun seekTo(positionMs: Long) {
        val renderer = mutableState.value.renderer ?: return
        val target = positionMs.coerceIn(0L, mutableState.value.durationMs.takeIf { it > 0 } ?: Long.MAX_VALUE)
        mutableState.update { it.copy(positionMs = target) }
        scope.launch {
            runCatching { soap.seek(renderer, target) }
                .onFailure { error -> mutableState.update { it.copy(errorMessage = error.message ?: "TV seek failed") } }
        }
    }

    @Synchronized fun stop() {
        val renderer = mutableState.value.renderer
        replaceSession {
            // Even if another cast follows at once, this TV still has to be told.
            withContext(NonCancellable) {
                if (renderer != null) runCatching { soap.stop(renderer) }
                // A cast that was connecting may have started the server after it was stopped below.
                mediaServer.stop()
            }
        }
        mediaServer.stop()
        mutableState.value = DlnaCastState()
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
    }
}

private fun directHttpUrl(value: String?): String? = value?.let { raw ->
    runCatching { URL(raw).takeIf { it.protocol in listOf("http", "https") && it.host.isNotBlank() && it.userInfo == null }?.toString() }.getOrNull()
}
