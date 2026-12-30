package com.rcplayer.app.data.library

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Intent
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
) : MediaLibraryRepository {
    private val local = MutableStateFlow<List<VideoItem>>(emptyList())
    private val recent = MutableStateFlow<List<VideoItem>>(emptyList())
    private val imports = mutableMapOf<String, VideoItem>()
    private val mutex = Mutex()
    override val localVideosFlow = local.asStateFlow()
    override val recentVideosFlow = recent.asStateFlow()

    override suspend fun refreshLocalVideos() = withContext(Dispatchers.IO) {
        val scanned = try {
            queryVideos()
        } catch (_: SecurityException) {
            emptyList()
        }
        mutex.withLock {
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
        )
        return contentResolver.query(collection, columns, null, null, "${Media.DATE_ADDED} DESC")?.use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    val uri = ContentUris.withAppendedId(collection, cursor.getLong(0)).toString()
                    val width = cursor.getInt(4)
                    val height = cursor.getInt(5)
                    val bucket = cursor.getString(6)?.trim()?.takeIf { it.isNotEmpty() }
                    add(
                        VideoItem(
                            id = uri, title = cursor.getString(1) ?: uri, uri = uri,
                            sourceType = MediaSourceType.LOCAL, sizeBytes = cursor.getLong(2),
                            durationMs = cursor.getLong(3),
                            resolutionLabel = if (width > 0 && height > 0) "${width}x$height" else null,
                            folderPath = bucket,
                        ),
                    )
                }
            }
        }.orEmpty()
    }

    override suspend fun importLocalUris(uris: List<Uri>) = withContext(Dispatchers.IO) {
        val added = uris.distinct().filter { it.scheme == ContentResolver.SCHEME_CONTENT }.mapNotNull { uri ->
            try {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: SecurityException) {
                // A picker may only grant access for this session.
            }
            try {
                readDocument(uri)
            } catch (_: SecurityException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            }
        }
        mutex.withLock {
            val positions = settingsStore.resumePositionsFlow.first()
            added.associateByTo(imports) { it.id }
            local.value = mergeLibrary(local.value, added, recent.value, positions)
            val byId = local.value.associateBy { it.id }
            added.map { byId.getValue(it.id) }
        }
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
        return VideoItem(uri.toString(), title, uri.toString(), MediaSourceType.LOCAL, sizeBytes = size)
    }

    override suspend fun recordPlayback(item: VideoItem, positionMs: Long) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val played = item.copy(lastPositionMs = positionMs.coerceAtLeast(0), lastPlayedEpochMs = System.currentTimeMillis())
            settingsStore.saveResumePosition(item.id, played.lastPositionMs)
            recent.value = (listOf(played) + recent.value.filterNot { it.id == item.id })
                .sortedByDescending { it.lastPlayedEpochMs }
            local.value = local.value.map {
                if (it.id == item.id) it.copy(lastPositionMs = played.lastPositionMs, lastPlayedEpochMs = played.lastPlayedEpochMs)
                else it
            }
        }
    }
}
