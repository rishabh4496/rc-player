package com.rcplayer.app.ui.player

import com.rcplayer.app.core.contracts.*
import com.rcplayer.app.core.model.*
import com.rcplayer.app.ui.lab.MemorySettings
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class PlayerViewModelTest {
    private val videos = listOf("1", "2", "3").map {
        VideoItem(it, it, "file:///$it", if (it == "1") MediaSourceType.SMB else MediaSourceType.LOCAL)
    }
    private val store = MemorySettings()
    private val playlist = object : PlaylistController {
        override val queueFlow = MutableStateFlow(PlaybackQueue(videos, 0))
        override fun selectIndex(index: Int): VideoItem? {
            if (index !in videos.indices) return null
            queueFlow.value = queueFlow.value.copy(currentIndex = index)
            return videos[index]
        }
        override fun next() = selectIndex(queueFlow.value.currentIndex + 1)
        override fun previous() = selectIndex(queueFlow.value.currentIndex - 1)
        override fun peekNext() = queueFlow.value.nextItem
        override fun markItemFailed(itemId: String, reason: String) {
            val q = queueFlow.value
            queueFlow.value = q.copy(failedItemReasons = q.failedItemReasons + (itemId to reason))
        }
        override fun setQueue(items: List<VideoItem>, startIndex: Int) = error("unused")
        override fun enqueue(item: VideoItem) = error("unused")
        override fun removeAt(index: Int) = error("unused")
    }
    private val engine = object : PlaybackEngine {
        override val stateFlow = MutableStateFlow(PlaybackState(videos.first(), durationMs = 10000))
        private fun update(change: PlaybackState.() -> PlaybackState) {
            stateFlow.value = stateFlow.value.change()
        }
        override fun next() { playlist.next()?.let { stateFlow.value = PlaybackState(it) } }
        override fun previous() { playlist.previous()?.let { stateFlow.value = PlaybackState(it) } }
        override fun selectQueueIndex(index: Int) {
            playlist.selectIndex(index)?.let { stateFlow.value = PlaybackState(it) }
        }
        override fun retryCurrent() = update { copy(errorMessage = null, isBuffering = true) }
        override fun setSpeed(speed: Float) = update { copy(speed = speed) }
        override fun setResizeMode(mode: ResizeMode) = update { copy(resizeMode = mode) }
        override fun seekTo(positionMs: Long) = update { copy(positionMs = positionMs) }
        override fun seekBy(deltaMs: Long) = seekTo(stateFlow.value.positionMs + deltaMs)
        override fun playPause() = update { copy(isPlaying = !isPlaying) }
        override fun selectAudioTrack(option: TrackOption) = update { copy(audioTracks = listOf(option)) }
        override fun selectSubtitleTrack(option: TrackOption?) = update { copy(subtitleTracks = listOfNotNull(option)) }
        override fun setHdrPreference(preference: HdrModePreference) = error("unused")
        override fun setAiEnhancement(model: AiModelSpec?, shaderSource: String?, strengthPercent: Int) = Unit
        override fun loadQueue(items: List<VideoItem>, startIndex: Int, startPositionMs: Long) = error("unused")
        override fun release() = error("unused")
    }
    private val requests = mutableListOf<Long>()
    private val frames = object : ThumbnailProvider {
        override suspend fun getThumbnail(item: VideoItem) = item.id.toByteArray()
        override suspend fun getScrubFrame(item: VideoItem, positionMs: Long): ByteArray {
            requests += positionMs
            delay(50)
            return byteArrayOf(positionMs.toByte())
        }
        override fun clear() = Unit
    }
    private fun TestScope.player() = PlayerViewModel(engine, playlist, frames, store, backgroundScope)
        .also { runCurrent() }

    @Test fun navigationRefreshesUpNextAndClosesDrawerOnSelection() = runTest {
        val vm = player()
        assertArrayEquals("2".toByteArray(), vm.uiState.value.upNextThumbnail)
        vm.playNext()
        runCurrent()
        assertArrayEquals("3".toByteArray(), vm.uiState.value.upNextThumbnail)
        vm.playPrevious()
        runCurrent()
        assertEquals(0, vm.uiState.value.queue.currentIndex)
        vm.toggleQueueDrawer()
        runCurrent()
        assertTrue(vm.uiState.value.isQueueDrawerOpen)
        vm.selectQueueIndex(2)
        runCurrent()
        assertFalse(vm.uiState.value.isQueueDrawerOpen)
        assertEquals(videos.last(), vm.uiState.value.playback.currentItem)
        assertNull(vm.uiState.value.upNextThumbnail)
    }

    @Test fun midStreamDisconnectAndMissingLocalFileAllowRetryAndSkip() = runTest {
        val vm = player()
        for ((index, message) in listOf("SMB disconnected", "File unavailable").withIndex()) {
            val failed = PlaybackState(videos[index], positionMs = 5000, errorMessage = message)
            engine.stateFlow.value = failed
            runCurrent()
            assertEquals(message, vm.uiState.value.playback.errorMessage)
            vm.retryPlayback()
            runCurrent()
            assertNull(vm.uiState.value.playback.errorMessage)
            assertEquals(videos[index], vm.uiState.value.playback.currentItem)
            engine.stateFlow.value = failed
            runCurrent()
            vm.playNext()
            runCurrent()
            assertEquals(videos[index + 1], vm.uiState.value.queue.currentItem)
            assertEquals(message, vm.uiState.value.queue.failedItemReasons[videos[index].id])
            assertNull(vm.uiState.value.playback.errorMessage)
        }
    }

    @Test fun lockClosesDrawerAndPreventsReopeningUntilUnlocked() = runTest {
        val vm = player()
        vm.toggleQueueDrawer()
        vm.toggleControlsLock()
        vm.toggleQueueDrawer()
        assertTrue(vm.uiState.value.isControlsLocked)
        assertFalse(vm.uiState.value.isQueueDrawerOpen)
        vm.toggleControlsLock()
        vm.toggleQueueDrawer()
        assertTrue(vm.uiState.value.isQueueDrawerOpen)
    }

    @Test fun changingVideoDropsPendingPreview() = runTest {
        val vm = player()
        vm.onScrubPreview(50)
        runCurrent()
        assertEquals(listOf(50L), requests)
        vm.playNext()
        advanceTimeBy(100)
        assertNull(vm.uiState.value.scrubPositionMs)
        assertNull(vm.uiState.value.scrubPreviewBytes)
    }

    @Test fun cyclesResizeSpeedAndSelectsTracks() = runTest {
        val vm = player()
        for (mode in listOf(ResizeMode.FILL, ResizeMode.ZOOM, ResizeMode.CINEMA_21_9, ResizeMode.STRETCH, ResizeMode.FIT)) {
            vm.cycleResizeMode()
            runCurrent()
            assertEquals(mode, vm.uiState.value.playback.resizeMode)
        }
        for (speed in listOf(1.25f, 1.5f, 2f, .5f, .75f, 1f)) {
            vm.cycleSpeed()
            runCurrent()
            assertEquals(speed, vm.uiState.value.playback.speed)
        }
        val track = TrackOption(1, 2, "English")
        vm.selectAudioTrack(track)
        vm.selectSubtitleTrack(track)
        runCurrent()
        assertEquals(track, vm.uiState.value.playback.audioTracks.single())
        assertEquals(track, vm.uiState.value.playback.subtitleTracks.single())
        vm.selectSubtitleTrack(null)
        runCurrent()
        assertTrue(vm.uiState.value.playback.subtitleTracks.isEmpty())
    }

    @Test fun latestScrubWinsAndDisabledPreviewsSkipFrameReads() = runTest {
        val vm = player()
        vm.onScrubPreview(10)
        runCurrent()
        vm.onScrubPreview(30)
        advanceTimeBy(100)
        runCurrent()
        assertArrayEquals(byteArrayOf(30), vm.uiState.value.scrubPreviewBytes)
        vm.onScrubFinished(30)
        runCurrent()
        assertEquals(30L, vm.uiState.value.playback.positionMs)
        assertNull(vm.uiState.value.scrubPositionMs)
        store.setScrubPreviewEnabled(false)
        runCurrent()
        requests.clear()
        vm.onScrubPreview(40)
        advanceTimeBy(100)
        assertTrue(requests.isEmpty())
        assertNull(vm.uiState.value.scrubPreviewBytes)
        assertEquals(40L, vm.uiState.value.scrubPositionMs)
    }
}
