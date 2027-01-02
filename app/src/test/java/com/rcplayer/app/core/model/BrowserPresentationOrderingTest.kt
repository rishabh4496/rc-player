package com.rcplayer.app.core.model

import org.junit.Assert.assertEquals
import org.junit.Test

class BrowserPresentationOrderingTest {
    @Test
    fun localVideosSortAllAvailableFieldsInBothDirections() {
        val olderSmall = VideoItem(
            id = "a", title = "a.mkv", uri = "a", sourceType = MediaSourceType.LOCAL,
            sizeBytes = 100, dateAddedEpochMs = 100, dateModifiedEpochMs = 110,
            lastPlayedEpochMs = 120, durationMs = 60_000, resolutionLabel = "640x360",
        )
        val newerLarge = VideoItem(
            id = "b", title = "b.mp4", uri = "b", sourceType = MediaSourceType.LOCAL,
            sizeBytes = 500, dateAddedEpochMs = 200, dateModifiedEpochMs = 210,
            lastPlayedEpochMs = 220, durationMs = 120_000, resolutionLabel = "1920x1080",
        )

        val items = listOf(olderSmall, newerLarge)
        val ascendingFirst = mapOf(
            BrowserSortField.NAME to "a",
            BrowserSortField.TYPE to "a",
            BrowserSortField.SIZE to "a",
            BrowserSortField.DATE_ADDED to "a",
            BrowserSortField.DATE_MODIFIED to "a",
            BrowserSortField.LAST_PLAYED to "a",
            BrowserSortField.DURATION to "a",
            BrowserSortField.RESOLUTION to "a",
        )
        val descendingFirst = mapOf(
            BrowserSortField.NAME to "b",
            BrowserSortField.TYPE to "b",
            BrowserSortField.SIZE to "b",
            BrowserSortField.DATE_ADDED to "b",
            BrowserSortField.DATE_MODIFIED to "b",
            BrowserSortField.LAST_PLAYED to "b",
            BrowserSortField.DURATION to "b",
            BrowserSortField.RESOLUTION to "b",
        )

        for (field in BrowserPresentationOrdering.localSortFields) {
            assertEquals(
                "$field ascending",
                ascendingFirst.getValue(field),
                BrowserPresentationOrdering.sortVideos(items, BrowserPresentation(field, BrowserSortOrder.ASCENDING)).first().id,
            )
            assertEquals(
                "$field descending",
                descendingFirst.getValue(field),
                BrowserPresentationOrdering.sortVideos(items, BrowserPresentation(field, BrowserSortOrder.DESCENDING)).first().id,
            )
        }
    }

    @Test
    fun networkAndSmbEntriesSortByModifiedDateInBothDirections() {
        val olderNetwork = NetworkEntry("a", "a.mp4", "/a.mp4", false, dateModifiedEpochMs = 100)
        val newerNetwork = NetworkEntry("b", "b.mp4", "/b.mp4", false, dateModifiedEpochMs = 200)
        val olderSmb = SmbEntry("a.mp4", "a.mp4", false, dateModifiedEpochMs = 100)
        val newerSmb = SmbEntry("b.mp4", "b.mp4", false, dateModifiedEpochMs = 200)

        assertEquals(
            listOf("a", "b"),
            BrowserPresentationOrdering.sortNetworkEntries(
                listOf(newerNetwork, olderNetwork),
                BrowserPresentation(BrowserSortField.DATE_MODIFIED, BrowserSortOrder.ASCENDING),
            ).map { it.id },
        )
        assertEquals(
            listOf("b", "a"),
            BrowserPresentationOrdering.sortNetworkEntries(
                listOf(olderNetwork, newerNetwork),
                BrowserPresentation(BrowserSortField.DATE_MODIFIED, BrowserSortOrder.DESCENDING),
            ).map { it.id },
        )
        assertEquals(
            listOf("a.mp4", "b.mp4"),
            BrowserPresentationOrdering.sortSmbEntries(
                listOf(newerSmb, olderSmb),
                BrowserPresentation(BrowserSortField.DATE_MODIFIED, BrowserSortOrder.ASCENDING),
            ).map { it.name },
        )
        assertEquals(
            listOf("b.mp4", "a.mp4"),
            BrowserPresentationOrdering.sortSmbEntries(
                listOf(olderSmb, newerSmb),
                BrowserPresentation(BrowserSortField.DATE_MODIFIED, BrowserSortOrder.DESCENDING),
            ).map { it.name },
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

    @Test
    fun namesSortEpisodeNumbersAsNumbers() {
        val names = listOf("Ep 10", "ep 2", "Ep 1", "Ep 002b", "Ep", "Ep 02", "Show 2 Ep 1", "Show 10 Ep 1")

        assertEquals(
            listOf("Ep", "Ep 1", "ep 2", "Ep 02", "Ep 002b", "Ep 10", "Show 2 Ep 1", "Show 10 Ep 1"),
            names.sortedWith(NaturalNameOrder),
        )
    }

    @Test
    fun dateAndLengthGroupsFollowTheSortDirection() {
        val now = 10L * 24 * 60 * 60_000L
        fun video(id: String, addedDaysAgo: Int, minutes: Int) = VideoItem(
            id = id, title = id, uri = id, sourceType = MediaSourceType.LOCAL,
            dateAddedEpochMs = if (addedDaysAgo < 0) 0L else now - addedDaysAgo * 24L * 60 * 60_000L,
            durationMs = minutes * 60_000L,
        )
        val items = listOf(video("today", 0, 5), video("old", 9, 90), video("undated", -1, 0))
        fun titles(mode: BrowserGroupMode, field: BrowserSortField, order: BrowserSortOrder) =
            BrowserPresentationOrdering.groupVideos(items, mode, now, BrowserPresentation(field, order)).map { it.title }

        assertEquals(
            listOf("Today", "Earlier", "Date unknown"),
            titles(BrowserGroupMode.DATE, BrowserSortField.DATE_ADDED, BrowserSortOrder.DESCENDING),
        )
        assertEquals(
            listOf("Earlier", "Today", "Date unknown"),
            titles(BrowserGroupMode.DATE, BrowserSortField.DATE_ADDED, BrowserSortOrder.ASCENDING),
        )
        assertEquals(
            listOf("Over 1 hour", "Under 10 minutes", "Unknown duration"),
            titles(BrowserGroupMode.DURATION, BrowserSortField.DURATION, BrowserSortOrder.DESCENDING),
        )
        assertEquals(
            listOf("Today", "Earlier", "Date unknown"),
            titles(BrowserGroupMode.DATE, BrowserSortField.NAME, BrowserSortOrder.ASCENDING),
        )
    }

    @Test
    fun foldersGroupAheadOfVideosAndFileTypes() {
        val folder = NetworkEntry(id = "d", name = "Season", fullPath = "/Season", isDirectory = true)
        val video = NetworkEntry(id = "v", name = "clip.avi", fullPath = "/clip.avi", isDirectory = false)

        for (mode in listOf(BrowserGroupMode.KIND, BrowserGroupMode.TYPE)) {
            val sections = BrowserPresentationOrdering.groupNetworkEntries(listOf(video, folder), mode)
            assertEquals("Folders", sections.first().title)
        }
    }
}
