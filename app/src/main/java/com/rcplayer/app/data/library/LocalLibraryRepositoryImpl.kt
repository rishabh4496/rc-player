package com.rcplayer.app.data.library

import android.os.Build
import android.content.ContentResolver
import android.content.ContentUris
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore.Video.Media
import android.provider.OpenableColumns
import com.rcplayer.app.core.contracts.MediaLibraryRepository
import com.rcplayer.app.core.contracts.SettingsStore
import com.rcplayer.app.core.model.MediaSourceType
import com.rcplayer.app.core.model.findSidecar
import com.rcplayer.app.core.model.isSubtitleFile
import com.rcplayer.app.core.model.VideoItem
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import java.io.File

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
            // Some files are indexed without a length; the one measured while playing fills in.
            durationMs = item.durationMs.takeIf { it > 0L } ?: played?.durationMs ?: 0L,
        )
    }
}

/**
 * Videos removed from the library stay hidden after a rescan, even when the device still has the file
 * (an imported file is usually also in MediaStore).
 */
internal fun hideRemovedVideos(videos: List<VideoItem>, removedIds: Set<String>): List<VideoItem> =
    if (removedIds.isEmpty()) videos else videos.filterNot { it.id in removedIds }

/**
 * Imports are keyed by video id, which is a MediaStore URI for many files, so a revoked grant must be
 * matched by its saved document URI. Matching by key left revoked files listed until the next restart.
 */
internal fun dropRevokedImports(imports: MutableMap<String, VideoItem>, revokedUris: Set<String>) {
    if (revokedUris.isEmpty()) return
    imports.values.removeAll { it.uri in revokedUris }
}

/**
 * Inserts a restored import under its current canonical id, replacing any earlier entry for the
 * same document URI (for example after media permission is granted and a MediaStore id resolves).
 */
internal fun putRestoredImport(imports: MutableMap<String, VideoItem>, item: VideoItem) {
    imports.entries.removeAll { (id, existing) -> existing.uri == item.uri && id != item.id }
    imports.putIfAbsent(item.id, item)
}

/**
 * A video picked while media access was off is known by its document address. Once it resolves to
 * a MediaStore id (or the other way round) its history follows it. Returns the rewritten history
 * and the old ids that moved, mapped to the new ones.
 */
internal fun adoptHistory(
    recent: List<VideoItem>,
    imported: Collection<VideoItem>,
): Pair<List<VideoItem>, Map<String, String>> {
    val current = imported.associateBy { it.uri }
    val moved = LinkedHashMap<String, String>()
    val rekeyed = recent.map { played ->
        val now = current[played.uri]
        if (now == null || now.id == played.id) {
            played
        } else {
            moved[played.id] = now.id
            played.copy(id = now.id)
        }
    }
    if (moved.isEmpty()) return recent to moved
    return rekeyed.sortedByDescending { it.lastPlayedEpochMs }.distinctBy { it.id } to moved
}

/**
 * Runs the MediaStore scan. A denied media permission gives no scanned videos plus the denial, so the
 * caller can still list imported files (their picker grant does not need the media permission).
 */
internal fun <T> scanAllowingDenial(scan: () -> List<T>): Pair<List<T>, SecurityException?> = try {
    scan() to null
} catch (denied: SecurityException) {
    emptyList<T>() to denied
}

internal fun mediaStoreVideoIdForDocument(authority: String?, documentId: String?): Long? {
    if (authority != MEDIA_DOCUMENTS_AUTHORITY || documentId == null) return null
    val separator = documentId.indexOf(':')
    if (separator <= 0 || !documentId.substring(0, separator).equals("video", ignoreCase = true)) return null
    return documentId.substring(separator + 1).toLongOrNull()
}

internal fun externalStorageRelativePathForDocument(authority: String?, documentId: String?): String? {
    if (authority != EXTERNAL_STORAGE_DOCUMENTS_AUTHORITY || documentId == null) return null
    val separator = documentId.indexOf(':')
    if (separator <= 0 || separator == documentId.lastIndex) return null
    val relativePath = documentId.substring(separator + 1).replace('\\', '/').trim('/')
    if (relativePath.isEmpty()) return null
    return relativePath.substringBeforeLast('/', "")
        .takeIf { it.isNotEmpty() }
        ?.let { "$it/" }
}

private const val MEDIA_DOCUMENTS_AUTHORITY = "com.android.providers.media.documents"
private const val EXTERNAL_STORAGE_DOCUMENTS_AUTHORITY = "com.android.externalstorage.documents"

/**
 * What stays removed after [added] videos are imported again. [aliases] are "document uri\nremoved id"
 * pairs: a document read without media access gets a different id from the one it was removed under.
 */
internal fun remainingRemovals(
    removed: Set<String>,
    aliases: List<String>,
    added: List<VideoItem>,
): Pair<Set<String>, List<String>> {
    val addedUris = added.mapTo(HashSet()) { it.uri }
    val (reimported, others) = aliases.partition { it.substringBefore('\n') in addedUris }
    val broughtBack = added.mapTo(HashSet()) { it.id }
    reimported.forEach { broughtBack += it.substringAfter('\n') }
    return (removed - broughtBack) to others
}

class LocalLibraryRepositoryImpl(
    private val contentResolver: ContentResolver,
    private val settingsStore: SettingsStore,
    private val preferences: SharedPreferences,
    // A file of its own: writing it costs one entry, not the whole history.
    private val playhead: SharedPreferences,
    // Without media access the MediaStore query returns nothing rather than throwing, so ask.
    private val hasMediaAccess: () -> Boolean = { true },
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : MediaLibraryRepository {
    private val local = MutableStateFlow<List<VideoItem>>(emptyList())
    private val recent = MutableStateFlow<List<VideoItem>>(emptyList())
    private var recentLoaded = false
    private val imports = ConcurrentHashMap<String, VideoItem>()
    private val mutex = Mutex()
    /** Removed since the app started; one may still be playing and must not return to the history. */
    private val forgotten = ConcurrentHashMap.newKeySet<String>()
    // Saves are numbered when they are asked for: two of them can reach the lock in either order.
    private val saveOrder = AtomicLong()
    private val newestSave = HashMap<String, Long>()
    override val localVideosFlow = local.asStateFlow()
    override val recentVideosFlow = recent.asStateFlow()

    override suspend fun refreshLocalVideos() {
        var denied: SecurityException? = null
        withContext(io) {
            restorePersistedImports()
            val (scanned, failure) = scanAllowingDenial { queryVideos() }
            denied = failure ?: if (hasMediaAccess()) null else SecurityException("Media access is not granted")
            mutex.withLock {
                loadRecent()
                commitCheckpointLocked()
                val removed = removedVideoIds()
                local.value = mergeLibrary(
                    hideRemovedVideos(scanned, removed),
                    hideRemovedVideos(imports.values.toList(), removed),
                    recent.value, settingsStore.resumePositionsFlow.first(),
                )
            }
        }
        // Rethrown only after the list is updated, so picked files stay visible and the screen can explain the denial.
        denied?.let { throw it }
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
            Media.DATE_MODIFIED,
        ) + if (Build.VERSION.SDK_INT >= 29) arrayOf(Media.RELATIVE_PATH) else arrayOf(Media.DATA)
        return contentResolver.query(collection, columns, null, null, "${Media.DATE_ADDED} DESC")?.use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    val uri = ContentUris.withAppendedId(collection, cursor.getLong(0)).toString()
                    val width = cursor.getInt(4)
                    val height = cursor.getInt(5)
                    val bucket = cursor.getString(6)?.trim()?.takeIf { it.isNotEmpty() }
                    // The full relative path keeps two folders with the same name apart.
                    val storedFolder = if (cursor.columnCount > 9) cursor.getString(9) else null
                    val folder = if (Build.VERSION.SDK_INT >= 29) {
                        storedFolder?.trim('/')?.takeIf { it.isNotEmpty() } ?: bucket
                    } else {
                        storedFolder?.let(::legacyRelativeFolder)?.takeIf { it.isNotEmpty() } ?: bucket
                    }
                    add(
                        VideoItem(
                            id = uri, title = cursor.getString(1) ?: uri, uri = uri,
                            sourceType = MediaSourceType.LOCAL, sizeBytes = cursor.getLong(2),
                            durationMs = cursor.getLong(3),
                            resolutionLabel = if (width > 0 && height > 0) "${width}x$height" else null,
                            folderPath = folder,
                            dateAddedEpochMs = cursor.getLong(7) * 1_000L,
                            dateModifiedEpochMs = cursor.getLong(8) * 1_000L,
                        ),
                    )
                }
            }
        }.orEmpty()
    }

    override suspend fun importLocalUris(uris: List<Uri>) = withContext(io) {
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
            loadRecent()
            added.forEach {
                imports.remove(it.id)
                putRestoredImport(imports, it)
            }
            adoptImportHistoryLocked()
            val positions = settingsStore.resumePositionsFlow.first()
            // Importing again brings back a video that was removed from the library.
            val removed = removedVideoIds()
            val aliases = removedAliases()
            val (stillRemoved, stillAliased) = remainingRemovals(removed, aliases, added)
            if (stillRemoved.size != removed.size || stillAliased.size != aliases.size) {
                preferences.edit()
                    .putString(KEY_REMOVED_VIDEO_IDS, LibraryPersistenceCodec.encodeStringList(stillRemoved.toList()))
                    .putString(KEY_REMOVED_ALIASES, LibraryPersistenceCodec.encodeStringList(stillAliased))
                    .apply()
            }
            persistImportedUris()
            added.forEach {
                forgotten.remove(it.id)
                forgotten.remove(it.uri)
            }
            // A file read without media access was listed under another id.
            val listed = local.value.filterNot { old -> added.any { it.uri == old.uri && it.id != old.id } }
            local.value = mergeLibrary(listed, added, recent.value, positions)
            val byId = local.value.associateBy { it.id }
            added.map { byId.getValue(it.id) }
        }
    }

    override suspend fun findLocalSubtitleSidecar(item: VideoItem): String? = withContext(Dispatchers.IO) {
        if (item.sourceType != MediaSourceType.LOCAL) return@withContext null
        localSubtitleTreeUris().firstNotNullOfOrNull { treeUri ->
            runCatching { LocalSubtitleTreeLookup(contentResolver, treeUri).find(item) }.getOrNull()
        }
    }

    override suspend fun grantLocalSubtitleFolder(uri: Uri, item: VideoItem): String? = withContext(Dispatchers.IO) {
        if (item.sourceType != MediaSourceType.LOCAL) return@withContext null
        val persisted = runCatching {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            true
        }.getOrDefault(false)
        if (persisted) {
            val saved = localSubtitleTreeUris().map(Uri::toString).toMutableSet().apply { add(uri.toString()) }
            preferences.edit()
                .putString(KEY_LOCAL_SUBTITLE_TREES, LibraryPersistenceCodec.encodeStringList(saved.toList()))
                .apply()
        }
        runCatching { LocalSubtitleTreeLookup(contentResolver, uri).find(item) }.getOrNull()
    }

    override fun isImportedUri(uri: String): Boolean =
        imports.containsKey(uri) || imports.values.any { it.uri == uri }

    override suspend fun removeImportedUri(uri: String) = withContext(io) {
        mutex.withLock {
            val entry = imports.entries.firstOrNull { (id, item) -> id == uri || item.uri == uri }
                ?: return@withLock false
            val item = imports.remove(entry.key) ?: return@withLock false
            forgotten.add(entry.key)
            forgotten.add(item.uri)
            loadRecent()
            // A checkpoint for the removed video must not bring it back into the history.
            val held = readCheckpoint()
            if (held != null && (held.id == entry.key || held.uri == item.uri)) clearCheckpoint()
            recent.value = recent.value.filterNot { it.id == entry.key || it.uri == item.uri }
            local.value = local.value.filterNot { it.id == entry.key || it.uri == item.uri }
            val importedUris = LibraryPersistenceCodec.decodeStringList(
                preferences.getString(KEY_IMPORTED_URIS, null).orEmpty(),
            ).filterNot { it == item.uri }
            preferences.edit()
                .putString(KEY_IMPORTED_URIS, LibraryPersistenceCodec.encodeStringList(importedUris))
                .putString(KEY_RECENT, LibraryPersistenceCodec.encodeVideoItems(recent.value))
                .putString(
                    KEY_REMOVED_VIDEO_IDS,
                    LibraryPersistenceCodec.encodeStringList((removedVideoIds() + entry.key).toList()),
                )
                .putString(
                    KEY_REMOVED_ALIASES,
                    LibraryPersistenceCodec.encodeStringList((removedAliases() + "${item.uri}\n${entry.key}").distinct()),
                )
                .remove(KEY_IMPORTED_AT + item.uri)
                .apply()
            settingsStore.saveResumePosition(entry.key, 0L)
            if (item.uri != entry.key) settingsStore.saveResumePosition(item.uri, 0L)
            runCatching {
                contentResolver.releasePersistableUriPermission(
                    Uri.parse(item.uri),
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
            true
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
        val documentId = runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull()
        val externalFolder = externalStorageRelativePathForDocument(uri.authority, documentId)
        val mediaStoreUri = mediaStoreVideoIdForDocument(uri.authority, documentId)
            ?.let { ContentUris.withAppendedId(Media.EXTERNAL_CONTENT_URI, it) }
            ?: runCatching {
                findExternalStorageMediaStoreUri(
                    title = title,
                    sizeBytes = size,
                    relativePath = externalFolder,
                )
            }.getOrNull()
        val canonicalId = mediaStoreUri?.toString() ?: uri.toString()
        val dateModifiedEpochMs = mediaStoreUri?.let { mediaUri ->
            runCatching {
                contentResolver.query(mediaUri, arrayOf(Media.DATE_MODIFIED), null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getLong(0) * 1_000L else 0L
                }
            }.getOrNull()
        } ?: 0L
        val folderPath = externalFolder?.trim('/')?.takeIf(String::isNotBlank)
            ?: mediaStoreUri?.let(::mediaStoreFolderPath)
        return VideoItem(
            canonicalId, title, uri.toString(), MediaSourceType.LOCAL,
            sizeBytes = size,
            folderPath = folderPath,
            dateAddedEpochMs = importedAt(uri.toString()),
            dateModifiedEpochMs = dateModifiedEpochMs,
        )
    }

    private fun mediaStoreFolderPath(uri: Uri): String? = runCatching {
        val column = if (Build.VERSION.SDK_INT >= 29) Media.RELATIVE_PATH else Media.DATA
        contentResolver.query(uri, arrayOf(column), null, null, null)?.use { cursor ->
            if (!cursor.moveToFirst()) null else cursor.getString(0)?.let { path ->
                if (Build.VERSION.SDK_INT >= 29) path.trim('/').takeIf(String::isNotBlank)
                else legacyRelativeFolder(path)
            }
        }
    }.getOrNull()

    private fun localSubtitleTreeUris(): List<Uri> = LibraryPersistenceCodec.decodeStringList(
        preferences.getString(KEY_LOCAL_SUBTITLE_TREES, null).orEmpty(),
    ).mapNotNull { raw -> runCatching { Uri.parse(raw) }.getOrNull() }

    private fun findExternalStorageMediaStoreUri(
        title: String,
        sizeBytes: Long,
        relativePath: String?,
    ): Uri? {
        if (relativePath == null || Build.VERSION.SDK_INT < 29) return null
        val selection = "${Media.DISPLAY_NAME} = ? AND ${Media.SIZE} = ? AND ${Media.RELATIVE_PATH} = ?"
        val args = arrayOf(title, sizeBytes.toString(), relativePath)
        return contentResolver.query(
            Media.EXTERNAL_CONTENT_URI,
            arrayOf(Media._ID),
            selection,
            args,
            null,
        )?.use { cursor ->
            if (!cursor.moveToFirst()) return@use null
            val id = cursor.getLong(0)
            // Keep ambiguous same-name, same-size documents separate.
            if (cursor.moveToNext()) null else ContentUris.withAppendedId(Media.EXTERNAL_CONTENT_URI, id)
        }
    }

    private fun importedAt(uri: String): Long {
        val key = KEY_IMPORTED_AT + uri
        val stored = preferences.getLong(key, 0L)
        if (stored > 0L) return stored
        return System.currentTimeMillis().also { preferences.edit().putLong(key, it).apply() }
    }

    override suspend fun recordPlayback(item: VideoItem, positionMs: Long) {
        val order = saveOrder.incrementAndGet()
        val played = item.playedNow(positionMs)
        withContext(io) {
            mutex.withLock {
                if (!isNewestSave(item.id, order)) return@withLock
                val held = readCheckpoint()
                // The video before this one keeps the position it was left at.
                if (held != null && held.id != item.id) record(held)
                record(played)
                if (held != null) clearCheckpoint()
            }
        }
    }

    override suspend fun checkpoint(item: VideoItem, positionMs: Long) {
        val order = saveOrder.incrementAndGet()
        val played = item.playedNow(positionMs)
        withContext(io) {
            mutex.withLock {
                if (!isNewestSave(item.id, order)) return@withLock
                val held = readCheckpoint()
                if (held != null && held.id != item.id) record(held)
                if (item.id !in forgotten) {
                    playhead.edit()
                        .putString(KEY_PLAYHEAD, LibraryPersistenceCodec.encodeVideoItems(listOf(played)))
                        .apply()
                }
            }
        }
    }

    override suspend fun commitCheckpoint() = withContext(io) {
        mutex.withLock { commitCheckpointLocked() }
    }

    // Call under the mutex. False when a later save for this video has already been written.
    private fun isNewestSave(id: String, order: Long): Boolean {
        if (order < (newestSave[id] ?: 0L)) return false
        newestSave[id] = order
        return true
    }

    // Call under the mutex, after loadRecent().
    private suspend fun adoptImportHistoryLocked() {
        val (history, moved) = adoptHistory(recent.value, imports.values)
        if (moved.isEmpty()) return
        recent.value = history
        preferences.edit().putString(KEY_RECENT, LibraryPersistenceCodec.encodeVideoItems(history)).apply()
        val byId = history.associateBy { it.id }
        moved.forEach { (oldId, newId) ->
            byId[newId]?.let { settingsStore.saveResumePosition(newId, it.lastPositionMs) }
            settingsStore.saveResumePosition(oldId, 0L)
        }
    }

    private fun VideoItem.playedNow(positionMs: Long) =
        copy(lastPositionMs = positionMs.coerceAtLeast(0), lastPlayedEpochMs = System.currentTimeMillis())

    private fun readCheckpoint(): VideoItem? =
        LibraryPersistenceCodec.decodeVideoItems(playhead.getString(KEY_PLAYHEAD, null).orEmpty()).firstOrNull()

    private fun clearCheckpoint() = playhead.edit().remove(KEY_PLAYHEAD).apply()

    // Call under the mutex. Recording comes first, so a crash in between only repeats it.
    private suspend fun commitCheckpointLocked() {
        val held = readCheckpoint() ?: return
        record(held)
        clearCheckpoint()
    }

    // Call under the mutex: rewrites the history and the resume positions.
    private suspend fun record(played: VideoItem) {
        if (played.id in forgotten) return
        loadRecent()
        settingsStore.saveResumePosition(played.id, played.lastPositionMs)
        recent.value = (listOf(played) + recent.value.filterNot { it.id == played.id })
            .sortedByDescending { it.lastPlayedEpochMs }
        preferences.edit().putString(KEY_RECENT, LibraryPersistenceCodec.encodeVideoItems(recent.value)).apply()
        local.value = local.value.map {
            if (it.id != played.id) it
            else it.copy(
                lastPositionMs = played.lastPositionMs,
                lastPlayedEpochMs = played.lastPlayedEpochMs,
                durationMs = it.durationMs.takeIf { ms -> ms > 0L } ?: played.durationMs,
            )
        }
    }

    private fun removedVideoIds(): Set<String> = LibraryPersistenceCodec.decodeStringList(
        preferences.getString(KEY_REMOVED_VIDEO_IDS, null).orEmpty(),
    ).toSet()

    private fun removedAliases(): List<String> = LibraryPersistenceCodec.decodeStringList(
        preferences.getString(KEY_REMOVED_ALIASES, null).orEmpty(),
    )

    // Call under the mutex and off the main thread: first read of the preferences file blocks.
    private fun loadRecent() {
        if (recentLoaded) return
        recent.value = LibraryPersistenceCodec.decodeVideoItems(preferences.getString(KEY_RECENT, null).orEmpty())
        recentLoaded = true
    }

    private suspend fun restorePersistedImports() = withContext(io) {
        val permittedAtStart = permittedReadUris() ?: return@withContext
        // Each document takes several provider calls, so read them before taking the lock: playback
        // positions must not wait behind a rescan.
        val restored = savedImportUris().filter { it in permittedAtStart }.mapNotNull { rawUri ->
            try {
                readDocument(Uri.parse(rawUri))
            } catch (_: Exception) {
                null
            }
        }
        mutex.withLock {
            // Imports may have been added or removed while the documents were read.
            val permitted = permittedReadUris() ?: return@withLock
            // Drop revoked grants only; a failed read (provider busy, card ejected) is retried next refresh.
            val (kept, revoked) = savedImportUris().partition { it in permitted }
            dropRevokedImports(imports, revoked.toSet())
            val stillSaved = kept.toHashSet()
            restored.filter { it.uri in stillSaved }.forEach { putRestoredImport(imports, it) }
            preferences.edit().apply {
                putString(KEY_IMPORTED_URIS, LibraryPersistenceCodec.encodeStringList(kept))
                revoked.forEach { remove(KEY_IMPORTED_AT + it) }
            }.apply()
            loadRecent()
            adoptImportHistoryLocked()
        }
    }

    private fun savedImportUris(): List<String> = LibraryPersistenceCodec.decodeStringList(
        preferences.getString(KEY_IMPORTED_URIS, null).orEmpty(),
    ).distinct().filter { uri ->
        runCatching { Uri.parse(uri).scheme == ContentResolver.SCHEME_CONTENT }.getOrDefault(false)
    }

    /** Null when the grants cannot be listed: filtering by an unknown set would erase every import. */
    private fun permittedReadUris(): Set<String>? = try {
        contentResolver.persistedUriPermissions
            .asSequence()
            .filter { it.isReadPermission }
            .map { it.uri.toString() }
            .toSet()
    } catch (_: SecurityException) {
        null
    }

    private fun persistImportedUris() {
        val permittedUris = permittedReadUris() ?: return
        val previous = LibraryPersistenceCodec.decodeStringList(preferences.getString(KEY_IMPORTED_URIS, null).orEmpty())
        val saved = (previous + imports.values.map { it.uri }).distinct().filter { it in permittedUris }
        preferences.edit().putString(KEY_IMPORTED_URIS, LibraryPersistenceCodec.encodeStringList(saved)).apply()
    }

    private companion object {
        const val KEY_RECENT = "recent_videos"
        const val KEY_PLAYHEAD = "playhead"
        const val KEY_IMPORTED_URIS = "imported_uris"
        const val KEY_IMPORTED_AT = "imported_at:"
        const val KEY_REMOVED_VIDEO_IDS = "removed_video_ids"
        const val KEY_REMOVED_ALIASES = "removed_video_aliases"
        const val KEY_LOCAL_SUBTITLE_TREES = "local_subtitle_tree_uris"
    }
}

private fun legacyRelativeFolder(path: String): String? {
    val root = Environment.getExternalStorageDirectory().absolutePath.trimEnd(File.separatorChar) + File.separator
    val parent = File(path).parentFile?.absolutePath ?: return null
    return parent.removePrefix(root).takeIf { it != parent }?.trim(File.separatorChar)?.replace(File.separatorChar, '/')
        ?.takeIf(String::isNotBlank)
}

internal fun localFolderPathWithinTree(rootFolderPath: String, videoFolderPath: String): String? {
    val root = rootFolderPath.trim('/').split('/').filter(String::isNotBlank)
    val target = videoFolderPath.trim('/').split('/').filter(String::isNotBlank)
    if (target.size < root.size || root.indices.any { !root[it].equals(target[it], ignoreCase = true) }) return null
    return target.drop(root.size).joinToString("/")
}

private data class LocalSubtitleDocument(
    val id: String,
    val name: String,
    val isDirectory: Boolean,
)

private class LocalSubtitleTreeLookup(
    private val contentResolver: ContentResolver,
    private val treeUri: Uri,
) {
    private val childrenByParent = mutableMapOf<String, List<LocalSubtitleDocument>>()

    fun find(item: VideoItem): String? {
        val rootId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull() ?: return null
        val rootPath = rootId.substringAfter(':', missingDelimiterValue = "").trim('/')
        val relativeFolder = localFolderPathWithinTree(rootPath, item.folderPath ?: return null) ?: return null
        var folderId = rootId
        for (segment in relativeFolder.split('/').filter(String::isNotBlank)) {
            folderId = children(folderId).firstOrNull { it.isDirectory && it.name.equals(segment, ignoreCase = true) }
                ?.id ?: return null
        }
        val siblings = children(folderId)
        val sidecarName = findSidecar(
            item.title,
            siblings.asSequence().filterNot { it.isDirectory }.map { it.name }.filter(::isSubtitleFile).toList(),
        ) ?: return null
        val sidecar = siblings.firstOrNull { !it.isDirectory && it.name == sidecarName } ?: return null
        return DocumentsContract.buildDocumentUriUsingTree(treeUri, sidecar.id).toString()
    }

    private fun children(parentId: String): List<LocalSubtitleDocument> = childrenByParent.getOrPut(parentId) {
        runCatching {
            val uri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentId)
            contentResolver.query(
                uri,
                arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE,
                ),
                null,
                null,
                null,
            )?.use { cursor ->
                val id = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val name = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mime = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
                buildList {
                    while (cursor.moveToNext()) {
                        add(
                            LocalSubtitleDocument(
                                id = cursor.getString(id),
                                name = cursor.getString(name).orEmpty(),
                                isDirectory = cursor.getString(mime) == DocumentsContract.Document.MIME_TYPE_DIR,
                            ),
                        )
                    }
                }
            }.orEmpty()
        }.getOrDefault(emptyList())
    }
}
