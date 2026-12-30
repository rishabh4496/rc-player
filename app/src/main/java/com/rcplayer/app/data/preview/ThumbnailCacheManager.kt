package com.rcplayer.app.data.preview

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import com.rcplayer.app.core.model.MediaSourceType
import com.rcplayer.app.core.contracts.ThumbnailProvider
import com.rcplayer.app.core.model.VideoItem
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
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
    ) : this(cacheDir, AndroidFrameExtractor(context), maxMemoryBytes, maxDiskBytes)

    private val directory = File(cacheDir, "rc-previews")
    private val memory = LinkedHashMap<String, ByteArray>(16, 0.75f, true)
    private var memoryBytes = 0L
    private var diskChecked = false
    private var generation = 0L
    private val extraction = Mutex()

    override suspend fun getThumbnail(item: VideoItem) =
        load(item, "poster") { extractor.extractThumbnail(item) }

    override suspend fun getScrubFrame(item: VideoItem, positionMs: Long): ByteArray? {
        val bucket = positionMs.coerceAtLeast(0) / 2000L
        return load(item, "frame-$bucket") { extractor.extractFrameAt(item, bucket * 2000L) }
    }

    private suspend fun load(item: VideoItem, kind: String, extract: suspend () -> ByteArray?): ByteArray? =
        withContext(Dispatchers.IO) {
            val digest = MessageDigest.getInstance("SHA-256").digest(item.id.toByteArray())
            val key = digest.joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') } + "-$kind.jpg"
            val version = synchronized(memory) {
                memory[key]?.let { return@withContext it }
                generation
            }
            extraction.withLock {
                val file = File(directory, key)
                synchronized(memory) {
                    memory[key]?.let { return@withContext it }
                    if (!diskChecked) {
                        trimDisk()
                        diskChecked = true
                    }
                    if (file.isFile && file.length() in 1L..maxDiskBytes) {
                        try {
                            val bytes = file.readBytes()
                            remember(key, bytes)
                            return@withContext bytes
                        } catch (_: IOException) {
                            file.delete()
                        }
                    }
                }
                val bytes = safely { extract() } ?: return@withContext null
                synchronized(memory) {
                    if (version == generation) {
                        remember(key, bytes)
                        if (bytes.size <= maxDiskBytes) {
                            try {
                                directory.mkdirs()
                                file.writeBytes(bytes)
                            } catch (_: IOException) {
                                file.delete()
                            }
                        }
                        trimDisk()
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

    private fun trimDisk() {
        val files = directory.listFiles()?.filter { it.isFile } ?: return
        var total = files.sumOf { it.length() }
        if (total <= maxDiskBytes) return
        for (file in files.map { it to it.lastModified() }.sortedBy { it.second }.map { it.first }) {
            val length = file.length()
            if (file.delete()) total -= length
            if (total <= maxDiskBytes) break
        }
    }

    override fun clear() = synchronized(memory) {
        generation++
        memory.clear()
        memoryBytes = 0
        directory.listFiles()?.forEach { it.delete() }
        Unit
    }
}

private inline fun <T> safely(block: () -> T): T? = try {
    block()
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (_: Exception) {
    null
}

class AndroidFrameExtractor(private val context: Context) : FrameExtractor {
    override suspend fun extractThumbnail(item: VideoItem) = extract(item, -1L)

    override suspend fun extractFrameAt(item: VideoItem, positionMs: Long) =
        extract(item, positionMs.coerceIn(0, Long.MAX_VALUE / 1000) * 1000)

    private suspend fun extract(item: VideoItem, timeUs: Long): ByteArray? = withContext(Dispatchers.IO) {
        if (item.sourceType != MediaSourceType.LOCAL) return@withContext null
        safely {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, Uri.parse(item.uri))
                val option = MediaMetadataRetriever.OPTION_CLOSEST_SYNC
                val frame = if (Build.VERSION.SDK_INT >= 27) {
                    retriever.getScaledFrameAtTime(timeUs, option, 320, 180)
                } else {
                    retriever.getFrameAtTime(timeUs, option)
                }
                    ?: return@safely null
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
                retriever.release()
            }
        }
    }
}
