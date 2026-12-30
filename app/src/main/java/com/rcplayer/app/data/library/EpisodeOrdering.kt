package com.rcplayer.app.data.library

import com.rcplayer.app.core.model.VideoItem

data class EpisodeKey(
    val showKey: String,
    val season: Int,
    val episode: Int,
)

object EpisodeOrdering {
    private const val WATCHED_THRESHOLD = 0.9f

    private val extensionPattern = Regex("""\.[a-zA-Z0-9]{2,5}$""")
    private val seasonEpisodePattern = Regex(
        """^(.*?)(?:^|[\s._\-\(\[])[sS](\d{1,2})[\s._\-]?[eE](\d{1,4})(?=$|[\s._\-\)\]])""",
    )
    private val crossPattern = Regex(
        """^(.*?)(?:^|[\s._\-\(\[])(\d{1,2})[xX](\d{1,3})(?=$|[\s._\-\)\]])""",
    )
    private val epWordPattern = Regex(
        """^(.*?)(?:^|[\s._\-\(\[])(?:episode|ep)[\s._\-]*(\d{1,4})(?=$|[\s._\-\)\]])""",
        RegexOption.IGNORE_CASE,
    )
    private val dashNumberPattern = Regex(
        """^(.+?)\s+-\s+(\d{1,4})(?:\s*v\d+)?(?=$|[\s(\[])""",
        RegexOption.IGNORE_CASE,
    )

    fun parseEpisodeKey(title: String): EpisodeKey? {
        val base = title.trim().replace(extensionPattern, "")
        if (base.isBlank()) return null

        seasonEpisodePattern.find(base)?.let { match ->
            val showKey = normalizeShowKey(match.groupValues[1])
            if (showKey.isBlank()) return null
            return EpisodeKey(
                showKey = showKey,
                season = match.groupValues[2].toInt(),
                episode = match.groupValues[3].toInt(),
            )
        }

        crossPattern.find(base)?.let { match ->
            val showKey = normalizeShowKey(match.groupValues[1])
            if (showKey.isBlank()) return null
            return EpisodeKey(
                showKey = showKey,
                season = match.groupValues[2].toInt(),
                episode = match.groupValues[3].toInt(),
            )
        }

        epWordPattern.find(base)?.let { match ->
            val showKey = normalizeShowKey(match.groupValues[1])
            if (showKey.isBlank()) return null
            return EpisodeKey(
                showKey = showKey,
                season = 1,
                episode = match.groupValues[2].toInt(),
            )
        }

        dashNumberPattern.find(base)?.let { match ->
            val episode = match.groupValues[2].toInt()
            if (episode in 1900..2099) return null
            val showKey = normalizeShowKey(match.groupValues[1])
            if (showKey.isBlank()) return null
            return EpisodeKey(
                showKey = showKey,
                season = 1,
                episode = episode,
            )
        }

        return null
    }

    fun orderForNextEpisode(videos: List<VideoItem>): List<VideoItem> {
        if (videos.size <= 1) return videos
        val keyed = videos.map { it to parseEpisodeKey(it.title) }
        val sortedByShow = keyed
            .mapNotNull { (item, key) -> key?.let { Triple(it.showKey, it, item) } }
            .groupBy({ it.first }, { it.second to it.third })
            .mapValues { (_, entries) ->
                entries
                    .sortedWith(compareBy({ it.first.season }, { it.first.episode }, { it.second.title.lowercase() }))
                    .map { it.second }
            }

        val emittedShows = mutableSetOf<String>()
        return buildList(videos.size) {
            for ((item, key) in keyed) {
                if (key == null) {
                    add(item)
                } else if (emittedShows.add(key.showKey)) {
                    addAll(sortedByShow.getValue(key.showKey))
                }
            }
        }
    }

    fun findNextEpisode(current: VideoItem, library: List<VideoItem>): VideoItem? {
        val currentKey = parseEpisodeKey(current.title) ?: return null
        return library
            .asSequence()
            .filter { it.id != current.id }
            .mapNotNull { candidate ->
                val key = parseEpisodeKey(candidate.title) ?: return@mapNotNull null
                if (key.showKey == currentKey.showKey) key to candidate else null
            }
            .sortedWith(compareBy({ it.first.season }, { it.first.episode }, { it.second.title.lowercase() }))
            .firstOrNull { (key, _) ->
                key.season > currentKey.season ||
                    (key.season == currentKey.season && key.episode > currentKey.episode)
            }
            ?.second
    }

    fun watchProgressFraction(video: VideoItem): Float {
        if (video.durationMs <= 0L || video.lastPositionMs <= 0L) return 0f
        return (video.lastPositionMs.toFloat() / video.durationMs.toFloat()).coerceIn(0f, 1f)
    }

    fun isWatched(video: VideoItem): Boolean =
        video.durationMs > 0L && video.lastPositionMs >= (video.durationMs * WATCHED_THRESHOLD).toLong()

    private fun normalizeShowKey(raw: String): String = raw
        .lowercase()
        .replace(Regex("""[._\-]+"""), " ")
        .replace(Regex("""\s+"""), " ")
        .trim()
}
