package com.rcplayer.app.data.network.cast

import com.rcplayer.app.core.model.MediaSourceType
import com.rcplayer.app.core.model.VideoItem
import java.net.HttpURLConnection
import java.net.URL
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
}
