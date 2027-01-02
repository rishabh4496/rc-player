package com.rcplayer.app.data.smb

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal data class SmbPrefetchSnapshot(val bytes: ByteArray, val length: Long)

class SmbPrefetchCache(
    private val maxBytesPerEntry: Int = 16 * 1024 * 1024,
    private val maxTotalBytes: Int = 32 * 1024 * 1024,
) {
    private data class Prefix(val bytes: ByteArray, val length: Long)

    private val entries = LinkedHashMap<String, Prefix>(4, 0.75f, true)
    private var totalBytes = 0L
    private var generation = 0L

    suspend fun prefetch(uri: String, openHandle: () -> SmbFileHandle): Boolean = withContext(Dispatchers.IO) {
        val cacheGeneration = synchronized(entries) {
            if (entries.containsKey(uri)) return@withContext true
            generation
        }
        val prefix = try {
            openHandle().use { handle ->
                val length = handle.length
                val size = minOf(maxBytesPerEntry.toLong(), maxTotalBytes.toLong(), length)
                if (size <= 0) return@withContext false
                val bytes = ByteArray(size.toInt())
                var offset = 0
                while (offset < bytes.size) {
                    ensureActive()
                    val count = handle.readAt(offset.toLong(), bytes, offset, bytes.size - offset)
                    if (count <= 0) return@withContext false
                    offset += count
                }
                Prefix(bytes, length)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return@withContext false
        }
        ensureActive()
        synchronized(entries) {
            if (cacheGeneration != generation) return@withContext false
            totalBytes -= entries.put(uri, prefix)?.bytes?.size ?: 0
            totalBytes += prefix.bytes.size
            val oldest = entries.values.iterator()
            while (totalBytes > maxTotalBytes) {
                totalBytes -= oldest.next().bytes.size
                oldest.remove()
            }
        }
        true
    }

    fun hasCachedPrefix(uri: String): Boolean = synchronized(entries) { entries.containsKey(uri) }

    fun cachedLength(uri: String): Long? = synchronized(entries) { entries[uri]?.length }

    fun cachedPrefixBytes(uri: String): Int = synchronized(entries) { entries[uri]?.bytes?.size ?: 0 }

    internal fun snapshot(uri: String): SmbPrefetchSnapshot? = synchronized(entries) {
        entries[uri]?.let { SmbPrefetchSnapshot(it.bytes, it.length) }
    }

    fun readCached(uri: String, offset: Long, target: ByteArray, destOffset: Int, length: Int): Int {
        val bytes = synchronized(entries) { entries[uri]?.bytes } ?: return 0
        if (offset < 0 || offset >= bytes.size) return 0
        val start = offset.toInt()
        val count = minOf(length, bytes.size - start)
        bytes.copyInto(target, destOffset, start, start + count)
        return count
    }

    fun clear() = synchronized(entries) {
        generation++
        entries.clear()
        totalBytes = 0
    }
}
