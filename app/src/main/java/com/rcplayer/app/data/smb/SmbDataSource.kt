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
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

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
    private val ringBufferCapacity: Int = DEFAULT_RING_BUFFER_BYTES,
    private val readChunkBytes: Int = DEFAULT_READ_CHUNK_BYTES,
) : Closeable {
    private class Generation(
        val uri: String,
        val startPosition: Long,
        val remainingAtStart: Long,
        val producerPosition: Long,
        val producerRemainingAtStart: Long,
        val prefetchedBytes: ByteArray,
        val handle: SmbFileHandle?,
        val openHandle: () -> SmbFileHandle,
        val capacity: Int,
        val chunkBytes: Int,
    ) {
        val lock = Object()
        val ring = ByteArray(capacity)
        val cancelled = AtomicBoolean(false)
        var readPosition = startPosition
        var remaining = remainingAtStart
        var producerOffset = producerPosition
        var producerRemaining = producerRemainingAtStart
        var head = 0
        var buffered = 0
        var eof = false
        var failure: IOException? = null
        var currentHandle: SmbFileHandle? = handle
        var producerStarted = false
        var producerThread: Thread? = null

        fun cancel() {
            if (!cancelled.compareAndSet(false, true)) return
            val handleToClose = synchronized(lock) {
                lock.notifyAll()
                currentHandle.also { currentHandle = null }
            }
            producerThread?.interrupt()
            // File.close can itself wait on SMB I/O, so do it off the seek/close caller on a bounded pool.
            handleToClose?.let { handle ->
                closeExecutor.execute { runCatching { handle.close() } }
            }
        }

        fun startProducer() = synchronized(lock) {
            if (producerStarted || cancelled.get()) return@synchronized
            producerStarted = true
            Thread({ produce() }, "rc-smb-prefetch").apply {
                isDaemon = true
                producerThread = this
                start()
            }
        }

        private fun produce() {
            if (producerRemaining == 0L) {
                synchronized(lock) {
                    eof = true
                    lock.notifyAll()
                }
                return
            }
            var file = currentHandle
            try {
                if (file == null && !cancelled.get()) {
                    val opened = openHandle()
                    file = opened
                    synchronized(lock) {
                        if (cancelled.get()) {
                            runCatching { opened.close() }
                            return
                        }
                        currentHandle = opened
                    }
                }
                val activeFile = file ?: return
                val scratch = ByteArray(chunkBytes)
                while (!cancelled.get()) {
                    val request = synchronized(lock) {
                        while (!cancelled.get() && buffered == capacity) lock.wait()
                        if (cancelled.get()) return
                        minOf(chunkBytes.toLong(), (capacity - buffered).toLong(), producerRemaining).toInt()
                    }
                    val count = activeFile.readAt(producerOffset, scratch, 0, request)
                    if (cancelled.get()) return
                    if (count <= 0) {
                        synchronized(lock) {
                            eof = true
                            lock.notifyAll()
                        }
                        return
                    }
                    synchronized(lock) {
                        if (cancelled.get()) return
                        val tail = (head + buffered) % capacity
                        val first = minOf(count, capacity - tail)
                        scratch.copyInto(ring, tail, 0, first)
                        if (first < count) scratch.copyInto(ring, 0, first, count)
                        buffered += count
                        producerOffset += count
                        producerRemaining -= count
                        lock.notifyAll()
                        if (producerRemaining == 0L) eof = true
                    }
                    if (producerRemaining == 0L) return
                }
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
            } catch (e: Exception) {
                if (!cancelled.get()) synchronized(lock) {
                    failure = if (e is IOException) e else IOException("SMB read failed", e)
                    lock.notifyAll()
                }
            } finally {
                val handleToClose = synchronized(lock) {
                    currentHandle.also { currentHandle = null }
                }
                handleToClose?.let { runCatching { it.close() } }
            }
        }

        fun read(target: ByteArray, destOffset: Int, requested: Int): Int = synchronized(lock) {
            if (requested == 0) return@synchronized 0
            if (remaining == 0L) return@synchronized C.RESULT_END_OF_INPUT
            val wanted = minOf(remaining, requested.toLong()).toInt()
            while (!cancelled.get() && buffered == 0 && failure == null && !eof) lock.wait()
            if (cancelled.get()) throw IOException("SMB stream was closed")
            if (buffered == 0) {
                failure?.let { throw it }
                if (eof) {
                    remaining = 0L
                    return@synchronized C.RESULT_END_OF_INPUT
                }
            }
            val count = minOf(wanted, buffered)
            val first = minOf(count, capacity - head)
            ring.copyInto(target, destOffset, head, head + first)
            if (first < count) ring.copyInto(target, destOffset + first, 0, count - first)
            head = (head + count) % capacity
            buffered -= count
            readPosition += count
            remaining -= count
            lock.notifyAll()
            count
        }

        fun readPrefetched(offset: Long, target: ByteArray, destOffset: Int, requested: Int): Int {
            if (offset < 0L || offset >= prefetchedBytes.size) return 0
            val start = offset.toInt()
            val count = minOf(requested, prefetchedBytes.size - start)
            prefetchedBytes.copyInto(target, destOffset, start, start + count)
            return count
        }
    }

    @Volatile
    private var active: Generation? = null

    init {
        require(ringBufferCapacity > 0)
        require(readChunkBytes > 0)
    }

    fun open(uri: String, position: Long, length: Long): Long = withCleanup {
        close()
        val (id, path) = SmbRepositoryImpl.parseSmbUri(uri) ?: throw IOException("Invalid SMB URI")
        val config = shareResolver(id) ?: throw SmbOperationException(SmbError.ShareNotFound)
        val opener = { adapter.openFile(config, path) }
        var openedHandle: SmbFileHandle? = null
        try {
            val cached = cache?.snapshot(uri)
            val size = cached?.length ?: opener().also { openedHandle = it }.length
            if (position < 0 || position > size) {
                throw DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
            }
            val remaining = size - position
            // Media3 expects the requested length for bounded opens, even across EOF.
            val reportedLength = if (length == C.LENGTH_UNSET.toLong()) remaining else length.coerceAtLeast(0L)
            val readableLength = if (length == C.LENGTH_UNSET.toLong()) remaining else minOf(remaining, length.coerceAtLeast(0L))
            val prefetchedBytes = cached?.bytes ?: ByteArray(0)
            val prefetchedLength = prefetchedBytes.size.toLong()
            val producerPosition = maxOf(position, prefetchedLength)
            val producerRemaining = (readableLength - (producerPosition - position).coerceAtLeast(0L)).coerceAtLeast(0L)
            val generation = Generation(
                uri = uri,
                startPosition = position,
                remainingAtStart = readableLength,
                producerPosition = producerPosition,
                producerRemainingAtStart = producerRemaining,
                prefetchedBytes = prefetchedBytes,
                handle = openedHandle,
                openHandle = opener,
                capacity = ringBufferCapacity,
                chunkBytes = readChunkBytes,
            )
            openedHandle = null
            active = generation
            generation.startProducer()
            reportedLength
        } catch (e: Exception) {
            runCatching { openedHandle?.close() }
            throw e
        }
    }

    fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        val generation = active ?: throw IOException("SMB stream is not open")
        return withGenerationCleanup(generation) {
            if (generation.cancelled.get()) throw IOException("SMB stream was closed")
            val (cachePosition, remaining) = synchronized(generation.lock) {
                generation.readPosition to generation.remaining
            }
            if (remaining == 0L) return@withGenerationCleanup C.RESULT_END_OF_INPUT
            val requested = minOf(remaining, length.toLong()).toInt()
            val cached = generation.readPrefetched(cachePosition, buffer, offset, requested)
            if (cached > 0) synchronized(generation.lock) {
                generation.readPosition += cached
                generation.remaining -= cached
            }
            if (cached > 0) cached else generation.read(buffer, offset, length)
        }
    }

    private inline fun <T> withCleanup(block: () -> T): T = try {
        block()
    } catch (e: Exception) {
        runCatching { close() }.exceptionOrNull()?.let { e.addSuppressed(it) }
        if (e is IOException) throw e
        throw IOException(e.message, e)
    }

    private inline fun <T> withGenerationCleanup(generation: Generation, block: () -> T): T = try {
        block()
    } catch (e: InterruptedException) {
        if (active === generation) active = null
        generation.cancel()
        throw e
    } catch (e: Exception) {
        if (active === generation) active = null
        generation.cancel()
        if (e is IOException) throw e
        throw IOException(e.message, e)
    }

    override fun close() {
        val previous = active
        active = null
        previous?.cancel()
    }

    private companion object {
        const val DEFAULT_RING_BUFFER_BYTES = 8 * 1024 * 1024
        const val DEFAULT_READ_CHUNK_BYTES = 512 * 1024
        val closeThreadIndex = AtomicInteger(0)
        // Core equals maximum: with an unbounded queue a pool never grows past its core size,
        // so one hung close would otherwise hold up every later one. Idle threads still exit.
        val closeExecutor = ThreadPoolExecutor(
            2,
            2,
            30L,
            TimeUnit.SECONDS,
            LinkedBlockingQueue(),
        ) { runnable ->
            Thread(runnable, "rc-smb-close-${closeThreadIndex.incrementAndGet()}").apply {
                isDaemon = true
            }
        }.apply { allowCoreThreadTimeOut(true) }
    }
}
