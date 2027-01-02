package com.rcplayer.app.ui.player

import com.rcplayer.app.core.contracts.*
import com.rcplayer.app.core.model.*
import com.rcplayer.app.data.network.cast.CastMediaServer
import com.rcplayer.app.data.network.cast.DlnaCastController
import com.rcplayer.app.data.network.cast.FakeRenderer
import com.rcplayer.app.data.network.cast.awaitTrue
import com.rcplayer.app.data.network.cast.localCastMediaServer
import com.rcplayer.app.ui.lab.MemorySettings
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class PlayerViewModelTest {
    private val videos = listOf("1", "2", "3").map {
        VideoItem(it, it, "file:///$it", if (it == "1") MediaSourceType.SMB else MediaSourceType.LOCAL, 60_000, 256)
    }
    private val memorySettings = MemorySettings()
    private val store = object : SettingsStore by memorySettings {
        override suspend fun setSubtitleSize(preset: SubtitleSizePreset) {
            memorySettings.settingsFlow.value = memorySettings.settingsFlow.value.copy(subtitleSize = preset)
        }
        override suspend fun setBackgroundAudioEnabled(enabled: Boolean) {
            memorySettings.settingsFlow.value = memorySettings.settingsFlow.value.copy(backgroundAudioEnabled = enabled)
        }
        override suspend fun setDecoderMode(mode: DecoderMode) {
            memorySettings.settingsFlow.value = memorySettings.settingsFlow.value.copy(decoderMode = mode)
        }
        override suspend fun setEqPreset(preset: EqPreset, bandLevelsMb: List<Int>) {
            memorySettings.settingsFlow.value = memorySettings.settingsFlow.value.copy(
                eqPreset = preset,
                eqBandLevelsMb = bandLevelsMb,
            )
        }
        override suspend fun setAudioDelayMs(delayMs: Int) {
            memorySettings.settingsFlow.value = memorySettings.settingsFlow.value.copy(audioDelayMs = delayMs)
        }
        override suspend fun setSubtitleDelayMs(delayMs: Int) {
            memorySettings.settingsFlow.value = memorySettings.settingsFlow.value.copy(subtitleDelayMs = delayMs)
        }
        override suspend fun setSubtitleStyle(
            textColorArgb: Long,
            bgOpacity: Float,
            edgeOutline: Boolean,
            verticalOffsetFraction: Float,
        ) {
            memorySettings.settingsFlow.value = memorySettings.settingsFlow.value.copy(
                subtitleTextColorArgb = textColorArgb,
                subtitleBgOpacity = bgOpacity,
                subtitleEdgeOutline = edgeOutline,
                subtitleVerticalOffsetFraction = verticalOffsetFraction,
            )
        }
    }
    private val playlist = object : PlaylistController {
        override val queueFlow = MutableStateFlow(PlaybackQueue(videos, 0))
        override fun selectIndex(index: Int): VideoItem? {
            val items = queueFlow.value.items
            if (index !in items.indices) return null
            queueFlow.value = queueFlow.value.copy(currentIndex = index)
            return items[index]
        }
        override fun next() = selectIndex(queueFlow.value.currentIndex + 1)
        override fun previous() = selectIndex(queueFlow.value.currentIndex - 1)
        override fun peekNext() = queueFlow.value.nextItem
        override fun markItemFailed(itemId: String, reason: String) {
            val q = queueFlow.value
            queueFlow.value = q.copy(failedItemReasons = q.failedItemReasons + (itemId to reason))
        }
        override fun clearItemFailed(itemId: String) {
            val q = queueFlow.value
            queueFlow.value = q.copy(failedItemReasons = q.failedItemReasons - itemId)
        }
        override fun setQueue(items: List<VideoItem>, startIndex: Int) = error("unused")
        override fun enqueue(item: VideoItem) = error("unused")
        override fun removeAt(index: Int) = error("unused")
    }
    private val engine = object : PlaybackEngine {
        override val stateFlow = MutableStateFlow(PlaybackState(videos.first(), durationMs = 10000))
        override val positionMsFlow = MutableStateFlow(0L)
        var appliedRepeatMode: RepeatMode? = null
        var audioBoostDb: Int? = null
        var abLoop: Pair<Long?, Long?>? = null
        var externalSubtitleUri: String? = null
        var appliedDecoderMode: DecoderMode? = null
        var appliedEq: Pair<EqPreset, List<Int>>? = null
        var appliedAudioDelayMs: Int? = null
        var appliedSubtitleDelayMs: Int? = null
        var appliedHdrPreference: HdrModePreference? = null
        var stopPlaybackCalls = 0
        var holdsAtItemEnd = false
        override fun setPauseAtEndOfItem(enabled: Boolean) { holdsAtItemEnd = enabled }
        private fun update(change: PlaybackState.() -> PlaybackState) {
            stateFlow.value = stateFlow.value.change()
            positionMsFlow.value = stateFlow.value.positionMs
        }
        override fun stopPlayback() {
            stopPlaybackCalls += 1
            update { copy(currentItem = null, isPlaying = false, isBuffering = false, positionMs = 0L) }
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
        override fun setRepeatMode(mode: RepeatMode) {
            appliedRepeatMode = mode
            update { copy(repeatMode = mode) }
        }
        override fun setAudioBoostDb(db: Int) {
            audioBoostDb = db
            update { copy(audioBoostDb = db) }
        }
        override fun setAbLoop(startMs: Long?, endMs: Long?) {
            abLoop = startMs to endMs
            update { copy(abLoopStartMs = startMs, abLoopEndMs = endMs) }
        }
        override fun loadExternalSubtitle(uri: String, mimeType: String?) {
            externalSubtitleUri = uri
            update { copy(externalSubtitleUri = uri) }
        }
        override fun setDecoderMode(mode: DecoderMode) {
            appliedDecoderMode = mode
            update { copy(decoderMode = mode) }
        }
        override fun setEqPreset(preset: EqPreset, bandLevelsMb: List<Int>) {
            appliedEq = preset to bandLevelsMb
            update { copy(eqPreset = preset, eqBandLevelsMb = bandLevelsMb) }
        }
        override fun setAudioDelayMs(delayMs: Int) {
            appliedAudioDelayMs = delayMs
            update { copy(audioDelayMs = delayMs) }
        }
        override fun setSubtitleDelayMs(delayMs: Int) {
            appliedSubtitleDelayMs = delayMs
            update { copy(subtitleDelayMs = delayMs) }
        }
        override fun setHdrPreference(preference: HdrModePreference) {
            appliedHdrPreference = preference
        }
        override fun setAiEnhancement(model: AiModelSpec?, shaderSource: String?, strengthPercent: Int) = Unit
        override fun loadQueue(items: List<VideoItem>, startIndex: Int, startPositionMs: Long) = error("unused")
        override fun release() = error("unused")
    }
    private val requests = mutableListOf<Long>()
    private val cancelledRequests = mutableListOf<Long>()
    private val frames = object : ThumbnailProvider {
        override suspend fun getThumbnail(item: VideoItem) = item.id.toByteArray()
        override suspend fun getScrubFrame(item: VideoItem, positionMs: Long): ByteArray {
            requests += positionMs
            try {
                delay(50)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                cancelledRequests += positionMs
                throw cancelled
            }
            return byteArrayOf(positionMs.toByte())
        }
        override fun clear() = Unit
    }
    private fun TestScope.player(cast: DlnaCastController? = null) =
        PlayerViewModel(engine, playlist, frames, store, backgroundScope, castController = cast)
            .also { runCurrent() }

    private fun TestScope.whileCasting(check: TestScope.(PlayerViewModel, FakeRenderer) -> Unit) {
        FakeRenderer().use { tv ->
            val cast = DlnaCastController({ listOf(tv.renderer) }, localCastMediaServer(), pollIntervalMs = 20)
            try {
                val vm = player(cast)
                vm.castTo(tv.renderer)
                awaitTrue("casting") { vm.castState.value.isCasting }
                runCurrent()
                check(vm, tv)
            } finally {
                cast.close()
            }
        }
    }

    @Test fun choosingAnotherVideoWhileCastingPlaysItOnTheTvNotThePhone() = runTest {
        whileCasting { vm, tv ->
            vm.playNext()
            engine.stateFlow.value = engine.stateFlow.value.copy(isPlaying = true)
            runCurrent()

            awaitTrue("the second video on the TV") { tv.uris.size == 2 && !vm.castState.value.isConnecting }
            assertEquals("2", vm.castState.value.itemId)
            assertFalse(engine.stateFlow.value.isPlaying)
        }
    }

    @Test fun switchingVideosWhileCastingDoesNotCarryOverPreviousPosition() = runTest {
        whileCasting { vm, tv ->
            engine.stateFlow.value = PlaybackState(videos[1], isPlaying = false, positionMs = 42_000L, durationMs = 60_000L)
            runCurrent()

            awaitTrue("the second video on the TV") { tv.uris.size == 2 && !vm.castState.value.isConnecting }
            assertEquals("2", vm.castState.value.itemId)
            assertEquals(0L, vm.castState.value.positionMs)
            assertTrue(tv.seekTargets.isEmpty())
        }
    }

    @Test fun playbackStartedOnThePhoneWhileCastingIsPaused() = runTest {
        whileCasting { _, tv ->
            engine.stateFlow.value = engine.stateFlow.value.copy(isPlaying = true)
            runCurrent()

            assertFalse(engine.stateFlow.value.isPlaying)
            assertEquals(1, tv.uris.size)
        }
    }

    @Test fun theSeekBarFollowsTheTvWhileCasting() = runTest {
        whileCasting { vm, tv ->
            tv.relTime = "00:00:42"
            awaitTrue("the TV position") { vm.castState.value.positionMs == 42_000L }
            runCurrent()

            assertEquals(42_000L, vm.positionMs.value)
        }
    }

    @Test fun theSeekBarMovesWithAScrubBeforeTheTvIsToldWhileCasting() = runTest {
        whileCasting { vm, tv ->
            vm.beginScrub()
            vm.updateScrub(40_000L)
            runCurrent()

            assertEquals(40_000L, vm.positionMs.value)
            assertTrue(tv.seekTargets.isEmpty())
            vm.cancelScrub()
            runCurrent()
            assertEquals(vm.castState.value.positionMs, vm.positionMs.value)
        }
    }

    @Test fun stoppingTheCastLeavesThePhoneWhereTheTvGotTo() = runTest {
        whileCasting { vm, tv ->
            tv.relTime = "00:00:42"
            awaitTrue("the TV position") { vm.castState.value.positionMs == 42_000L }
            runCurrent()

            vm.stopCasting()
            runCurrent()

            assertEquals(42_000L, engine.stateFlow.value.positionMs)
        }
    }

    @Test fun tvFinishingVideoAdvancesPhoneQueueAndCastsNextItemWithItsSidecar() = runTest {
        val sidecar2 = File.createTempFile("ep2-sub", ".vtt").apply {
            writeText("WEBVTT\n\n00:00:01.000 --> 00:00:02.000\nEpisode 2\n")
            deleteOnExit()
        }
        val qVideos = listOf(
            videos[0],
            videos[1].copy(subtitleUri = sidecar2.toURI().toString()),
            videos[2],
        )
        playlist.queueFlow.value = PlaybackQueue(qVideos, 0)
        engine.stateFlow.value = PlaybackState(qVideos[0], durationMs = 60_000)
        FakeRenderer().use { tv ->
            tv.onPlay = {
                tv.transportState = "PLAYING"
                if (tv.uris.size > 1) tv.relTime = "00:00:05"
            }
            val cast = DlnaCastController({ listOf(tv.renderer) }, localCastMediaServer(), pollIntervalMs = 20)
            try {
                val vm = player(cast)
                tv.relTime = "00:00:57"
                vm.castTo(tv.renderer)
                awaitTrue("first item playing near end") {
                    vm.castState.value.isCasting && vm.castState.value.positionMs == 57_000L
                }
                runCurrent()

                tv.relTime = "00:00:00"
                tv.transportState = "STOPPED"

                awaitTrue("second item cast to TV") {
                    tv.uris.size == 2 && vm.castState.value.itemId == "2" && !vm.castState.value.isConnecting
                }
                runCurrent()

                assertTrue(vm.castState.value.isCasting)
                assertEquals(1, playlist.queueFlow.value.currentIndex)
                assertEquals("2", engine.stateFlow.value.currentItem?.id)
                assertFalse(engine.stateFlow.value.isPlaying)
                assertTrue(tv.metadata.last().contains("text/vtt"))

                // Finish last two items: item 2 -> item 3 -> end cleanly
                tv.relTime = "00:00:59"
                awaitTrue("second item near end") { vm.castState.value.positionMs == 59_000L }
                tv.relTime = "00:00:00"
                tv.transportState = "STOPPED"
                awaitTrue("third item cast to TV") {
                    tv.uris.size == 3 && vm.castState.value.itemId == "3" && !vm.castState.value.isConnecting
                }
                tv.relTime = "00:00:58"
                awaitTrue("third item near end") { vm.castState.value.positionMs == 58_000L }
                tv.relTime = "00:00:00"
                tv.transportState = "STOPPED"
                awaitTrue("casting ends after last queue item") { !vm.castState.value.isCasting }
                assertNull(vm.castState.value.errorMessage)
            } finally {
                cast.close()
                sidecar2.delete()
            }
        }
    }

    @Test fun tvFinishingLastItemWrapsToFirstWhenRepeatAllIsEnabled() = runTest {
        playlist.queueFlow.value = PlaybackQueue(videos, 2)
        engine.stateFlow.value = PlaybackState(videos[2], durationMs = 60_000, repeatMode = RepeatMode.ALL)
        FakeRenderer().use { tv ->
            tv.onPlay = {
                tv.transportState = "PLAYING"
                if (tv.uris.size > 1) tv.relTime = "00:00:02"
            }
            val cast = DlnaCastController({ listOf(tv.renderer) }, localCastMediaServer(), pollIntervalMs = 20)
            try {
                val vm = player(cast)
                tv.relTime = "00:00:58"
                vm.castTo(tv.renderer)
                awaitTrue("last item near end") {
                    vm.castState.value.isCasting && vm.castState.value.positionMs == 58_000L
                }
                runCurrent()

                tv.relTime = "00:00:00"
                tv.transportState = "STOPPED"

                awaitTrue("wrapped back to first item") {
                    tv.uris.size == 2 && vm.castState.value.itemId == "1" && !vm.castState.value.isConnecting
                }
                runCurrent()
                assertEquals(0, playlist.queueFlow.value.currentIndex)
                assertTrue(vm.castState.value.isCasting)
            } finally {
                cast.close()
            }
        }
    }

    @Test fun castServesSelectedExternalSubtitleAndRespectsDisablingSubtitles() = runTest {
        val subFile = File.createTempFile("selected-sub", ".srt").apply {
            writeText("1\n00:00:01,000 --> 00:00:03,000\nSelected line\n")
            deleteOnExit()
        }
        val mediaBytes = ByteArray(256) { it.toByte() }
        FakeRenderer().use { tv ->
            val cast = DlnaCastController(
                scanner = { listOf(tv.renderer) },
                mediaServer = CastMediaServer(bindAddress = InetAddress.getByName("127.0.0.1")) { _, pos, len ->
                    ByteArrayInputStream(mediaBytes.copyOfRange(pos.toInt(), (pos + len).toInt()))
                },
                pollIntervalMs = 20,
            )
            try {
                val vm = player(cast)
                vm.castTo(tv.renderer)
                awaitTrue("initial cast without subtitle") { vm.castState.value.isCasting && tv.metadata.size == 1 }
                assertFalse(tv.metadata.single().contains("CaptionInfo"))
                runCurrent()

                tv.relTime = "00:00:20"
                awaitTrue("TV position 20s") { vm.castState.value.positionMs == 20_000L }

                vm.loadExternalSubtitle(subFile.toURI().toString())
                runCurrent()

                awaitTrue("recast with external subtitle") { tv.metadata.size == 2 && !vm.castState.value.isConnecting }
                val subUrl = Regex("<res protocolInfo=\"http-get:\\*:text/srt:\\*\">(.*?)</res>")
                    .find(tv.metadata[1])?.groupValues?.get(1)
                assertNotNull(subUrl)
                assertEquals("00:00:20", tv.seekTargets.last())
                val conn = URL(subUrl).openConnection() as HttpURLConnection
                assertEquals(200, conn.responseCode)
                assertTrue(conn.inputStream.bufferedReader().use { it.readText() }.contains("Selected line"))

                // Turning subtitles off omits the sidecar on subsequent recast
                vm.selectSubtitleTrack(null)
                runCurrent()
                awaitTrue("recast without subtitle when turned off") { tv.metadata.size == 3 && !vm.castState.value.isConnecting }
                assertFalse(tv.metadata[2].contains("CaptionInfo"))
            } finally {
                cast.close()
                subFile.delete()
            }
        }
    }

    @Test fun positionTicksDoNotEmitPlayerUiState() = runTest {
        val vm = player()
        var uiEmissions = 0
        val collector = backgroundScope.launch { vm.uiState.drop(1).collect { uiEmissions++ } }
        runCurrent()

        engine.stateFlow.value = engine.stateFlow.value.copy(positionMs = 5_000L)
        engine.positionMsFlow.value = 5_000L
        runCurrent()

        assertEquals(5_000L, vm.positionMs.value)
        assertEquals(0L, vm.uiState.value.playback.positionMs)
        assertEquals(0, uiEmissions)
        collector.cancel()
    }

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

    @Test fun playerPictureControlsPersistEnhancementSettings() = runTest {
        val vm = player()
        vm.setVividEnabled(true)
        vm.setSharpenEnabled(true)
        vm.setSharpnessPercent(72)
        vm.setUpscaleEnabled(true)
        advanceTimeBy(250)
        runCurrent()
        assertTrue(store.settingsFlow.first().vividEnabled)
        assertTrue(store.settingsFlow.first().sharpenEnabled)
        assertEquals(72, store.settingsFlow.first().sharpnessPercent)
        assertTrue(store.settingsFlow.first().upscaleEnabled)
    }

    @Test fun playerHdrModeSelectionPersistsEvenWhenLegacyTrackLockIsOff() = runTest {
        memorySettings.settingsFlow.value = memorySettings.settingsFlow.value.copy(sdrAlwaysOn = false)
        val vm = player()

        vm.setHdrPreference(HdrModePreference.HDR_REMASTER)
        runCurrent()

        assertEquals(HdrModePreference.HDR_REMASTER, engine.appliedHdrPreference)
        assertEquals(HdrModePreference.HDR_REMASTER, store.settingsFlow.first().defaultHdrPreference)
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
            assertNull(vm.uiState.value.queue.failedItemReasons[videos[index].id])
            assertEquals(videos[index], vm.uiState.value.playback.currentItem)
            engine.stateFlow.value = failed
            runCurrent()
            vm.playNext()
            runCurrent()
            assertEquals(videos[index + 1], vm.uiState.value.queue.currentItem)
            assertNull(vm.uiState.value.queue.failedItemReasons[videos[index].id])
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
        for (mode in listOf(ResizeMode.STRETCH, ResizeMode.CROP, ResizeMode.ORIGINAL, ResizeMode.FIT)) {
            vm.cycleResizeMode()
            runCurrent()
            assertEquals(mode, vm.uiState.value.playback.resizeMode)
        }
        for (speed in listOf(1.25f, 1.5f, 2f, 3f, 4f, .5f, .75f, 1f)) {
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
        assertEquals(30L, vm.positionMs.value)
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

    @Test fun newerScrubPreviewCancelsObsoleteFrameExtraction() = runTest {
        val vm = player()
        vm.onScrubPreview(10)
        runCurrent()
        assertEquals(listOf(10L), requests)

        advanceTimeBy(10)
        vm.onScrubPreview(30)
        runCurrent()
        assertEquals(listOf(10L, 30L), requests)
        assertEquals(listOf(10L), cancelledRequests)

        advanceTimeBy(50)
        runCurrent()
        assertArrayEquals(byteArrayOf(30), vm.uiState.value.scrubPreviewBytes)
    }

    @Test fun sleepTimerCountsDownAndPausesPlayback() = runTest {
        engine.stateFlow.value = engine.stateFlow.value.copy(isPlaying = true)
        val vm = player()

        vm.setSleepTimerMinutes(1)
        assertEquals(60, vm.uiState.value.sleepTimerRemainingSec)
        assertEquals(1, vm.uiState.value.sleepTimerDurationMinutes)
        advanceTimeBy(59_000)
        runCurrent()
        assertEquals(1, vm.uiState.value.sleepTimerRemainingSec)
        assertEquals(1, vm.uiState.value.sleepTimerDurationMinutes)
        assertTrue(engine.stateFlow.value.isPlaying)

        advanceTimeBy(1_000)
        runCurrent()
        assertFalse(engine.stateFlow.value.isPlaying)
        assertNull(vm.uiState.value.sleepTimerRemainingSec)
        assertNull(vm.uiState.value.sleepTimerDurationMinutes)
    }

    @Test fun speedBoostSetsDoubleSpeedAndRestoresPreviousSpeed() = runTest {
        val vm = player()
        vm.setSpeed(1.5f)
        runCurrent()

        vm.startSpeedBoost()
        runCurrent()
        assertTrue(vm.uiState.value.isSpeedBoosted)
        assertEquals(2f, engine.stateFlow.value.speed)

        vm.stopSpeedBoost()
        runCurrent()
        assertFalse(vm.uiState.value.isSpeedBoosted)
        assertEquals(1.5f, engine.stateFlow.value.speed)
    }

    @Test fun speedPickedDuringABoostSurvivesTheRelease() = runTest {
        val vm = player()
        vm.startSpeedBoost()
        vm.setSpeed(1.25f)
        vm.stopSpeedBoost()
        runCurrent()
        assertFalse(vm.uiState.value.isSpeedBoosted)
        assertEquals(1.25f, engine.stateFlow.value.speed)
    }

    @Test fun keyboardSizeCycleReachesEveryScreenSize() = runTest {
        val vm = player()
        val seen = ResizeMode.entries.map {
            vm.cycleResizeMode(includeRatios = true)
            runCurrent()
            vm.uiState.value.playback.resizeMode
        }
        assertEquals(ResizeMode.entries.toSet(), seen.toSet())
    }

    @Test fun repeatModeAudioBoostAndAbLoopDelegateToEngine() = runTest {
        val vm = player()
        vm.setRepeatMode(RepeatMode.ALL)
        vm.setAudioBoostDb(20)
        engine.stateFlow.value = engine.stateFlow.value.copy(positionMs = 1_500)
        engine.positionMsFlow.value = 1_500
        vm.setAbLoopStart()
        engine.stateFlow.value = engine.stateFlow.value.copy(positionMs = 4_500)
        engine.positionMsFlow.value = 4_500
        vm.setAbLoopEnd()
        runCurrent()

        assertEquals(RepeatMode.ALL, engine.appliedRepeatMode)
        assertEquals(15, engine.audioBoostDb)
        assertEquals(1_500L to 4_500L, engine.abLoop)

        vm.clearAbLoop()
        runCurrent()
        assertEquals(null to null, engine.abLoop)

        vm.loadExternalSubtitle("content://captions/movie.srt")
        runCurrent()
        assertEquals("content://captions/movie.srt", engine.externalSubtitleUri)

        vm.cycleRepeatMode()
        runCurrent()
        assertEquals(RepeatMode.OFF, engine.appliedRepeatMode)
    }

    @Test fun subtitleSizeAndBackgroundAudioPersistToSettings() = runTest {
        val vm = player()
        vm.setSubtitleSize(SubtitleSizePreset.LARGE)
        vm.setBackgroundAudioEnabled(true)
        runCurrent()

        assertEquals(SubtitleSizePreset.LARGE, memorySettings.settingsFlow.value.subtitleSize)
        assertTrue(memorySettings.settingsFlow.value.backgroundAudioEnabled)
        assertEquals(SubtitleSizePreset.LARGE, vm.uiState.value.subtitleSize)
        assertTrue(vm.uiState.value.backgroundAudioEnabled)
    }

    @Test fun endOfVideoSleepTimerHoldsTheVideoAtItsEnd() = runTest {
        engine.stateFlow.value = engine.stateFlow.value.copy(isPlaying = true)
        val vm = player()
        vm.setSleepTimerEndOfVideo()
        runCurrent()
        assertTrue(vm.uiState.value.sleepTimerEndOfVideo)
        assertTrue(engine.holdsAtItemEnd)

        engine.stateFlow.value = engine.stateFlow.value.copy(isPlaying = false, itemEndPauses = 1)
        runCurrent()

        assertFalse(vm.uiState.value.sleepTimerEndOfVideo)
        assertFalse(engine.holdsAtItemEnd)
    }

    @Test fun endOfVideoSleepTimerStaysArmedWhenTheViewerSkipsToAnotherVideo() = runTest {
        engine.stateFlow.value = engine.stateFlow.value.copy(isPlaying = true)
        val vm = player()
        vm.setSleepTimerEndOfVideo()
        runCurrent()

        engine.stateFlow.value = PlaybackState(videos[1], isPlaying = true, durationMs = 10_000)
        runCurrent()

        assertTrue(vm.uiState.value.sleepTimerEndOfVideo)
        assertTrue(engine.stateFlow.value.isPlaying)
        assertTrue(engine.holdsAtItemEnd)
    }

    @Test fun decoderModeUpdatesEngineAndPersistsSetting() = runTest {
        val vm = player()

        vm.setDecoderMode(DecoderMode.SOFTWARE_FFMPEG)
        runCurrent()

        assertEquals(DecoderMode.SOFTWARE_FFMPEG, engine.appliedDecoderMode)
        assertEquals(DecoderMode.SOFTWARE_FFMPEG, engine.stateFlow.value.decoderMode)
        assertEquals(DecoderMode.SOFTWARE_FFMPEG, memorySettings.settingsFlow.value.decoderMode)
    }

    @Test fun eqPresetAndBandEditApplyAndPersistFiveBandLevels() = runTest {
        val vm = player()

        vm.selectEqPreset(EqPreset.CINEMA)
        runCurrent()
        assertEquals(EqPreset.CINEMA to EqPreset.CINEMA.bandLevelsMb, engine.appliedEq)
        assertEquals(EqPreset.CINEMA, memorySettings.settingsFlow.value.eqPreset)

        vm.setEqBand(2, 725)
        // Slider changes are saved once they settle.
        advanceTimeBy(300)
        runCurrent()
        val expectedBands = listOf(350, 150, 600, 200, 300)
        assertEquals(EqPreset.CUSTOM to expectedBands, engine.appliedEq)
        assertEquals(expectedBands, engine.stateFlow.value.eqBandLevelsMb)
        assertEquals(EqPreset.CUSTOM, memorySettings.settingsFlow.value.eqPreset)
        assertEquals(expectedBands, memorySettings.settingsFlow.value.eqBandLevelsMb)

        vm.setEqBand(5, 400)
        runCurrent()
        assertEquals(expectedBands, engine.stateFlow.value.eqBandLevelsMb)
        assertEquals(expectedBands, memorySettings.settingsFlow.value.eqBandLevelsMb)
    }

    @Test fun audioAndSubtitleDelayChangesClampAndReset() = runTest {
        val vm = player()

        vm.adjustAudioDelay(5_500)
        vm.adjustSubtitleDelay(-5_500)
        runCurrent()
        assertEquals(5_000, engine.appliedAudioDelayMs)
        assertEquals(-5_000, engine.appliedSubtitleDelayMs)
        assertEquals(5_000, memorySettings.settingsFlow.value.audioDelayMs)
        assertEquals(-5_000, memorySettings.settingsFlow.value.subtitleDelayMs)

        vm.resetAudioDelay()
        vm.resetSubtitleDelay()
        runCurrent()
        assertEquals(0, engine.appliedAudioDelayMs)
        assertEquals(0, engine.appliedSubtitleDelayMs)
        assertEquals(0, memorySettings.settingsFlow.value.audioDelayMs)
        assertEquals(0, memorySettings.settingsFlow.value.subtitleDelayMs)
    }

    @Test fun subtitleStylePersistsAndFlowsIntoPlayerUiState() = runTest {
        val vm = player()

        vm.updateSubtitleStyle(0xFFFFFF00L, 0.7f, false, 0.2f)
        runCurrent()

        assertEquals(0xFFFFFF00L, memorySettings.settingsFlow.value.subtitleTextColorArgb)
        assertEquals(0.7f, memorySettings.settingsFlow.value.subtitleBgOpacity)
        assertFalse(memorySettings.settingsFlow.value.subtitleEdgeOutline)
        assertEquals(0.2f, memorySettings.settingsFlow.value.subtitleVerticalOffsetFraction)
        assertEquals(0xFFFFFF00L, vm.uiState.value.subtitleStyle.textColorArgb)
        assertEquals(0.7f, vm.uiState.value.subtitleStyle.backgroundOpacity)
        assertFalse(vm.uiState.value.subtitleStyle.edgeOutline)
        assertEquals(0.2f, vm.uiState.value.subtitleStyle.bottomPaddingFraction)
    }

    @Test fun onlineSubtitleSearchAndApplyDownloadAndLoadCandidate() = runTest {
        val candidate = OnlineSubtitleCandidate("s1", "Movie English", "en", "srt", "https://example.test/sub.srt", "Fixture")
        val cachedFile = File.createTempFile("rc-player-subtitle", ".srt")
        var searched: Pair<String, String>? = null
        var downloaded: OnlineSubtitleCandidate? = null
        val service = object : OnlineSubtitleSearchService {
            override suspend fun search(query: String, language: String): Result<List<OnlineSubtitleCandidate>> {
                searched = query to language
                return Result.success(listOf(candidate))
            }

            override suspend fun downloadToCache(candidate: OnlineSubtitleCandidate): Result<File> {
                downloaded = candidate
                return Result.success(cachedFile)
            }
        }
        val vm = PlayerViewModel(engine, playlist, frames, store, backgroundScope, onlineSubtitleService = service)
        runCurrent()

        vm.searchOnlineSubtitles("Current Movie")
        runCurrent()
        assertEquals("Current Movie" to "en", searched)
        assertFalse(vm.uiState.value.isSearchingSubtitles)
        assertEquals(listOf(candidate), vm.uiState.value.onlineSubtitles)
        assertNull(vm.uiState.value.subtitleSearchError)

        vm.applyOnlineSubtitle(candidate)
        runCurrent()
        assertEquals(candidate, downloaded)
        assertEquals(cachedFile.toURI().toString(), engine.externalSubtitleUri)
        cachedFile.delete()
    }

    @Test fun onlineSubtitleResultsAreClearedWhenThePlaylistChangesVideo() = runTest {
        val candidate = OnlineSubtitleCandidate("s1", "Movie English", "en", "srt", "https://example.test/sub.srt", "Fixture")
        val service = object : OnlineSubtitleSearchService {
            override suspend fun search(query: String, language: String) = Result.success(listOf(candidate))
            override suspend fun downloadToCache(candidate: OnlineSubtitleCandidate) = Result.failure<File>(error("unused"))
        }
        val vm = PlayerViewModel(engine, playlist, frames, store, backgroundScope, onlineSubtitleService = service)
        runCurrent()

        vm.searchOnlineSubtitles("First movie")
        runCurrent()
        assertEquals(listOf(candidate), vm.uiState.value.onlineSubtitles)

        engine.stateFlow.value = PlaybackState(videos[1])
        runCurrent()
        assertTrue(vm.uiState.value.onlineSubtitles.isEmpty())
        assertNull(vm.uiState.value.subtitleSearchError)
        assertFalse(vm.uiState.value.isSearchingSubtitles)
    }

    @Test fun anOnlineSubtitleSearchSaysWhenItFindsNothing() = runTest {
        val service = object : OnlineSubtitleSearchService {
            override suspend fun search(query: String, language: String) =
                Result.success(emptyList<OnlineSubtitleCandidate>())
            override suspend fun downloadToCache(candidate: OnlineSubtitleCandidate) = Result.failure<File>(error("unused"))
        }
        val vm = PlayerViewModel(engine, playlist, frames, store, backgroundScope, onlineSubtitleService = service)
        runCurrent()
        assertFalse(vm.uiState.value.subtitleSearchEmpty)

        vm.searchOnlineSubtitles("Nothing")
        runCurrent()
        assertTrue(vm.uiState.value.subtitleSearchEmpty)

        engine.stateFlow.value = PlaybackState(videos[1])
        runCurrent()
        assertFalse(vm.uiState.value.subtitleSearchEmpty)
    }

    @Test fun localSidecarsAreResolvedForEachLocalPlaylistItem() = runTest {
        val vm = PlayerViewModel(
            engine,
            playlist,
            frames,
            store,
            backgroundScope,
            localSubtitleSidecarProvider = { item -> "content://sidecars/${item.id}.srt" },
        )
        runCurrent()

        engine.stateFlow.value = PlaybackState(videos[1])
        runCurrent()
        assertEquals("content://sidecars/2.srt", engine.externalSubtitleUri)

        engine.stateFlow.value = PlaybackState(videos[2])
        runCurrent()
        assertEquals("content://sidecars/3.srt", engine.externalSubtitleUri)
    }

    @Test fun stopPlaybackStopsEngineClearsScrubAndSpeedBoost() = runTest {
        val vm = player()
        engine.playPause()
        runCurrent()
        assertTrue(vm.uiState.value.playback.isPlaying)

        vm.startSpeedBoost(2f)
        vm.beginScrub()
        vm.updateScrub(4_000L)
        vm.stopPlayback()
        runCurrent()

        assertEquals(1, engine.stopPlaybackCalls)
        assertFalse(vm.uiState.value.playback.isPlaying)
        assertFalse(vm.uiState.value.isSpeedBoosted)
        assertNull(vm.uiState.value.scrubPositionMs)
    }

    @Test fun holdingForwardAndBackwardAccelerateProgressivelyAndScaleWithSensitivity() = runTest {
        val vm = player()
        engine.stateFlow.value = engine.stateFlow.value.copy(durationMs = 3_600_000L)
        runCurrent()
        engine.positionMsFlow.value = 100_000L

        vm.startHoldSeek(forward = true)
        runCurrent()
        val firstPos = vm.uiState.value.scrubPositionMs!!
        val firstStep = firstPos - 100_000L
        assertEquals(2_000L, firstStep)
        assertTrue(vm.uiState.value.isHoldSeeking)
        assertTrue(vm.uiState.value.isSeeking)
        // The timeline is the readout: nothing is put over the picture.
        assertNull(vm.keyboard.message)

        // Holding for 2 seconds accelerates far past the initial 2 s step.
        advanceTimeBy(HOLD_SEEK_INTERVAL_MS * 10)
        runCurrent()
        val posAfterTwoSec = vm.uiState.value.scrubPositionMs!!
        advanceTimeBy(HOLD_SEEK_INTERVAL_MS)
        runCurrent()
        val stepAfterTwoSec = vm.uiState.value.scrubPositionMs!! - posAfterTwoSec
        assertTrue("step after 2s ($stepAfterTwoSec) should exceed initial step ($firstStep)", stepAfterTwoSec >= 20_000L)

        vm.stopHoldSeek()
        advanceTimeBy(HOLD_SEEK_INTERVAL_MS * 3)
        runCurrent()
        assertNull(vm.uiState.value.scrubPositionMs)
        assertFalse(vm.uiState.value.isHoldSeeking)

        // Raising sensitivity to 200% doubles the progressive steps in reverse too.
        vm.setSeekSensitivityPercent(200)
        runCurrent()
        engine.positionMsFlow.value = 500_000L
        vm.startHoldSeek(forward = false)
        runCurrent()
        assertEquals(496_000L, vm.uiState.value.scrubPositionMs)
        advanceTimeBy(HOLD_SEEK_INTERVAL_MS * 10)
        runCurrent()
        val revPosAtTwoSec = vm.uiState.value.scrubPositionMs!!
        advanceTimeBy(HOLD_SEEK_INTERVAL_MS)
        runCurrent()
        val revStepAtTwoSec = revPosAtTwoSec - vm.uiState.value.scrubPositionMs!!
        assertTrue("reverse step at 200% ($revStepAtTwoSec) should be >= 40s", revStepAtTwoSec >= 40_000L)
        vm.stopHoldSeek()
    }

    @Test fun holdStopsAtBothEndsAndResetsAccelerationWhenReversingDirection() = runTest {
        val vm = player()
        engine.stateFlow.value = engine.stateFlow.value.copy(durationMs = 60_000L)
        runCurrent()
        engine.positionMsFlow.value = 20_000L

        vm.startHoldSeek(forward = true)
        runCurrent()
        assertEquals(22_000L, vm.uiState.value.scrubPositionMs)

        advanceTimeBy(HOLD_SEEK_INTERVAL_MS * 15)
        runCurrent()
        assertEquals(59_000L, vm.uiState.value.scrubPositionMs)

        // Reversing direction mid-hold resets acceleration back to the gentle initial step.
        vm.startHoldSeek(forward = false)
        advanceTimeBy(HOLD_SEEK_INTERVAL_MS)
        runCurrent()
        assertEquals(57_000L, vm.uiState.value.scrubPositionMs)

        advanceTimeBy(HOLD_SEEK_INTERVAL_MS * 20)
        runCurrent()
        assertEquals(0L, vm.uiState.value.scrubPositionMs)
        vm.stopHoldSeek()
    }

    @Test fun anotherSeekOrANewVideoEndsAHold() = runTest {
        val vm = player()
        vm.startHoldSeek(forward = true)
        runCurrent()
        vm.seekTo(5_000L)
        advanceTimeBy(HOLD_SEEK_INTERVAL_MS * 3)
        runCurrent()
        assertNull(vm.uiState.value.scrubPositionMs)
        assertFalse(vm.uiState.value.isHoldSeeking)

        vm.startHoldSeek(forward = true)
        runCurrent()
        vm.playNext()
        advanceTimeBy(HOLD_SEEK_INTERVAL_MS * 3)
        runCurrent()
        assertNull(vm.uiState.value.scrubPositionMs)
        assertFalse(vm.uiState.value.isHoldSeeking)
        vm.stopHoldSeek()
    }

    @Test fun everySeekShowsTheTimelineAloneForAMomentAfterTheLastOne() = runTest {
        val vm = player()
        assertFalse(vm.uiState.value.isSeeking)

        for (seek in listOf<() -> Unit>({ vm.seekBy(10_000) }, { vm.seekTo(5_000) })) {
            seek()
            runCurrent()
            assertTrue(vm.uiState.value.isSeeking)
            // A second seek before the moment is over starts it again.
            advanceTimeBy(SEEK_VIEW_LINGER_MS - 100)
            seek()
            advanceTimeBy(SEEK_VIEW_LINGER_MS - 100)
            runCurrent()
            assertTrue(vm.uiState.value.isSeeking)
            advanceTimeBy(200)
            runCurrent()
            assertFalse(vm.uiState.value.isSeeking)
        }
    }

    @Test fun aDragKeepsTheTimelineAloneUntilItEnds() = runTest {
        val vm = player()
        for (end in listOf<() -> Unit>({ vm.finishScrub(9_000) }, { vm.cancelScrub() })) {
            vm.beginScrub(thumbnails = false)
            advanceTimeBy(SEEK_VIEW_LINGER_MS * 3)
            runCurrent()
            assertTrue(vm.uiState.value.isSeeking)
            end()
            runCurrent()
            assertTrue(vm.uiState.value.isSeeking)
            advanceTimeBy(SEEK_VIEW_LINGER_MS + 1)
            runCurrent()
            assertFalse(vm.uiState.value.isSeeking)
        }
    }

    @Test fun aTapOrANewVideoBringsTheControlsBackAtOnce() = runTest {
        val vm = player()
        vm.seekBy(10_000)
        vm.endSeekView()
        runCurrent()
        assertFalse(vm.uiState.value.isSeeking)

        vm.seekBy(10_000)
        vm.playNext()
        runCurrent()
        assertFalse(vm.uiState.value.isSeeking)
    }

    @Test fun aSwipeShowsItsFramesOnTheVideoAndFetchesNoThumbnails() = runTest {
        val vm = player()
        requests.clear()
        vm.beginScrub(thumbnails = false)
        vm.updateScrub(4_000)
        advanceTimeBy(200)
        runCurrent()
        assertTrue(requests.isEmpty())
        vm.finishScrub(4_000)

        vm.beginScrub()
        vm.updateScrub(6_000)
        advanceTimeBy(200)
        runCurrent()
        assertTrue(6_000L in requests)
        vm.finishScrub(6_000)
    }

    @Test fun beginScrubReadsLivePositionFlowInsteadOfFrozenUiState() = runTest {
        val vm = player()
        engine.positionMsFlow.value = 7_500L

        vm.beginScrub()
        runCurrent()

        assertEquals(7_500L, vm.uiState.value.scrubPositionMs)
        assertEquals(7_500L, vm.uiState.value.scrubOriginMs)

        vm.updateScrub(9_000L)
        runCurrent()
        assertEquals(7_500L, vm.uiState.value.scrubOriginMs)
        assertEquals(9_000L, vm.uiState.value.scrubPositionMs)

        vm.finishScrub(9_000L)
        runCurrent()
        assertNull(vm.uiState.value.scrubOriginMs)
    }

    @Test fun comparisonScrollVerticalIsExposedOnUiState() = runTest {
        val vm = player()
        assertFalse(vm.uiState.value.comparisonScrollVertical)

        vm.toggleComparisonScrollAxis()
        runCurrent()
        assertTrue(vm.uiState.value.comparisonScrollVertical)

        vm.toggleComparisonScrollAxis()
        runCurrent()
        assertFalse(vm.uiState.value.comparisonScrollVertical)
    }

    @Test fun disablingSubtitlesPreventsInFlightSidecarFromReEnablingThem() = runTest {
        val sidecarReady = kotlinx.coroutines.CompletableDeferred<String?>()
        val vm = PlayerViewModel(
            engine,
            playlist,
            frames,
            store,
            backgroundScope,
            localSubtitleSidecarProvider = { sidecarReady.await() },
        )
        runCurrent()

        engine.stateFlow.value = PlaybackState(videos[1])
        runCurrent()
        vm.selectSubtitleTrack(null)
        sidecarReady.complete("content://sidecars/2.srt")
        runCurrent()

        assertNull(engine.externalSubtitleUri)
    }

    @Test fun selectingEmbeddedSubtitlePreventsInFlightSidecarFromOverwritingIt() = runTest {
        val sidecarReady = kotlinx.coroutines.CompletableDeferred<String?>()
        val vm = PlayerViewModel(
            engine,
            playlist,
            frames,
            store,
            backgroundScope,
            localSubtitleSidecarProvider = { sidecarReady.await() },
        )
        runCurrent()

        engine.stateFlow.value = PlaybackState(videos[1])
        runCurrent()
        val embedded = TrackOption(0, 0, "English", "en", selected = true)
        vm.selectSubtitleTrack(embedded)
        sidecarReady.complete("content://sidecars/2.srt")
        runCurrent()

        assertNull(engine.externalSubtitleUri)
        assertEquals(listOf(embedded), engine.stateFlow.value.subtitleTracks)
    }

    @Test fun previewAndCommitSubtitleStyleSeparateLiveUpdatesFromPersistence() = runTest {
        val vm = player()

        vm.previewSubtitleStyle(0xFF00FFFFL, 0.4f, false, 0.18f)
        runCurrent()
        assertEquals(0xFF00FFFFL, vm.uiState.value.subtitleStyle.textColorArgb)
        assertEquals(0.4f, vm.uiState.value.subtitleStyle.backgroundOpacity, 0.001f)
        assertEquals(0.18f, vm.uiState.value.subtitleStyle.bottomPaddingFraction, 0.001f)
        assertNotEquals(0xFF00FFFFL, memorySettings.settingsFlow.value.subtitleTextColorArgb)

        vm.commitSubtitleStyle()
        runCurrent()
        assertEquals(0xFF00FFFFL, memorySettings.settingsFlow.value.subtitleTextColorArgb)
        assertEquals(0.4f, memorySettings.settingsFlow.value.subtitleBgOpacity, 0.001f)
        assertFalse(memorySettings.settingsFlow.value.subtitleEdgeOutline)
        assertEquals(0.18f, memorySettings.settingsFlow.value.subtitleVerticalOffsetFraction, 0.001f)
    }
}
