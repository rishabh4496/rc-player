package com.rcplayer.app.ui.player

import android.graphics.Rect
import androidx.window.layout.DisplayFeature
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowLayoutInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FoldPlayerLayoutDecisionTest {

    @Test
    fun mapsHalfOpenedHorizontalAndVerticalSeparatingFoldsToPosturesAndHingeBounds() {
        val tabletop = decideFoldPlayerLayout(
            WindowLayoutInfo(
                listOf(
                    TestFoldingFeature(
                        bounds = rect(0, 720, 1768, 744),
                        orientation = FoldingFeature.Orientation.HORIZONTAL,
                        state = FoldingFeature.State.HALF_OPENED,
                        isSeparating = true,
                    ),
                ),
            ),
        )
        val book = decideFoldPlayerLayout(
            WindowLayoutInfo(
                listOf(
                    TestFoldingFeature(
                        bounds = rect(864, 0, 888, 2208),
                        orientation = FoldingFeature.Orientation.VERTICAL,
                        state = FoldingFeature.State.HALF_OPENED,
                        isSeparating = true,
                    ),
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
            WindowLayoutInfo(
                listOf(
                    TestFoldingFeature(
                        bounds = rect(0, 720, 1768, 744),
                        orientation = FoldingFeature.Orientation.HORIZONTAL,
                        state = FoldingFeature.State.FLAT,
                        isSeparating = true,
                    ),
                ),
            ),
        )
        val nonSeparating = decideFoldPlayerLayout(
            WindowLayoutInfo(
                listOf(
                    TestFoldingFeature(
                        bounds = rect(0, 720, 1768, 744),
                        orientation = FoldingFeature.Orientation.HORIZONTAL,
                        state = FoldingFeature.State.HALF_OPENED,
                        isSeparating = false,
                    ),
                ),
            ),
        )
        val nonFoldingFeature = decideFoldPlayerLayout(
            WindowLayoutInfo(listOf(TestDisplayFeature(rect(0, 0, 12, 1000)))),
        )
        val noFeatures = decideFoldPlayerLayout(WindowLayoutInfo(emptyList()))

        listOf(flat, nonSeparating, nonFoldingFeature, noFeatures).forEach { decision ->
            assertEquals(FoldPlayerPosture.STANDARD, decision.posture)
            assertNull(decision.hingeStartPx)
            assertNull(decision.hingeEndPx)
        }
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
