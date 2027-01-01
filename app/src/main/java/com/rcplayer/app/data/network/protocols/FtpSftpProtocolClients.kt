package com.rcplayer.app.data.network.protocols

import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.JSch
import com.rcplayer.app.core.model.NetworkEntry
import com.rcplayer.app.core.model.NetworkHostProfile
import com.rcplayer.app.core.model.isSubtitleFile
import org.apache.commons.net.ftp.FTP
import org.apache.commons.net.ftp.FTPClient
import java.io.Closeable
import java.io.IOException

class FtpProtocolClient {
    suspend fun listDirectory(profile: NetworkHostProfile, path: String = "") = browse {
        FtpConnection().use { connection ->
            val ftp = connection.connect(profile)
            if (!ftp.changeWorkingDirectory(profile.remotePath(path))) {
                throw IOException("FTP folder unavailable. Check the path and permissions.")
            }
            val files = ftp.listFiles()
            if (ftp.replyCode >= 400) throw IOException("FTP listing failed: ${ftp.replyString}")
            files.mapNotNull { fileEntry(profile, path, it.name, it.isDirectory, it.size) }
        }
    }
}

class SftpProtocolClient {
    suspend fun listDirectory(profile: NetworkHostProfile, path: String = "") = browse {
        SftpConnection(profile).use { connection ->
            val channel = connection.connect(profile)
            channel.ls(sftpLiteral(profile.remotePath(path))).mapNotNull {
                fileEntry(profile, path, it.filename, it.attrs.isDir, it.attrs.size)
            }
        }
    }
}

private fun fileEntry(profile: NetworkHostProfile, parent: String, name: String, directory: Boolean, size: Long): NetworkEntry? {
    if (name == "." || name == ".." || (!directory && !name.isVideo() && !isSubtitleFile(name))) return null
    val path = listOf(parent.trim('/'), name).filter(String::isNotEmpty).joinToString("/")
    return NetworkEntry("${profile.id}/$path", name, path, directory, if (directory) 0 else size)
}

internal class FtpConnection : Closeable {
    private val client = FTPClient()

    fun connect(profile: NetworkHostProfile): FTPClient = client.apply {
        connectTimeout = 8_000
        defaultTimeout = 10_000
        controlEncoding = "UTF-8"
        dataTimeout = java.time.Duration.ofSeconds(10)
        connect(profile.host, profile.port)
        if (!login(profile.username.ifBlank { "anonymous" }, profile.password)) {
            throw IOException("FTP authentication failed. Check username and password.")
        }
        enterLocalPassiveMode()
        if (!setFileType(FTP.BINARY_FILE_TYPE)) throw IOException("FTP server refused binary transfer.")
    }

    private var pending = false

    fun retrieve(path: String, position: Long): java.io.InputStream {
        client.restartOffset = position
        val stream = client.retrieveFileStream(path) ?: throw IOException("FTP download failed: ${client.replyString}")
        pending = true
        return stream
    }

    override fun close() {
        try {
            if (pending) {
                pending = false
                client.completePendingCommand()
            }
        } finally {
            if (client.isConnected) client.disconnect()
        }
    }
}

// JSch treats these characters as globs even for a single file.
internal fun sftpLiteral(path: String) = path.replace("\\", "\\\\").replace("*", "\\*").replace("?", "\\?")

internal class SftpConnection(profile: NetworkHostProfile) : Closeable {
    private val session = JSch().getSession(profile.username, profile.host, profile.port)
    private var channel: ChannelSftp? = null

    fun connect(profile: NetworkHostProfile): ChannelSftp {
        session.setPassword(profile.password)
        session.setConfig("PreferredAuthentications", "password")
        session.setConfig("StrictHostKeyChecking", "no")
        session.timeout = 10_000
        session.connect(8_000)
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
