package com.rcplayer.app.ui.player

import androidx.compose.ui.unit.dp
import androidx.media3.ui.AspectRatioFrameLayout
import com.rcplayer.app.core.model.DecoderMode
import com.rcplayer.app.core.model.EqPreset
import com.rcplayer.app.core.model.ResizeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerScreenPresentationTest {
    @Test
    fun presentationLabelsKeepPersistedEnumNamesStable() {
        assertEquals("Night EQ", EqPreset.NIGHT.label)
        assertEquals("NIGHT", EqPreset.NIGHT.name)
        assertEquals("Software", DecoderMode.SOFTWARE_FFMPEG.label)
        assertEquals("SOFTWARE_FFMPEG", DecoderMode.SOFTWARE_FFMPEG.name)
        assertEquals("Fill (crop)", ResizeMode.FILL.label)
        assertEquals("CINEMA_21_9", ResizeMode.CINEMA_21_9.name)
        assertEquals(ResizeMode.entries.size, ResizeMode.entries.map { it.label }.distinct().size)
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    @Test
    fun fitFillAndStretchUseDifferentPlayerViewBehaviors() {
        assertEquals(AspectRatioFrameLayout.RESIZE_MODE_FIT, playerViewResizeMode(ResizeMode.FIT))
        assertEquals(AspectRatioFrameLayout.RESIZE_MODE_ZOOM, playerViewResizeMode(ResizeMode.FILL))
        assertEquals(AspectRatioFrameLayout.RESIZE_MODE_FILL, playerViewResizeMode(ResizeMode.STRETCH))
    }

    @Test
    fun cinemaFrameFitsBoundsAtTwentyOneByNine() {
        val maxWidth = 1_000.dp
        val maxHeight = 400.dp
        val frameWidth = cinema21_9PlayerWidth(maxWidth, maxHeight)
        val frameHeight = frameWidth.value / (21f / 9f)

        assertTrue(frameWidth <= maxWidth)
        assertTrue(frameHeight <= maxHeight.value + 0.01f)
        assertEquals(21f / 9f, frameWidth.value / frameHeight, 0.001f)
    }
}
