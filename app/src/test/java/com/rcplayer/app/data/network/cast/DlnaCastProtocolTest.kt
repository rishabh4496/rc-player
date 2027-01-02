package com.rcplayer.app.data.network.cast

import com.rcplayer.app.core.model.MediaSourceType
import com.rcplayer.app.core.model.VideoItem
import java.io.ByteArrayInputStream
import java.io.BufferedInputStream
import java.io.File
import java.net.InetAddress
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.URL
import kotlin.concurrent.thread
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.*
import org.junit.Test

class DlnaCastProtocolTest {
    @Test fun parsesOnlyMediaRendererSsdpResponses() {
        val raw = "HTTP/1.1 200 OK\r\nLOCATION: http://192.168.1.8:1400/xml/device.xml\r\nST: urn:schemas-upnp-org:device:MediaRenderer:1\r\n\r\n"
        assertEquals("http://192.168.1.8:1400/xml/device.xml", parseRendererSsdpResponse(raw))
        assertNull(parseRendererSsdpResponse(raw.replace("MediaRenderer", "MediaServer")))
        assertNull(parseRendererSsdpResponse(raw.replace("http://192.168.1.8:1400", "http://user:pass@192.168.1.8:1400")))
    }

    @Test fun buildsEscapedAvTransportSoapRequests() {
        val body = buildAvTransportSoap(
            "SetAVTransportURI",
            mapOf("InstanceID" to "0", "CurrentURI" to "http://phone/video?a=1&b=2", "CurrentURIMetaData" to "<DIDL>&\""),
        )
        assertTrue(body.contains("<CurrentURI>http://phone/video?a=1&amp;b=2</CurrentURI>"))
        assertTrue(body.contains("<CurrentURIMetaData>&lt;DIDL&gt;&amp;&quot;</CurrentURIMetaData>"))
    }

    @Test fun parsesRendererPositionResponse() {
        val info = parsePositionInfoResponse("<PositionInfo><TrackDuration>01:02:03</TrackDuration><RelTime>00:00:12</RelTime></PositionInfo>")
        assertEquals(3_723_000L, info?.durationMs)
        assertEquals(12_000L, info?.positionMs)
        assertNull(parsePositionInfoResponse("<PositionInfo><RelTime>NOT_IMPLEMENTED</RelTime></PositionInfo>"))
    }

    @Test fun fakeRendererFetchesOnlyTokenizedCastItemWithByteRanges() {
        val mediaBytes = ByteArray(256) { it.toByte() }
        val video = VideoItem("local-1", "sample.mp4", "file:///unused", MediaSourceType.LOCAL, 60_000, mediaBytes.size.toLong())
        val server = CastMediaServer(port = 0, bindAddress = InetAddress.getByName("127.0.0.1")) { _, position, length ->
            ByteArrayInputStream(mediaBytes.copyOfRange(position.toInt(), (position + length).toInt()))
        }
        val setUri = AtomicReference<String>()
        val fakeRenderer = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
        val rendererWorker = thread(name = "fake-dlna-renderer", isDaemon = true) {
            repeat(2) {
                fakeRenderer.accept().use { client ->
                    val input = BufferedInputStream(client.getInputStream())
                    val header = StringBuilder()
                    while (!header.endsWith("\r\n\r\n")) header.append(input.read().toChar())
                    val headers = header.toString()
                    val action = Regex("(?im)^SOAPAction:\\s*\"?(.*?)\"?\\r?$").find(headers)!!.groupValues[1]
                    val length = Regex("(?im)^Content-Length:\\s*(\\d+)").find(headers)!!.groupValues[1].toInt()
                    val body = ByteArray(length)
                    var offset = 0
                    while (offset < length) offset += input.read(body, offset, length - offset)
                    val soapBody = body.decodeToString()
                    if (action.contains("#SetAVTransportURI")) {
                        setUri.set(Regex("<CurrentURI>(.*?)</CurrentURI>").find(soapBody)!!.groupValues[1])
                    }
                    val actionName = action.substringAfter('#').trim('"')
                    val response = "<u:${actionName}Response xmlns:u=\"urn:schemas-upnp-org:service:AVTransport:1\"/>".toByteArray()
                    val responseHeaders = "HTTP/1.1 200 OK\r\nContent-Type: text/xml\r\nContent-Length: ${response.size}\r\nConnection: close\r\n\r\n"
                    client.getOutputStream().apply { write(responseHeaders.toByteArray()); write(response); flush() }
                }
            }
        }
        try {
            val mediaUrl = server.start(video)
            val renderer = DlnaRenderer("Fake TV", "http://127.0.0.1:${fakeRenderer.localPort}/control")
            val soap = DlnaSoapClient()
            soap.setTransportUri(renderer, mediaUrl, buildDidlLite(video, mediaUrl))
            soap.play(renderer)
            assertEquals(mediaUrl, setUri.get())

            val request = URL(mediaUrl).openConnection() as HttpURLConnection
            request.setRequestProperty("Range", "bytes=10-29")
            assertEquals(206, request.responseCode)
            assertEquals("bytes 10-29/256", request.getHeaderField("Content-Range"))
            assertArrayEquals(mediaBytes.copyOfRange(10, 30), request.inputStream.use { it.readBytes() })

            val tokenPath = URL(mediaUrl).path
            assertTrue(tokenPath.matches(Regex("/cast/[a-f0-9]{64}/video")))
            val invalid = URL(mediaUrl.replace(tokenPath, "/cast/${"0".repeat(64)}/video"))
                .openConnection() as HttpURLConnection
            assertEquals(404, invalid.responseCode)
        } finally {
            server.stop()
            fakeRenderer.close()
            rendererWorker.join(1_000)
        }
    }

    @Test fun buildDidlLiteIncludesFormatSpecificSubtitleMetadata() {
        val video = VideoItem("1", "episode.mkv", "file:///unused", MediaSourceType.LOCAL, 60_000, 256)
        val vtt = buildDidlLite(video, "http://127.0.0.1:8090/cast/abc/video", "http://127.0.0.1:8090/cast/abc/subtitle.vtt")
        assertTrue(vtt.contains("protocolInfo=\"http-get:*:text/vtt:*\""))
        assertTrue(vtt.contains("<sec:CaptionInfoEx sec:type=\"vtt\">http://127.0.0.1:8090/cast/abc/subtitle.vtt</sec:CaptionInfoEx>"))
        assertTrue(vtt.contains("<sec:CaptionInfo sec:type=\"vtt\">http://127.0.0.1:8090/cast/abc/subtitle.vtt</sec:CaptionInfo>"))

        val ass = buildDidlLite(video, "http://127.0.0.1:8090/cast/abc/video", "http://127.0.0.1:8090/cast/abc/subtitle.ass")
        assertTrue(ass.contains("protocolInfo=\"http-get:*:text/x-ssa:*\""))
        assertTrue(ass.contains("<sec:CaptionInfoEx sec:type=\"ass\">"))

        val sup = buildDidlLite(video, "http://127.0.0.1:8090/cast/abc/video", "http://127.0.0.1:8090/cast/abc/subtitle.sup")
        assertFalse(sup.contains("text/srt"))
        assertFalse(sup.contains("CaptionInfo"))
        assertNull(subtitleFormatFor("movie.sup"))
        assertNull(subtitleFormatFor("subtitle.bin", byteArrayOf('P'.code.toByte(), 'G'.code.toByte(), 0, 1)))
    }

    @Test fun parsesNamespacedAndAttributedTransportStateAndRejectsCrossHostRenderer() {
        assertEquals(
            "PLAYING",
            parseTransportState(
                """<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/"><s:Body>
                    <u:GetTransportInfoResponse xmlns:u="urn:schemas-upnp-org:service:AVTransport:1">
                      <u:CurrentTransportState dt="str">PLAYING</u:CurrentTransportState>
                    </u:GetTransportInfoResponse></s:Body></s:Envelope>""",
            ),
        )
        val crossHostXml = """
            <root xmlns="urn:schemas-upnp-org:device-1-0"><device>
              <friendlyName>Rogue TV</friendlyName><serviceList>
              <service><serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType>
              <controlURL>http://192.168.1.1:80/admin</controlURL></service></serviceList></device></root>
        """.trimIndent()
        assertNull(parseRendererDescription("http://192.168.1.8:1400/device.xml", crossHostXml))
    }

    @Test fun castMediaServerServesLocalSubtitleSidecarWithHeadRangeAndTokenIsolation() {
        val mediaBytes = ByteArray(128) { it.toByte() }
        val subtitleBytes = "WEBVTT\n\n00:00:01.000 --> 00:00:03.000\nHello TV\n".toByteArray()
        val tempSub = File.createTempFile("rc-cast-sub", ".tmp").apply {
            writeBytes(subtitleBytes)
            deleteOnExit()
        }
        val video = VideoItem("local-1", "movie.mp4", "file:///unused", MediaSourceType.LOCAL, 60_000, mediaBytes.size.toLong())
        val server = CastMediaServer(port = 0, bindAddress = InetAddress.getByName("127.0.0.1")) { _, position, length ->
            ByteArrayInputStream(mediaBytes.copyOfRange(position.toInt(), (position + length).toInt()))
        }
        try {
            val urls = server.start(video, tempSub.toURI().toString())
            assertNotNull(urls.videoUrl)
            val subUrl = requireNotNull(urls.subtitleUrl)
            assertTrue(URL(subUrl).path.matches(Regex("/cast/[a-f0-9]{64}/subtitle\\.vtt")))

            val videoHead = (URL(urls.videoUrl).openConnection() as HttpURLConnection).apply { requestMethod = "HEAD" }
            assertEquals(200, videoHead.responseCode)
            assertEquals(subUrl, videoHead.getHeaderField("CaptionInfo.sec"))

            val subHead = (URL(subUrl).openConnection() as HttpURLConnection).apply { requestMethod = "HEAD" }
            assertEquals(200, subHead.responseCode)
            assertEquals("text/vtt", subHead.contentType.substringBefore(';').trim())
            assertEquals(subtitleBytes.size, subHead.contentLength)

            val subGet = URL(subUrl).openConnection() as HttpURLConnection
            assertEquals(200, subGet.responseCode)
            assertArrayEquals(subtitleBytes, subGet.inputStream.use { it.readBytes() })

            val subRange = (URL(subUrl).openConnection() as HttpURLConnection).apply {
                setRequestProperty("Range", "bytes=0-5")
            }
            assertEquals(206, subRange.responseCode)
            assertEquals("bytes 0-5/${subtitleBytes.size}", subRange.getHeaderField("Content-Range"))
            assertArrayEquals("WEBVTT".toByteArray(), subRange.inputStream.use { it.readBytes() })

            val badToken = URL(subUrl.replace(URL(subUrl).path, "/cast/${"0".repeat(64)}/subtitle.vtt"))
                .openConnection() as HttpURLConnection
            assertEquals(404, badToken.responseCode)
        } finally {
            server.stop()
            tempSub.delete()
        }
    }

    @Test fun castMediaServerServesSubtitleOnlyForDirectHttpVideoAndSkipsUnreadableSubtitles() {
        val subtitleBytes = "1\n00:00:01,000 --> 00:00:02,000\nLine 1\n".toByteArray()
        val video = VideoItem("remote-1", "movie.mp4", "http://192.168.1.20/movie.mp4", MediaSourceType.NETWORK, 60_000, 256)
        val server = CastMediaServer(
            port = 0,
            bindAddress = InetAddress.getByName("127.0.0.1"),
            streamOpener = { _, _, _ -> error("video should not be opened") },
            subtitleOpener = { uri -> if (uri == "smb://share/movie.srt") ByteArrayInputStream(subtitleBytes) else null },
        )
        try {
            val subOnly = server.start(video = null, subtitleUri = "smb://share/movie.srt", fallbackItem = video)
            assertNull(subOnly.videoUrl)
            val subUrl = requireNotNull(subOnly.subtitleUrl)
            assertTrue(URL(subUrl).path.endsWith("/subtitle.srt"))
            val getSub = URL(subUrl).openConnection() as HttpURLConnection
            assertEquals(200, getSub.responseCode)
            assertArrayEquals(subtitleBytes, getSub.inputStream.use { it.readBytes() })

            val missingSub = server.start(
                video = VideoItem("local-2", "local.mp4", "file:///unused", MediaSourceType.LOCAL, 60_000, 64),
                subtitleUri = "file:///nonexistent/missing.srt",
            )
            assertNotNull(missingSub.videoUrl)
            assertNull(missingSub.subtitleUrl)
        } finally {
            server.stop()
        }
    }
}
