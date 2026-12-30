package com.rcplayer.app.data.smb

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import com.rcplayer.app.core.model.SmbError
import com.rcplayer.app.core.model.SmbOperationException
import com.rcplayer.app.core.model.SmbShareConfig
import java.io.Closeable
import java.io.IOException

@UnstableApi
class SmbDataSourceFactory(
    private val shareResolver: (String) -> SmbShareConfig?,
    private val adapter: SmbClientAdapter,
    private val prefetchCache: SmbPrefetchCache? = null,
) : DataSource.Factory {
    override fun createDataSource() = SmbDataSource(shareResolver, adapter, prefetchCache)
}

@UnstableApi
class SmbDataSource(
    private val shareResolver: (String) -> SmbShareConfig?,
    private val adapter: SmbClientAdapter,
    private val prefetchCache: SmbPrefetchCache? = null,
) : BaseDataSource(true) {
    private val stream = SmbStream(shareResolver, adapter, prefetchCache)
    private var currentUri: Uri? = null

    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)
        val length = stream.open(dataSpec.uri.toString(), dataSpec.position, dataSpec.length)
        currentUri = dataSpec.uri
        transferStarted(dataSpec)
        return length
    }

    override fun getUri() = currentUri

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
        stream.read(buffer, offset, length).also { if (it > 0) bytesTransferred(it) }

    override fun close() {
        try {
            stream.close()
        } finally {
            if (currentUri != null) {
                currentUri = null
                transferEnded()
            }
        }
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
internal class SmbStream(
    private val shareResolver: (String) -> SmbShareConfig?,
    private val adapter: SmbClientAdapter,
    private val cache: SmbPrefetchCache?,
) : Closeable {
    private var handle: SmbFileHandle? = null
    private var opener: (() -> SmbFileHandle)? = null
    private var uri = ""
    private var position = 0L
    private var remaining = 0L

    private fun file() = handle ?: checkNotNull(opener).invoke().also { handle = it }

    fun open(uri: String, position: Long, length: Long): Long = withCleanup {
        close()
        val (id, path) = SmbRepositoryImpl.parseSmbUri(uri) ?: throw IOException("Invalid SMB URI")
        val config = shareResolver(id) ?: throw SmbOperationException(SmbError.ShareNotFound)
        opener = { adapter.openFile(config, path) }
        this.uri = uri
        this.position = position
        val size = cache?.cachedLength(uri) ?: file().length
        if (position < 0 || position > size) throw DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
        remaining = size - position
        // Media3 expects the requested length for bounded opens, even across EOF.
        if (length == C.LENGTH_UNSET.toLong()) remaining else length.also {
            remaining = minOf(remaining, length)
        }
    }

    fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (remaining == 0L) return C.RESULT_END_OF_INPUT
        return withCleanup {
            val requested = minOf(remaining, length.toLong()).toInt()
            val cached = cache?.readCached(uri, position, buffer, offset, requested) ?: 0
            val count = if (cached > 0) cached else file().readAt(position, buffer, offset, requested)
            if (count <= 0) {
                remaining = 0
                C.RESULT_END_OF_INPUT
            } else {
                position += count
                remaining -= count
                count
            }
        }
    }

    private inline fun <T> withCleanup(block: () -> T): T = try {
        block()
    } catch (e: Exception) {
        runCatching { close() }.exceptionOrNull()?.let { e.addSuppressed(it) }
        if (e is IOException) throw e
        throw IOException(e.message, e)
    }

    override fun close() {
        val previous = handle
        handle = null
        opener = null
        remaining = 0
        runCatching { previous?.close() }
    }
}
