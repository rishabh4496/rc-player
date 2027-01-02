package com.rcplayer.app.core.model

enum class BrowserSortField(val label: String) {
    NAME("Name"),
    TYPE("Type"),
    SIZE("Size"),
    DATE_ADDED("Date added"),
    DATE_MODIFIED("Date modified"),
    LAST_PLAYED("Last played"),
    DURATION("Duration"),
    RESOLUTION("Resolution"),
}

enum class BrowserSortOrder(val label: String) {
    ASCENDING("Ascending"),
    DESCENDING("Descending"),
}

enum class BrowserGroupMode(val label: String) {
    NONE("None"),
    TYPE("Type"),
    FOLDER("Folder"),
    KIND("Folder / video"),
    DURATION("Duration"),
    DATE("Date added"),
}

enum class BrowserViewMode(val label: String) {
    ADAPTIVE("Auto"),
    LARGE_ICONS("Large icons"),
    MEDIUM_ICONS("Medium icons"),
    SMALL_ICONS("Small icons"),
    LIST("List"),
    DETAILS("Details"),
    TILES("Tiles"),
    CONTENT("Content"),
}

data class BrowserPresentation(
    val sortField: BrowserSortField = BrowserSortField.NAME,
    val sortOrder: BrowserSortOrder = BrowserSortOrder.ASCENDING,
    val groupBy: BrowserGroupMode = BrowserGroupMode.NONE,
    val viewMode: BrowserViewMode = BrowserViewMode.ADAPTIVE,
)

data class BrowserSection<T>(val title: String?, val items: List<T>)

object BrowserPresentationOrdering {
    val localSortFields = listOf(
        BrowserSortField.NAME,
        BrowserSortField.TYPE,
        BrowserSortField.SIZE,
        BrowserSortField.DATE_ADDED,
        BrowserSortField.DATE_MODIFIED,
        BrowserSortField.LAST_PLAYED,
        BrowserSortField.DURATION,
        BrowserSortField.RESOLUTION,
    )

    val networkSortFields = listOf(
        BrowserSortField.NAME,
        BrowserSortField.TYPE,
        BrowserSortField.SIZE,
        BrowserSortField.DATE_MODIFIED,
        BrowserSortField.DURATION,
    )

    val smbSortFields = listOf(
        BrowserSortField.NAME,
        BrowserSortField.TYPE,
        BrowserSortField.SIZE,
        BrowserSortField.DATE_MODIFIED,
    )

    val localGroupModes = listOf(
        BrowserGroupMode.NONE,
        BrowserGroupMode.TYPE,
        BrowserGroupMode.FOLDER,
        BrowserGroupMode.DURATION,
        BrowserGroupMode.DATE,
    )

    val networkGroupModes = listOf(
        BrowserGroupMode.NONE,
        BrowserGroupMode.KIND,
        BrowserGroupMode.TYPE,
        BrowserGroupMode.DURATION,
    )

    val smbGroupModes = listOf(
        BrowserGroupMode.NONE,
        BrowserGroupMode.KIND,
        BrowserGroupMode.TYPE,
    )

    fun filterVideos(items: List<VideoItem>, query: String, presentation: BrowserPresentation): List<VideoItem> {
        val matches = query.trim().takeIf(String::isNotEmpty)
            ?.let { q -> items.filter { it.title.contains(q, ignoreCase = true) } }
            ?: items
        return sortVideos(matches, presentation)
    }

    fun sortVideos(items: List<VideoItem>, presentation: BrowserPresentation): List<VideoItem> =
        items.sortedWith { left, right ->
            val fieldComparison = compareVideos(left, right, presentation.sortField)
            val directed = if (presentation.sortOrder == BrowserSortOrder.ASCENDING) {
                fieldComparison
            } else {
                -fieldComparison
            }
            if (directed != 0) directed
            else if (
                presentation.sortField == BrowserSortField.DATE_ADDED ||
                presentation.sortField == BrowserSortField.DATE_MODIFIED ||
                presentation.sortField == BrowserSortField.LAST_PLAYED
            ) 0
            else NaturalNameOrder.compare(left.title, right.title)
        }

    fun sortNetworkEntries(items: List<NetworkEntry>, presentation: BrowserPresentation): List<NetworkEntry> =
        items.sortedWith { left, right ->
            val folderOrder = compareValues(if (left.isDirectory) 0 else 1, if (right.isDirectory) 0 else 1)
            if (folderOrder != 0) return@sortedWith folderOrder
            val fieldComparison = compareNetwork(left, right, presentation.sortField)
            val directed = if (presentation.sortOrder == BrowserSortOrder.ASCENDING) fieldComparison else -fieldComparison
            if (directed != 0) directed else NaturalNameOrder.compare(left.name, right.name)
        }

    fun sortSmbEntries(items: List<SmbEntry>, presentation: BrowserPresentation): List<SmbEntry> =
        items.sortedWith { left, right ->
            val folderOrder = compareValues(if (left.isDirectory) 0 else 1, if (right.isDirectory) 0 else 1)
            if (folderOrder != 0) return@sortedWith folderOrder
            val fieldComparison = compareSmb(left, right, presentation.sortField)
            val directed = if (presentation.sortOrder == BrowserSortOrder.ASCENDING) fieldComparison else -fieldComparison
            if (directed != 0) directed else NaturalNameOrder.compare(left.name, right.name)
        }

    fun groupVideos(
        items: List<VideoItem>,
        mode: BrowserGroupMode,
        nowEpochMs: Long = System.currentTimeMillis(),
        sort: BrowserPresentation = BrowserPresentation(),
    ): List<BrowserSection<VideoItem>> = group(items, mode, sort) { item ->
        when (mode) {
            BrowserGroupMode.TYPE -> fileType(item.title)
            BrowserGroupMode.FOLDER -> item.folderPath?.trimEnd('/', '\\').orEmpty()
            BrowserGroupMode.KIND -> "Videos"
            BrowserGroupMode.DURATION -> durationGroup(item.durationMs)
            BrowserGroupMode.DATE -> dateGroup(item.dateAddedEpochMs, nowEpochMs)
            BrowserGroupMode.NONE -> ""
        }
    }

    fun groupNetworkEntries(
        items: List<NetworkEntry>,
        mode: BrowserGroupMode,
        sort: BrowserPresentation = BrowserPresentation(),
    ): List<BrowserSection<NetworkEntry>> = group(items, mode, sort) { item ->
        when (mode) {
            BrowserGroupMode.TYPE -> if (item.isDirectory) "Folders" else fileType(item.name)
            BrowserGroupMode.KIND -> if (item.isDirectory) "Folders" else "Videos"
            BrowserGroupMode.DURATION -> if (item.isDirectory) "Folders" else durationGroup(item.durationMs)
            else -> ""
        }
    }

    fun groupSmbEntries(
        items: List<SmbEntry>,
        mode: BrowserGroupMode,
    ): List<BrowserSection<SmbEntry>> = group(items, mode, BrowserPresentation()) { item ->
        when (mode) {
            BrowserGroupMode.TYPE -> if (item.isDirectory) "Folders" else fileType(item.name)
            BrowserGroupMode.KIND -> if (item.isDirectory) "Folders" else "Videos"
            else -> ""
        }
    }

    private val BUCKET_ORDER = listOf(
        "Folders",
        "Today", "This week", "Earlier", "Date unknown",
        "Under 10 minutes", "10–60 minutes", "Over 1 hour", "Unknown duration",
    )

    private val UNKNOWN_BUCKETS = setOf("Date unknown", "Unknown duration")

    /** Date buckets read newest first and length buckets shortest first, unless the sort runs the other way. */
    private fun bucketsReversed(mode: BrowserGroupMode, sort: BrowserPresentation): Boolean = when (mode) {
        BrowserGroupMode.DATE -> sort.sortOrder == BrowserSortOrder.ASCENDING && sort.sortField in setOf(
            BrowserSortField.DATE_ADDED, BrowserSortField.DATE_MODIFIED, BrowserSortField.LAST_PLAYED,
        )
        BrowserGroupMode.DURATION ->
            sort.sortOrder == BrowserSortOrder.DESCENDING && sort.sortField == BrowserSortField.DURATION
        else -> false
    }

    fun fileType(name: String): String = name.substringAfterLast('.', "").uppercase()
        .takeIf(String::isNotBlank) ?: "Other"

    private fun compareVideos(left: VideoItem, right: VideoItem, field: BrowserSortField): Int = when (field) {
        BrowserSortField.NAME -> NaturalNameOrder.compare(left.title, right.title)
        BrowserSortField.TYPE -> fileType(left.title).compareTo(fileType(right.title), ignoreCase = true)
        BrowserSortField.SIZE -> compareValues(left.sizeBytes, right.sizeBytes)
        BrowserSortField.DATE_ADDED -> compareValues(left.dateAddedEpochMs, right.dateAddedEpochMs)
        BrowserSortField.DATE_MODIFIED -> compareValues(left.dateModifiedEpochMs, right.dateModifiedEpochMs)
        BrowserSortField.LAST_PLAYED -> compareValues(left.lastPlayedEpochMs, right.lastPlayedEpochMs)
        BrowserSortField.DURATION -> compareValues(left.durationMs, right.durationMs)
        BrowserSortField.RESOLUTION -> compareValues(resolutionScore(left.resolutionLabel), resolutionScore(right.resolutionLabel))
    }

    private fun compareNetwork(left: NetworkEntry, right: NetworkEntry, field: BrowserSortField): Int = when (field) {
        // Folders have no file type; a dot in a folder name is not an extension.
        BrowserSortField.TYPE -> if (left.isDirectory) 0 else fileType(left.name).compareTo(fileType(right.name), ignoreCase = true)
        BrowserSortField.SIZE -> compareValues(left.sizeBytes, right.sizeBytes)
        BrowserSortField.DATE_MODIFIED -> compareValues(left.dateModifiedEpochMs, right.dateModifiedEpochMs)
        BrowserSortField.DURATION -> compareValues(left.durationMs, right.durationMs)
        else -> NaturalNameOrder.compare(left.name, right.name)
    }

    private fun compareSmb(left: SmbEntry, right: SmbEntry, field: BrowserSortField): Int = when (field) {
        // Folders have no file type; a dot in a folder name is not an extension.
        BrowserSortField.TYPE -> if (left.isDirectory) 0 else fileType(left.name).compareTo(fileType(right.name), ignoreCase = true)
        BrowserSortField.SIZE -> compareValues(left.sizeBytes, right.sizeBytes)
        BrowserSortField.DATE_MODIFIED -> compareValues(left.dateModifiedEpochMs, right.dateModifiedEpochMs)
        else -> NaturalNameOrder.compare(left.name, right.name)
    }

    private fun resolutionScore(label: String?): Long {
        val parts = label?.lowercase()?.replace('×', 'x')?.split('x') ?: return 0L
        val width = parts.getOrNull(0)?.trim()?.toLongOrNull() ?: return 0L
        val height = parts.getOrNull(1)?.trim()?.toLongOrNull() ?: return 0L
        return width * height
    }

    private fun durationGroup(durationMs: Long): String = when {
        durationMs <= 0L -> "Unknown duration"
        durationMs < 10 * 60_000L -> "Under 10 minutes"
        durationMs < 60 * 60_000L -> "10–60 minutes"
        else -> "Over 1 hour"
    }

    private fun dateGroup(epochMs: Long, nowEpochMs: Long): String {
        if (epochMs <= 0L) return "Date unknown"
        val age = (nowEpochMs - epochMs).coerceAtLeast(0L)
        return when {
            age < 24 * 60 * 60_000L -> "Today"
            age < 7 * 24 * 60 * 60_000L -> "This week"
            else -> "Earlier"
        }
    }

    private fun <T> group(
        items: List<T>,
        mode: BrowserGroupMode,
        sort: BrowserPresentation,
        keyOf: (T) -> String,
    ): List<BrowserSection<T>> {
        if (items.isEmpty()) return emptyList()
        if (mode == BrowserGroupMode.NONE) return listOf(BrowserSection(null, items))
        // Time and length buckets read in their natural order, not alphabetically.
        // Titles outside the list, such as file types, follow the listed ones ("Folders" stays first).
        val reversed = bucketsReversed(mode, sort)
        val rank = { title: String ->
            val listed = BUCKET_ORDER.indexOf(title)
            when {
                mode == BrowserGroupMode.FOLDER -> 0
                listed < 0 -> BUCKET_ORDER.size
                !reversed || title in UNKNOWN_BUCKETS -> listed
                title == "Folders" -> -BUCKET_ORDER.size
                else -> -listed
            }
        }
        val grouped = items.groupBy(keyOf)
        val labels = if (mode == BrowserGroupMode.FOLDER) folderLabels(grouped.keys) else emptyMap()
        // Sort a list, not a map: keys that differ only in case must both survive.
        return grouped.entries
            .map { (key, entries) -> BrowserSection(labels[key] ?: key, entries) }
            .sortedWith(
                compareBy<BrowserSection<T>> { rank(it.title.orEmpty()) }
                    .thenBy(NaturalNameOrder) { it.title.orEmpty() },
            )
    }

    /** Folder names for display: the last path segment, plus the parent where two folders share it. */
    fun folderLabels(paths: Collection<String>): Map<String, String> {
        val segments = paths.associateWith { path -> path.split('/', '\\').filter(String::isNotBlank) }
        val shared = segments.values.groupingBy { it.lastOrNull().orEmpty().lowercase() }.eachCount()
        return segments.mapValues { (_, parts) ->
            val name = parts.lastOrNull() ?: return@mapValues "Root"
            val parent = parts.getOrNull(parts.lastIndex - 1)
            if (shared.getValue(name.lowercase()) > 1 && parent != null) "$name ($parent)" else name
        }
    }
}
