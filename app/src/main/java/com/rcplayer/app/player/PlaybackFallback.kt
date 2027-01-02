package com.rcplayer.app.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import com.rcplayer.app.player.ffmpeg.FfmpegMediaSourceFactory
import java.util.concurrent.ConcurrentHashMap

/**
 * How one file is played when the normal path cannot play it. Steps only ever switch on, so
 * retrying always ends.
 */
internal data class PlaybackFallback(
    /** The container is read by FFmpeg instead of Media3. */
    val ffmpegReader: Boolean = false,
    /** The picture is decoded by FFmpeg even though the hardware claims the format. */
    val softwareVideo: Boolean = false,
    /** The sound is decoded by FFmpeg even though Android claims the format. */
    val softwareAudio: Boolean = false,
)

internal enum class PlaybackFailure {
    /** The container could not be read. */
    CONTAINER,

    /** The file opened, but its picture or its sound has no decoder as the reader described it. */
    NO_PLAYABLE_TRACK,

    /** The video decoder refused the stream or failed on it. */
    DECODER,

    /** The same for the audio decoder, which leaves the picture as it was. */
    AUDIO_DECODER,
}

internal fun playbackFailure(errorCode: Int, inAudio: Boolean = false): PlaybackFailure? = when (errorCode) {
    PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
    PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
    -> PlaybackFailure.CONTAINER
    PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
    PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
    PlaybackException.ERROR_CODE_DECODING_FAILED,
    PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
    PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
    -> if (inAudio) PlaybackFailure.AUDIO_DECODER else PlaybackFailure.DECODER
    else -> null
}

/** The next thing to try, or null when nothing is left. */
internal fun nextFallback(
    current: PlaybackFallback,
    failure: PlaybackFailure,
    softwareVideoAllowed: Boolean,
    softwareAudioAllowed: Boolean = true,
    ffmpegReaderAllowed: Boolean = true,
): PlaybackFallback? = when {
    failure == PlaybackFailure.DECODER && softwareVideoAllowed && !current.softwareVideo ->
        current.copy(softwareVideo = true)
    failure == PlaybackFailure.AUDIO_DECODER && softwareAudioAllowed && !current.softwareAudio ->
        current.copy(softwareAudio = true)
    ffmpegReaderAllowed && !current.ffmpegReader -> current.copy(ffmpegReader = true)
    else -> null
}

/** Remembered for the session, so a file that needed a fallback starts that way next time. */
internal class PlaybackFallbacks {
    private val byMediaId = ConcurrentHashMap<String, PlaybackFallback>()

    fun of(mediaId: String?): PlaybackFallback = mediaId?.let(byMediaId::get) ?: PlaybackFallback()

    /** True when there was something new to try. */
    fun advance(
        mediaId: String,
        failure: PlaybackFailure,
        softwareVideoAllowed: Boolean,
        softwareAudioAllowed: Boolean = true,
        ffmpegReaderAllowed: Boolean = true,
    ): Boolean {
        val next = nextFallback(
            of(mediaId),
            failure,
            softwareVideoAllowed,
            softwareAudioAllowed,
            ffmpegReaderAllowed,
        ) ?: return false
        byMediaId[mediaId] = next
        return true
    }

    fun clear() = byMediaId.clear()
}

/** Media3's sources for everything, except the files that have fallen back to FFmpeg's reader. */
@OptIn(UnstableApi::class)
internal class FallbackMediaSourceFactory(
    private val standard: DefaultMediaSourceFactory,
    private val ffmpeg: FfmpegMediaSourceFactory,
    private val fallbacks: PlaybackFallbacks,
    private val ffmpegReaderAllowed: () -> Boolean = { true },
) : MediaSource.Factory {
    override fun createMediaSource(mediaItem: MediaItem): MediaSource {
        val useFfmpeg = ffmpegReaderAllowed() && fallbacks.of(mediaItem.mediaId).ffmpegReader && mediaItem.isPlainFile()
        return if (useFfmpeg) ffmpeg.createMediaSource(mediaItem) else standard.createMediaSource(mediaItem)
    }

    /** FFmpeg is built without networking, so streaming playlists stay with Media3. */
    private fun MediaItem.isPlainFile(): Boolean = localConfiguration?.let {
        Util.inferContentTypeForUriAndMimeType(it.uri, it.mimeType) == C.CONTENT_TYPE_OTHER
    } == true

    override fun getSupportedTypes(): IntArray = standard.supportedTypes

    override fun setDrmSessionManagerProvider(provider: DrmSessionManagerProvider): MediaSource.Factory {
        standard.setDrmSessionManagerProvider(provider)
        return this
    }

    override fun setLoadErrorHandlingPolicy(policy: LoadErrorHandlingPolicy): MediaSource.Factory {
        standard.setLoadErrorHandlingPolicy(policy)
        return this
    }
}
