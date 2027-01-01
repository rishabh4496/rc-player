package com.rcplayer.app.core.model

import org.junit.Assert.assertEquals
import org.junit.Test

class BrowserPresentationOrderingTest {
    @Test
    fun localVideosSortByDateSizeTypeAndDirection() {
        val olderSmall = VideoItem(
            id = "a", title = "a.mkv", uri = "a", sourceType = MediaSourceType.LOCAL,
            sizeBytes = 100, dateAddedEpochMs = 100, durationMs = 60_000,
        )
        val newerLarge = VideoItem(
            id = "b", title = "b.mp4", uri = "b", sourceType = MediaSourceType.LOCAL,
            sizeBytes = 500, dateAddedEpochMs = 200, durationMs = 120_000,
        )

        assertEquals(
            listOf("b", "a"),
            BrowserPresentationOrdering.sortVideos(
                listOf(olderSmall, newerLarge),
                BrowserPresentation(BrowserSortField.DATE_ADDED, BrowserSortOrder.DESCENDING),
            ).map { it.id },
        )
        assertEquals(
            listOf("b", "a"),
            BrowserPresentationOrdering.sortVideos(
                listOf(olderSmall, newerLarge),
                BrowserPresentation(BrowserSortField.SIZE, BrowserSortOrder.DESCENDING),
            ).map { it.id },
        )
        assertEquals(
            listOf("a", "b"),
            BrowserPresentationOrdering.sortVideos(
                listOf(olderSmall, newerLarge),
                BrowserPresentation(BrowserSortField.TYPE, BrowserSortOrder.ASCENDING),
            ).map { it.id },
        )
    }

    @Test
    fun networkSortKeepsFoldersBeforeFilesAndSupportsSizeAndType() {
        val folder = NetworkEntry("folder", "Zoo", "/Zoo", isDirectory = true)
        val smallMp4 = NetworkEntry("small", "b.mp4", "/b.mp4", isDirectory = false, sizeBytes = 10)
        val largeMkv = NetworkEntry("large", "a.mkv", "/a.mkv", isDirectory = false, sizeBytes = 100)

        assertEquals(
            listOf("folder", "large", "small"),
            BrowserPresentationOrdering.sortNetworkEntries(
                listOf(smallMp4, largeMkv, folder),
                BrowserPresentation(BrowserSortField.SIZE, BrowserSortOrder.DESCENDING),
            ).map { it.id },
        )
        assertEquals(
            listOf("folder", "large", "small"),
            BrowserPresentationOrdering.sortNetworkEntries(
                listOf(smallMp4, largeMkv, folder),
                BrowserPresentation(BrowserSortField.TYPE, BrowserSortOrder.ASCENDING),
            ).map { it.id },
        )
    }

    @Test
    fun foldersSharingANameStaySeparateAndAreToldApart() {
        val items = listOf(
            VideoItem("1", "a.mp4", "a", MediaSourceType.LOCAL, folderPath = "Download/Movies"),
            VideoItem("2", "b.mp4", "b", MediaSourceType.LOCAL, folderPath = "DCIM/Movies"),
        )

        val sections = BrowserPresentationOrdering.groupVideos(items, BrowserGroupMode.FOLDER)

        assertEquals(listOf("Movies (DCIM)", "Movies (Download)"), sections.map { it.title })
    }

    @Test
    fun foldersDifferingOnlyInCaseKeepEveryVideo() {
        val items = listOf(
            VideoItem("1", "a.mp4", "a", MediaSourceType.LOCAL, folderPath = "Movies"),
            VideoItem("2", "b.mp4", "b", MediaSourceType.LOCAL, folderPath = "movies"),
        )

        val sections = BrowserPresentationOrdering.groupVideos(items, BrowserGroupMode.FOLDER)

        assertEquals(listOf("1", "2"), sections.flatMap { it.items }.map { it.id }.sorted())
    }

    @Test
    fun groupingProducesVisibleTypeAndFolderSections() {
        val items = listOf(
            VideoItem("1", "a.mp4", "a", MediaSourceType.LOCAL, folderPath = "Movies"),
            VideoItem("2", "b.mkv", "b", MediaSourceType.LOCAL, folderPath = "Shows"),
        )

        assertEquals(listOf("MKV", "MP4"), BrowserPresentationOrdering.groupVideos(items, BrowserGroupMode.TYPE).map { it.title })
        assertEquals(listOf("Movies", "Shows"), BrowserPresentationOrdering.groupVideos(items, BrowserGroupMode.FOLDER).map { it.title })
    }
}
