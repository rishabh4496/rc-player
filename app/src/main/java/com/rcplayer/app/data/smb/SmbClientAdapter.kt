package com.rcplayer.app.data.smb

import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.mserref.NtStatus
import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.mssmb2.SMBApiException
import com.hierynomus.protocol.commons.socket.ProxySocketFactory
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.session.Session
import com.hierynomus.smbj.share.DiskShare
import com.rapid7.client.dcerpc.mssrvs.ServerService
import com.rapid7.client.dcerpc.transport.SMBTransportFactories
import com.rcplayer.app.core.model.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

interface SmbFileHandle : Closeable {
    val length: Long
    fun readAt(offset: Long, buffer: ByteArray, destOffset: Int, length: Int): Int
}

interface SmbClientAdapter {
    suspend fun testConnection(config: SmbShareConfig): Result<Unit>
    suspend fun listDirectory(config: SmbShareConfig, relativePath: String): Result<List<SmbEntry>>
    fun openFile(config: SmbShareConfig, relativePath: String): SmbFileHandle
}

internal fun Throwable.asSmbFailure(): SmbOperationException {
    var disconnected: SmbError.Disconnected? = null
    for (cause in generateSequence(this) { it.cause }) {
        val error = when (cause) {
            is CancellationException -> throw cause
            is SmbOperationException -> return cause
            is ConnectException, is SocketTimeoutException, is UnknownHostException, is TimeoutException -> SmbError.HostUnreachable
            is SMBApiException -> when (cause.status) {
                NtStatus.STATUS_LOGON_FAILURE,
                NtStatus.STATUS_ACCESS_DENIED,
                NtStatus.STATUS_ACCOUNT_DISABLED,
                NtStatus.STATUS_LOGON_TYPE_NOT_GRANTED -> SmbError.AuthFailed
                NtStatus.STATUS_BAD_NETWORK_NAME,
                NtStatus.STATUS_OBJECT_NAME_NOT_FOUND,
                NtStatus.STATUS_OBJECT_PATH_NOT_FOUND,
                NtStatus.STATUS_NO_SUCH_FILE -> SmbError.ShareNotFound
                else -> continue
            }
            is IOException -> {
                disconnected = SmbError.Disconnected(cause.message ?: cause.javaClass.simpleName)
                continue
            }
            else -> continue
        }
        return SmbOperationException(error, this, (cause as? SMBApiException)?.status?.name)
    }
    return SmbOperationException(disconnected ?: SmbError.Unknown(message ?: javaClass.simpleName), this)
}

/** Accepts `DOMAIN\\user` (or `.\\user`) typed into the username box. */
internal fun smbLogin(username: String, domain: String): Pair<String, String> {
    val name = username.trim()
    if ('\\' !in name) return name to domain.trim()
    val typedDomain = name.substringBefore('\\').takeUnless { it == "." }.orEmpty()
    return name.substringAfter('\\') to domain.trim().ifEmpty { typedDomain }
}

/** With no configured share, the first path segment names the share. */
internal fun splitSharePath(configuredShare: String, path: String): Pair<String, String> =
    if (configuredShare.isNotBlank()) configuredShare to path
    else path.substringBefore('/') to path.substringAfter('/', "")

internal inline fun <T> smbResult(block: () -> T): Result<T> = try {
    Result.success(block())
} catch (e: Exception) {
    Result.failure(e.asSmbFailure())
}

class SmbjClientAdapter(
    connectTimeoutMs: Long = 8_000L,
    readTimeoutMs: Long = 10_000L,
) : SmbClientAdapter {
    private val settings = SmbConfig.builder()
        .withSocketFactory(ProxySocketFactory(connectTimeoutMs.toInt()))
        .withTimeout(readTimeoutMs, TimeUnit.MILLISECONDS)
        .withSoTimeout(readTimeoutMs, TimeUnit.MILLISECONDS)
        .withMultiProtocolNegotiate(true)
        .build()

    private data class Login(
        val host: String, val port: Int, val username: String, val password: String, val domain: String,
    )

    private class Live(val client: SMBClient, val session: Session) {
        fun close() = runCatching { client.close() }
    }

    // Signing in costs several round trips, so a session is reused for every folder and video.
    private val live = ConcurrentHashMap<Login, Live>()

    /**
     * Runs [block] on a signed-in session. A reused session that the server has since dropped is
     * discarded and the block retried once on a fresh one.
     */
    private fun <T> signedIn(config: SmbShareConfig, block: (Session) -> T): T {
        val login = Login(config.host, config.port, config.username, config.password, config.domain)
        live[login]?.let { cached ->
            try {
                return block(cached.session)
            } catch (e: Exception) {
                val error = e.asSmbFailure().error
                if (error !is SmbError.Disconnected && error != SmbError.HostUnreachable && error !is SmbError.Unknown) throw e
                live.remove(login, cached)
                cached.close()
            }
        }
        return synchronized(live) {
            live[login]?.let { return@synchronized block(it.session) }
            val client = SMBClient(settings)
            try {
                val (result, session) = signIn(client, config, block)
                live[login] = Live(client, session)
                result
            } catch (e: Exception) {
                runCatching { client.close() }
                throw e
            }
        }
    }

    /** A blank username tries anonymous first, then guest. */
    private fun <T> signIn(client: SMBClient, config: SmbShareConfig, block: (Session) -> T): Pair<T, Session> {
        val connection = client.connect(config.host, config.port)
        fun attempt(context: AuthenticationContext) = connection.authenticate(context).let { block(it) to it }
        if (config.username.isBlank()) {
            return try {
                attempt(AuthenticationContext.anonymous())
            } catch (e: Exception) {
                if (!e.isRefusal()) throw e
                try {
                    attempt(AuthenticationContext.guest())
                } catch (second: Exception) {
                    if (!second.isRefusal()) throw second
                    throw SmbOperationException(SmbError.GuestRefused, second)
                }
            }
        }
        val (user, domain) = smbLogin(config.username, config.domain)
        return attempt(AuthenticationContext(user, config.password.toCharArray(), domain))
    }

    private fun Exception.isRefusal() =
        asSmbFailure().error.let { it == SmbError.AuthFailed || it is SmbError.AccessDenied }

    private fun Session.disk(name: String): DiskShare = try {
        connectShare(name) as DiskShare
    } catch (e: SMBApiException) {
        // The login already succeeded, so this is a permission problem rather than a bad password.
        if (e.status != NtStatus.STATUS_ACCESS_DENIED) throw e
        throw SmbOperationException(SmbError.AccessDenied(name), e)
    }

    /** Disk shares offered by the server, without the hidden administrative ones. */
    private fun Session.diskShares(): List<SmbEntry> = try {
        ServerService(SMBTransportFactories.SRVSVC.getTransport(this)).shares1
            .filter { it.type and 0x0FFFFFFF == 0 && !it.netName.endsWith("$") }
            .map { SmbEntry(name = it.netName, fullPath = it.netName, isDirectory = true) }
    } catch (e: Exception) {
        val code = (e as? SMBApiException)?.status?.name ?: e.javaClass.simpleName
        throw SmbOperationException(SmbError.ShareListFailed(code), e)
    }

    override suspend fun testConnection(config: SmbShareConfig): Result<Unit> = withContext(Dispatchers.IO) {
        smbResult {
            signedIn(config) { session ->
                if (config.shareName.isBlank()) session.diskShares() else session.disk(config.shareName)
            }
            Unit
        }
    }

    override suspend fun listDirectory(config: SmbShareConfig, relativePath: String) = withContext(Dispatchers.IO) {
        smbResult {
            val parent = relativePath.replace('\\', '/').trim('/')
            signedIn(config) { session ->
                if (config.shareName.isBlank() && parent.isEmpty()) return@signedIn session.diskShares()
                val (share, inner) = splitSharePath(config.shareName, parent)
                session.disk(share).list(inner.replace('/', '\\')).map { file ->
                    SmbEntry(
                        name = file.fileName,
                        fullPath = if (parent.isEmpty()) file.fileName else "$parent/" + file.fileName,
                        isDirectory = file.fileAttributes and FileAttributes.FILE_ATTRIBUTE_DIRECTORY.value != 0L,
                        sizeBytes = file.endOfFile,
                    )
                }
            }
        }
    }

    override fun openFile(config: SmbShareConfig, relativePath: String): SmbFileHandle {
        var openedFile: com.hierynomus.smbj.share.File? = null
        try {
            val (share, inner) = splitSharePath(config.shareName, relativePath.replace('\\', '/').trim('/'))
            val file = signedIn(config) { session ->
                session.disk(share).openFile(
                    inner.replace('/', '\\'), setOf(AccessMask.GENERIC_READ), null,
                    SMB2ShareAccess.ALL, SMB2CreateDisposition.FILE_OPEN, null,
                )
            }
            openedFile = file
            val fileLength = file.fileInformation.standardInformation.endOfFile
            return object : SmbFileHandle {
                override val length = fileLength

                override fun readAt(offset: Long, buffer: ByteArray, destOffset: Int, length: Int): Int =
                    try {
                        file.read(buffer, offset, destOffset, length)
                    } catch (e: Exception) {
                        throw IOException("SMB read failed", e.asSmbFailure())
                    }

                override fun close() {
                    file.closeSilently()
                }
            }
        } catch (e: Exception) {
            runCatching { openedFile?.closeSilently() }
            throw e.asSmbFailure()
        }
    }
}
