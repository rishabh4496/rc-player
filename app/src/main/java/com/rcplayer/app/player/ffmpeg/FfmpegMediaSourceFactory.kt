package com.rcplayer.app.player.ffmpeg

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaExtractor
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.text.SubtitleExtractor
import androidx.media3.extractor.text.SubtitleParser
import java.io.IOException

/** Builds a source that reads the container with FFmpeg, with the item's sidecar subtitles. */
@OptIn(UnstableApi::class)
class FfmpegMediaSourceFactory(
    private val dataSources: DataSource.Factory,
    private val subtitleParsers: SubtitleParser.Factory,
) {
    fun createMediaSource(item: MediaItem): MediaSource {
        // Media3 makes one DataSource per period, right before its extractor, on the same thread.
        val pending = ThreadLocal<ReopeningDataSource>()
        val sourceFactory = DataSource.Factory {
            ReopeningDataSource(dataSources.createDataSource()).also(pending::set)
        }
        val subtitles = item.localConfiguration?.subtitleConfigurations.orEmpty()
        val video = ProgressiveMediaSource.Factory(sourceFactory, ProgressiveMediaExtractor.Factory { _ ->
            val source = checkNotNull(pending.get()) { "The FFmpeg extractor needs its loader's data source" }
            pending.remove()
            FfmpegExtractor(source, subtitleParsers)
        }).createMediaSource(item.buildUpon().setSubtitleConfigurations(emptyList()).build())
        if (subtitles.isEmpty()) return video
        val sources = mutableListOf<MediaSource>(video)
        for (subtitle in subtitles) {
            val format = Format.Builder()
                .setId(subtitle.id)
                .setSampleMimeType(subtitle.mimeType)
                .setLanguage(subtitle.language)
                .setLabel(subtitle.label)
                .setSelectionFlags(subtitle.selectionFlags)
                .setRoleFlags(subtitle.roleFlags)
                .build()
            val extractors = ExtractorsFactory {
                arrayOf(SubtitleExtractor(subtitleParsers.create(format), format))
            }
            sources += ProgressiveMediaSource.Factory(dataSources, extractors)
                .createMediaSource(MediaItem.fromUri(subtitle.uri))
        }
        return MergingMediaSource(*sources.toTypedArray())
    }
}

/**
 * Lets FFmpeg seek by reopening the loader's own data source, which keeps the request headers,
 * permissions and the SMB or HTTP connection settings.
 */
@OptIn(UnstableApi::class)
internal class ReopeningDataSource(private val delegate: DataSource) : DataSource {
    private var request: DataSpec? = null
    var position = 0L
        private set
    var length = C.LENGTH_UNSET.toLong()
        private set
    private var opened = false

    override fun open(dataSpec: DataSpec): Long {
        request = dataSpec
        position = dataSpec.position
        opened = true
        val remaining = delegate.open(dataSpec)
        length = if (remaining == C.LENGTH_UNSET.toLong()) remaining else position + remaining
        return remaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        return delegate.read(buffer, offset, length).also { if (it > 0) position += it }
    }

    fun seek(offset: Long): Long {
        val spec = checkNotNull(request)
        if (offset < 0 || (length != C.LENGTH_UNSET.toLong() && offset > length)) {
            throw IOException("Seek outside the file: $offset")
        }
        if (offset == position && opened) return position
        close()
        position = offset
        // Opening at the very end fails on some sources, and there is nothing to read there.
        if (offset == length) return position
        delegate.open(spec.buildUpon().setPosition(offset).setLength(C.LENGTH_UNSET.toLong()).build())
        opened = true
        return position
    }

    override fun close() {
        if (!opened) return
        opened = false
        delegate.close()
    }

    override fun getUri(): Uri? = delegate.uri
    override fun getResponseHeaders(): Map<String, List<String>> = delegate.responseHeaders
    override fun addTransferListener(transferListener: TransferListener) =
        delegate.addTransferListener(transferListener)
}
