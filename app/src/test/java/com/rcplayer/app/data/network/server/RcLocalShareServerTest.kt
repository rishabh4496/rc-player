package com.rcplayer.app.data.network.server

import com.rcplayer.app.core.model.MediaSourceType
import com.rcplayer.app.core.model.VideoItem
import java.net.HttpURLConnection
import java.net.Socket
import java.net.URL
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder

class RcLocalShareServerTest {
    @get:Rule val folder = TemporaryFolder()
    private val bytes = ByteArray(256) { it.toByte() }
    private val deviceId = "stable-rc-player-id"
    private val server = RcLocalShareServerImpl(context = null, port = 0, deviceId = deviceId)
    private val port get() = server.stateFlow.value.port

    @Before fun start() {
        val file = folder.newFile("test.mp4").apply { writeBytes(bytes) }
        val video = VideoItem("local:7", "A & B.mp4", file.toURI().toString(), MediaSourceType.LOCAL, 1234, 256, dateModifiedEpochMs = 1_700_000_000_000L)
        server.start { listOf(video, video.copy(title = "Remote", sourceType = MediaSourceType.NETWORK)) }
        assertTrue(server.stateFlow.value.isRunning)
        assertEquals(1, server.stateFlow.value.sharedVideoCount)
    }

    @After fun stop() = server.stop()

    private fun request(path: String, range: String? = null, method: String = "GET") =
        (URL("http://127.0.0.1:$port$path").openConnection() as HttpURLConnection).apply {
            connectTimeout = 2000
            readTimeout = 2000
            requestMethod = method
            if (range != null) setRequestProperty("Range", range)
        }

    private fun HttpURLConnection.body() = inputStream.use { it.readBytes() }

    @Test fun listsOnlyLocalVideosWithPlayableLinks() {
        val html = request("/").body().decodeToString()
        assertTrue(html.contains("href=\"/video/0/A%20%26%20B.mp4\""))
        assertTrue(html.contains("A &amp; B.mp4"))
        assertFalse(html.contains("Remote"))
        val json = request("/api/videos").body().decodeToString()
        for (field in listOf("\"id\":", "\"title\":\"A & B.mp4\"", "\"sizeBytes\":256", "\"durationMs\":1234", "\"dateModifiedEpochMs\":1700000000000", "\"streamPath\":\"/video/0")) {
            assertTrue(json, json.contains(field))
        }
        assertFalse(json.contains("Remote"))
        assertArrayEquals(bytes, request("/video/0/A%20%26%20B.mp4").body())
    }

    @Test fun servesStableDeviceIdentityForGetAndHead() {
        val response = request("/api/info")
        assertEquals(200, response.responseCode)
        val json = response.body().decodeToString()
        assertTrue(json.contains("\"deviceId\":\"$deviceId\""))
        assertTrue(json.contains("\"deviceName\":\"RC Player\""))
        assertTrue(json.contains("\"model\":"))
        assertTrue(json.contains("\"port\":$port"))
        assertTrue(json.contains("\"sharedVideoCount\":1"))

        val head = request("/api/info", method = "HEAD")
        assertEquals(200, head.responseCode)
        assertEquals(0, head.body().size)
        assertTrue(head.contentLength > 0)

        server.stop()
        server.start { emptyList() }
        val restarted = request("/api/info").body().decodeToString()
        assertTrue(restarted.contains("\"deviceId\":\"$deviceId\""))
        assertTrue(restarted.contains("\"sharedVideoCount\":0"))
    }

    @Test fun servesWholeFileAndHead() {
        val head = request("/video/0", method = "HEAD")
        assertEquals(200, head.responseCode)
        assertEquals(256, head.contentLength)
        assertEquals(0, head.body().size)
        assertArrayEquals(bytes, request("/video/0").body())
    }

    @Test fun fallsBackToFreePortAndStreamsWithoutSizeMetadata() {
        val other = RcLocalShareServerImpl(port = port, streamOpener = StreamOpener { bytes.inputStream() })
        try {
            other.start { listOf(VideoItem("7", "video.mp4", "content://videos/7", MediaSourceType.LOCAL)) }
            val state = other.stateFlow.value
            assertTrue(state.isRunning)
            assertNotEquals(port, state.port)
            val connection = URL("${state.shareUrl}/video/0").openConnection() as HttpURLConnection
            connection.readTimeout = 2000
            assertArrayEquals(bytes, connection.body())
        } finally {
            other.stop()
        }
    }

    @Test fun returnsExactInclusiveRange() {
        val response = request("/video/0", "bytes=10-29")
        assertEquals(206, response.responseCode)
        assertEquals("bytes", response.getHeaderField("Accept-Ranges"))
        assertEquals("bytes 10-29/256", response.getHeaderField("Content-Range"))
        assertEquals(20, response.contentLength)
        assertArrayEquals(bytes.copyOfRange(10, 30), response.body())
    }

    @Test fun handlesSuffixOpenAndUnsatisfiableRanges() {
        assertArrayEquals(bytes.takeLast(4).toByteArray(), request("/video/0", "bytes=-4").body())
        assertArrayEquals(bytes.takeLast(6).toByteArray(), request("/video/0", "bytes=250-").body())
        val invalid = request("/video/0", "bytes=256-")
        assertEquals(416, invalid.responseCode)
        assertEquals("bytes */256", invalid.getHeaderField("Content-Range"))
    }

    @Test fun multiRangeRequestFallsBackToFullResponse() {
        val response = request("/video/0", "bytes=0-9, 20-29")
        assertEquals(200, response.responseCode)
        assertEquals(256, response.contentLength)
        assertArrayEquals(bytes, response.body())
    }

    @Test fun castSessionRejectsWrongTokenAndInvalidSubtitleExtension() {
        val video = VideoItem("local:7", "clip.mp4", "content://videos/7", MediaSourceType.LOCAL, 1000, 256)
        val cast = RcLocalShareServerImpl(context = null, port = 0, deviceId = deviceId)
        try {
            val urls = cast.startCastSession(
                video = video,
                sizeResolver = { 256L },
                rangeOpener = RangeStreamOpener { _, pos, len -> bytes.copyOfRange(pos.toInt(), (pos + len).toInt()).inputStream() },
                subtitle = CastSubtitle("srt", "application/x-subrip", "1\n00:00:00,000 --> 00:00:01,000\nHi\n".toByteArray()),
            )
            val goodVideo = (URL(urls.videoUrl!!).openConnection() as HttpURLConnection).apply { readTimeout = 2000 }
            assertEquals(200, goodVideo.responseCode)
            assertArrayEquals(bytes, goodVideo.body())

            val badUrl = urls.videoUrl!!.replace(Regex("/cast/[^/]+/"), "/cast/wrong-token/")
            val badVideo = (URL(badUrl).openConnection() as HttpURLConnection).apply { readTimeout = 2000 }
            assertEquals(404, badVideo.responseCode)

            assertThrows(IllegalArgumentException::class.java) {
                cast.startCastSession(
                    video = null,
                    sizeResolver = { 0L },
                    rangeOpener = RangeStreamOpener { _, _, _ -> null },
                    subtitle = CastSubtitle("srt\r\nX-Injected: 1", "text/plain", byteArrayOf(1)),
                )
            }
        } finally {
            cast.stop()
        }
    }

    @Test fun stopClosesListenerAndIdleClients() {
        val boundPort = port
        Socket("127.0.0.1", boundPort).use { idle ->
            idle.soTimeout = 2000
            assertEquals(200, request("/").responseCode)
            server.stop()
            assertFalse(server.stateFlow.value.isRunning)
            assertEquals(-1, idle.getInputStream().read())
        }
        assertTrue(runCatching { Socket("127.0.0.1", boundPort).close() }.isFailure)
    }
}
