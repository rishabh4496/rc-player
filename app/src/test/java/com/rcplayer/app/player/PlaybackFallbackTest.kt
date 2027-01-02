package com.rcplayer.app.player

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import com.rcplayer.app.core.model.VIDEO_EXTENSIONS
import com.rcplayer.app.core.model.videoMimeType
import com.rcplayer.app.player.ffmpeg.CodecParams
import com.rcplayer.app.player.ffmpeg.FfmpegCodecs
import com.rcplayer.app.player.ffmpeg.VIDEO_FFMPEG
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackFallbackTest {

    @Test fun decoderFailureTriesSoftwareDecodingBeforeTheOtherReader() {
        val fallbacks = PlaybackFallbacks()

        assertTrue(fallbacks.advance("a", PlaybackFailure.DECODER, softwareVideoAllowed = true))
        assertEquals(PlaybackFallback(softwareVideo = true), fallbacks.of("a"))
        assertTrue(fallbacks.advance("a", PlaybackFailure.DECODER, softwareVideoAllowed = true))
        assertEquals(PlaybackFallback(ffmpegReader = true, softwareVideo = true), fallbacks.of("a"))
        // Nothing is left, so the error is shown instead of retrying for ever.
        assertFalse(fallbacks.advance("a", PlaybackFailure.DECODER, softwareVideoAllowed = true))
        assertEquals(PlaybackFallback(), fallbacks.of("b"))
    }

    @Test fun audioDecoderFailureMovesOnlyTheSoundToFfmpeg() {
        val failure = playbackFailure(PlaybackException.ERROR_CODE_DECODING_FAILED, inAudio = true)
        assertEquals(PlaybackFailure.AUDIO_DECODER, failure)
        assertEquals(
            PlaybackFallback(softwareAudio = true),
            nextFallback(PlaybackFallback(), PlaybackFailure.AUDIO_DECODER, softwareVideoAllowed = false),
        )
    }

    @Test fun unreadableContainerOrTrackGoesStraightToTheFfmpegReader() {
        for (failure in listOf(PlaybackFailure.CONTAINER, PlaybackFailure.NO_PLAYABLE_TRACK)) {
            assertEquals(
                PlaybackFallback(ffmpegReader = true),
                nextFallback(PlaybackFallback(), failure, softwareVideoAllowed = true),
            )
            assertNull(nextFallback(PlaybackFallback(ffmpegReader = true), failure, softwareVideoAllowed = true))
        }
    }

    @Test fun hardwareOnlyModeNeverSwitchesToSoftwareVideo() {
        assertEquals(
            PlaybackFallback(ffmpegReader = true),
            nextFallback(PlaybackFallback(), PlaybackFailure.DECODER, softwareVideoAllowed = false),
        )
    }

    @Test fun disabledFfmpegAudioOrReaderPreventsThoseFallbackSteps() {
        assertNull(
            nextFallback(
                PlaybackFallback(),
                PlaybackFailure.AUDIO_DECODER,
                softwareVideoAllowed = true,
                softwareAudioAllowed = false,
                ffmpegReaderAllowed = false,
            ),
        )
        assertNull(
            nextFallback(
                PlaybackFallback(),
                PlaybackFailure.CONTAINER,
                softwareVideoAllowed = true,
                softwareAudioAllowed = true,
                ffmpegReaderAllowed = false,
            ),
        )
        val fallbacks = PlaybackFallbacks()
        assertTrue(fallbacks.advance("x", PlaybackFailure.CONTAINER, softwareVideoAllowed = true))
        assertTrue(fallbacks.of("x").ffmpegReader)
        fallbacks.clear()
        assertFalse(fallbacks.of("x").ffmpegReader)
    }

    @Test fun onlyContainerAndDecoderErrorsAreRetried() {
        assertEquals(
            PlaybackFailure.CONTAINER,
            playbackFailure(PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED),
        )
        assertEquals(PlaybackFailure.DECODER, playbackFailure(PlaybackException.ERROR_CODE_DECODING_FAILED))
        assertNull(playbackFailure(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED))
        assertNull(playbackFailure(PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND))
    }

    @Test fun codecsAndroidKnowKeepTheirOwnMediaType() {
        assertEquals(MimeTypes.VIDEO_MPEG2, FfmpegCodecs.mimeType("mpeg2video", hasExtraData = false))
        assertEquals(MimeTypes.VIDEO_H264, FfmpegCodecs.mimeType("h264", hasExtraData = false))
        assertEquals(MimeTypes.AUDIO_AAC, FfmpegCodecs.mimeType("aac", hasExtraData = true))
        // Broadcast AAC has no configuration for Android to open it with, so FFmpeg decodes it.
        assertNull(FfmpegCodecs.mimeType("aac", hasExtraData = false))
        assertNull(FfmpegCodecs.mimeType("rv40", hasExtraData = true))
    }

    @Test fun decoderIsNamedByTheMediaTypeOrByTheStreamItself() {
        fun format(mimeType: String, codecs: String? = null) =
            Format.Builder().setSampleMimeType(mimeType).setCodecs(codecs).build()

        assertEquals("msmpeg4v3", FfmpegCodecs.decoderName(format("video/mp43")))
        assertEquals("dca", FfmpegCodecs.decoderName(format(MimeTypes.AUDIO_DTS)))
        assertEquals("rv40", FfmpegCodecs.decoderName(format(VIDEO_FFMPEG, codecs = "rv40")))
        assertNull(FfmpegCodecs.decoderName(format(MimeTypes.VIDEO_AV1)))
    }

    @Test fun containerSetupSurvivesTheTripThroughAFormat() {
        val params = CodecParams(width = 720, height = 576, blockAlign = 2048, codecTag = 0x33564944)
        val format = Format.Builder()
            .setSampleMimeType(VIDEO_FFMPEG)
            .setCodecs("msmpeg4v3")
            .setInitializationData(listOf(ByteArray(0), params.toBytes()))
            .build()

        assertEquals(params, FfmpegCodecs.params(format))
        assertNull(FfmpegCodecs.extraData(format))
    }

    @Test fun h264ParameterSetsAreJoinedForFfmpeg() {
        val format = Format.Builder()
            .setSampleMimeType(MimeTypes.VIDEO_H264)
            .setInitializationData(listOf(byteArrayOf(0, 0, 0, 1, 7), byteArrayOf(0, 0, 0, 1, 8)))
            .setWidth(Format.NO_VALUE)
            .build()

        assertArrayEquals(byteArrayOf(0, 0, 0, 1, 7, 0, 0, 0, 1, 8), FfmpegCodecs.extraData(format))
        assertEquals(0, FfmpegCodecs.params(format).width)
        assertEquals(C.ENCODING_PCM_16BIT, FfmpegCodecs.pcmEncoding("pcm_s16le"))
    }

    @Test fun broadcastAndOldFormatsAreListedAndAnnouncedToCastDevices() {
        listOf("ts", "m2ts", "mts", "mp4", "mkv", "avi", "wmv", "mpg", "vob", "rmvb", "3gp").forEach {
            assertTrue(it, it in VIDEO_EXTENSIONS)
        }
        assertEquals("video/mp2t", videoMimeType("Recording.MTS"))
        assertEquals("video/mpeg", videoMimeType("disc.vob"))
        assertEquals("video/mp4", videoMimeType("no-extension"))
    }

    @Test fun annexBConvertsValidNalsAndRejectsZeroLengthUnits() {
        val valid = byteArrayOf(0, 2, 0x67, 0x42, 0, 1, 0x68)
        assertArrayEquals(
            byteArrayOf(0, 0, 0, 1, 0x67, 0x42, 0, 0, 0, 1, 0x68),
            com.rcplayer.app.player.ffmpeg.annexB(valid, 2),
        )
        val emptyNal = byteArrayOf(0, 0, 0, 0)
        try {
            com.rcplayer.app.player.ffmpeg.annexB(emptyNal, 4)
            org.junit.Assert.fail("Expected empty NAL unit to be rejected")
        } catch (_: java.io.IOException) {
            // expected
        }
    }
}
