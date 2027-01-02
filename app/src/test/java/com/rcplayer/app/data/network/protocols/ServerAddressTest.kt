package com.rcplayer.app.data.network.protocols

import java.net.URI
import org.junit.Assert.assertEquals
import org.junit.Test

class ServerAddressTest {
    @Test fun queryValuesAreEncodedExactlyOnce() {
        val uri = withQuery(URI("http://nas:8096/Items"), listOf("Fields" to "Path,MediaSources", "ParentId" to "a b"))
        assertEquals("Fields=Path%2CMediaSources&ParentId=a%20b", uri.rawQuery)
        assertEquals("/Items", uri.rawPath)
    }

    @Test fun listingLinksWithBracketsOrPercentSignsStillResolve() {
        val directory = URI("http://nas/films/")
        assertEquals("/films/[Group] Show 100%.mkv", directory.webLink("[Group] Show 100%.mkv")?.path)
        assertEquals("/films/a%5B1%5D.mp4", directory.webLink("a%5B1%5D.mp4")?.rawPath)
    }
}
