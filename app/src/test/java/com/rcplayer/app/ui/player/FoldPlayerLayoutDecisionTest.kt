package com.rcplayer.app.ui.player

import android.graphics.Rect
import androidx.window.layout.DisplayFeature
import androidx.window.layout.FoldingFeature
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FoldPlayerLayoutDecisionTest {

    @Test
    fun mapsHalfOpenedHorizontalAndVerticalSeparatingFoldsToPosturesAndHingeBounds() {
        val tabletop = decideFoldPlayerLayout(
            listOf(
                TestFoldingFeature(
                    bounds = rect(0, 720, 1768, 744),
                    orientation = FoldingFeature.Orientation.HORIZONTAL,
                    state = FoldingFeature.State.HALF_OPENED,
                    isSeparating = true,
                ),
            ),
        )
        val book = decideFoldPlayerLayout(
            listOf(
                TestFoldingFeature(
                    bounds = rect(864, 0, 888, 2208),
                    orientation = FoldingFeature.Orientation.VERTICAL,
                    state = FoldingFeature.State.HALF_OPENED,
                    isSeparating = true,
                ),
            ),
        )

        assertEquals(FoldPlayerPosture.TABLETOP, tabletop.posture)
        assertEquals(720, tabletop.hingeStartPx)
        assertEquals(744, tabletop.hingeEndPx)
        assertEquals(FoldPlayerPosture.BOOK, book.posture)
        assertEquals(864, book.hingeStartPx)
        assertEquals(888, book.hingeEndPx)
    }

    @Test
    fun ignoresFlatNonSeparatingAndNonFoldingWindowFeatures() {
        val flat = decideFoldPlayerLayout(
            listOf(
                TestFoldingFeature(
                    bounds = rect(0, 720, 1768, 744),
                    orientation = FoldingFeature.Orientation.HORIZONTAL,
                    state = FoldingFeature.State.FLAT,
                    isSeparating = true,
                ),
            ),
        )
        val nonSeparating = decideFoldPlayerLayout(
            listOf(
                TestFoldingFeature(
                    bounds = rect(0, 720, 1768, 744),
                    orientation = FoldingFeature.Orientation.HORIZONTAL,
                    state = FoldingFeature.State.HALF_OPENED,
                    isSeparating = false,
                ),
            ),
        )
        val nonFoldingFeature = decideFoldPlayerLayout(
            listOf(TestDisplayFeature(rect(0, 0, 12, 1000))),
        )
        val noFeatures = decideFoldPlayerLayout(emptyList())

        listOf(flat, nonSeparating, nonFoldingFeature, noFeatures).forEach { decision ->
            assertEquals(FoldPlayerPosture.STANDARD, decision.posture)
            assertNull(decision.hingeStartPx)
            assertNull(decision.hingeEndPx)
        }
    }

    @Test
    fun defaultsToStandardOnTheNullActivityPath() {
        val decision = decideFoldPlayerLayout(null)

        assertEquals(FoldPlayerPosture.STANDARD, decision.posture)
        assertNull(decision.hingeStartPx)
        assertNull(decision.hingeEndPx)
    }

    @Test
    fun hingeSplitCentersPhysicalHingeAndEnforcesMinimumGap() {
        // Wide physical hinge (60px > 36px min gap at density 3f) keeps exact start/end bounds.
        assertEquals(500 to 560, hingeSplit(startPx = 500, endPx = 560, originPx = 0, available = 1_200, density = 3f))
        // Odd hinge width preserves exact bounds.
        assertEquals(500 to 561, hingeSplit(startPx = 500, endPx = 561, originPx = 0, available = 1_200, density = 3f))
        // Window origin offset is subtracted before splitting.
        assertEquals(400 to 460, hingeSplit(startPx = 500, endPx = 560, originPx = 100, available = 1_200, density = 3f))
        // Narrow hinge expands symmetrically to the 12dp minimum gap (36px at density 3f).
        assertEquals(482 to 518, hingeSplit(startPx = 500, endPx = 500, originPx = 0, available = 1_200, density = 3f))
        // A gap that would start off screen is clipped to the available bounds.
        assertEquals(0 to 19, hingeSplit(startPx = 0, endPx = 2, originPx = 0, available = 100, density = 3f))
    }

    private class TestFoldingFeature(
        override val bounds: Rect,
        override val orientation: FoldingFeature.Orientation,
        override val state: FoldingFeature.State,
        override val isSeparating: Boolean,
    ) : FoldingFeature {
        override val occlusionType: FoldingFeature.OcclusionType = FoldingFeature.OcclusionType.FULL
    }

    private class TestDisplayFeature(override val bounds: Rect) : DisplayFeature

    private fun rect(left: Int, top: Int, right: Int, bottom: Int): Rect = Rect().apply {
        this.left = left
        this.top = top
        this.right = right
        this.bottom = bottom
    }
}
