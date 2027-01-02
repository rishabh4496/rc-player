package com.rcplayer.app.data.network.cast

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.rcplayer.app.core.model.VideoItem
import com.rcplayer.app.data.network.server.CastMediaUrls
import com.rcplayer.app.data.network.server.CastSubtitle
import com.rcplayer.app.data.network.server.RangeStreamOpener
import com.rcplayer.app.data.network.server.RcLocalShareServerImpl
import com.rcplayer.app.data.network.server.StreamOpener
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.InetAddress
import java.net.URI

/** Dedicated tokenized one-item session backed by the app's existing local share HTTP server. */
class CastMediaServer(
    private val context: Context? = null,
    port: Int = 0,
    bindAddress: InetAddress? = null,
    private val sizeResolver: (VideoItem) -> Long = { it.sizeBytes },
    private val subtitleOpener: ((String) -> InputStream?)? = null,
    private val streamOpener: RangeStreamOpener,
) {
    private val localShare = RcLocalShareServerImpl(
        context = context,
        port = port,
        streamOpener = StreamOpener { null },
        bindAddressOverride = bindAddress,
    )

    fun start(video: VideoItem): String = localShare.startCast(video, sizeResolver, streamOpener)

    /**
     * Starts a cast session for [video] (when hosted locally/over LAN) and/or an external [subtitleUri]
     * sidecar. An unreadable subtitle is skipped rather than blocking video playback.
     */
    fun start(video: VideoItem?, subtitleUri: String?, fallbackItem: VideoItem? = video): CastMediaUrls {
        val subtitle = subtitleUri?.let { loadSubtitle(it, fallbackItem ?: video) }
        return localShare.startCastSession(video, sizeResolver, streamOpener, subtitle)
    }

    fun stop() = localShare.stop()

    private fun loadSubtitle(subtitleUri: String, item: VideoItem?): CastSubtitle? {
        val bytes = runCatching {
            openSubtitleStream(subtitleUri, item)?.let(::readBounded)
        }.getOrNull() ?: return null
        val displayName = resolveSubtitleName(subtitleUri) ?: subtitleUri
        val format = subtitleFormatFor(displayName, bytes) ?: return null
        return CastSubtitle(format.extension, format.mimeType, bytes)
    }

    private fun openSubtitleStream(subtitleUri: String, item: VideoItem?): InputStream? {
        subtitleOpener?.invoke(subtitleUri)?.let { return it }
        localFile(subtitleUri)?.takeIf { it.isFile && it.canRead() }?.let { return it.inputStream() }
        if (subtitleUri.startsWith("content:", ignoreCase = true)) {
            context?.contentResolver?.openInputStream(Uri.parse(subtitleUri))?.let { return it }
        }
        val base = item ?: return null
        return streamOpener.open(base.copy(id = "${base.id}-subtitle", uri = subtitleUri, sizeBytes = 0L), 0L, -1L)
    }

    private fun resolveSubtitleName(subtitleUri: String): String? {
        if (!subtitleUri.startsWith("content:", ignoreCase = true)) return null
        val resolver = context?.contentResolver ?: return null
        val uri = Uri.parse(subtitleUri)
        val displayName = runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull()?.takeIf { it.isNotBlank() }
        if (displayName != null) return displayName
        return when (resolver.getType(uri)?.lowercase()) {
            "text/vtt" -> "subtitle.vtt"
            "text/x-ssa", "text/x-ass", "application/x-ass" -> "subtitle.ass"
            "application/x-subrip", "text/srt" -> "subtitle.srt"
            else -> null
        }
    }

    private companion object {
        const val MAX_SUBTITLE_BYTES = 8 * 1024 * 1024

        fun localFile(uri: String): File? = when {
            uri.startsWith("file:", ignoreCase = true) -> runCatching { File(URI(uri)) }.getOrNull()
            uri.startsWith("/") -> File(uri)
            else -> null
        }

        fun readBounded(input: InputStream): ByteArray? = input.use { stream ->
            val buffer = ByteArrayOutputStream()
            val chunk = ByteArray(8192)
            var total = 0
            while (true) {
                val count = stream.read(chunk)
                if (count < 0) break
                total += count
                if (total > MAX_SUBTITLE_BYTES) return null
                buffer.write(chunk, 0, count)
            }
            buffer.toByteArray().takeIf { it.isNotEmpty() }
        }
    }
}
