package com.rcplayer.app.data.network.protocols

import com.rcplayer.app.platform.encodeLink
import com.rcplayer.app.core.model.*
import java.io.*
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Base64
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

class WebDavHttpProtocolClient {
    suspend fun listDirectory(profile: NetworkHostProfile, path: String = "") = browse {
        profile.requireSecureOrOptedIn()
        val directory = URI(profile.httpUri(path).toASCIIString().trimEnd('/') + "/")
        val auth = profile.authorization()
        when (profile.protocol) {
            NetworkProtocol.WEBDAV -> {
                val xml = propfind(directory, auth)
                xml.elements("response").toList().mapNotNull {
                    link(profile, directory, it.value.tag("href"), it.value.hasTag("collection"),
                        it.value.tag("getcontentlength").toLongOrNull() ?: 0,
                        it.value.tag("getlastmodified").toEpochMillis())
                }.distinctBy { it.streamUri ?: it.fullPath }
            }
            NetworkProtocol.RC_SHARE -> {
                val videos = if (path.isEmpty()) try {
                    shareVideos(directory, request(directory.resolve("/api/videos")))
                } catch (e: HttpFailure) {
                    if (e.status in listOf(401, 403)) throw e
                    null
                } catch (_: IllegalArgumentException) {
                    null
                } else null
                videos ?: html(profile, directory, null)
            }
            NetworkProtocol.HTTP -> html(profile, directory, auth)
            else -> error("Unsupported HTTP protocol")
        }
    }

    private fun html(profile: NetworkHostProfile, directory: URI, auth: String?) =
        Regex("""<a\s+[^>]*?\bhref\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
            .findAll(request(directory, auth)).mapNotNull {
                link(profile, directory, it.groupValues[1].unescapeXml(), false, 0)
            }.distinctBy { it.streamUri ?: it.fullPath }.toList()

    private fun link(
        profile: NetworkHostProfile,
        directory: URI,
        href: String,
        collection: Boolean,
        size: Long,
        dateModifiedEpochMs: Long = 0L,
    ): NetworkEntry? {
        if (href.isBlank() || href.startsWith('?') || href.startsWith('#')) return null
        val url = directory.webLink(href) ?: return null
        if (!url.host.equals(directory.host, ignoreCase = true) ||
            !url.scheme.equals(directory.scheme, ignoreCase = true) ||
            url.toURL().let { if (it.port < 0) it.defaultPort else it.port } != directory.port ||
            !url.path.startsWith(directory.path)
        ) return null
        val relative = url.path.removePrefix(directory.path).trimEnd('/')
        // This app's own share page lists every video as video/<number>/<name>.
        val name = if (profile.protocol == NetworkProtocol.RC_SHARE && relative.startsWith("video/")) {
            relative.substringAfterLast('/')
        } else relative
        val folder = collection || url.path.endsWith('/')
        if (name.isEmpty() || name == "." || name == ".." || '/' in name || (!folder && !name.isVideo() && !isSubtitleFile(name))) return null
        val path = url.path.removePrefix(profile.httpUri("").path.trimEnd('/') + "/").trimEnd('/')
        return NetworkEntry(
            "${profile.id}/$path", name, path, folder, size,
            if (folder) null else url.toASCIIString(), dateModifiedEpochMs = dateModifiedEpochMs,
        )
    }

    private fun shareVideos(directory: URI, body: String): List<NetworkEntry>? {
        val root = JsonReader(body).value()
        val videos = (if (root is Map<*, *>) root["videos"] else root) as? List<*> ?: return null
        return videos.mapNotNull { row ->
            val video = row as? Map<*, *> ?: return@mapNotNull null
            val id = video["id"]?.toString()
            val href = video["streamUrl"] ?: video["streamUri"] ?: video["url"] ?: video["streamPath"]
                ?: id?.let { "/stream/" + encodePath(it) } ?: return@mapNotNull null
            val uri = directory.webLink(href.toString()) ?: return@mapNotNull null
            val name = video["title"] ?: video["name"] ?: uri.path.substringAfterLast('/')
            NetworkEntry(id ?: uri.toString(), name.toString(), uri.path, false,
                video["sizeBytes"].toString().toLongOrNull() ?: 0, uri.toASCIIString(),
                video["durationMs"].toString().toLongOrNull() ?: 0, video["mimeType"] as? String,
                dateModifiedEpochMs = video["dateModifiedEpochMs"].toString().toLongOrNull()
                    ?: video["dateModifiedEpochMs"].toString().toEpochMillis())
        }
    }
}

private fun String?.toEpochMillis(): Long {
    if (isNullOrBlank()) return 0L
    return runCatching { ZonedDateTime.parse(this, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() }
        .recoverCatching { Instant.parse(this).toEpochMilli() }
        .getOrDefault(0L)
}

internal fun NetworkHostProfile.requireSecureOrOptedIn() {
    if (protocol in CLEAR_HTTP_PROFILE_PROTOCOLS && !useHttps && !allowInsecureTransport) {
        throw IOException(
            "Unencrypted HTTP is disabled for this host. Enable 'Allow unencrypted connection' only " +
                "after confirming this is safe, or use HTTPS."
        )
    }
}

private val CLEAR_HTTP_PROFILE_PROTOCOLS = setOf(
    NetworkProtocol.WEBDAV,
    NetworkProtocol.HTTP,
    NetworkProtocol.RC_SHARE,
    NetworkProtocol.JELLYFIN,
    NetworkProtocol.PLEX,
)

internal fun NetworkHostProfile.httpUri(path: String, rawQuery: String? = null): URI {
    val base = URI(if (useHttps) "https" else "http", null, host, port, remotePath(path), null, null)
    return if (rawQuery.isNullOrEmpty()) base else URI("${base.toASCIIString()}?$rawQuery")
}

internal fun NetworkHostProfile.authorization(): String? = if (username.isBlank()) null else
    "Basic " + Base64.getEncoder().encodeToString("$username:$password".toByteArray())

internal fun URI.webLink(href: String): URI? = runCatching { resolve(encodeLink(href)!!) }
    .getOrNull()?.takeIf { it.scheme in listOf("http", "https") && it.host != null && it.userInfo == null }

internal class HttpFailure(val status: Int) : IOException(
    if (status == 401 || status == 403) "Authentication failed (HTTP $status). Check credentials and access permissions."
    else "HTTP $status. Check the server address and folder path."
)

internal fun request(uri: URI, auth: String? = null, soap: String? = null): String = httpRequest(
    uri,
    headers = buildMap {
        if (auth != null) put("Authorization", auth)
        if (soap != null) {
            put("Content-Type", "text/xml; charset=utf-8")
            put("SOAPAction", "\"urn:schemas-upnp-org:service:ContentDirectory:1#Browse\"")
        }
    },
    method = if (soap == null) "GET" else "POST",
    body = soap?.toByteArray(),
    allowRedirects = auth == null,
)

internal fun httpRequest(
    uri: URI,
    method: String = "GET",
    headers: Map<String, String> = emptyMap(),
    body: ByteArray? = null,
    allowRedirects: Boolean = headers.isEmpty(),
): String {
    val connection = uri.toURL().openConnection() as HttpURLConnection
    try {
        connection.connectTimeout = 8_000
        connection.readTimeout = 10_000
        // Never forward a credential header across a redirect to another host.
        connection.instanceFollowRedirects = allowRedirects
        connection.requestMethod = method
        headers.forEach(connection::setRequestProperty)
        if (body != null) {
            connection.doOutput = true
            connection.outputStream.use { it.write(body) }
        }
        val status = connection.responseCode
        if (status !in 200..299) throw HttpFailure(status)
        return connection.inputStream.use { readLimitedText(it, MAX_HTTP_RESPONSE_BYTES) }
    } finally {
        connection.disconnect()
    }
}

private const val MAX_HTTP_RESPONSE_BYTES = 4 * 1024 * 1024

private fun readLimitedText(input: InputStream, maxBytes: Int): String {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    var total = 0
    while (true) {
        val read = input.read(buffer)
        if (read < 0) break
        total += read
        if (total > maxBytes) throw IOException("Server response exceeded ${maxBytes / (1024 * 1024)} MB limit")
        out.write(buffer, 0, read)
    }
    return out.toString("UTF-8")
}

private fun DataInputStream.headerLine(): String = buildString {
    while (length < 8192) {
        when (val byte = read()) {
            -1 -> throw EOFException("Incomplete WebDAV response")
            10 -> return@buildString
            13 -> continue
            else -> append(byte.toChar())
        }
    }
    throw IOException("WebDAV header too long")
}

// HttpURLConnection rejects PROPFIND on the JVM. An empty request body means allprop (RFC 4918).
private fun propfind(uri: URI, auth: String?): String = Socket().use { tcp ->
    tcp.connect(InetSocketAddress(uri.host, uri.port), 8_000)
    tcp.soTimeout = 10_000
    val socket = if (uri.scheme == "https") {
        val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
        (factory.createSocket(tcp, uri.host, uri.port, true) as SSLSocket).apply {
            sslParameters = sslParameters.apply { endpointIdentificationAlgorithm = "HTTPS" }
            startHandshake()
        }
    } else tcp
    socket.use {
        val headers = buildString {
            append("PROPFIND ${uri.rawPath} HTTP/1.1\r\nHost: ${uri.rawAuthority}\r\nDepth: 1\r\n")
            if (auth != null) append("Authorization: $auth\r\n")
            append("Content-Length: 0\r\nConnection: close\r\n\r\n")
        }
        it.getOutputStream().write(headers.toByteArray())
        val input = DataInputStream(it.getInputStream().buffered())
        val status = input.headerLine().split(' ').getOrNull(1)?.toIntOrNull() ?: throw IOException("Invalid WebDAV response")
        if (status !in 200..299) throw HttpFailure(status)
        val fields = generateSequence { input.headerLine() }.takeWhile(String::isNotEmpty)
            .associate { line -> line.substringBefore(':').lowercase() to line.substringAfter(':').trim() }
        val body = ByteArrayOutputStream()
        fun readBlock(length: Long) {
            if (body.size() + length > MAX_HTTP_RESPONSE_BYTES) {
                throw IOException("WebDAV response exceeded ${MAX_HTTP_RESPONSE_BYTES / (1024 * 1024)} MB limit")
            }
            val buffer = ByteArray(8192)
            var left = length
            while (left > 0) {
                val count = minOf(left, buffer.size.toLong()).toInt()
                input.readFully(buffer, 0, count)
                body.write(buffer, 0, count)
                left -= count
            }
        }
        when {
            fields["transfer-encoding"].equals("chunked", true) -> while (true) {
                val sizeToken = input.headerLine().substringBefore(';').trim()
                val size = sizeToken.toLongOrNull(16)?.takeIf { it >= 0L }
                    ?: throw IOException("Invalid WebDAV chunk size")
                if (size == 0L) break
                readBlock(size)
                input.headerLine()
            }
            "content-length" in fields -> {
                val contentLength = fields.getValue("content-length").toLongOrNull()?.takeIf { it >= 0L }
                    ?: throw IOException("Invalid WebDAV Content-Length")
                readBlock(contentLength)
            }
            else -> {
                val buffer = ByteArray(8192)
                var total = 0
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > MAX_HTTP_RESPONSE_BYTES) {
                        throw IOException("WebDAV response exceeded ${MAX_HTTP_RESPONSE_BYTES / (1024 * 1024)} MB limit")
                    }
                    body.write(buffer, 0, read)
                }
            }
        }
        body.toString("UTF-8")
    }
}

// Small JSON reader for the share manifest. Bound recursion for untrusted listings.
internal class JsonReader(private val text: String) {
    private var index = 0
    private fun peek(): Char {
        while (text.getOrNull(index)?.isWhitespace() == true) index++
        return requireNotNull(text.getOrNull(index))
    }

    private fun consume(c: Char): Boolean {
        if (peek() != c) return false
        index++
        return true
    }

    fun value(depth: Int = 0): Any? {
        require(depth < 32)
        return when {
            consume('{') -> {
                val map = mutableMapOf<String, Any?>()
                if (!consume('}')) {
                    do {
                        val key = string()
                        require(consume(':'))
                        map[key] = value(depth + 1)
                    } while (consume(','))
                    require(consume('}'))
                }
                map
            }
            consume('[') -> {
                val list = mutableListOf<Any?>()
                if (!consume(']')) {
                    do { list.add(value(depth + 1)) } while (consume(','))
                    require(consume(']'))
                }
                list
            }
            peek() == '"' -> string()
            else -> {
                val start = index
                while (index < text.length && text[index] !in ",]} \r\n\t") index++
                val token = text.substring(start, index)
                require(token in listOf("true", "false", "null") || token.toDoubleOrNull() != null)
                token.takeUnless { it == "null" }
            }
        }
    }

    private fun string(): String = buildString {
        require(consume('"'))
        while (true) {
            val c = requireNotNull(text.getOrNull(index++))
            if (c == '"') break
            append(if (c != '\\') c else when (val escape = requireNotNull(text.getOrNull(index++))) {
                'u' -> {
                    require(index + 4 <= text.length)
                    text.substring(index, index + 4).toInt(16).toChar().also { index += 4 }
                }
                'n' -> '\n'
                'r' -> '\r'
                't' -> '\t'
                'b' -> '\b'
                'f' -> '\u000c'
                '"', '/', '\\' -> escape
                else -> throw IllegalArgumentException("Invalid JSON escape")
            })
        }
    }
}
