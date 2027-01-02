package com.rcplayer.app.data.network.protocols

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.*
import com.rcplayer.app.core.model.NetworkHostProfile
import com.rcplayer.app.core.model.NetworkProtocol
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.Locale

private typealias ProfileResolver = (String) -> NetworkHostProfile?

private fun ProfileResolver.resolve(uri: Uri, vararg protocols: NetworkProtocol): Pair<NetworkHostProfile, String> {
    val (_, id, path) = parseProfileUri(uri.toString()) ?: throw IOException("Invalid network media URI")
    val profile = invoke(id) ?: throw IOException("Network profile missing. Reconnect to the host.")
    if (profile.protocol !in protocols) throw IOException("Network profile protocol has changed.")
    return profile to path
}

@UnstableApi
class FtpDataSource(profileResolver: ProfileResolver) : RemoteFileDataSource(profileResolver, NetworkProtocol.FTP) {
    private var connection: FtpConnection? = null

    override fun openStream(profile: NetworkHostProfile, path: String, position: Long): InputStream {
        val session = FtpConnection()
        connection = session
        session.connect(profile)
        val size = session.fileSize(path)
        if (size != null) {
            if (position > size) throw DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
            availableBytes = size - position
        }
        return session.retrieve(path, position)
    }

    override fun disconnect() {
        val previous = connection ?: return
        connection = null
        previous.close()
    }
}

@UnstableApi
class SftpDataSource(profileResolver: ProfileResolver) : RemoteFileDataSource(profileResolver, NetworkProtocol.SFTP) {
    private var connection: SftpConnection? = null

    override fun openStream(profile: NetworkHostProfile, path: String, position: Long): InputStream {
        val session = SftpConnection(profile)
        connection = session
        val channel = session.connect(profile)
        val literal = sftpLiteral(path)
        val size = channel.stat(literal).size
        if (position > size) throw DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
        availableBytes = size - position
        return channel.get(literal, null, position)
    }

    override fun disconnect() {
        val previous = connection
        connection = null
        previous?.close()
    }
}

@UnstableApi
abstract class RemoteFileDataSource(
    private val profileResolver: ProfileResolver,
    private val protocol: NetworkProtocol,
) : BaseDataSource(true) {
    private var stream: InputStream? = null
    private var currentUri: Uri? = null
    protected var availableBytes = C.LENGTH_UNSET.toLong()

    protected abstract fun openStream(profile: NetworkHostProfile, path: String, position: Long): InputStream
    protected abstract fun disconnect()

    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)
        val (profile, path) = profileResolver.resolve(dataSpec.uri, protocol)
        try {
            availableBytes = C.LENGTH_UNSET.toLong()
            stream = openStream(profile, profile.remotePath(path), dataSpec.position)
            if (dataSpec.length != C.LENGTH_UNSET.toLong()) {
                availableBytes = if (availableBytes < 0) dataSpec.length else minOf(availableBytes, dataSpec.length)
            }
            currentUri = dataSpec.uri
            transferStarted(dataSpec)
            return if (dataSpec.length < 0) availableBytes else dataSpec.length
        } catch (e: Exception) {
            runCatching { close() }.exceptionOrNull()?.let(e::addSuppressed)
            throw if (e is IOException) e else IOException("Unable to open $protocol file: ${e.message}", e)
        }
    }

    override fun getUri() = currentUri

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (availableBytes == 0L) return C.RESULT_END_OF_INPUT
        val limit = if (availableBytes < 0) length else minOf(length.toLong(), availableBytes).toInt()
        val count = stream?.read(buffer, offset, limit) ?: return C.RESULT_END_OF_INPUT
        if (count > 0) {
            if (availableBytes >= 0) availableBytes -= count
            bytesTransferred(count)
        }
        return count
    }

    override fun close() {
        val previous = stream
        stream = null
        try {
            try {
                previous?.close()
            } finally {
                disconnect()
            }
        } finally {
            if (currentUri != null) {
                currentUri = null
                transferEnded()
            }
        }
    }
}

@UnstableApi
class AuthHttpDataSourceFactory(private val profileResolver: ProfileResolver) : DataSource.Factory {
    override fun createDataSource(): DataSource = AuthHttpDataSource(profileResolver, SafeRedirectHttpDataSource())
}

/**
 * HTTP DataSource that handles redirects manually so authentication headers are never forwarded
 * across origin boundaries and HTTPS streams never silently downgrade to cleartext HTTP.
 */
@UnstableApi
internal class SafeRedirectHttpDataSource(
    private val connectTimeoutMs: Int = 8_000,
    private val readTimeoutMs: Int = 10_000,
) : BaseDataSource(true) {
    private var connection: HttpURLConnection? = null
    private var input: InputStream? = null
    private var resolvedUri: Uri? = null
    private var bytesRemaining = C.LENGTH_UNSET.toLong()
    private var opened = false

    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)
        val remaining = openUrl(
            startUrl = URL(dataSpec.uri.toString()),
            headers = dataSpec.httpRequestHeaders,
            position = dataSpec.position,
            length = dataSpec.length,
            method = dataSpec.httpMethodString,
            errorSpec = dataSpec,
        )
        transferStarted(dataSpec)
        return remaining
    }

    internal fun openUrl(
        startUrl: URL,
        headers: Map<String, String> = emptyMap(),
        position: Long = 0L,
        length: Long = C.LENGTH_UNSET.toLong(),
        method: String = "GET",
        errorSpec: DataSpec? = null,
    ): Long {
        val startOrigin = urlOrigin(startUrl)
        var currentUrl = startUrl
        var redirects = 0
        var activeConn: HttpURLConnection? = null
        try {
            while (true) {
                val conn = (currentUrl.openConnection() as? HttpURLConnection)
                    ?: throw IOException("Expected an HTTP or HTTPS URL")
                conn.instanceFollowRedirects = false
                conn.connectTimeout = connectTimeoutMs
                conn.readTimeout = readTimeoutMs
                conn.requestMethod = method
                conn.setRequestProperty("Accept-Encoding", "identity")
                val sameOrigin = urlOrigin(currentUrl) == startOrigin
                for ((key, value) in headers) {
                    if (sameOrigin || !isSensitiveAuthHeader(key)) {
                        conn.setRequestProperty(key, value)
                    }
                }
                if (position > 0L || length != C.LENGTH_UNSET.toLong()) {
                    val range = if (length != C.LENGTH_UNSET.toLong()) {
                        "bytes=$position-${position + length - 1}"
                    } else {
                        "bytes=$position-"
                    }
                    conn.setRequestProperty("Range", range)
                }
                val code = conn.responseCode
                if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                    val location = conn.getHeaderField("Location")
                    conn.disconnect()
                    if (location.isNullOrBlank()) throw IOException("HTTP $code redirect missing Location")
                    if (++redirects > MAX_REDIRECTS) throw IOException("Too many HTTP redirects")
                    val nextUrl = URL(currentUrl, location)
                    val nextScheme = nextUrl.protocol.lowercase(Locale.ROOT)
                    if (nextScheme != "http" && nextScheme != "https") {
                        throw IOException("Unsupported redirect scheme: $nextScheme")
                    }
                    if (currentUrl.protocol.equals("https", ignoreCase = true) && nextScheme != "https") {
                        throw IOException("Refusing HTTPS to HTTP redirect")
                    }
                    currentUrl = nextUrl
                    continue
                }
                if (code == 416) {
                    conn.disconnect()
                    throw DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
                }
                if (code !in 200..299) {
                    val message = conn.responseMessage
                    val responseHeaders = conn.headerFields.orEmpty()
                    conn.disconnect()
                    if (errorSpec != null) {
                        throw HttpDataSource.InvalidResponseCodeException(
                            code, message, null, responseHeaders, errorSpec, ByteArray(0),
                        )
                    }
                    throw IOException("HTTP $code ${message.orEmpty()}".trim())
                }
                activeConn = conn
                break
            }

            val conn = checkNotNull(activeConn)
            val contentLength = conn.contentLengthLong
            val stream = conn.inputStream
            var bytesToSkip = if (conn.responseCode == 200 && position > 0L) position else 0L
            if (bytesToSkip > 0L) {
                val skipBuf = ByteArray(16 * 1024)
                while (bytesToSkip > 0L) {
                    val n = stream.read(skipBuf, 0, minOf(skipBuf.size.toLong(), bytesToSkip).toInt())
                    if (n < 0) throw DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
                    bytesToSkip -= n
                }
            }
            val remaining = when {
                length != C.LENGTH_UNSET.toLong() -> length
                contentLength == C.LENGTH_UNSET.toLong() -> C.LENGTH_UNSET.toLong()
                conn.responseCode == 200 && position > 0L -> (contentLength - position).coerceAtLeast(0L)
                else -> contentLength
            }
            connection = conn
            input = stream
            resolvedUri = runCatching { Uri.parse(currentUrl.toString()) }.getOrNull()
            bytesRemaining = remaining
            opened = errorSpec != null
            return remaining
        } catch (error: Exception) {
            runCatching { activeConn?.disconnect() }
            runCatching { close() }
            throw if (error is IOException) error else IOException(error.message, error)
        }
    }

    override fun getUri(): Uri? = resolvedUri

    override fun getResponseHeaders(): Map<String, List<String>> =
        connection?.headerFields?.filterKeys { it != null }.orEmpty()

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (bytesRemaining == 0L) return C.RESULT_END_OF_INPUT
        val maxRead = if (bytesRemaining == C.LENGTH_UNSET.toLong()) length
        else minOf(length.toLong(), bytesRemaining).toInt()
        val count = input?.read(buffer, offset, maxRead) ?: return C.RESULT_END_OF_INPUT
        if (count < 0) return C.RESULT_END_OF_INPUT
        if (count > 0) {
            if (bytesRemaining != C.LENGTH_UNSET.toLong()) bytesRemaining -= count
            bytesTransferred(count)
        }
        return count
    }

    override fun close() {
        val stream = input
        val conn = connection
        input = null
        connection = null
        resolvedUri = null
        bytesRemaining = C.LENGTH_UNSET.toLong()
        try {
            stream?.close()
        } finally {
            conn?.disconnect()
            if (opened) {
                opened = false
                transferEnded()
            }
        }
    }

    private companion object {
        const val MAX_REDIRECTS = 5

        fun urlOrigin(url: URL): Triple<String, String, Int> {
            val scheme = url.protocol.lowercase(Locale.ROOT)
            val port = if (url.port != -1) url.port else if (scheme == "https") 443 else 80
            return Triple(scheme, url.host.lowercase(Locale.ROOT), port)
        }

        fun isSensitiveAuthHeader(name: String): Boolean {
            val lower = name.lowercase(Locale.ROOT)
            return lower == "authorization" ||
                lower == "proxy-authorization" ||
                lower == "cookie" ||
                lower == "x-plex-token" ||
                lower == "x-emby-token" ||
                lower == "x-mediabrowser-token"
        }
    }
}

@UnstableApi
internal class AuthHttpDataSource(
    private val profileResolver: ProfileResolver,
    private val http: DataSource,
) : DataSource by http {
    override fun open(dataSpec: DataSpec): Long {
        val parts = parseProfileUriWithQuery(dataSpec.uri.toString())
            ?: throw IOException("Invalid network media URI")
        val profile = profileResolver(parts.profileId)
            ?: throw IOException("Network profile missing. Reconnect to the host.")
        if (profile.protocol !in HTTP_PROTOCOLS) throw IOException("Network profile protocol has changed.")
        profile.requireSecureOrOptedIn()
        val target = mediaServerStreamUri(profile, parts.path, parts.rawQuery)
        val headers = when (profile.protocol) {
            NetworkProtocol.JELLYFIN, NetworkProtocol.PLEX -> providerHeaders(profile)
            else -> profile.authorization()?.let { mapOf("Authorization" to it) }.orEmpty()
        }
        val spec = dataSpec.buildUpon().setUri(target.toASCIIString())
        if (headers.isNotEmpty()) spec.setHttpRequestHeaders(dataSpec.httpRequestHeaders + headers)
        return http.open(spec.build())
    }

    private companion object {
        val HTTP_PROTOCOLS = setOf(
            NetworkProtocol.WEBDAV, NetworkProtocol.HTTP, NetworkProtocol.RC_SHARE,
            NetworkProtocol.JELLYFIN, NetworkProtocol.PLEX,
        )
    }
}

internal fun mediaServerStreamUri(profile: NetworkHostProfile, path: String, rawQuery: String? = null): URI = when (profile.protocol) {
    NetworkProtocol.JELLYFIN -> URI(profile.httpUri("/Videos/${path.trimStart('/')}/stream").toASCIIString() + "?static=true")
    else -> profile.httpUri(path, rawQuery)
}

@UnstableApi
class UnifiedNetworkDataSourceFactory(
    private val profileResolver: ProfileResolver,
    private val smbDataSourceFactory: DataSource.Factory,
    private val defaultDataSourceFactory: DataSource.Factory,
) : DataSource.Factory {
    override fun createDataSource(): DataSource = RoutingDataSource(::sourceFor)

    internal fun sourceFor(scheme: String?): DataSource = when (scheme?.lowercase()) {
        "smb" -> smbDataSourceFactory.createDataSource()
        "rcftp" -> FtpDataSource(profileResolver)
        "rcsftp" -> SftpDataSource(profileResolver)
        "rchttp" -> AuthHttpDataSourceFactory(profileResolver).createDataSource()
        else -> defaultDataSourceFactory.createDataSource()
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
private class RoutingDataSource(private val sourceFor: (String?) -> DataSource) : DataSource {
    private var active: DataSource? = null
    private val listeners = mutableSetOf<TransferListener>()

    override fun addTransferListener(transferListener: TransferListener) {
        if (listeners.add(transferListener)) active?.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        check(active == null)
        val source = sourceFor(dataSpec.uri.scheme)
        active = source
        listeners.forEach(source::addTransferListener)
        return source.open(dataSpec)
    }

    override fun getUri() = active?.uri
    override fun getResponseHeaders() = active?.responseHeaders.orEmpty()
    override fun read(buffer: ByteArray, offset: Int, length: Int) =
        checkNotNull(active).read(buffer, offset, length)

    override fun close() {
        val previous = active
        active = null
        previous?.close()
    }
}
