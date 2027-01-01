package com.rcplayer.app.ui.lab

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TmdbAttributionTest {
    @Test fun theNoticeIsTheOfficialUnendorsedWording() {
        // TMDB API Terms of Use, section 3.
        assertEquals(
            "This product uses TMDB and the TMDB APIs but is not endorsed, certified, or otherwise approved by TMDB.",
            TmdbAttribution.NOTICE,
        )
    }

    @Test fun theLinkGoesToTmdbOverHttps() {
        assertEquals("https://www.themoviedb.org/", TmdbAttribution.URL)
    }

    @Test fun theLogoKeepsTheOfficialProportions() {
        // Unit tests run with the module directory as the working directory.
        val drawable = File("src/main/res/drawable/tmdb_logo_blue_short.xml").readText()
        val width = Regex("""android:viewportWidth="([\d.]+)"""").find(drawable)!!.groupValues[1].toDouble()
        val height = Regex("""android:viewportHeight="([\d.]+)"""").find(drawable)!!.groupValues[1].toDouble()
        assertEquals(TmdbAttribution.LOGO_WIDTH.toDouble() / TmdbAttribution.LOGO_HEIGHT, width / height, 1e-4)
        // Official colours, unchanged from the SVG gradient.
        assertTrue(drawable.contains("#90cea1") && drawable.contains("#3cbec9") && drawable.contains("#00b3e5"))
    }
}
