package com.rcplayer.app.data.network.cast

import com.rcplayer.app.core.model.MediaSourceType
import com.rcplayer.app.core.model.VideoItem
import java.io.ByteArrayInputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.util.concurrent.atomic.AtomicInteger
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class DlnaCastControllerTest {
    private val tv = FakeRenderer()
    private val controller = DlnaCastController(
        scanner = { listOf(tv.renderer) },
        mediaServer = localCastMediaServer(),
        pollIntervalMs = 20,
    )
    private val video = VideoItem("local-1", "sample.mp4", "file:///unused", MediaSourceType.LOCAL, 60_000, 256)

    @After fun tearDown() {
        controller.close()
        tv.close()
    }

    private val state get() = controller.state.value

    private fun cast(positionMs: Long = 0L, item: VideoItem = video) {
        controller.cast(tv.renderer, item, positionMs, null)
    }

    private fun awaitPolls(count: Int = 3) {
        val before = tv.actions.count { it == "GetPositionInfo" }
        awaitTrue("$count polls") { tv.actions.count { it == "GetPositionInfo" } >= before + count }
    }

    @Test fun aRefusedResumeSeekIsTriedAgain() {
        tv.seeksToRefuse = 1

        cast(positionMs = 30_000)

        awaitTrue("a second seek") { tv.seekTargets.size == 2 }
        awaitPolls()
        assertTrue(state.isCasting)
        assertNull(state.errorMessage)
        assertEquals(listOf("00:00:30", "00:00:30"), tv.seekTargets.toList())
    }

    @Test fun aTvThatCannotResumeStillPlaysAndKeepsTheVideoServed() {
        tv.seeksToRefuse = Int.MAX_VALUE

        cast(positionMs = 30_000)

        awaitTrue("the seek error") { state.errorMessage != null }
        assertTrue(state.isCasting)
        val request = URL(tv.uris.single()).openConnection() as HttpURLConnection
        assertEquals(200, request.responseCode)
        request.disconnect()
    }

    @Test fun pausingAndResumingOnTheTvIsShownOnThePhone() {
        cast()
        awaitTrue("casting") { state.isCasting }

        tv.transportState = "PAUSED_PLAYBACK"
        awaitTrue("paused") { !state.isPlaying }
        assertTrue(state.isCasting)

        tv.transportState = "PLAYING"
        awaitTrue("playing") { state.isPlaying }
    }

    @Test fun stoppingOnTheTvEndsTheCastAndKeepsTheLastPosition() {
        tv.relTime = "00:00:42"
        cast()
        awaitTrue("casting") { state.isCasting }
        awaitTrue("position") { state.positionMs == 42_000L }

        tv.relTime = "00:00:00"
        tv.transportState = "STOPPED"

        awaitTrue("the cast to end") { !state.isCasting }
        assertNull(state.errorMessage)
    }

    @Test fun aTvStillLoadingIsNotTakenAsStopped() {
        tv.transportState = "STOPPED"
        cast()
        awaitTrue("casting") { state.isCasting }

        awaitPolls()

        assertTrue(state.isCasting)
    }

    @Test fun aVideoTheTvNeverStartsIsReported() {
        tv.transportState = "STOPPED"

        cast()

        awaitTrue("the error") { state.errorMessage != null }
        assertFalse(state.isCasting)
        controller.dismissError()
        assertNull(state.errorMessage)
    }

    @Test fun aTvThatStopsAnsweringEndsTheCast() {
        cast()
        awaitTrue("casting") { state.isCasting }

        tv.close()

        awaitTrue("the cast to end") { !state.isCasting }
        assertNotNull(state.errorMessage)
    }

    @Test fun castingAnotherVideoStopsTheFirstBeforeSendingIt() {
        cast()
        awaitTrue("casting") { state.isCasting }

        cast(item = video.copy(id = "local-2", title = "second.mp4"))

        awaitTrue("the second video") { tv.uris.size == 2 && !state.isConnecting }
        assertEquals("local-2", state.itemId)
        val sends = tv.actions.filter { it == "Stop" || it == "SetAVTransportURI" }
        assertEquals(listOf("SetAVTransportURI", "Stop", "SetAVTransportURI"), sends)
    }

    @Test fun stoppingWhileConnectingLeavesNothingCasting() {
        cast(positionMs = 30_000)
        controller.stop()

        awaitTrue("the TV to be told") { "Stop" in tv.actions }
        Thread.sleep(200)
        assertFalse(state.isCasting)
        assertFalse(state.isConnecting)
        assertEquals("Stop", tv.actions.last())
    }

    @Test fun endingACastKeepsTheFoundTvsListed() {
        controller.scan()
        awaitTrue("the scan") { state.scanComplete }
        cast()
        awaitTrue("casting") { state.isCasting }

        controller.stop()

        assertFalse(state.isCasting)
        assertEquals(listOf(tv.renderer), state.devices)
        assertTrue(state.scanComplete)
    }

    @Test fun tvCompletionAdvancesViaContinuationHandlerAndRecastsNextVideo() {
        val nextVideo = video.copy(id = "local-2", title = "second.mp4")
        val completions = AtomicInteger(0)
        tv.onPlay = {
            tv.transportState = "PLAYING"
            if (tv.uris.size > 1) tv.relTime = "00:00:05"
        }
        controller.setPlaybackCompletionHandler { renderer, completedItemId ->
            if (completions.incrementAndGet() == 1 && completedItemId == "local-1") {
                controller.cast(renderer, nextVideo, 0L, null)
                true
            } else {
                false
            }
        }

        tv.relTime = "00:00:58"
        cast()
        awaitTrue("first video playing at end") { state.isCasting && state.positionMs == 58_000L }

        tv.relTime = "00:00:00"
        tv.transportState = "STOPPED"

        awaitTrue("second video cast to TV") { tv.uris.size == 2 && state.itemId == "local-2" && !state.isConnecting }
        assertTrue(state.isCasting)
        assertEquals(1, completions.get())
        val sends = tv.actions.filter { it == "Stop" || it == "SetAVTransportURI" }
        assertEquals(listOf("SetAVTransportURI", "Stop", "SetAVTransportURI"), sends)
    }

    @Test fun earlyStopOnTvDoesNotTriggerQueueContinuation() {
        val completions = AtomicInteger(0)
        controller.setPlaybackCompletionHandler { _, _ ->
            completions.incrementAndGet()
            true
        }

        tv.relTime = "00:00:30"
        cast()
        awaitTrue("position 30s") { state.isCasting && state.positionMs == 30_000L }

        tv.relTime = "00:00:00"
        tv.transportState = "STOPPED"

        awaitTrue("cast ended") { !state.isCasting }
        assertEquals(0, completions.get())
        assertNull(state.errorMessage)
    }

    @Test fun naturalCompletionWithNoNextItemStopsCastingCleanly() {
        controller.setPlaybackCompletionHandler { _, _ -> false }
        tv.relTime = "00:00:54"
        cast()
        awaitTrue("playing") { state.isCasting && state.positionMs == 54_000L }

        tv.relTime = "00:01:00"
        tv.transportState = "STOPPED"

        awaitTrue("cast ended") { !state.isCasting }
        assertNull(state.errorMessage)
    }

    @Test fun castingWithLocalSubtitleHostsSidecarAndSendsDidlMetadataToRenderer() {
        val subtitleText = "1\n00:00:00,500 --> 00:00:02,000\nSubtitles on TV\n"
        val subFile = File.createTempFile("dlna-sub", ".srt").apply {
            writeText(subtitleText)
            deleteOnExit()
        }
        val mediaBytes = ByteArray(256) { it.toByte() }
        val subtitleController = DlnaCastController(
            scanner = { listOf(tv.renderer) },
            mediaServer = CastMediaServer(bindAddress = InetAddress.getByName("127.0.0.1")) { _, pos, len ->
                ByteArrayInputStream(mediaBytes.copyOfRange(pos.toInt(), (pos + len).toInt()))
            },
            pollIntervalMs = 20,
        )
        try {
            subtitleController.cast(tv.renderer, video, 0L, subFile.toURI().toString())
            awaitTrue("casting with subtitle") { subtitleController.state.value.isCasting && tv.metadata.isNotEmpty() }

            val didl = tv.metadata.single()
            val subUrl = Regex("<res protocolInfo=\"http-get:\\*:text/srt:\\*\">(.*?)</res>").find(didl)?.groupValues?.get(1)
            assertNotNull("Expected subtitle <res> in DIDL-Lite: $didl", subUrl)
            assertTrue(didl.contains("<sec:CaptionInfoEx sec:type=\"srt\">$subUrl</sec:CaptionInfoEx>"))

            val subConn = URL(subUrl).openConnection() as HttpURLConnection
            assertEquals(200, subConn.responseCode)
            assertEquals(subtitleText, subConn.inputStream.bufferedReader().use { it.readText() })
        } finally {
            subtitleController.close()
            subFile.delete()
        }
    }
}
