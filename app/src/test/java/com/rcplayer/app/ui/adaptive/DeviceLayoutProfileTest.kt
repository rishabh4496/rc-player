package com.rcplayer.app.ui.adaptive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceLayoutProfileTest {

    @Test
    fun classifiesGalaxyS26UltraAndNothingPhone2AsTallFlagship() {
        val s26Ultra = DeviceLayoutClassifier.classify(widthDp = 412, heightDp = 915, isLandscape = false)
        assertEquals(DeviceFormFactor.TALL_FLAGSHIP, s26Ultra.formFactor)
        assertEquals(1, s26Ultra.gridColumns)
        assertFalse(s26Ultra.useNavigationRail)

        val s26Landscape = DeviceLayoutClassifier.classify(widthDp = 915, heightDp = 412, isLandscape = true)
        assertEquals(DeviceFormFactor.TALL_FLAGSHIP, s26Landscape.formFactor)
        assertEquals(2, s26Landscape.gridColumns)
        assertTrue(s26Landscape.useNavigationRail)
    }

    @Test
    fun classifiesGalaxyZFoldUnfoldedAndCoverCorrectly() {
        val cover = DeviceLayoutClassifier.classify(widthDp = 344, heightDp = 882, isLandscape = false)
        assertEquals(DeviceFormFactor.TALL_FLAGSHIP, cover.formFactor)
        assertEquals("22:9", cover.aspectRatioLabel)

        val unfolded = DeviceLayoutClassifier.classify(widthDp = 768, heightDp = 690, isLandscape = true)
        assertEquals(DeviceFormFactor.FOLDABLE_UNFOLDED, unfolded.formFactor)
        assertEquals(2, unfolded.gridColumns)
        assertTrue(unfolded.useNavigationRail)
        assertTrue(unfolded.useSideBySidePlayerInPortrait)
    }

    @Test
    fun classifiesXiaomiPad7OnePlusPadGoAndLargeTablets() {
        val xiaomiPad7 = DeviceLayoutClassifier.classify(widthDp = 1066, heightDp = 710, isLandscape = true)
        assertEquals(DeviceFormFactor.TABLET_MEDIUM, xiaomiPad7.formFactor)
        assertEquals("3:2", xiaomiPad7.aspectRatioLabel)
        assertEquals(3, xiaomiPad7.gridColumns)
        assertTrue(xiaomiPad7.useNavigationRail)

        val largeTab = DeviceLayoutClassifier.classify(widthDp = 1480, heightDp = 925, isLandscape = true)
        assertEquals(DeviceFormFactor.TABLET_LARGE, largeTab.formFactor)
        assertEquals(4, largeTab.gridColumns)
        assertTrue(largeTab.useNavigationRail)
    }
}
