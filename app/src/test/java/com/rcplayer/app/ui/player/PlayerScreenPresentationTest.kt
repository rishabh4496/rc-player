package com.rcplayer.app.ui.player

import com.rcplayer.app.core.model.DecoderMode
import com.rcplayer.app.core.model.EqPreset
import com.rcplayer.app.core.model.HdrFormat
import com.rcplayer.app.core.model.HdrModePreference
import com.rcplayer.app.core.model.HdrUiState
import com.rcplayer.app.core.model.MediaSourceType
import com.rcplayer.app.core.model.PlaybackQueue
import com.rcplayer.app.core.model.PlaybackState
import com.rcplayer.app.core.model.RepeatMode
import com.rcplayer.app.core.model.ResizeMode
import com.rcplayer.app.core.model.VideoItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerScreenPresentationTest {
    @Test
    fun presentationLabelsKeepPersistedEnumNamesStable() {
        assertEquals("Night EQ", EqPreset.NIGHT.label)
        assertEquals("NIGHT", EqPreset.NIGHT.name)
        assertEquals("Software", DecoderMode.SOFTWARE_FFMPEG.label)
        assertEquals("SOFTWARE_FFMPEG", DecoderMode.SOFTWARE_FFMPEG.name)
        assertEquals("Fit to screen", ResizeMode.FIT.label)
        assertEquals("STRETCH", ResizeMode.STRETCH.name)
        assertEquals(ResizeMode.entries.size, ResizeMode.entries.map { it.label }.distinct().size)
    }

    // A 2.0 video on a 3:2 screen: every mode gives a different size.
    private val screen = PixelSize(3000, 2000)
    private val wideVideo = VideoShape(aspect = 2f, width = 1280, height = 640)

    private fun sized(mode: ResizeMode) = resizedVideoSize(mode, screen, wideVideo)

    @Test
    fun eachResizeModeSizesThePicture() {
        assertEquals(PixelSize(3000, 1500), sized(ResizeMode.FIT))
        assertEquals(screen, sized(ResizeMode.STRETCH))
        assertEquals(PixelSize(4000, 2000), sized(ResizeMode.CROP))
        assertEquals(PixelSize(1280, 640), sized(ResizeMode.ORIGINAL))
        assertEquals(PixelSize(2000, 2000), sized(ResizeMode.RATIO_1_1))
        assertEquals(PixelSize(2667, 2000), sized(ResizeMode.RATIO_4_3))
        assertEquals(PixelSize(3000, 1688), sized(ResizeMode.RATIO_16_9))
    }

    @Test
    fun onlyAReshapedPictureNeedsItsOwnBuffer() {
        for (mode in listOf(ResizeMode.FIT, ResizeMode.CROP, ResizeMode.ORIGINAL, ResizeMode.RATIO_18_9)) {
            assertNull(mode.name, stretchedBufferSize(sized(mode), wideVideo))
        }
        // Stretched to the screen: the buffer keeps the video's shape and the screen scales it.
        assertEquals(PixelSize(3000, 1500), stretchedBufferSize(sized(ResizeMode.STRETCH), wideVideo))
        assertEquals(PixelSize(2000, 1000), stretchedBufferSize(sized(ResizeMode.RATIO_1_1), wideVideo))
    }

    @Test
    fun hdrRemasterStrengthControlStaysVisibleAtZeroStrength() {
        val hdrUiState = HdrUiState(
            activeFormat = HdrFormat.SDR,
            selectedPreference = HdrModePreference.HDR_REMASTER,
            availablePreferences = listOf(HdrModePreference.AUTO, HdrModePreference.HDR_REMASTER),
            statusBadge = "SDR VIDEO",
            deviceSupportsHdr = false,
            remasterActive = false,
        )

        assertTrue(shouldShowHdrRemasterStrengthControl(hdrUiState))
        assertEquals(
            "HDR Remaster is selected at 0% strength; no remaster is applied.",
            hdrRemasterStatusCopy(remasterActive = false, strengthPercent = 0),
        )
        assertFalse(shouldShowHdrRemasterStrengthControl(hdrUiState.copy(selectedPreference = HdrModePreference.AUTO)))
    }

    @Test
    fun confirmedGeneratedHlgIsShownAsActiveInsteadOfAnUnavailableHdrSource() {
        val generatedHlg = HdrUiState(
            activeFormat = HdrFormat.HLG,
            selectedPreference = HdrModePreference.HDR_REMASTER,
            availablePreferences = listOf(HdrModePreference.AUTO, HdrModePreference.HDR_REMASTER),
            statusBadge = "HLG · SDR TO HLG OUTPUT",
            deviceSupportsHdr = true,
            supportedFormats = setOf(HdrFormat.HLG),
            remasterActive = true,
        )

        assertFalse(shouldWarnHdrRemasterUnavailable(generatedHlg))
        assertTrue(
            hdrRemasterStatusCopy(
                remasterActive = true,
                strengthPercent = 75,
                outputFormat = HdrFormat.HLG,
            ).contains("Real-time SDR → HLG output is active"),
        )
    }

    @Test
    fun subtitleTranslationLiftsAboveControlsAndRestoresUserPositionWhenHidden() {
        // Controls hidden: honors user's bottom padding fraction.
        assertEquals(0f, computeSubtitleTranslationY(1000, 0.08f, 0.08f, 0f), 0.01f)
        assertEquals(80f, computeSubtitleTranslationY(1000, 0.08f, 0.0f, 0f), 0.01f)
        assertEquals(-120f, computeSubtitleTranslationY(1000, 0.08f, 0.20f, 0f), 0.01f)

        // Controls visible and taller than user margin: shifts SubtitleView upward.
        assertEquals(-220f, computeSubtitleTranslationY(1000, 0.08f, 0.08f, 300f), 0.01f)
        assertEquals(-220f, computeSubtitleTranslationY(1000, 0.08f, 0.0f, 300f), 0.01f)

        // User margin already above controls: stays where the user put it.
        assertEquals(-270f, computeSubtitleTranslationY(1000, 0.08f, 0.35f, 200f), 0.01f)

        // Extreme clearance on short view clamps at 82% so subtitles stay inside bounds.
        assertEquals(-740f, computeSubtitleTranslationY(1000, 0.08f, 0.08f, 950f), 0.01f)

        // Zero-height view before layout returns 0.
        assertEquals(0f, computeSubtitleTranslationY(0, 0.08f, 0.20f, 300f), 0.01f)
    }

    @Test
    fun errorOverlaySkipNextFollowsRepeatAllWrapping() {
        val items = listOf("a", "b").map {
            VideoItem(it, it, "file:///$it", MediaSourceType.LOCAL)
        }
        val atLastOff = PlayerUiState(
            playback = PlaybackState(items.last(), repeatMode = RepeatMode.OFF),
            queue = PlaybackQueue(items, currentIndex = 1),
        )
        val atLastRepeatAll = atLastOff.copy(playback = atLastOff.playback.copy(repeatMode = RepeatMode.ALL))
        val singleRepeatAll = PlayerUiState(
            playback = PlaybackState(items.first(), repeatMode = RepeatMode.ALL),
            queue = PlaybackQueue(listOf(items.first()), currentIndex = 0),
        )
        val atFirstOff = PlayerUiState(
            playback = PlaybackState(items.first(), repeatMode = RepeatMode.OFF),
            queue = PlaybackQueue(items, currentIndex = 0),
        )

        assertFalse(canSkipNextOnError(atLastOff))
        assertTrue(canSkipNextOnError(atLastRepeatAll))
        assertFalse(canSkipNextOnError(singleRepeatAll))
        assertTrue(canSkipNextOnError(atFirstOff))
    }

    @Test
    fun castErrorBannerShowsAfterDisconnectUntilDismissed() {
        assertTrue(shouldShowCastErrorBanner(isCasting = false, errorMessage = "Lost the connection to the TV", dismissedError = null))
        assertFalse(shouldShowCastErrorBanner(isCasting = false, errorMessage = "Lost the connection to the TV", dismissedError = "Lost the connection to the TV"))
        assertTrue(shouldShowCastErrorBanner(isCasting = false, errorMessage = "Different error", dismissedError = "Lost the connection to the TV"))
        assertFalse(shouldShowCastErrorBanner(isCasting = true, errorMessage = "TV seek failed", dismissedError = null))
        assertFalse(shouldShowCastErrorBanner(isCasting = false, errorMessage = null, dismissedError = null))
        assertFalse(shouldShowCastErrorBanner(isCasting = false, errorMessage = "   ", dismissedError = null))
    }
}
