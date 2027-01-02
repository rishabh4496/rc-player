@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.rcplayer.app.data.network

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import java.io.ByteArrayOutputStream
import java.io.InterruptedIOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/** Keeps a small, bounded prefix of the next network item for gapless queue transitions. */
class NetworkDataSourcePrefetchCache(
    private val maxBytesPerEntry: Int = 4 * 1024 * 1024,
    private val maxTotalBytes: Int = 16 * 1024 * 1024,
    private val timeoutMs: Long = 12_000L,
    private val failureCooldownMs: Long = 30_000L,
    private val nowMs: () -> Long = System::currentTimeMillis,
) {
    internal data class Prefix(
        val bytes: ByteArray,
        val totalLength: Long?,
        val complete: Boolean,
    )

    private val lock = Any()
    private val entries = LinkedHashMap<String, Prefix>(4, 0.75f, true)
    private val failedUntil = LinkedHashMap<String, Long>(16, 0.75f, true)
    private val prefetchLock = Mutex()
    private var totalBytes = 0L
    private var generation = 0L

    init {
        require(maxBytesPerEntry > 0)
        require(maxBytesPerEntry < Int.MAX_VALUE)
        require(maxTotalBytes > 0)
        require(maxTotalBytes < Int.MAX_VALUE)
        require(timeoutMs > 0L)
        require(failureCooldownMs >= 0L)
    }

    /** Caches at most [maxBytesPerEntry] and reads at most one extra byte to detect exact EOF. */
    suspend fun prefetch(uri: String, sourceFactory: DataSource.Factory): Boolean {
        var attempted = false
        return try {
            withTimeout(timeoutMs) {
                prefetchLock.withLock {
                    prefetchLocked(uri, sourceFactory, onAttemptStarted = { attempted = true })
                }
            }
        } catch (_: TimeoutCancellationException) {
            if (attempted) recordFailure(uri)
            false
        }
    }

    private suspend fun prefetchLocked(
        uri: String,
        sourceFactory: DataSource.Factory,
        onAttemptStarted: () -> Unit,
    ): Boolean {
        if (uri.isBlank()) return false
        val cacheGeneration = synchronized(lock) {
            if (entries[uri]?.bytes?.isNotEmpty() == true) return true
            val until = failedUntil[uri]
            if (until != null && until > nowMs()) return false
            failedUntil.remove(uri)
            generation
        }
        onAttemptStarted()

        val prefix = try {
            withContext(Dispatchers.IO) {
                    val source = sourceFactory.createDataSource()
                    val cancelHook = currentCoroutineContext().job.invokeOnCompletion { cause ->
                        if (cause != null) {
                            CoroutineScope(Dispatchers.IO).launch { runCatching { source.close() } }
                        }
                    }
                    try {
                        var bytes = ByteArray(0)
                        var totalLength: Long? = null
                        var complete = false
                        val maxPrefixBytes = minOf(maxBytesPerEntry, maxTotalBytes)
                        runInterruptible {
                            totalLength = source.open(DataSpec.Builder().setUri(Uri.parse(uri)).build())
                                .takeIf { it >= 0L }
                            val limit = maxPrefixBytes + 1
                            val known = totalLength
                            if (known != null && known <= maxPrefixBytes.toLong()) {
                                val exact = ByteArray(known.toInt())
                                var offset = 0
                                var zeroReads = 0
                                while (offset < exact.size) {
                                    if (Thread.currentThread().isInterrupted) throw InterruptedIOException("Prefetch cancelled")
                                    val count = source.read(exact, offset, minOf(32 * 1024, exact.size - offset))
                                    when {
                                        count < 0 -> break
                                        count == 0 -> {
                                            if (++zeroReads >= MAX_ZERO_READS) break
                                            Thread.yield()
                                        }
                                        else -> {
                                            zeroReads = 0
                                            offset += count
                                        }
                                    }
                                }
                                bytes = if (offset == exact.size) exact else exact.copyOf(offset)
                                complete = true
                            } else {
                                val initial = minOf(64 * 1024, limit)
                                val output = ByteArrayOutputStream(initial)
                                val chunk = ByteArray(minOf(32 * 1024, limit))
                                var zeroReads = 0
                                while (output.size() < limit) {
                                    if (Thread.currentThread().isInterrupted) throw InterruptedIOException("Prefetch cancelled")
                                    val count = source.read(chunk, 0, minOf(chunk.size, limit - output.size()))
                                    when {
                                        count < 0 -> {
                                            complete = true
                                            break
                                        }
                                        count == 0 -> {
                                            if (++zeroReads >= MAX_ZERO_READS) break
                                            Thread.yield()
                                        }
                                        else -> {
                                            zeroReads = 0
                                            output.write(chunk, 0, count)
                                        }
                                    }
                                }
                                val raw = output.toByteArray()
                                bytes = if (raw.size > maxPrefixBytes) raw.copyOf(maxPrefixBytes) else raw
                                if (known != null && bytes.size.toLong() >= known) complete = true
                            }
                        }
                        if (bytes.isEmpty()) null else Prefix(bytes, totalLength, complete)
                    } finally {
                        cancelHook.dispose()
                        runCatching { source.close() }
                    }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            currentCoroutineContext().ensureActive()
            recordFailure(uri)
            return false
        }

        if (prefix == null) {
            recordFailure(uri)
            return false
        }
        synchronized(lock) {
            if (cacheGeneration != generation) return false
            failedUntil.remove(uri)
            totalBytes -= entries.put(uri, prefix)?.bytes?.size ?: 0
            totalBytes += prefix.bytes.size
            val oldest = entries.values.iterator()
            while ((totalBytes > maxTotalBytes || entries.size > MAX_CACHED_ENTRIES) && oldest.hasNext()) {
                totalBytes -= oldest.next().bytes.size
                oldest.remove()
            }
        }
        return true
    }

    fun hasCachedPrefix(uri: String): Boolean = synchronized(lock) {
        entries[uri]?.bytes?.isNotEmpty() == true
    }

    fun wrap(sourceFactory: DataSource.Factory): DataSource.Factory = DataSource.Factory {
        PrefetchingDataSource(sourceFactory.createDataSource(), this)
    }

    internal fun snapshot(uri: String): Prefix? = synchronized(lock) { entries[uri] }

    fun clear() = synchronized(lock) {
        generation++
        entries.clear()
        failedUntil.clear()
        totalBytes = 0L
    }

    /** Drops stale prefixes, keeping [keepUri]: the item the player is about to open. */
    fun clearPrefetchedPrefixes(keepUri: String? = null) = synchronized(lock) {
        generation++
        entries.keys.retainAll { it == keepUri }
        totalBytes = entries.values.sumOf { it.bytes.size.toLong() }
    }

    private fun recordFailure(uri: String) = synchronized(lock) {
        failedUntil[uri] = nowMs() + failureCooldownMs
        val oldest = failedUntil.entries.iterator()
        while (failedUntil.size > MAX_NEGATIVE_ENTRIES && oldest.hasNext()) {
            oldest.next()
            oldest.remove()
        }
        Unit
    }

    private class PrefetchingDataSource(
        private val upstream: DataSource,
        private val cache: NetworkDataSourcePrefetchCache,
    ) : DataSource {
        private var activeUri: Uri? = null
        private var cachedBytes: ByteArray? = null
        private var cachedOffset = 0
        private var cachedEnd = 0
        private var upstreamOpen = false
        private var pendingTail: DataSpec? = null

        private fun openTail(tailSpec: DataSpec): Long {
            upstreamOpen = true
            return try {
                upstream.open(tailSpec)
            } catch (error: Exception) {
                runCatching { upstream.close() }
                upstreamOpen = false
                throw error
            }
        }

        override fun addTransferListener(transferListener: TransferListener) {
            upstream.addTransferListener(transferListener)
        }

        override fun open(dataSpec: DataSpec): Long {
            check(!upstreamOpen && activeUri == null)
            activeUri = dataSpec.uri
            val prefix = cache.snapshot(dataSpec.uri.toString())
                ?.takeIf {
                    dataSpec.position >= 0L &&
                        (dataSpec.position < it.bytes.size || (it.complete && dataSpec.position == it.bytes.size.toLong()))
                }
            if (prefix == null) {
                upstreamOpen = true
                return try {
                    upstream.open(dataSpec)
                } catch (error: Exception) {
                    runCatching { upstream.close() }
                    upstreamOpen = false
                    activeUri = null
                    throw error
                }
            }

            val position = dataSpec.position
            val knownRemaining = prefix.totalLength?.let { (it - position).coerceAtLeast(0L) }
            val requestedRemaining = when {
                knownRemaining != null && dataSpec.length != C.LENGTH_UNSET.toLong() -> minOf(knownRemaining, dataSpec.length)
                knownRemaining != null -> knownRemaining
                dataSpec.length != C.LENGTH_UNSET.toLong() -> dataSpec.length
                else -> Long.MAX_VALUE
            }
            val cachedRemaining = (prefix.bytes.size.toLong() - position).coerceAtLeast(0L)
            val prefixCount = minOf(cachedRemaining, requestedRemaining).toInt()
            cachedBytes = prefix.bytes
            cachedOffset = position.toInt()
            cachedEnd = cachedOffset + prefixCount

            val needsUpstream = when {
                requestedRemaining <= prefixCount.toLong() -> false
                prefix.complete -> false
                else -> true
            }
            if (!needsUpstream) return prefixCount.toLong()

            val nextPosition = position + prefixCount
            val knownTail = prefix.totalLength?.let { (it - nextPosition).coerceAtLeast(0L) }
            val requestedTail = when {
                dataSpec.length == C.LENGTH_UNSET.toLong() -> knownTail ?: C.LENGTH_UNSET.toLong()
                else -> (dataSpec.length - prefixCount).coerceAtLeast(0L).let { length ->
                    if (knownTail == null) length else minOf(length, knownTail)
                }
            }
            if (requestedTail == 0L) return prefixCount.toLong()

            val tailSpec = dataSpec.buildUpon()
                .setPosition(nextPosition)
                .setLength(requestedTail)
                .build()
            // With the length already known the cached bytes can be served at once. The connection for
            // the rest waits until it is read: a player that reads the header and jumps away never needs it.
            if (knownTail != null || dataSpec.length != C.LENGTH_UNSET.toLong()) {
                pendingTail = tailSpec
                return if (knownTail != null) prefixCount + requestedTail else dataSpec.length
            }
            // Only the server knows how long the file is, so ask it now.
            val tailLength = openTail(tailSpec)
            return if (tailLength == C.LENGTH_UNSET.toLong()) tailLength else prefixCount + tailLength
        }

        override fun getUri() = if (upstreamOpen) upstream.uri else activeUri

        override fun getResponseHeaders() = if (upstreamOpen) upstream.responseHeaders else emptyMap()

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (length == 0) return 0
            val bytes = cachedBytes
            if (bytes != null && cachedOffset < cachedEnd) {
                val count = minOf(length, cachedEnd - cachedOffset)
                bytes.copyInto(buffer, offset, cachedOffset, cachedOffset + count)
                cachedOffset += count
                return count
            }
            pendingTail?.let {
                openTail(it)
                pendingTail = null
            }
            return if (upstreamOpen) upstream.read(buffer, offset, length) else C.RESULT_END_OF_INPUT
        }

        override fun close() {
            val shouldCloseUpstream = upstreamOpen
            upstreamOpen = false
            pendingTail = null
            activeUri = null
            cachedBytes = null
            cachedOffset = 0
            cachedEnd = 0
            if (shouldCloseUpstream) upstream.close()
        }
    }

    private companion object {
        const val MAX_CACHED_ENTRIES = 64
        const val MAX_NEGATIVE_ENTRIES = 256
        const val MAX_ZERO_READS = 64
    }
}
