package com.rcplayer.app.core.model

private val subtitleExtensions = listOf("srt", "ass", "ssa", "vtt", "sup")

fun isSubtitleFile(name: String): Boolean = name.substringAfterLast('.', "").lowercase() in subtitleExtensions

/** Hands each video in a folder listing its subtitle file and drops the subtitle files themselves. */
fun <T> attachSidecars(
    entries: List<T>,
    isDirectory: (T) -> Boolean,
    name: (T) -> String,
    attach: (video: T, subtitle: T) -> T,
): List<T> {
    val (subtitles, others) = entries.partition { !isDirectory(it) && isSubtitleFile(name(it)) }
    if (subtitles.isEmpty()) return entries
    val byName = subtitles.associateBy(name)
    val names = byName.keys.toList()
    return others.map { entry ->
        val match = if (isDirectory(entry)) null else findSidecar(name(entry), names)
        if (match == null) entry else attach(entry, byName.getValue(match))
    }
}

/**
 * The subtitle file that belongs to [videoName] among the files next to it: same name, or the
 * same name plus a short language tag ("Movie.en.srt").
 */
fun findSidecar(videoName: String, siblingNames: List<String>): String? {
    val base = videoName.substringBeforeLast('.')
    return siblingNames.mapNotNull { name ->
        val type = subtitleExtensions.indexOf(name.substringAfterLast('.', "").lowercase())
        if (type < 0) return@mapNotNull null
        val stem = name.substringBeforeLast('.')
        val tagged = when {
            stem.equals(base, ignoreCase = true) -> false
            stem.substringBeforeLast('.').equals(base, ignoreCase = true) &&
                stem.substringAfterLast('.').length in 1..10 -> true
            else -> return@mapNotNull null
        }
        Triple(tagged, type, name)
    }.minWithOrNull(
        compareBy<Triple<Boolean, Int, String>> { it.first }
            .thenBy { it.second }
            .thenBy(String.CASE_INSENSITIVE_ORDER) { it.third },
    )?.third
}
