package com.rcplayer.app.data.network.cast

import com.rcplayer.app.core.model.VideoItem
import java.net.URL
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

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
) {
    val hasScanned: Boolean get() = scanComplete && !isScanning
}

class DlnaCastController(
    private val discovery: DlnaRendererDiscovery,
    private val mediaServer: CastMediaServer,
    private val soap: DlnaSoapClient = DlnaSoapClient(),
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutableState = MutableStateFlow(DlnaCastState())
    val state = mutableState.asStateFlow()
    private var poll: Job? = null

    fun scan() {
        if (mutableState.value.isScanning) return
        mutableState.value = mutableState.value.copy(isScanning = true, scanComplete = false, devices = emptyList(), errorMessage = null)
        scope.launch {
            try {
                val devices = discovery.scan()
                mutableState.value = mutableState.value.copy(isScanning = false, scanComplete = true, devices = devices)
            } catch (error: Exception) {
                mutableState.value = mutableState.value.copy(
                    isScanning = false,
                    scanComplete = true,
                    devices = emptyList(),
                    errorMessage = error.message ?: "Could not scan this network for TVs.",
                )
            }
        }
    }

    fun cast(renderer: DlnaRenderer, video: VideoItem, positionMs: Long, subtitleUri: String?) {
        poll?.cancel()
        mutableState.value = mutableState.value.copy(isConnecting = true, renderer = renderer, errorMessage = null)
        scope.launch {
            try {
                val mediaUri = directHttpUrl(video.uri) ?: mediaServer.start(video)
                soap.setTransportUri(renderer, mediaUri, buildDidlLite(video, mediaUri, directHttpUrl(subtitleUri)))
                soap.play(renderer)
                if (positionMs > 0) soap.seek(renderer, positionMs)
                mutableState.value = mutableState.value.copy(
                    renderer = renderer,
                    isConnecting = false,
                    isCasting = true,
                    isPlaying = true,
                    positionMs = positionMs.coerceAtLeast(0),
                    durationMs = video.durationMs,
                    errorMessage = null,
                )
                poll = scope.launch {
                    while (mutableState.value.isCasting && mutableState.value.renderer == renderer) {
                        runCatching { soap.getPositionInfo(renderer) }.getOrNull()?.let { info ->
                            mutableState.value = mutableState.value.copy(
                                positionMs = info.positionMs,
                                durationMs = info.durationMs.takeIf { it > 0 } ?: mutableState.value.durationMs,
                            )
                        }
                        delay(1_500)
                    }
                }
            } catch (error: Exception) {
                mediaServer.stop()
                mutableState.value = mutableState.value.copy(
                    isConnecting = false,
                    isCasting = false,
                    isPlaying = false,
                    errorMessage = error.message ?: "Could not start casting to this TV.",
                )
            }
        }
    }

    fun togglePlayback() {
        val renderer = mutableState.value.renderer ?: return
        val shouldPlay = !mutableState.value.isPlaying
        scope.launch {
            runCatching { if (shouldPlay) soap.play(renderer) else soap.pause(renderer) }
                .onSuccess { mutableState.value = mutableState.value.copy(isPlaying = shouldPlay, errorMessage = null) }
                .onFailure { mutableState.value = mutableState.value.copy(errorMessage = it.message ?: "TV playback control failed") }
        }
    }

    fun seekTo(positionMs: Long) {
        val renderer = mutableState.value.renderer ?: return
        val target = positionMs.coerceIn(0L, mutableState.value.durationMs.takeIf { it > 0 } ?: Long.MAX_VALUE)
        mutableState.value = mutableState.value.copy(positionMs = target)
        scope.launch {
            runCatching { soap.seek(renderer, target) }
                .onFailure { mutableState.value = mutableState.value.copy(errorMessage = it.message ?: "TV seek failed") }
        }
    }

    fun stop() {
        val renderer = mutableState.value.renderer
        poll?.cancel()
        poll = null
        mediaServer.stop()
        mutableState.value = DlnaCastState()
        scope.launch {
            if (renderer != null) runCatching { soap.stop(renderer) }
        }
    }

    fun close() {
        poll?.cancel()
        mediaServer.stop()
        scope.cancel()
    }
}

private fun directHttpUrl(value: String?): String? = value?.let { raw ->
    runCatching { URL(raw).takeIf { it.protocol in listOf("http", "https") && it.host.isNotBlank() && it.userInfo == null }?.toString() }.getOrNull()
}
