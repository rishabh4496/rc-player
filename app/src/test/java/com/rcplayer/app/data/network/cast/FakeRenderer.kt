package com.rcplayer.app.data.network.cast

import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/** An AVTransport renderer on localhost that records what it is told and reports what a test sets. */
internal class FakeRenderer : AutoCloseable {
    val actions = CopyOnWriteArrayList<String>()
    val uris = CopyOnWriteArrayList<String>()
    val metadata = CopyOnWriteArrayList<String>()
    val seekTargets = CopyOnWriteArrayList<String>()
    @Volatile var transportState = "PLAYING"
    @Volatile var relTime = "00:00:10"
    @Volatile var trackDuration = "00:01:00"
    /** How many Seek requests are still to be refused, as a TV that is still loading does. */
    @Volatile var seeksToRefuse = 0
    @Volatile var onPlay: (() -> Unit)? = null

    private val socket = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
    val renderer = DlnaRenderer("Fake TV", "http://127.0.0.1:${socket.localPort}/control")

    private val worker = thread(name = "fake-dlna-renderer", isDaemon = true) {
        while (!socket.isClosed) {
            val client = runCatching { socket.accept() }.getOrNull() ?: break
            runCatching { client.use(::answer) }
        }
    }

    private fun answer(client: Socket) {
        client.soTimeout = 1_000
        val input = BufferedInputStream(client.getInputStream())
        val header = StringBuilder()
        while (!header.endsWith("\r\n\r\n")) header.append(input.read().also { check(it >= 0) }.toChar())
        val action = Regex("(?im)^SOAPAction:\\s*\"?[^#]*#(\\w+)").find(header)!!.groupValues[1]
        val length = Regex("(?im)^Content-Length:\\s*(\\d+)").find(header)!!.groupValues[1].toInt()
        val body = ByteArray(length)
        var offset = 0
        while (offset < length) offset += input.read(body, offset, length - offset)
        val request = body.decodeToString()
        actions += action
        var status = "200 OK"
        var reply = ""
        when (action) {
            "SetAVTransportURI" -> {
                uris += xmlUnescape(Regex("<CurrentURI>(.*?)</CurrentURI>", RegexOption.DOT_MATCHES_ALL).find(request)!!.groupValues[1])
                metadata += xmlUnescape(Regex("<CurrentURIMetaData>(.*?)</CurrentURIMetaData>", RegexOption.DOT_MATCHES_ALL).find(request)?.groupValues?.get(1).orEmpty())
            }
            "Play" -> onPlay?.invoke()
            "Seek" -> {
                seekTargets += Regex("<Target>(.*?)</Target>").find(request)!!.groupValues[1]
                if (seeksToRefuse > 0) {
                    seeksToRefuse--
                    status = "500 Internal Server Error"
                    reply = "<errorDescription>Transition not available</errorDescription>"
                }
            }
            "GetTransportInfo" -> reply = "<CurrentTransportState>$transportState</CurrentTransportState>"
            "GetPositionInfo" -> reply = "<TrackDuration>$trackDuration</TrackDuration><RelTime>$relTime</RelTime>"
        }
        val response = "<u:${action}Response xmlns:u=\"urn:schemas-upnp-org:service:AVTransport:1\">$reply</u:${action}Response>".toByteArray()
        val headers = "HTTP/1.1 $status\r\nContent-Type: text/xml\r\nContent-Length: ${response.size}\r\nConnection: close\r\n\r\n"
        client.getOutputStream().apply { write(headers.toByteArray()); write(response); flush() }
    }

    override fun close() {
        socket.close()
        worker.join(1_000)
    }

    private fun xmlUnescape(value: String) = value
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
        .replace("&amp;", "&")
}

/** A media server bound to localhost, serving the same bytes for any video. */
internal fun localCastMediaServer(bytes: ByteArray = ByteArray(256) { it.toByte() }) =
    CastMediaServer(bindAddress = InetAddress.getByName("127.0.0.1")) { _, position, length ->
        ByteArrayInputStream(bytes.copyOfRange(position.toInt(), (position + length).toInt()))
    }

/** The controller works on real IO threads, so tests wait for it in real time. */
internal fun awaitTrue(what: String, condition: () -> Boolean) {
    val deadline = System.currentTimeMillis() + 5_000
    while (!condition()) {
        check(System.currentTimeMillis() < deadline) { "Timed out waiting for $what" }
        Thread.sleep(10)
    }
}
