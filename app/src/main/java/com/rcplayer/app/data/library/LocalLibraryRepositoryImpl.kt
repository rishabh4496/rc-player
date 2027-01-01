package com.rcplayer.app.data.library

import android.os.Build
import android.content.ContentResolver
import android.content.ContentUris
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.provider.MediaStore.Video.Media
import android.provider.OpenableColumns
import com.rcplayer.app.core.contracts.MediaLibraryRepository
import com.rcplayer.app.core.contracts.SettingsStore
import com.rcplayer.app.core.model.MediaSourceType
import com.rcplayer.app.core.model.VideoItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

internal fun mergeLibrary(
    scanned: List<VideoItem>,
    imported: List<VideoItem>,
    recent: List<VideoItem>,
    positions: Map<String, Long>,
): List<VideoItem> {
    val history = recent.associateBy { it.id }
    return (scanned + imported).distinctBy { it.id }.map { item ->
        val played = history[item.id]
        item.copy(
            lastPositionMs = positions[item.id] ?: played?.lastPositionMs ?: item.lastPositionMs,
            lastPlayedEpochMs = played?.lastPlayedEpochMs ?: item.lastPlayedEpochMs,
        )
    }
}

class LocalLibraryRepositoryImpl(
    private val contentResolver: ContentResolver,
    private val settingsStore: SettingsStore,
    private val preferences: SharedPreferences,
) : MediaLibraryRepository {
    private val local = MutableStateFlow<List<VideoItem>>(emptyList())
    private val recent = MutableStateFlow<List<VideoItem>>(emptyList())
    private var recentLoaded = false
    private val imports = ConcurrentHashMap<String, VideoItem>()
    private val mutex = Mutex()
    override val localVideosFlow = local.asStateFlow()
    override val recentVideosFlow = recent.asStateFlow()

    override suspend fun refreshLocalVideos() = withContext(Dispatchers.IO) {
        restorePersistedImports()
        val scanned = try {
            queryVideos()
        } catch (_: SecurityException) {
            emptyList()
        }
        mutex.withLock {
            loadRecent()
            local.value = mergeLibrary(
                scanned, imports.values.toList(), recent.value, settingsStore.resumePositionsFlow.first(),
            )
        }
    }

    private fun queryVideos(): List<VideoItem> {
        val collection = Media.EXTERNAL_CONTENT_URI
        val columns = arrayOf(
            Media._ID,
            Media.DISPLAY_NAME,
            Media.SIZE,
            Media.DURATION,
            Media.WIDTH,
            Media.HEIGHT,
            Media.BUCKET_DISPLAY_NAME,
            Media.DATE_ADDED,
        ) + if (Build.VERSION.SDK_INT >= 29) arrayOf(Media.RELATIVE_PATH) else emptyArray()
        return contentResolver.query(collection, columns, null, null, "${Media.DATE_ADDED} DESC")?.use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    val uri = ContentUris.withAppendedId(collection, cursor.getLong(0)).toString()
                    val width = cursor.getInt(4)
                    val height = cursor.getInt(5)
                    val bucket = cursor.getString(6)?.trim()?.takeIf { it.isNotEmpty() }
                    // The full relative path keeps two folders with the same name apart.
                    val folder = (if (cursor.columnCount > 8) cursor.getString(8) else null)
                        ?.trim('/')?.takeIf { it.isNotEmpty() } ?: bucket
                    add(
                        VideoItem(
                            id = uri, title = cursor.getString(1) ?: uri, uri = uri,
                            sourceType = MediaSourceType.LOCAL, sizeBytes = cursor.getLong(2),
                            durationMs = cursor.getLong(3),
                            resolutionLabel = if (width > 0 && height > 0) "${width}x$height" else null,
                            folderPath = folder,
                            dateAddedEpochMs = cursor.getLong(7) * 1_000L,
                        ),
                    )
                }
            }
        }.orEmpty()
    }

    override suspend fun importLocalUris(uris: List<Uri>) = withContext(Dispatchers.IO) {
        restorePersistedImports()
        val added = uris.distinct().filter { it.scheme == ContentResolver.SCHEME_CONTENT }.mapNotNull { uri ->
            try {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: SecurityException) {
                // A picker may only grant access for this session.
            }
            try {
                readDocument(uri)
            } catch (_: Exception) {
                null
            }
        }
        mutex.withLock {
            val positions = settingsStore.resumePositionsFlow.first()
            added.associateByTo(imports) { it.id }
            persistImportedUris()
            local.value = mergeLibrary(local.value, added, recent.value, positions)
            val byId = local.value.associateBy { it.id }
            added.map { byId.getValue(it.id) }
        }
    }

    override fun isImportedUri(uri: String): Boolean = imports.containsKey(uri)

    override suspend fun removeImportedUri(uri: String) = withContext(Dispatchers.IO) {
        val removed = mutex.withLock {
            if (imports.remove(uri) == null) return@withLock false
            loadRecent()
            recent.value = recent.value.filterNot { it.id == uri }
            local.value = local.value.filterNot { it.id == uri }
            val importedUris = LibraryPersistenceCodec.decodeStringList(
                preferences.getString(KEY_IMPORTED_URIS, null).orEmpty(),
            ).filterNot { it == uri }
            preferences.edit()
                .putString(KEY_IMPORTED_URIS, LibraryPersistenceCodec.encodeStringList(importedUris))
                .putString(KEY_RECENT, LibraryPersistenceCodec.encodeVideoItems(recent.value))
                .apply()
            true
        }
        if (removed) {
            settingsStore.saveResumePosition(uri, 0L)
            runCatching {
                contentResolver.releasePersistableUriPermission(
                    Uri.parse(uri),
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
        }
        removed
    }

    private fun readDocument(uri: Uri): VideoItem {
        val columns = arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        var title = uri.lastPathSegment ?: uri.toString()
        var size = 0L
        contentResolver.query(uri, columns, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nameIndex >= 0) title = cursor.getString(nameIndex) ?: title
                if (sizeIndex >= 0) size = cursor.getLong(sizeIndex)
            }
        }
        return VideoItem(
            uri.toString(), title, uri.toString(), MediaSourceType.LOCAL,
            sizeBytes = size,
            dateAddedEpochMs = importedAt(uri.toString()),
        )
    }

    private fun importedAt(uri: String): Long {
        val key = KEY_IMPORTED_AT + uri
        val stored = preferences.getLong(key, 0L)
        if (stored > 0L) return stored
        return System.currentTimeMillis().also { preferences.edit().putLong(key, it).apply() }
    }

    override suspend fun recordPlayback(item: VideoItem, positionMs: Long) = withContext(Dispatchers.IO) {
        mutex.withLock {
            loadRecent()
            val played = item.copy(lastPositionMs = positionMs.coerceAtLeast(0), lastPlayedEpochMs = System.currentTimeMillis())
            settingsStore.saveResumePosition(item.id, played.lastPositionMs)
            recent.value = (listOf(played) + recent.value.filterNot { it.id == item.id })
                .sortedByDescending { it.lastPlayedEpochMs }
            preferences.edit().putString(KEY_RECENT, LibraryPersistenceCodec.encodeVideoItems(recent.value)).apply()
            local.value = local.value.map {
                if (it.id == item.id) it.copy(lastPositionMs = played.lastPositionMs, lastPlayedEpochMs = played.lastPlayedEpochMs)
                else it
            }
        }
    }

    // Call under the mutex and off the main thread: first read of the preferences file blocks.
    private fun loadRecent() {
        if (recentLoaded) return
        recent.value = LibraryPersistenceCodec.decodeVideoItems(preferences.getString(KEY_RECENT, null).orEmpty())
        recentLoaded = true
    }

    private suspend fun restorePersistedImports() = withContext(Dispatchers.IO) {
        mutex.withLock {
            val savedUris = LibraryPersistenceCodec.decodeStringList(
                preferences.getString(KEY_IMPORTED_URIS, null).orEmpty(),
            ).distinct().filter { uri ->
                runCatching { Uri.parse(uri).scheme == ContentResolver.SCHEME_CONTENT }.getOrDefault(false)
            }
            val permittedUris = try {
                contentResolver.persistedUriPermissions
                    .asSequence()
                    .filter { it.isReadPermission }
                    .map { it.uri.toString() }
                    .toSet()
            } catch (_: SecurityException) {
                return@withLock
            }
            val restored = savedUris.asSequence()
                .filter { it in permittedUris }
                .mapNotNull { rawUri ->
                    try {
                        readDocument(Uri.parse(rawUri))
                    } catch (_: Exception) {
                        null
                    }
                }
                .toList()
            // Drop revoked grants only; a failed read (provider busy, card ejected) is retried next refresh.
            val (kept, revoked) = savedUris.partition { it in permittedUris }
            revoked.forEach(imports::remove)
            restored.forEach { imports.putIfAbsent(it.id, it) }
            preferences.edit()
                .putString(KEY_IMPORTED_URIS, LibraryPersistenceCodec.encodeStringList(kept))
                .apply()
        }
    }

    private fun persistImportedUris() {
        val permittedUris = try {
            contentResolver.persistedUriPermissions
                .asSequence()
                .filter { it.isReadPermission }
                .map { it.uri.toString() }
                .toSet()
        } catch (_: SecurityException) {
            emptySet()
        }
        val previous = LibraryPersistenceCodec.decodeStringList(preferences.getString(KEY_IMPORTED_URIS, null).orEmpty())
        val saved = (previous + imports.values.map { it.uri }).distinct().filter { it in permittedUris }
        preferences.edit().putString(KEY_IMPORTED_URIS, LibraryPersistenceCodec.encodeStringList(saved)).apply()
    }

    private companion object {
        const val KEY_RECENT = "recent_videos"
        const val KEY_IMPORTED_URIS = "imported_uris"
        const val KEY_IMPORTED_AT = "imported_at:"
    }
}
