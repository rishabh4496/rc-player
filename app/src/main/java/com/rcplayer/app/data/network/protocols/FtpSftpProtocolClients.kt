package com.rcplayer.app.data.network.protocols

import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.HostKey
import com.jcraft.jsch.HostKeyRepository
import com.jcraft.jsch.JSch
import com.jcraft.jsch.JSchException
import com.jcraft.jsch.UserInfo
import com.rcplayer.app.core.model.NetworkEntry
import com.rcplayer.app.core.model.NetworkHostProfile
import com.rcplayer.app.core.model.isSubtitleFile
import org.apache.commons.net.ftp.FTP
import org.apache.commons.net.ftp.FTPClient
import org.apache.commons.net.ftp.FTPSClient
import org.bouncycastle.jce.provider.BouncyCastleProvider
import java.io.Closeable
import java.io.IOException
import java.security.MessageDigest
import java.security.Security
import java.util.Base64

class FtpProtocolClient {
    suspend fun listDirectory(profile: NetworkHostProfile, path: String = "") = browse {
        FtpConnection().use { connection ->
            val ftp = connection.connect(profile)
            if (!ftp.changeWorkingDirectory(profile.remotePath(path))) {
                throw IOException("FTP folder unavailable. Check the path and permissions.")
            }
            val files = ftp.listFiles()
            if (ftp.replyCode >= 400) throw IOException("FTP listing failed: ${ftp.replyString}")
            files.mapNotNull {
                fileEntry(profile, path, it.name, it.isDirectory, it.size, it.timestamp?.timeInMillis ?: 0L)
            }
        }
    }
}

class SftpProtocolClient {
    suspend fun listDirectory(profile: NetworkHostProfile, path: String = "") = browse {
        SftpConnection(profile).use { connection ->
            val channel = connection.connect(profile)
            channel.ls(sftpLiteral(profile.remotePath(path))).mapNotNull {
                fileEntry(profile, path, it.filename, it.attrs.isDir, it.attrs.size, it.attrs.mTime.toLong() * 1_000L)
            }
        }
    }
}

private fun fileEntry(
    profile: NetworkHostProfile,
    parent: String,
    name: String,
    directory: Boolean,
    size: Long,
    dateModifiedEpochMs: Long,
): NetworkEntry? {
    if (name == "." || name == ".." || (!directory && !name.isVideo() && !isSubtitleFile(name))) return null
    val path = listOf(parent.trim('/'), name).filter(String::isNotEmpty).joinToString("/")
    return NetworkEntry(
        "${profile.id}/$path", name, path, directory, if (directory) 0 else size,
        dateModifiedEpochMs = dateModifiedEpochMs,
    )
}

internal class FtpConnection : Closeable {
    private var client: FTPClient = FTPClient()

    fun connect(profile: NetworkHostProfile): FTPClient {
        if (!profile.useHttps && !profile.allowInsecureTransport) {
            throw IOException(
                "Plain FTP sends the username, password, and media without encryption. " +
                    "Enable 'Allow unencrypted connection' for this host, or use FTPS."
            )
        }
        val ftp = if (profile.useHttps) FTPSClient(false).apply {
            setEndpointCheckingEnabled(true)
        } else FTPClient()
        client = ftp
        return ftp.apply {
            connectTimeout = 8_000
            defaultTimeout = 10_000
            controlEncoding = "UTF-8"
            dataTimeout = java.time.Duration.ofSeconds(10)
            connect(profile.host, profile.port)
            if (!login(profile.username.ifBlank { "anonymous" }, profile.password)) {
                throw IOException("FTP authentication failed. Check username and password.")
            }
            if (this is FTPSClient) {
                execPBSZ(0)
                if (replyCode >= 400) throw IOException("FTPS server refused protected data-channel setup.")
                execPROT("P")
                if (replyCode >= 400) throw IOException("FTPS server refused protected data-channel setup.")
            }
            enterLocalPassiveMode()
            if (!setFileType(FTP.BINARY_FILE_TYPE)) throw IOException("FTP server refused binary transfer.")
        }
    }

    fun fileSize(path: String): Long? = runCatching {
        client.getSize(path)?.trim()?.toLongOrNull()?.takeIf { it >= 0L }
    }.getOrNull()

    fun retrieve(path: String, position: Long): java.io.InputStream {
        client.restartOffset = position
        return client.retrieveFileStream(path) ?: throw IOException("FTP download failed: ${client.replyString}")
    }

    // Every connection serves one transfer, so a seek drops it without waiting for the server
    // to answer for the abandoned download.
    override fun close() {
        if (client.isConnected) client.disconnect()
    }
}

// JSch treats these characters as globs even for a single file.
internal fun sftpLiteral(path: String) = path.replace("\\", "\\\\").replace("*", "\\*").replace("?", "\\?")

// SSH uses the full BouncyCastle in place of Android's trimmed "BC" provider. Building that provider
// costs about 100 ms of CPU, so it happens on the first SFTP connection, off the main thread.
// Appended at the end of the JCA list so AndroidKeyStore and Conscrypt keep priority for TLS/Keystore.
private val fullBouncyCastle by lazy {
    runCatching {
        Security.removeProvider(BouncyCastleProvider.PROVIDER_NAME)
        Security.addProvider(BouncyCastleProvider())
    }
}

internal class SftpConnection(profile: NetworkHostProfile) : Closeable {
    init {
        fullBouncyCastle
    }

    private val session = JSch().getSession(profile.username, profile.host, profile.port)
    private val hostKeyRepository = SshHostKeyPinRepository(profile.trustedSshHostKeyFingerprint)
    private var channel: ChannelSftp? = null

    fun connect(profile: NetworkHostProfile): ChannelSftp {
        session.setPassword(profile.password)
        session.setConfig("PreferredAuthentications", "password")
        session.setConfig("StrictHostKeyChecking", "yes")
        session.setHostKeyRepository(hostKeyRepository)
        session.timeout = 10_000
        try {
            session.connect(8_000)
        } catch (e: JSchException) {
            val received = hostKeyRepository.observedFingerprint
            if (received != null) {
                val expected = profile.trustedSshHostKeyFingerprint?.trim()
                if (expected.isNullOrEmpty()) {
                    throw SftpHostKeyTrustException(profile.host, profile.port, received, e)
                }
                if (expected != received) {
                    throw SftpHostKeyMismatchException(profile.host, profile.port, expected, received, e)
                }
            }
            throw IOException("SFTP connection failed: ${e.message}", e)
        }
        val sftp = session.openChannel("sftp") as ChannelSftp
        channel = sftp
        sftp.connect(8_000)
        return sftp
    }

    override fun close() {
        try {
            channel?.disconnect()
        } finally {
            session.disconnect()
        }
    }
}

internal class SftpHostKeyTrustException(
    host: String,
    port: Int,
    val fingerprint: String,
    cause: Throwable? = null,
) : IOException(
    "SFTP host key for $host:$port is not trusted. Verify this fingerprint with the server administrator, " +
        "then enter it in the host profile: $fingerprint",
    cause,
)

internal class SftpHostKeyMismatchException(
    host: String,
    port: Int,
    val expectedFingerprint: String,
    val receivedFingerprint: String,
    cause: Throwable? = null,
) : IOException(
    "SFTP host key mismatch for $host:$port. Expected $expectedFingerprint but received " +
        "$receivedFingerprint. Connection rejected.",
    cause,
)

internal class SshHostKeyPinRepository(expectedFingerprint: String?) : HostKeyRepository {
    private val expected = expectedFingerprint?.trim()?.takeIf(String::isNotEmpty)
    var observedFingerprint: String? = null
        private set

    override fun check(host: String, key: ByteArray): Int {
        val actual = sshHostKeyFingerprint(key)
        observedFingerprint = actual
        return when {
            expected == null -> HostKeyRepository.NOT_INCLUDED
            expected == actual -> HostKeyRepository.OK
            else -> HostKeyRepository.CHANGED
        }
    }

    override fun add(hostkey: HostKey, ui: UserInfo?) = Unit
    override fun remove(host: String, type: String) = Unit
    override fun remove(host: String, type: String, key: ByteArray) = Unit
    override fun getKnownHostsRepositoryID(): String? = null
    override fun getHostKey(): Array<HostKey> = emptyArray()
    override fun getHostKey(host: String, type: String): Array<HostKey> = emptyArray()
}

internal fun sshHostKeyFingerprint(key: ByteArray): String = "SHA256:" +
    Base64.getEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(key))
