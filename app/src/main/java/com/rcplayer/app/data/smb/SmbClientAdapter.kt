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
import com.hierynomus.smbj.share.DiskShare
import com.rcplayer.app.core.model.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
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
        return SmbOperationException(error, this)
    }
    return SmbOperationException(disconnected ?: SmbError.Unknown(message ?: javaClass.simpleName), this)
}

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

    private fun SMBClient.share(config: SmbShareConfig): DiskShare {
        val connection = connect(config.host, config.port)
        fun open(context: AuthenticationContext) =
            connection.authenticate(context).connectShare(config.shareName) as DiskShare
        return if (config.username.isBlank()) {
            try {
                open(AuthenticationContext.anonymous())
            } catch (e: SMBApiException) {
                if (e.asSmbFailure().error != SmbError.AuthFailed) throw e
                open(AuthenticationContext.guest())
            }
        } else {
            open(AuthenticationContext(config.username, config.password.toCharArray(), config.domain))
        }
    }

    override suspend fun testConnection(config: SmbShareConfig): Result<Unit> = withContext(Dispatchers.IO) {
        smbResult {
            SMBClient(settings).use { it.share(config) }
            Unit
        }
    }

    override suspend fun listDirectory(config: SmbShareConfig, relativePath: String) = withContext(Dispatchers.IO) {
        smbResult {
            SMBClient(settings).use { client ->
                val parent = relativePath.replace('\\', '/').trim('/')
                client.share(config).list(parent.replace('/', '\\')).map { file ->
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
        // Each handle owns a client, which closes its connections, sessions and shares.
        val client = SMBClient(settings)
        var openedFile: com.hierynomus.smbj.share.File? = null
        try {
            val file = client.share(config).openFile(
                relativePath.replace('/', '\\'), setOf(AccessMask.GENERIC_READ), null,
                SMB2ShareAccess.ALL, SMB2CreateDisposition.FILE_OPEN, null,
            )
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
                    try {
                        file.closeSilently()
                    } finally {
                        runCatching { client.close() }
                    }
                }
            }
        } catch (e: Exception) {
            runCatching { openedFile?.closeSilently() }
            runCatching { client.close() }
            throw e.asSmbFailure()
        }
    }
}
