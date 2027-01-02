@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.rcplayer.app.data.preview

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import com.rcplayer.app.core.model.MediaSourceType
import com.rcplayer.app.core.contracts.ThumbnailProvider
import com.rcplayer.app.core.model.VIDEO_EXTENSIONS
import com.rcplayer.app.core.model.VideoItem
import com.rcplayer.app.core.model.fileExtension
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

interface FrameExtractor {
    suspend fun extractThumbnail(item: VideoItem): ByteArray?
    suspend fun extractFrameAt(item: VideoItem, positionMs: Long): ByteArray?
}

class ThumbnailCacheManager(
    cacheDir: File,
    private val extractor: FrameExtractor,
    private val maxMemoryBytes: Int = 16 * 1024 * 1024,
    private val maxDiskBytes: Long = 64L * 1024 * 1024,
) : ThumbnailProvider {
    constructor(
        context: Context,
        cacheDir: File = context.cacheDir,
        maxMemoryBytes: Int = 16 * 1024 * 1024,
        maxDiskBytes: Long = 64L * 1024 * 1024,
        dataSourceFactory: DataSource.Factory? = null,
    ) : this(cacheDir, AndroidFrameExtractor(context, dataSourceFactory), maxMemoryBytes, maxDiskBytes)

    private val directory = File(cacheDir, "rc-previews")
    private val memory = LinkedHashMap<String, ByteArray>(16, 0.75f, true)
    private val failedUntil = LinkedHashMap<String, Long>(16, 0.75f, true)
    private var memoryBytes = 0L
    // Guards the preview folder and [diskBytes]. Memory hits must never wait on file I/O, so this
    // is a lock of its own, always taken before [memory] and never while holding it.
    private val disk = Any()
    // Size of the preview folder, or -1 before it has been measured.
    private var diskBytes = -1L
    private var generation = 0L
    private val localExtraction = Mutex()
    // Network frames can take seconds; they must not hold up previews of files on the device.
    private val remoteExtraction = Mutex()
    // The frame under the seek bar must not queue behind posters for a whole folder.
    private val scrubExtraction = Mutex()

    override suspend fun getThumbnail(item: VideoItem) =
        load(item, "poster") { extractor.extractThumbnail(item) }

    override suspend fun getScrubFrame(item: VideoItem, positionMs: Long): ByteArray? {
        val bucket = positionMs.coerceAtLeast(0) / 2000L
        return load(item, "frame-$bucket") { extractor.extractFrameAt(item, bucket * 2000L) }
    }

    private suspend fun load(item: VideoItem, kind: String, extract: suspend () -> ByteArray?): ByteArray? =
        withContext(Dispatchers.IO) {
            val identity = item.id + "\n" + item.dateModifiedEpochMs + "\n" + item.sizeBytes
            val digest = MessageDigest.getInstance("SHA-256").digest(identity.toByteArray())
            val identityKey = digest.joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }
            val key = "$identityKey-$kind.jpg"
            val version = synchronized(memory) {
                memory[key]?.let { return@withContext it }
                generation
            }
            val extraction = when {
                kind != "poster" -> scrubExtraction
                item.sourceType == MediaSourceType.LOCAL -> localExtraction
                else -> remoteExtraction
            }
            extraction.withLock {
                val file = File(directory, key)
                synchronized(memory) {
                    memory[key]?.let { return@withContext it }
                }
                synchronized(disk) {
                    if (diskBytes < 0L) trimDisk()
                    if (file.isFile && file.length() in 1L..maxDiskBytes) {
                        try {
                            val bytes = file.readBytes()
                            synchronized(memory) { if (version == generation) remember(key, bytes) }
                            return@withContext bytes
                        } catch (_: IOException) {
                            val badLength = file.length()
                            if (file.delete() && diskBytes >= 0L) {
                                diskBytes = (diskBytes - badLength).coerceAtLeast(0L)
                            }
                        }
                    }
                }
                synchronized(memory) {
                    if ((failedUntil[key] ?: 0L) > previewElapsedMs()) return@withContext null
                }
                val bytes = safely { extract() }
                if (bytes == null) {
                    synchronized(memory) {
                        if (failedUntil.size >= 512) {
                            failedUntil.entries.iterator().let { iterator ->
                                while (iterator.hasNext()) {
                                    if (iterator.next().value <= previewElapsedMs()) iterator.remove()
                                }
                            }
                            if (failedUntil.size >= 512) failedUntil.entries.iterator().let { iterator ->
                                if (iterator.hasNext()) iterator.next().also { iterator.remove() }
                            }
                        }
                        failedUntil[key] = previewElapsedMs() + FAILED_EXTRACTION_COOLDOWN_MS
                    }
                    return@withContext null
                }
                synchronized(disk) {
                    val current = synchronized(memory) {
                        failedUntil.remove(key)
                        (version == generation).also { if (it) remember(key, bytes) }
                    }
                    if (current && bytes.size <= maxDiskBytes) {
                        val replaced = file.length()
                        // Written beside the file and renamed, so a killed app leaves no half picture
                        // that every later load would serve as the preview.
                        val partial = File(directory, "$key.part")
                        try {
                            directory.mkdirs()
                            partial.writeBytes(bytes)
                            if (replaced > 0L && file.delete()) diskBytes -= replaced
                            if (partial.renameTo(file)) diskBytes += bytes.size else partial.delete()
                        } catch (_: IOException) {
                            partial.delete()
                        }
                        if (diskBytes > maxDiskBytes) trimDisk()
                    }
                }
                bytes
            }
        }

    private fun remember(key: String, bytes: ByteArray) {
        if (bytes.size > maxMemoryBytes) return
        val replaced = memory.put(key, bytes)
        memoryBytes -= replaced?.size ?: 0
        memoryBytes += bytes.size
        val iterator = memory.values.iterator()
        while (memoryBytes > maxMemoryBytes) {
            memoryBytes -= iterator.next().size
            iterator.remove()
        }
    }

    /** Measures the preview folder and deletes the oldest files over budget. Call holding [disk]. */
    private fun trimDisk() {
        val files = directory.listFiles()?.filter { it.isFile }.orEmpty()
        var total = files.sumOf { it.length() }
        if (total > maxDiskBytes) {
            for (file in files.map { it to it.lastModified() }.sortedBy { it.second }.map { it.first }) {
                val length = file.length()
                if (file.delete()) total -= length
                if (total <= maxDiskBytes) break
            }
        }
        diskBytes = total
    }

    override fun clear() = synchronized(disk) {
        synchronized(memory) {
            generation++
            memory.clear()
            failedUntil.clear()
            memoryBytes = 0
        }
        directory.listFiles()?.forEach { it.delete() }
        diskBytes = -1L
    }
}

private const val FAILED_EXTRACTION_COOLDOWN_MS = 30_000L

private fun previewElapsedMs(): Long = System.nanoTime() / 1_000_000L

fun isPreviewableVideoName(name: String): Boolean = fileExtension(name) in VIDEO_EXTENSIONS

private inline fun <T> safely(block: () -> T): T? = try {
    block()
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (_: Exception) {
    null
}

class AndroidFrameExtractor(
    private val context: Context,
    private val dataSourceFactory: DataSource.Factory? = null,
) : FrameExtractor {
    override suspend fun extractThumbnail(item: VideoItem) = extract(item, -1L)

    override suspend fun extractFrameAt(item: VideoItem, positionMs: Long) =
        extract(item, positionMs.coerceIn(0, Long.MAX_VALUE / 1000) * 1000)

    private suspend fun extract(item: VideoItem, timeUs: Long): ByteArray? = withContext(Dispatchers.IO) {
        safely {
            runInterruptible {
                val remoteSource = if (item.sourceType == MediaSourceType.LOCAL) null else {
                    dataSourceFactory?.let { BoundedMediaDataSource(it, Uri.parse(item.uri)) }
                        ?: return@runInterruptible null
                }
                val retriever = MediaMetadataRetriever()
                try {
                    if (remoteSource == null) retriever.setDataSource(context, Uri.parse(item.uri))
                    else retriever.setDataSource(remoteSource)
                    val option = MediaMetadataRetriever.OPTION_CLOSEST_SYNC
                    val frame = if (Build.VERSION.SDK_INT >= 27) {
                        retriever.getScaledFrameAtTime(timeUs, option, 320, 180)
                    } else {
                        retriever.getFrameAtTime(timeUs, option)
                    } ?: return@runInterruptible null
                    try {
                        val scaled = if (frame.width <= 320 && frame.height <= 180) {
                            frame
                        } else {
                            val scale = minOf(320f / frame.width, 180f / frame.height)
                            val w = (frame.width * scale).toInt().coerceAtLeast(1)
                            val h = (frame.height * scale).toInt().coerceAtLeast(1)
                            Bitmap.createScaledBitmap(frame, w, h, true)
                        }
                        try {
                            val output = ByteArrayOutputStream()
                            if (scaled.compress(Bitmap.CompressFormat.JPEG, 75, output)) output.toByteArray() else null
                        } finally {
                            if (scaled !== frame) scaled.recycle()
                        }
                    } finally {
                        frame.recycle()
                    }
                } finally {
                    try {
                        retriever.release()
                    } finally {
                        remoteSource?.close()
                    }
                }
            }
        }
    }

    private class BoundedMediaDataSource(
        private val factory: DataSource.Factory,
        private val uri: Uri,
        private val maxBytes: Long = 12L * 1024 * 1024,
        timeoutMs: Long = 15_000L,
    ) : android.media.MediaDataSource() {
        private val deadlineMs = SystemClock.elapsedRealtime() + timeoutMs
        private var source: DataSource? = null
        private var sourcePosition = -1L
        private var size = C.LENGTH_UNSET.toLong()
        private var bytesRead = 0L
        private var openCount = 0
        private var closed = false

        @Synchronized
        override fun getSize(): Long {
            if (closed) return C.LENGTH_UNSET.toLong()
            if (size == C.LENGTH_UNSET.toLong()) ensureSource(0L)
            return size
        }

        @Synchronized
        override fun readAt(position: Long, buffer: ByteArray, offset: Int, requestedSize: Int): Int {
            if (closed || position < 0L || requestedSize <= 0) return -1
            if (Thread.currentThread().isInterrupted || SystemClock.elapsedRealtime() >= deadlineMs ||
                bytesRead >= maxBytes
            ) return -1
            val active = ensureSource(position) ?: return -1
            val maxRead = minOf(requestedSize.toLong(), maxBytes - bytesRead).toInt()
            var zeroReads = 0
            while (true) {
                if (closed || Thread.currentThread().isInterrupted || SystemClock.elapsedRealtime() >= deadlineMs) {
                    return -1
                }
                val count = active.read(buffer, offset, maxRead)
                when {
                    count < 0 -> return -1
                    count == 0 -> {
                        if (++zeroReads >= MAX_ZERO_READS) return -1
                        Thread.yield()
                    }
                    else -> {
                        bytesRead += count
                        sourcePosition = position + count
                        return count
                    }
                }
            }
        }

        private fun ensureSource(position: Long): DataSource? {
            if (source != null && sourcePosition == position) return source
            closeSource()
            if (closed || Thread.currentThread().isInterrupted || SystemClock.elapsedRealtime() >= deadlineMs ||
                openCount >= MAX_SOURCE_OPENS
            ) return null
            val next = factory.createDataSource()
            try {
                val openedLength = next.open(DataSpec.Builder().setUri(uri).setPosition(position).build())
                if (position == 0L) size = openedLength
                source = next
                sourcePosition = position
                openCount++
                return next
            } catch (error: Exception) {
                runCatching { next.close() }
                throw error
            }
        }

        private fun closeSource() {
            val previous = source
            source = null
            sourcePosition = -1L
            previous?.close()
        }

        @Synchronized
        override fun close() {
            closed = true
            closeSource()
        }

        private companion object {
            const val MAX_SOURCE_OPENS = 64
            const val MAX_ZERO_READS = 32
        }
    }
}
