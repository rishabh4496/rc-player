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
import java.net.URI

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
    override fun createDataSource(): DataSource = AuthHttpDataSource(profileResolver,
        DefaultHttpDataSource.Factory().setConnectTimeoutMs(8_000).setReadTimeoutMs(10_000).createDataSource())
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
