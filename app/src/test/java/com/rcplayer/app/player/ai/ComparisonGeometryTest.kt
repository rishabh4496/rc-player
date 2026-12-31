package com.rcplayer.app.player.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ComparisonGeometryTest {
    @Test fun splitChoosesOriginalOnlyOnTheLeftSideOfDivider() {
        assertEquals(ComparisonSource.ORIGINAL, ComparisonGeometry.splitSource(0.49f, 0.5f))
        assertEquals(ComparisonSource.ENHANCED, ComparisonGeometry.splitSource(0.5f, 0.5f))
        assertEquals(
            ComparisonUvMapping(ComparisonSource.ORIGINAL, ComparisonUv(0.2f, 0.7f)),
            ComparisonGeometry.split(0.2f, 0.7f, 0.5f),
        )
    }

    @Test fun sideBySideMapsEachHalfToItsOwnFrameAndLetterboxesWithoutOverlap() {
        val leftCenter = ComparisonGeometry.sideBySide(
            u = 0.25f, v = 0.5f,
            sourceWidth = 4, sourceHeight = 3,
            outputWidth = 800, outputHeight = 600,
        )
        val rightCenter = ComparisonGeometry.sideBySide(
            u = 0.75f, v = 0.5f,
            sourceWidth = 4, sourceHeight = 3,
            outputWidth = 800, outputHeight = 600,
        )
        val leftBar = ComparisonGeometry.sideBySide(
            u = 0.05f, v = 0.5f,
            sourceWidth = 4, sourceHeight = 3,
            outputWidth = 800, outputHeight = 600,
        )
        assertEquals(ComparisonSource.ORIGINAL, leftCenter.source)
        assertEquals(ComparisonUv(0.5f, 0.5f), leftCenter.uv)
        assertEquals(ComparisonSource.ENHANCED, rightCenter.source)
        assertEquals(ComparisonUv(0.5f, 0.5f), rightCenter.uv)
        assertNull(leftBar.uv)
    }

    @Test fun scrollCurtainUsesTheSelectedAxis() {
        assertEquals(
            ComparisonSource.ORIGINAL,
            ComparisonGeometry.scrollSource(0.9f, 0.4f, dividerX = 0.5f, dividerY = 0.5f, vertical = true),
        )
        assertEquals(
            ComparisonSource.ENHANCED,
            ComparisonGeometry.scrollSource(0.4f, 0.9f, dividerX = 0.5f, dividerY = 0.5f, vertical = true),
        )
        assertEquals(
            ComparisonSource.ORIGINAL,
            ComparisonGeometry.scrollSource(0.4f, 0.9f, dividerX = 0.5f, dividerY = 0.5f, vertical = false),
        )
        assertEquals(
            ComparisonUvMapping(ComparisonSource.ENHANCED, ComparisonUv(0.475f, 0.525f)),
            ComparisonGeometry.scroll(
                u = 0.25f, v = 0.75f, dividerX = 0.5f, dividerY = 0.5f,
                vertical = true, zoomScale = 2f, panX = 0.1f, panY = -0.1f,
            ),
        )
    }

    @Test fun quadUvCoordinatesMapToExpectedQuadrantsWithoutAxisSwap() {
        assertEquals(
            ComparisonQuadMapping(ComparisonQuadrant.TOP_LEFT, ComparisonUv(0.5f, 0.5f)),
            ComparisonGeometry.quad(0.25f, 0.75f, 0.5f, 0.5f),
        )
        assertEquals(
            ComparisonQuadMapping(ComparisonQuadrant.TOP_RIGHT, ComparisonUv(0.5f, 0.5f)),
            ComparisonGeometry.quad(0.75f, 0.75f, 0.5f, 0.5f),
        )
        assertEquals(
            ComparisonQuadMapping(ComparisonQuadrant.BOTTOM_LEFT, ComparisonUv(0.5f, 0.5f)),
            ComparisonGeometry.quad(0.25f, 0.25f, 0.5f, 0.5f),
        )
        assertEquals(
            ComparisonQuadMapping(ComparisonQuadrant.BOTTOM_RIGHT, ComparisonUv(0.5f, 0.5f)),
            ComparisonGeometry.quad(0.75f, 0.25f, 0.5f, 0.5f),
        )
    }
}
