@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.rcplayer.app.player

import androidx.media3.common.C
import androidx.media3.common.text.Cue
import androidx.media3.extractor.text.CuesWithTiming
import androidx.media3.extractor.text.SubtitleParser
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackTimingOffsetsTest {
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
}
