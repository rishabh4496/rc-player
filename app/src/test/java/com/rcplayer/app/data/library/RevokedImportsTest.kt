package com.rcplayer.app.data.library

import com.rcplayer.app.core.model.MediaSourceType
import com.rcplayer.app.core.model.VideoItem
import org.junit.Assert.assertEquals
import org.junit.Test

class RevokedImportsTest {
    @Test
    fun reimportingWithoutMediaAccessStillBringsTheRemovedVideoBack() {
        val document = "content://docs/clip"
        val removed = setOf("content://media/7", "content://media/8")
        val aliases = listOf("$document\ncontent://media/7", "content://docs/other\ncontent://media/8")
        // Read without media access, the document has no MediaStore id, only its own uri.
        val again = VideoItem(document, "clip.mp4", document, MediaSourceType.LOCAL)

        val (stillRemoved, stillAliased) = remainingRemovals(removed, aliases, listOf(again))

        assertEquals(setOf("content://media/8"), stillRemoved)
        assertEquals(listOf("content://docs/other\ncontent://media/8"), stillAliased)
    }

    private fun imported(id: String, uri: String) = VideoItem(
        id = id,
        title = "clip",
        uri = uri,
        sourceType = MediaSourceType.LOCAL,
    )

    @Test
    fun revokedGrantIsDroppedWhenTheVideoIdIsADifferentMediaStoreUri() {
        val documentUri = "content://com.android.externalstorage.documents/document/primary%3AMovies%2Fclip.mp4"
        val keptUri = "content://com.example.provider/document/2"
        val imports = linkedMapOf(
            "content://media/external/video/media/7" to imported("content://media/external/video/media/7", documentUri),
            keptUri to imported(keptUri, keptUri),
        )

        dropRevokedImports(imports, setOf(documentUri))

        assertEquals(listOf(keptUri), imports.keys.toList())
    }

    @Test
    fun keepsEveryImportWhenNoGrantWasRevoked() {
        val imports = linkedMapOf(
            "content://media/external/video/media/7" to imported("content://media/external/video/media/7", "content://a/1"),
        )

        dropRevokedImports(imports, emptySet())

        assertEquals(1, imports.size)
    }

    @Test
    fun restoredCanonicalImportReplacesEarlierDocumentKeyForSameUri() {
        val docUri = "content://com.android.externalstorage.documents/document/primary%3AMovies%2Fclip.mp4"
        val mediaId = "content://media/external/video/media/7"
        val imports = linkedMapOf(docUri to imported(docUri, docUri))

        putRestoredImport(imports, imported(mediaId, docUri))

        assertEquals(listOf(mediaId), imports.keys.toList())
        assertEquals(docUri, imports.getValue(mediaId).uri)
    }
}
