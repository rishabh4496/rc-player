package com.rcplayer.app.data.network.cast

import com.rcplayer.app.core.model.MediaSourceType
import com.rcplayer.app.core.model.VideoItem
import java.io.ByteArrayInputStream
import java.io.BufferedInputStream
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
}
