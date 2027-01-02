package com.rcplayer.app.data.network.server

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import com.rcplayer.app.core.contracts.LocalShareServer
import com.rcplayer.app.core.model.LocalShareServerState
import com.rcplayer.app.core.model.MediaSourceType
import com.rcplayer.app.core.model.VideoItem
import com.rcplayer.app.core.model.videoMimeType
import com.rcplayer.app.data.network.discovery.lanAddress
import java.io.*
import java.net.*
import java.util.UUID
import java.util.concurrent.*
import kotlin.concurrent.thread
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

fun interface StreamOpener {
    fun open(video: VideoItem): InputStream?
}

fun interface RangeStreamOpener {
    fun open(video: VideoItem, position: Long, length: Long): InputStream?
}

class CastSubtitle(
    val extension: String,
    val mimeType: String,
    val bytes: ByteArray,
)

data class CastMediaUrls(
    val videoUrl: String?,
    val subtitleUrl: String?,
)

private fun VideoItem.file(): File? = when {
    uri.startsWith("file:") -> runCatching { File(URI(uri)) }.getOrNull()
    uri.startsWith("/") -> File(uri)
    else -> null
}

class RcLocalShareServerImpl(
    context: Context? = null,
    private val port: Int = 8090,
    private val streamOpener: StreamOpener = StreamOpener { video ->
        video.file()?.inputStream() ?: context?.contentResolver?.openInputStream(Uri.parse(video.uri))
    },
    deviceId: String? = null,
    private val bindAddressOverride: InetAddress? = null,
) : LocalShareServer {
    private val app = context?.applicationContext
    private val explicitDeviceId = deviceId?.trim()?.takeIf { it.isNotEmpty() }
    private val deviceId: String by lazy { explicitDeviceId ?: loadOrCreateDeviceId() }
    private val state = MutableStateFlow(LocalShareServerState())
    override val stateFlow = state.asStateFlow()
    private var session: Session? = null
    private var unregister: (() -> Unit)? = null
    private var unwatchNetwork: (() -> Unit)? = null

    /** Starts a dedicated, non-advertised one-item session for DLNA casting. */
    @Synchronized fun startCast(
        video: VideoItem,
        sizeResolver: (VideoItem) -> Long,
        rangeOpener: RangeStreamOpener,
    ): String = requireNotNull(startCastSession(video, sizeResolver, rangeOpener).videoUrl)

    /** Starts a tokenized cast session for a local/network video and/or external subtitle sidecar. */
    @Synchronized fun startCastSession(
        video: VideoItem?,
        sizeResolver: (VideoItem) -> Long,
        rangeOpener: RangeStreamOpener,
        subtitle: CastSubtitle? = null,
    ): CastMediaUrls {
        stop()
        if (video == null && subtitle == null) return CastMediaUrls(null, null)
        val size = video?.let {
            sizeResolver(it).takeIf { len -> len > 0 }
                ?: error("The file size is unavailable, so this TV cannot seek or stream it safely")
        }
        if (subtitle != null) {
            require(SUBTITLE_EXTENSION_PATTERN.matches(subtitle.extension)) { "Invalid subtitle extension" }
        }
        val address = bindAddressOverride ?: if (app == null) InetAddress.getByName("127.0.0.1")
            else lanAddress() ?: error("No local Wi-Fi address available")
        val socket = try { ServerSocket(port, 32, address) } catch (_: BindException) { ServerSocket(0, 32, address) }
        return try {
            val token = ByteArray(32).also(java.security.SecureRandom()::nextBytes)
                .joinToString("") { "%02x".format(it) }
            val host = formatHostForUrl(address)
            val baseUrl = "http://$host:${socket.localPort}/cast/$token"
            val videoUrl = video?.let { "$baseUrl/video" }
            val subtitleUrl = subtitle?.let { "$baseUrl/subtitle.${it.extension}" }
            val active = Session(
                socket = socket,
                videos = listOfNotNull(video),
                castToken = token,
                castSize = size,
                rangeOpener = rangeOpener.takeIf { video != null },
                castSubtitle = subtitle,
                castSubtitleUrl = subtitleUrl,
            )
            session = active
            thread(name = "RC Player cast HTTP", isDaemon = true) { active.acceptClients() }
            state.value = LocalShareServerState(
                isRunning = true,
                shareUrl = "http://$host:${socket.localPort}",
                deviceName = "RC Player",
                port = socket.localPort,
                sharedVideoCount = if (video != null) 1 else 0,
            )
            CastMediaUrls(videoUrl, subtitleUrl)
        } catch (error: Throwable) {
            if (session?.socket !== socket) runCatching { socket.close() }
            throw error
        }
    }

    @Synchronized override fun start(videosProvider: () -> List<VideoItem>) {
        if (session != null) return
        try {
            // Keep indices stable across listing, playback and later seek requests.
            val videos = videosProvider().filter { it.sourceType == MediaSourceType.LOCAL }.map {
                if (it.sizeBytes > 0) it else it.copy(sizeBytes = it.file()?.length() ?: 0)
            }
            val address = bindAddressOverride ?: if (app == null) InetAddress.getByName("127.0.0.1")
                else lanAddress() ?: error("No local Wi-Fi address available")
            val socket = try {
                ServerSocket(port, 32, address)
            } catch (busy: BindException) {
                ServerSocket(0, 32, address)
            }
            val active = Session(socket, videos)
            session = active
            thread(name = "RC Player HTTP", isDaemon = true) { active.acceptClients() }
            val name = deviceName()
            state.value = LocalShareServerState(
                isRunning = true, shareUrl = "http://${formatHostForUrl(address)}:${socket.localPort}",
                deviceName = name, port = socket.localPort, sharedVideoCount = videos.size,
            )
            followAddress(active, address, videos)
            // URL sharing is already live, so a discovery failure only adds a warning.
            runCatching { advertise(name, socket.localPort) { reason -> discoveryFailed(active, reason) } }
                .onFailure { discoveryFailed(active, it.message ?: it.javaClass.simpleName) }
        } catch (error: Exception) {
            stop()
            state.value = LocalShareServerState(errorMessage = error.message ?: "Could not start sharing")
        }
    }

    /** The listener is bound to one address, so a move to another network needs a new one. */
    private fun followAddress(owner: Session, bound: InetAddress, videos: List<VideoItem>) {
        if (bindAddressOverride != null) return
        val manager = app?.getSystemService(ConnectivityManager::class.java) ?: return
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
                synchronized(this@RcLocalShareServerImpl) {
                    val now = lanAddress()
                    if (session !== owner || now == null || now == bound) return
                    stop()
                    start { videos }
                }
            }
        }
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .addTransportType(NetworkCapabilities.TRANSPORT_ETHERNET)
            .build()
        runCatching {
            manager.registerNetworkCallback(request, callback)
            unwatchNetwork = { manager.unregisterNetworkCallback(callback) }
        }
    }

    @Synchronized private fun discoveryFailed(owner: Session, reason: String) {
        if (session !== owner) return // late callback from a stopped or replaced session
        state.value = state.value.copy(
            errorMessage = "Sharing works at the URL above, but auto-discovery failed: $reason",
        )
    }

    private fun advertise(name: String, port: Int, onFailure: (String) -> Unit) {
        val context = app ?: return
        val manager = context.getSystemService(NsdManager::class.java)
            ?: return onFailure("this device has no network service discovery")
        val listener = object : NsdManager.RegistrationListener {
            override fun onRegistrationFailed(info: NsdServiceInfo, code: Int) = onFailure("NSD error $code")
            override fun onUnregistrationFailed(info: NsdServiceInfo, code: Int) {}
            override fun onServiceRegistered(info: NsdServiceInfo) {}
            override fun onServiceUnregistered(info: NsdServiceInfo) {}
        }
        val info = NsdServiceInfo().apply {
            serviceName = name
            serviceType = "_rcplayer._tcp."
            this.port = port
            runCatching { setAttribute("deviceId", deviceId) }
        }
        manager.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
        unregister = { manager.unregisterService(listener) }
    }

    @Synchronized override fun stop() {
        session?.close()
        session = null
        runCatching { unregister?.invoke() }
        unregister = null
        runCatching { unwatchNetwork?.invoke() }
        unwatchNetwork = null
        state.value = LocalShareServerState()
    }

    private inner class Session(
        val socket: ServerSocket,
        val videos: List<VideoItem>,
        val castToken: String? = null,
        val castSize: Long? = null,
        val rangeOpener: RangeStreamOpener? = null,
        val castSubtitle: CastSubtitle? = null,
        val castSubtitleUrl: String? = null,
    ) {
        private val clients = ConcurrentHashMap.newKeySet<Socket>()
        private val workers = ThreadPoolExecutor(0, 12, 30, TimeUnit.SECONDS, SynchronousQueue())

        fun acceptClients() {
            while (!socket.isClosed) {
                val client = try { socket.accept() } catch (_: IOException) { break }
                clients.add(client)
                try {
                    workers.execute {
                        try {
                            client.use {
                                it.soTimeout = 5000
                                serve(it, this)
                            }
                        } catch (_: Exception) {
                            // Players routinely close the current request when seeking; ignore bad client input.
                        } finally {
                            clients.remove(client)
                        }
                    }
                } catch (_: RejectedExecutionException) {
                    clients.remove(client)
                    // Do not write synchronously on the accept thread; a stalled peer would block new clients.
                    runCatching { client.close() }
                }
            }
        }

        fun close() {
            runCatching { socket.close() }
            workers.shutdownNow()
            clients.forEach { runCatching { it.close() } }
        }
    }

    private fun serve(client: Socket, session: Session) {
        val out = client.getOutputStream()
        val input = client.getInputStream().buffered()
        val header = StringBuilder()
        val headerDeadlineNanos = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (!header.endsWith("\r\n\r\n")) {
            if (System.nanoTime() >= headerDeadlineNanos) return out.headers("408 Request Timeout", 0)
            if (header.length >= 16384) return out.headers("431 Request Header Fields Too Large", 0)
            val byte = input.read()
            if (byte < 0) return
            header.append(byte.toChar())
        }
        val lines = header.lines()
        val request = lines.first().split(' ')
        if (request.size != 3) return out.headers("400 Bad Request", 0)
        val head = request[0] == "HEAD"
        if (!head && request[0] != "GET") return out.headers("405 Method Not Allowed", 0, extra = "Allow: GET, HEAD\r\n")
        val path = request[1].substringBefore('?')
        val videos = session.videos
        when {
            session.castToken != null && pathMatchesCastToken(path, session.castToken, "video") -> {
                val video = videos.singleOrNull() ?: return out.headers("404 Not Found", 0)
                val range = lines.firstOrNull { it.startsWith("Range:", true) }?.substringAfter(':')?.trim()
                stream(out, video, head, range, session)
            }
            session.castToken != null && session.castSubtitle != null &&
                pathMatchesCastToken(path, session.castToken, "subtitle.${session.castSubtitle.extension}") -> {
                val range = lines.firstOrNull { it.startsWith("Range:", true) }?.substringAfter(':')?.trim()
                serveBytes(out, session.castSubtitle.bytes, session.castSubtitle.mimeType, head, range)
            }
            session.castToken != null -> out.headers("404 Not Found", 0)
            path == "/" -> out.document("text/html", html(videos), head)
            path == "/api/videos" -> out.document("application/json", json(videos), head)
            path == "/api/info" -> out.document("application/json", infoJson(videos, session.socket.localPort), head)
            path.startsWith("/video/") -> {
                val index = path.removePrefix("/video/").substringBefore('/').toIntOrNull()
                val video = index?.let(videos::getOrNull) ?: return out.headers("404 Not Found", 0)
                val range = lines.firstOrNull { it.startsWith("Range:", true) }?.substringAfter(':')?.trim()
                stream(out, video, head, range, session)
            }
            else -> out.headers("404 Not Found", 0)
        }
    }

    private fun stream(out: OutputStream, video: VideoItem, head: Boolean, range: String?, session: Session) {
        val mime = videoMimeType(video.title)
        val size = session.castSize ?: video.sizeBytes.takeIf { it > 0 } ?: runCatching {
            app?.contentResolver?.openAssetFileDescriptor(Uri.parse(video.uri), "r")?.use { it.length }
        }.getOrNull()
        // Some document providers expose only a sequential pipe. EOF delimits that response.
        if (size == null || size < 0) {
            if (head) return out.headers("200 OK", null, mime)
            val source = open(video) ?: return out.headers("404 Not Found", 0)
            source.use {
                out.headers("200 OK", null, mime)
                it.copyTo(out, 64 * 1024)
            }
            return
        }
        val accept = "Accept-Ranges: bytes\r\n"
        // Per RFC 9110 §14.2, servers that do not send multipart/byteranges ignore multi-range requests.
        val effectiveRange = range?.takeUnless(::isMultiRange)
        val span = if (effectiveRange == null) 0L until size else parseRange(effectiveRange, size)
            ?: return out.headers("416 Range Not Satisfiable", 0, extra = "${accept}Content-Range: bytes */$size\r\n")
        val count = span.last - span.first + 1
        val status = if (effectiveRange == null) "200 OK" else "206 Partial Content"
        val captionHeader = session.castSubtitleUrl?.let { "CaptionInfo.sec: $it\r\n" }.orEmpty()
        val extra = (if (effectiveRange == null) accept else "${accept}Content-Range: bytes ${span.first}-${span.last}/$size\r\n") +
            captionHeader
        if (head) return out.headers(status, count, mime, extra)
        session.rangeOpener?.let { opener ->
            val source = try { opener.open(video, span.first, count) }
                catch (_: Exception) { return out.headers("502 Bad Gateway", 0) }
                ?: return out.headers("404 Not Found", 0)
            source.use {
                out.headers(status, count, mime, extra)
                val buffer = ByteArray(64 * 1024)
                var remaining = count
                var zeroReads = 0
                while (remaining > 0) {
                    val read = it.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                    if (read < 0) break
                    if (read == 0) {
                        if (++zeroReads >= MAX_ZERO_READS) break
                        Thread.yield()
                        continue
                    }
                    zeroReads = 0
                    out.write(buffer, 0, read)
                    remaining -= read
                }
            }
            return
        }
        val source = open(video) ?: return out.headers("404 Not Found", 0)
        source.use {
            var skip = span.first
            while (skip > 0) {
                val skipped = it.skip(skip)
                if (skipped > 0) skip -= skipped
                else if (it.read() == -1) return out.headers("500 Internal Server Error", 0)
                else skip--
            }
            out.headers(status, count, mime, extra)
            val buffer = ByteArray(64 * 1024)
            var remaining = count
            var zeroReads = 0
            while (remaining > 0) {
                val read = it.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                if (read < 0) break
                if (read == 0) {
                    if (++zeroReads >= MAX_ZERO_READS) break
                    Thread.yield()
                    continue
                }
                zeroReads = 0
                out.write(buffer, 0, read)
                remaining -= read
            }
        }
    }

    private fun serveBytes(out: OutputStream, bytes: ByteArray, mime: String, head: Boolean, range: String?) {
        val size = bytes.size.toLong()
        val accept = "Accept-Ranges: bytes\r\n"
        val effectiveRange = range?.takeUnless(::isMultiRange)
        if (size == 0L) {
            if (effectiveRange != null) {
                return out.headers("416 Range Not Satisfiable", 0, extra = "${accept}Content-Range: bytes */0\r\n")
            }
            return out.headers("200 OK", 0, mime, accept)
        }
        val span = if (effectiveRange == null) 0L until size else parseRange(effectiveRange, size)
            ?: return out.headers("416 Range Not Satisfiable", 0, extra = "${accept}Content-Range: bytes */$size\r\n")
        val count = span.last - span.first + 1
        val status = if (effectiveRange == null) "200 OK" else "206 Partial Content"
        val extra = if (effectiveRange == null) accept else "${accept}Content-Range: bytes ${span.first}-${span.last}/$size\r\n"
        out.headers(status, count, mime, extra)
        if (!head) out.write(bytes, span.first.toInt(), count.toInt())
    }

    private fun open(video: VideoItem) = runCatching { streamOpener.open(video) }.getOrNull()

    private fun loadOrCreateDeviceId(): String {
        val preferences = app?.getSharedPreferences("rc_local_share_prefs", Context.MODE_PRIVATE)
            ?: return UUID.randomUUID().toString()
        val current = preferences.getString("device_id", null)?.takeIf { it.isNotBlank() }
        if (current != null) return current
        val generated = UUID.randomUUID().toString()
        preferences.edit().putString("device_id", generated).apply()
        return generated
    }

    private fun deviceName(): String = if (app == null) "RC Player" else "RC Player ${Build.MODEL}"

    private fun infoJson(videos: List<VideoItem>, boundPort: Int): String {
        val model = if (app == null) "Unknown" else Build.MODEL
        val name = deviceName()
        return """{"deviceId":${deviceId.jsonQuoted()},"deviceName":${name.jsonQuoted()},"model":${model.jsonQuoted()},"port":$boundPort,"sharedVideoCount":${videos.size}}"""
    }
}

private val SUBTITLE_EXTENSION_PATTERN = Regex("""^[a-zA-Z0-9]{1,8}$""")

private fun formatHostForUrl(address: InetAddress): String {
    val hostAddress = address.hostAddress ?: "127.0.0.1"
    return if (address is Inet6Address) "[${hostAddress.substringBefore('%')}]" else hostAddress
}

private fun pathMatchesCastToken(path: String, expectedToken: String, suffix: String): Boolean {
    val prefix = "/cast/"
    val tail = "/$suffix"
    if (!path.startsWith(prefix) || !path.endsWith(tail) || path.length <= prefix.length + tail.length) return false
    val supplied = path.substring(prefix.length, path.length - tail.length)
    return java.security.MessageDigest.isEqual(
        supplied.toByteArray(Charsets.UTF_8),
        expectedToken.toByteArray(Charsets.UTF_8),
    )
}

private const val MAX_ZERO_READS = 64

private fun isMultiRange(header: String): Boolean =
    header.startsWith("bytes=", ignoreCase = true) && header.contains(',')

private fun parseRange(header: String, size: Long): LongRange? {
    val (start, end) = Regex("""bytes=(\d*)-(\d*)""", RegexOption.IGNORE_CASE)
        .matchEntire(header)?.destructured ?: return null
    if (size <= 0) return null
    if (start.isEmpty()) {
        val length = end.toLongOrNull()?.takeIf { it > 0 } ?: return null
        return maxOf(0L, size - length) until size
    }
    val first = start.toLongOrNull() ?: return null
    val last = if (end.isEmpty()) size - 1 else end.toLongOrNull() ?: return null
    return if (first >= size || last < first) null else first..minOf(last, size - 1)
}

private fun OutputStream.headers(status: String, length: Long?, type: String = "text/plain", extra: String = "") {
    val size = if (length == null) "" else "Content-Length: $length\r\n"
    write(("HTTP/1.1 $status\r\nContent-Type: $type\r\n$size" +
        "Connection: close\r\nCache-Control: no-store\r\n$extra\r\n").toByteArray())
}

private fun OutputStream.document(type: String, text: String, head: Boolean) {
    val body = text.toByteArray()
    headers("200 OK", body.size.toLong(), "$type; charset=utf-8")
    if (!head) write(body)
}

private fun html(videos: List<VideoItem>) = buildString {
    append("""<!doctype html><meta charset="utf-8"><meta name="viewport" content="width=device-width">
        <title>RC Player</title><style>body{background:#101319;color:white;font:17px system-ui;
        max-width:48rem;margin:3rem auto;padding:0 1rem}a{display:block;padding:1rem;color:#acd6ff;
        border-bottom:1px solid #343943;overflow-wrap:anywhere}a:hover{background:#222933}</style>
        <h1>RC Player</h1>""")
    videos.forEachIndexed { index, video ->
        val encoded = URLEncoder.encode(video.title, "UTF-8").replace("+", "%20")
        val title = video.title.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        append("""<a href="/video/$index/$encoded">$title</a>""")
    }
}

private fun String.jsonQuoted() = buildString {
    append('"')
    for (ch in this@jsonQuoted) when {
        ch == '"' || ch == '\\' -> append('\\').append(ch)
        ch < ' ' -> append("\\u").append(ch.code.toString(16).padStart(4, '0'))
        else -> append(ch)
    }
    append('"')
}

private fun json(videos: List<VideoItem>) = videos.indices.joinToString(",", "[", "]") { index ->
    val video = videos[index]
    """{"id":"$index","title":${video.title.jsonQuoted()},"sizeBytes":${video.sizeBytes},"durationMs":${video.durationMs},"dateModifiedEpochMs":${video.dateModifiedEpochMs},"streamPath":"/video/$index"}"""
}
