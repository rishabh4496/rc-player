package com.rcplayer.app.data.network.cache

import android.content.Context
import com.rcplayer.app.core.contracts.NetworkDirectoryCache
import com.rcplayer.app.core.model.CachedDirectoryListing
import com.rcplayer.app.core.model.NetworkEntry
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.MessageDigest
import java.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class NetworkDirectoryCacheImpl(
    cacheDir: File,
    private val maxMemoryEntries: Int = 64,
    private val maxDiskBytes: Long = 16L * 1024 * 1024,
    private val clock: () -> Long = System::currentTimeMillis,
) : NetworkDirectoryCache {
    constructor(context: Context) : this(context.cacheDir)

    private val directory = File(cacheDir, "rc-net-dir-cache")
    private val disk = Mutex()
    private val memory = LinkedHashMap<Pair<String, String>, CachedDirectoryListing>(16, 0.75f, true)

    private fun remember(listing: CachedDirectoryListing) = synchronized(memory) {
        memory[listing.hostId to listing.path] = listing
        if (memory.size > maxMemoryEntries) memory.remove(memory.keys.first())
    }

    private fun digest(value: String) = Base64.getUrlEncoder().withoutPadding()
        .encodeToString(MessageDigest.getInstance("SHA-256").digest(value.toByteArray()))

    private fun file(host: String, path: String) = File(directory, "${digest(host)}.${digest(path)}.json")

    override suspend fun get(hostId: String, path: String): CachedDirectoryListing? {
        val key = hostId to path
        synchronized(memory) { memory[key] }?.let { return it }
        return withContext(Dispatchers.IO) {
            disk.withLock {
                synchronized(memory) { memory[key] }?.let { return@withLock it }
                val source = file(hostId, path)
                if (!source.isFile) return@withLock null
                try {
                    val listing = ListingReader(source.readBytes().decodeToString(throwOnInvalidSequence = true)).read()
                    require(listing.hostId == hostId && listing.path == path)
                    listing.also(::remember)
                } catch (_: IllegalArgumentException) {
                    source.delete()
                    null
                } catch (_: java.nio.charset.CharacterCodingException) {
                    source.delete()
                    null
                } catch (_: IOException) {
                    null
                }
            }
        }
    }

    override suspend fun put(hostId: String, path: String, entries: List<NetworkEntry>) =
        withContext(Dispatchers.IO) {
            disk.withLock {
                val listing = CachedDirectoryListing(hostId, path, entries.toList(), clock())
                remember(listing)
                val target = file(hostId, path)
                directory.mkdirs()
                try {
                    val tmp = File.createTempFile(target.name, ".tmp", directory)
                    try {
                        tmp.writeText(listing.toJson())
                        tmp.setLastModified(listing.updatedAtEpochMs)
                        Files.move(tmp.toPath(), target.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
                    } finally {
                        tmp.delete()
                    }
                    trim()
                } catch (_: IOException) {
                    // Keep the memory hit, but don't serve an older snapshot after eviction.
                    target.delete()
                    Unit
                }
            }
        }

    private fun trim() {
        val files = directory.listFiles().orEmpty().filter { it.extension == "json" }
        var bytes = files.sumOf { it.length() }
        for (file in files.sortedBy { it.lastModified() }) {
            if (bytes <= maxDiskBytes) break
            val size = file.length()
            if (file.delete()) bytes -= size
        }
    }

    override suspend fun invalidateHost(hostId: String) = withContext(Dispatchers.IO) {
        disk.withLock {
            synchronized(memory) { memory.keys.removeAll { it.first == hostId } }
            val prefix = digest(hostId) + "."
            directory.listFiles().orEmpty().filter { it.name.startsWith(prefix) }.forEach { it.delete() }
        }
    }

    override suspend fun clear() = withContext(Dispatchers.IO) {
        disk.withLock {
            synchronized(memory) { memory.clear() }
            directory.deleteRecursively()
            Unit
        }
    }
}

// Fixed JSON arrays keep the disk format compact. Entry fields follow NetworkEntry constructor order.
private fun CachedDirectoryListing.toJson() = buildString {
    append('[')
    quoted(hostId)
    append(',')
    quoted(path)
    append(',').append(updatedAtEpochMs).append(",[")
    entries.forEachIndexed { index, entry ->
        if (index > 0) append(',')
        append('[')
        quoted(entry.id)
        append(',')
        quoted(entry.name)
        append(',')
        quoted(entry.fullPath)
        append(',').append(entry.isDirectory).append(',').append(entry.sizeBytes).append(',')
        quoted(entry.streamUri)
        append(',').append(entry.durationMs).append(',')
        quoted(entry.mimeType)
        append(',').append(entry.itemCountHint).append(',')
        quoted(entry.sidecarPath)
        append(',').append(entry.dateModifiedEpochMs)
        append(']')
    }
    append("]]")
}

private fun StringBuilder.quoted(value: String?) {
    if (value == null) {
        append("null")
        return
    }
    append('"')
    for (ch in value) {
        when {
            ch == '"' || ch == '\\' -> append('\\').append(ch)
            ch < ' ' || ch.isSurrogate() -> append("\\u").append(ch.code.toString(16).padStart(4, '0'))
            else -> append(ch)
        }
    }
    append('"')
}

// Accept exactly the compact syntax written above, rejecting truncated or trailing data.
private class ListingReader(private val text: String) {
    private var pos = 0

    private fun take(token: String): Boolean {
        if (!text.startsWith(token, pos)) return false
        pos += token.length
        return true
    }

    private fun expect(token: String) = require(take(token))

    private fun string(): String = buildString {
        expect("\"")
        while (!take("\"")) {
            require(pos < text.length)
            val ch = text[pos++]
            require(ch >= ' ')
            when {
                ch != '\\' -> append(ch)
                take("\\") -> append('\\')
                take("\"") -> append('"')
                else -> {
                    expect("u")
                    var code = 0
                    repeat(4) {
                        require(pos < text.length)
                        code = code * 16 + text[pos++].digitToInt(16)
                    }
                    append(code.toChar())
                }
            }
        }
    }

    private fun nullableString() = if (take("null")) null else string()

    private fun number(): String {
        val start = pos
        take("-")
        if (!take("0")) {
            while (pos < text.length && text[pos] in '0'..'9') pos++
        }
        return text.substring(start, pos)
    }

    private fun entry(): NetworkEntry {
        expect("[")
        val id = string()
        expect(",")
        val name = string()
        expect(",")
        val path = string()
        expect(",")
        val folder = take("true")
        if (!folder) expect("false")
        expect(",")
        val size = number().toLong()
        expect(",")
        val uri = nullableString()
        expect(",")
        val duration = number().toLong()
        expect(",")
        val mime = nullableString()
        expect(",")
        val count = if (take("null")) null else number().toInt()
        // Listings saved by earlier versions end here.
        val sidecar = if (take(",")) nullableString() else null
        val dateModifiedEpochMs = if (take(",")) number().toLong() else 0L
        expect("]")
        return NetworkEntry(id, name, path, folder, size, uri, duration, mime, count, sidecar, dateModifiedEpochMs)
    }

    fun read(): CachedDirectoryListing {
        expect("[")
        val host = string()
        expect(",")
        val path = string()
        expect(",")
        val timestamp = number().toLong()
        expect(",[")
        val entries = mutableListOf<NetworkEntry>()
        if (!take("]")) {
            do {
                entries.add(entry())
            } while (take(","))
            expect("]")
        }
        expect("]")
        require(pos == text.length)
        return CachedDirectoryListing(host, path, entries, timestamp)
    }
}
