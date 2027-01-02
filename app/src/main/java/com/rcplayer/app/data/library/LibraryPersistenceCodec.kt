package com.rcplayer.app.data.library

import com.rcplayer.app.core.model.MediaSourceType
import com.rcplayer.app.core.model.VideoItem
import java.util.Base64

internal object LibraryPersistenceCodec {
    fun encodeStringList(values: List<String>): String = values.joinToString("\n", transform = ::encodeString)

    fun decodeStringList(value: String): List<String> = value
        .takeIf { it.isNotEmpty() }
        ?.split('\n')
        ?.mapNotNull { runCatching { decodeString(it) }.getOrNull() }
        .orEmpty()

    fun encodeVideoItems(items: List<VideoItem>): String = items.joinToString("\n", transform = ::encodeVideoItem)

    fun decodeVideoItems(value: String): List<VideoItem> = value
        .takeIf { it.isNotEmpty() }
        ?.split('\n')
        ?.mapNotNull { runCatching { decodeVideoItem(it) }.getOrNull() }
        .orEmpty()

    private fun encodeVideoItem(item: VideoItem): String = listOf(
        encodeString(item.id),
        encodeString(item.title),
        encodeString(item.uri),
        item.sourceType.name,
        item.durationMs.toString(),
        item.sizeBytes.toString(),
        item.resolutionLabel.encodeNullableString(),
        item.isHdrCandidate.toString(),
        item.folderPath.encodeNullableString(),
        item.smbShareId.encodeNullableString(),
        item.lastPositionMs.toString(),
        item.lastPlayedEpochMs.toString(),
        item.dateAddedEpochMs.toString(),
        item.subtitleUri.encodeNullableString(),
        item.dateModifiedEpochMs.toString(),
    ).joinToString("|")

    private fun decodeVideoItem(value: String): VideoItem {
        val fields = value.split('|')
        require(fields.size in 12..15)
        return VideoItem(
            id = decodeString(fields[0]),
            title = decodeString(fields[1]),
            uri = decodeString(fields[2]),
            sourceType = MediaSourceType.valueOf(fields[3]),
            durationMs = fields[4].toLong(),
            sizeBytes = fields[5].toLong(),
            resolutionLabel = fields[6].decodeNullableString(),
            isHdrCandidate = fields[7].toBooleanStrict(),
            folderPath = fields[8].decodeNullableString(),
            smbShareId = fields[9].decodeNullableString(),
            lastPositionMs = fields[10].toLong(),
            lastPlayedEpochMs = fields[11].toLong(),
            dateAddedEpochMs = fields.getOrNull(12)?.toLongOrNull() ?: 0L,
            subtitleUri = fields.getOrNull(13)?.decodeNullableString(),
            dateModifiedEpochMs = fields.getOrNull(14)?.toLongOrNull() ?: 0L,
        )
    }

    private fun String?.encodeNullableString(): String = this?.let(::encodeString) ?: "~"

    private fun String.decodeNullableString(): String? = if (this == "~") null else decodeString(this)

    private fun encodeString(value: String): String = Base64.getUrlEncoder().withoutPadding()
        .encodeToString(value.toByteArray(Charsets.UTF_8))

    private fun decodeString(value: String): String = String(
        Base64.getUrlDecoder().decode(value),
        Charsets.UTF_8,
    )
}
