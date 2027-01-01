package com.rcplayer.app.ui.lab

/**
 * TMDB attribution shown in Settings. Wording is the notice required by TMDB API Terms of Use, section 3
 * (https://www.themoviedb.org/api-terms-of-use); the logo is the official one from
 * https://www.themoviedb.org/about/logos-attribution, kept at its original proportions.
 */
internal object TmdbAttribution {
    const val NOTICE = "This product uses TMDB and the TMDB APIs but is not endorsed, certified, or otherwise approved by TMDB."
    const val URL = "https://www.themoviedb.org/"

    /** viewBox of the official "Primary short (blue)" SVG: 273.42 × 35.52. */
    const val LOGO_WIDTH = 273.42f
    const val LOGO_HEIGHT = 35.52f
}
