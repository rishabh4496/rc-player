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
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.TimeoutException
import java.util.concurrent.locks.ReentrantLock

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

internal fun isSmbAuthenticationRefusal(error: SmbError): Boolean =
    error == SmbError.AuthFailed || error is SmbError.AccessDenied

internal fun shouldRetireSmbSession(error: SmbError): Boolean =
    error is SmbError.Disconnected || error == SmbError.HostUnreachable || error is SmbError.Unknown

internal fun smbSessionExpired(lastUsedNanos: Long, nowNanos: Long, idleNanos: Long): Boolean =
    nowNanos - lastUsedNanos >= idleNanos

internal inline fun <T> smbResult(block: () -> T): Result<T> = try {
    Result.success(block())
} catch (e: Exception) {
    Result.failure(e.asSmbFailure())
}

class SmbjClientAdapter(
    private val connectTimeoutMs: Long = 8_000L,
    private val readTimeoutMs: Long = 30_000L,
    private val socketTimeoutMs: Long = 60_000L,
) : SmbClientAdapter {
    private fun settings(signingEnabled: Boolean) = SmbConfig.builder()
        .withSocketFactory(ProxySocketFactory(connectTimeoutMs.toInt()))
        .withTimeout(readTimeoutMs, TimeUnit.MILLISECONDS)
        .withReadTimeout(readTimeoutMs, TimeUnit.MILLISECONDS)
        .withSoTimeout(socketTimeoutMs, TimeUnit.MILLISECONDS)
        .withReadBufferSize(1024 * 1024)
        .withBufferSize(1024 * 1024)
        .withMultiProtocolNegotiate(true)
        .withSigningEnabled(signingEnabled)
        .build()

    private data class Login(
        val host: String,
        val port: Int,
        val username: String,
        val password: String,
        val domain: String,
        val signingEnabled: Boolean,
    )

    private data class Endpoint(val host: String, val port: Int)

    private class Live(val client: SMBClient, val session: Session) {
        private val lock = Any()
        private var users = 0
        private var retired = false
        private var closed = false
        private var lastUsedNanos = System.nanoTime()

        fun acquire(): LiveLease? = synchronized(lock) {
            if (retired) return@synchronized null
            users++
            lastUsedNanos = System.nanoTime()
            LiveLease(this)
        }

        fun release() {
            val closeNow = synchronized(lock) {
                users--
                if (users == 0) lastUsedNanos = System.nanoTime()
                shouldCloseLocked()
            }
            if (closeNow) closeClient()
        }

        fun retire() {
            val closeNow = synchronized(lock) {
                retired = true
                shouldCloseLocked()
            }
            if (closeNow) closeClient()
        }

        fun expiredAt(nowNanos: Long, idleNanos: Long): Boolean = synchronized(lock) {
            !retired && users == 0 && smbSessionExpired(lastUsedNanos, nowNanos, idleNanos)
        }

        fun idleSince(): Long? = synchronized(lock) {
            if (!retired && users == 0) lastUsedNanos else null
        }

        private fun shouldCloseLocked(): Boolean {
            if (retired && users == 0 && !closed) {
                closed = true
                return true
            }
            return false
        }

        private fun closeClient() {
            runCatching { client.close() }
        }

        class LiveLease(private val live: Live) : Closeable {
            private val released = AtomicBoolean(false)
            override fun close() {
                if (released.compareAndSet(false, true)) live.release()
            }
        }
    }

    private data class Acquired(val live: Live, val lease: Live.LiveLease, val newlyCreated: Boolean)

    private class KeyedLocks<K> {
        private class Ref {
            val lock = ReentrantLock()
            var users = 0
        }

        private val refs = ConcurrentHashMap<K, Ref>()

        fun <T> withLock(key: K, block: () -> T): T {
            val ref = refs.compute(key) { _, current ->
                (current ?: Ref()).also { it.users++ }
            }!!
            ref.lock.lock()
            try {
                return block()
            } finally {
                ref.lock.unlock()
                refs.compute(key) { _, current ->
                    if (current !== ref) current
                    else {
                        current.users--
                        if (current.users == 0) null else current
                    }
                }
            }
        }
    }

    // Signing in costs several round trips, so a session is reused for every folder and video.
    private val live = ConcurrentHashMap<Login, Live>()
    private val loginLocks = KeyedLocks<Login>()
    private val endpointLocks = KeyedLocks<Endpoint>()

    private companion object {
        const val MAX_CACHED_SESSIONS = 16
        val SESSION_IDLE_NANOS = TimeUnit.MINUTES.toNanos(5)
    }

    /**
     * Runs [block] on a signed-in session. A reused session that the server has since dropped is
     * discarded and the block retried once on a fresh one.
     */
    private fun acquire(config: SmbShareConfig, login: Login): Acquired {
        evictSessions()
        live[login]?.let { cached ->
            if (cached.expiredAt(System.nanoTime(), SESSION_IDLE_NANOS)) {
                if (live.remove(login, cached)) cached.retire()
            } else {
                cached.acquire()?.let { return Acquired(cached, it, false) }
            }
        }
        return loginLocks.withLock(login) {
            live[login]?.let { cached ->
                if (cached.expiredAt(System.nanoTime(), SESSION_IDLE_NANOS)) {
                    if (live.remove(login, cached)) cached.retire()
                } else {
                    cached.acquire()?.let { return@withLock Acquired(cached, it, false) }
                }
            }
            val client = SMBClient(settings(login.signingEnabled))
            val session = try {
                authenticate(client, config)
            } catch (e: Exception) {
                runCatching { client.close() }
                throw e
            }
            val fresh = Live(client, session)
            val lease = checkNotNull(fresh.acquire())
            try {
                live.put(login, fresh)?.retire()
                endpointLocks.withLock(Endpoint(login.host, login.port)) {
                    live.entries.toList().forEach { (otherLogin, otherLive) ->
                        if (otherLogin.host == login.host && otherLogin.port == login.port && otherLogin != login &&
                            live.remove(otherLogin, otherLive)
                        ) {
                            otherLive.retire()
                        }
                    }
                }
                evictSessions()
                Acquired(fresh, lease, newlyCreated = true)
            } catch (e: Exception) {
                retire(login, fresh)
                lease.close()
                throw e
            }
        }
    }

    private fun evictSessions(nowNanos: Long = System.nanoTime()) {
        live.entries.toList().forEach { (login, cached) ->
            if (cached.expiredAt(nowNanos, SESSION_IDLE_NANOS) && live.remove(login, cached)) cached.retire()
        }
        while (live.size > MAX_CACHED_SESSIONS) {
            val oldest = live.entries.toList().mapNotNull { (login, cached) ->
                cached.idleSince()?.let { Triple(login, cached, it) }
            }.minByOrNull { it.third } ?: break
            if (live.remove(oldest.first, oldest.second)) oldest.second.retire()
        }
    }

    private fun retire(login: Login, cached: Live) {
        live.remove(login, cached)
        cached.retire()
    }

    private fun retire(cached: Live) {
        live.entries.toList().forEach { (login, current) ->
            if (current === cached) live.remove(login, cached)
        }
        cached.retire()
    }

    private fun <T> signedIn(config: SmbShareConfig, block: (Live) -> T): T {
        val login = Login(
            config.host.lowercase(Locale.ROOT),
            config.port,
            config.username,
            config.password,
            config.domain,
            signingEnabled = false,
        )
        var retriedStaleSession = false
        var retriedWithSigning = false
        while (true) {
            val attemptLogin = login.copy(signingEnabled = retriedWithSigning)
            var acquired: Acquired? = null
            try {
                val current = acquire(config, attemptLogin)
                acquired = current
                return block(current.live)
            } catch (e: Exception) {
                val signingRejected = !attemptLogin.signingEnabled && e.hasAccessDeniedStatus()
                if (signingRejected && !retriedWithSigning) {
                    acquired?.let { retire(attemptLogin, it.live) }
                    retriedWithSigning = true
                    continue
                }
                val current = acquired ?: throw e
                val error = e.asSmbFailure().error
                val stale = shouldRetireSmbSession(error)
                if (stale || current.newlyCreated) retire(attemptLogin, current.live)
                if (!stale || retriedStaleSession) throw e
                retriedStaleSession = true
            } finally {
                acquired?.lease?.close()
            }
        }
    }

    private fun Exception.hasAccessDeniedStatus(): Boolean =
        generateSequence<Throwable>(this) { it.cause }
            .filterIsInstance<SMBApiException>()
            .any { it.status == NtStatus.STATUS_ACCESS_DENIED }

    /** A blank username tries anonymous first, then guest. Only authentication failures trigger fallback. */
    private fun authenticate(client: SMBClient, config: SmbShareConfig): Session {
        val connection = client.connect(config.host, config.port)
        if (config.username.isBlank()) {
            return try {
                connection.authenticate(AuthenticationContext.anonymous())
            } catch (e: Exception) {
                if (!e.isRefusal()) throw e
                try {
                    connection.authenticate(AuthenticationContext.guest())
                } catch (second: Exception) {
                    if (!second.isRefusal()) throw second
                    throw SmbOperationException(SmbError.GuestRefused, second)
                }
            }
        }
        val (user, domain) = smbLogin(config.username, config.domain)
        return connection.authenticate(AuthenticationContext(user, config.password.toCharArray(), domain))
    }

    private fun Exception.isRefusal() =
        isSmbAuthenticationRefusal(asSmbFailure().error)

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
                if (config.shareName.isBlank()) session.session.diskShares() else session.session.disk(config.shareName)
            }
            Unit
        }
    }

    override suspend fun listDirectory(config: SmbShareConfig, relativePath: String) = withContext(Dispatchers.IO) {
        smbResult {
            val parent = relativePath.replace('\\', '/').trim('/')
            signedIn(config) { session ->
                if (config.shareName.isBlank() && parent.isEmpty()) return@signedIn session.session.diskShares()
                val (share, inner) = splitSharePath(config.shareName, parent)
                session.session.disk(share).list(inner.replace('/', '\\')).map { file ->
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
        var openedLive: Live? = null
        var openedLease: Live.LiveLease? = null
        try {
            val (share, inner) = splitSharePath(config.shareName, relativePath.replace('\\', '/').trim('/'))
            val (file, fileLive, fileLease) = signedIn(config) { session ->
                val lease = checkNotNull(session.acquire())
                try {
                    session.session.disk(share).openFile(
                        inner.replace('/', '\\'), setOf(AccessMask.GENERIC_READ), null,
                        SMB2ShareAccess.ALL, SMB2CreateDisposition.FILE_OPEN, null,
                    ).let { Triple(it, session, lease) }
                } catch (e: Exception) {
                    lease.close()
                    throw e
                }
            }
            openedFile = file
            openedLive = fileLive
            openedLease = fileLease
            val fileLength = file.fileInformation.standardInformation.endOfFile
            return object : SmbFileHandle {
                override val length = fileLength

                override fun readAt(offset: Long, buffer: ByteArray, destOffset: Int, length: Int): Int =
                    try {
                        file.read(buffer, offset, destOffset, length)
                    } catch (e: Exception) {
                        val failure = e.asSmbFailure()
                        if (shouldRetireSmbSession(failure.error)) retire(fileLive)
                        throw IOException("SMB read failed", failure)
                    }

                override fun close() {
                    try {
                        file.closeSilently()
                    } finally {
                        fileLease.close()
                    }
                }
            }
        } catch (e: Exception) {
            runCatching { openedFile?.closeSilently() }
            openedLease?.close()
            val failure = e.asSmbFailure()
            openedLive?.let { if (shouldRetireSmbSession(failure.error)) retire(it) }
            throw failure
        }
    }
}
