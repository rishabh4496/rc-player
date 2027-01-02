@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.rcplayer.app.player

import java.nio.ByteOrder
import java.nio.ByteBuffer
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.C
import androidx.media3.common.text.Cue
import androidx.media3.extractor.text.CuesWithTiming
import androidx.media3.extractor.text.SubtitleParser
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackTimingOffsetsTest {
    @Test
    fun legacySubtitleTextIsConvertedToUtf8WithoutChangingUtf8OrBomText() {
        val legacy = "café".toByteArray(Charset.forName("windows-1252"))
        val padded = "ignore".toByteArray(StandardCharsets.UTF_8) + legacy + "tail".toByteArray()
        val converted = normalizeSubtitleTextSample(padded, 6, legacy.size) { "windows-1252" }
        assertEquals("café", String(converted, StandardCharsets.UTF_8))

        val repeatedLegacySubtitle = (
            "1\n00:00:01,000 --> 00:00:02,000\ncafé señor déjà vu\n\n".repeat(8)
            ).toByteArray(Charset.forName("windows-1252"))
        val detected = normalizeSubtitleTextSample(
            repeatedLegacySubtitle,
            0,
            repeatedLegacySubtitle.size,
            ::detectSubtitleCharset,
        )
        assertEquals(String(repeatedLegacySubtitle, Charset.forName("windows-1252")), String(detected, StandardCharsets.UTF_8))

        val utf8 = "café".toByteArray(StandardCharsets.UTF_8)
        var detectionRequested = false
        assertArrayEquals(utf8, normalizeSubtitleTextSample(utf8, 0, utf8.size) {
            detectionRequested = true
            "windows-1252"
        })
        assertEquals(false, detectionRequested)

        val utf16 = byteArrayOf(0xFF.toByte(), 0xFE.toByte(), 'x'.code.toByte(), 0)
        assertArrayEquals(utf16, normalizeSubtitleTextSample(utf16, 0, utf16.size) { "windows-1252" })
    }

    @Test
    fun audioClockOffsetMovesMediaTimeInBothDirections() {
        assertEquals(1_250_000L, shiftMediaTimeUs(1_000_000L, 250))
        assertEquals(750_000L, shiftMediaTimeUs(1_000_000L, -250))
        assertEquals(0L, shiftAudioClockPositionUs(100_000L, -250))
        assertEquals(C.TIME_UNSET, shiftAudioClockPositionUs(C.TIME_UNSET, 250))
    }

    @Test
    fun mediaTimeOffsetPreservesUnsetSentinelsAndSaturatesOverflow() {
        assertEquals(C.TIME_UNSET, shiftMediaTimeUs(C.TIME_UNSET, 250))
        assertEquals(C.TIME_END_OF_SOURCE, shiftMediaTimeUs(C.TIME_END_OF_SOURCE, -250))
        assertEquals(Long.MAX_VALUE, shiftMediaTimeUs(Long.MAX_VALUE - 1L, 1))
        assertEquals(Long.MIN_VALUE, shiftMediaTimeUs(Long.MIN_VALUE + 2L, -1))
    }

    @Test
    fun subtitleCueStartMovesByDelayAndKeepsDuration() {
        val cues = CuesWithTiming(listOf(Cue.Builder().setText("cue").build()), 1_000_000L, 2_000_000L)

        val delayed = shiftSubtitleCueTiming(cues, 300)
        val advanced = shiftSubtitleCueTiming(cues, -300)

        assertEquals(1_300_000L, delayed.startTimeUs)
        assertEquals(700_000L, advanced.startTimeUs)
        assertEquals(2_000_000L, delayed.durationUs)
        assertEquals(cues.cues, delayed.cues)
    }

    @Test
    fun subtitleParserThresholdMovesOppositeCueDelayAndKeepsParserMode() {
        val onlyAfter = shiftSubtitleParserOptions(SubtitleParser.OutputOptions.onlyCuesAfter(1_000_000L), 200)
        assertEquals(800_000L, onlyAfter.startTimeUs)
        assertEquals(false, onlyAfter.outputAllCues)

        val includeActive = shiftSubtitleParserOptions(
            SubtitleParser.OutputOptions.cuesAfterThenRemainingCuesBefore(1_000_000L),
            -200,
        )
        assertEquals(1_200_000L, includeActive.startTimeUs)
        assertEquals(true, includeActive.outputAllCues)

        val allCues = shiftSubtitleParserOptions(SubtitleParser.OutputOptions.allCues(), 200)
        assertEquals(C.TIME_UNSET, allCues.startTimeUs)
        assertEquals(false, allCues.outputAllCues)
    }

    // 1 kHz mono 16-bit: one frame of two bytes per millisecond.
    private fun delayProcessor(delayMs: () -> Int, sampleRate: Int = 1_000) = AudioDelayProcessor(delayMs).apply {
        configure(AudioProcessor.AudioFormat(sampleRate, 1, C.ENCODING_PCM_16BIT))
        flush()
    }

    private fun AudioDelayProcessor.run(vararg samples: Int): List<Int> {
        val input = ByteBuffer.allocateDirect(samples.size * 2).order(ByteOrder.nativeOrder())
        samples.forEach { input.putShort(it.toShort()) }
        input.flip()
        queueInput(input)
        val output = getOutput().order(ByteOrder.nativeOrder())
        return List(output.remaining() / 2) { output.getShort().toInt() }
    }

    @Test fun positiveDelayPutsSilenceInFrontOnceAfterEachRestart() {
        val processor = delayProcessor({ 2 })
        assertEquals(listOf(0, 0, 1, 2), processor.run(1, 2))
        assertEquals(listOf(3), processor.run(3))
        // The output's own flushes, for example on a speed change, are not a restart.
        processor.flush()
        assertEquals(listOf(4), processor.run(4))
        processor.restart()
        assertEquals(listOf(0, 0, 5), processor.run(5))
    }

    @Test fun negativeDelayDropsTheFirstSamplesAcrossBuffers() {
        val processor = delayProcessor({ -3 })
        assertEquals(emptyList<Int>(), processor.run(1, 2))
        assertEquals(listOf(4), processor.run(3, 4))
        assertEquals(listOf(5), processor.run(5))
    }

    @Test fun aNewFormatStartsTheDelayAgainAndNoDelayPassesThrough() {
        var delay = 1
        val processor = delayProcessor({ delay })
        assertEquals(listOf(0, 1), processor.run(1))
        processor.configure(AudioProcessor.AudioFormat(2_000, 1, C.ENCODING_PCM_16BIT))
        processor.flush()
        assertEquals(listOf(0, 0, 2), processor.run(2))
        delay = 0
        processor.restart()
        assertEquals(listOf(3, 4), processor.run(3, 4))
    }
}
