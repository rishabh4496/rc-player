package com.rcplayer.app.data.update

import com.rcplayer.app.core.model.AppVersion
import com.rcplayer.app.core.model.NoteSection
import com.rcplayer.app.core.model.ReleaseNotes

private val HEADING = Regex("""^#{1,6}\s+(.*)$""")
private val POINT = Regex("""^\s{0,3}(?:[-*+]|\d{1,3}\.)\s+(.*)$""")
private val VERSION_HEADING = Regex("""^##\s+(\S+)\s+\((\d{4}-\d{2}-\d{2})\)\s*$""")
private val LINK = Regex("""\[([^\]]*)]\([^)]*\)""")
private val COMMENT = Regex("""<!--.*?-->""", RegexOption.DOT_MATCHES_ALL)

// Build and test records mean nothing to someone deciding whether to update.
private val SKIPPED_HEADINGS = listOf("validation", "verification", "artifact", "apk checksum", "checksum")

/** The point-wise groups in a release's markdown notes. */
fun parseNoteSections(markdown: String): List<NoteSection> {
    val sections = mutableListOf<NoteSection>()
    var title = "Changes"
    var skipping = false
    var points = mutableListOf<String>()
    var inPoint = false

    fun flush() {
        if (points.isNotEmpty()) sections.add(NoteSection(title, points))
        points = mutableListOf()
        inPoint = false
    }

    COMMENT.replace(markdown, "").lineSequence().forEach { raw ->
        val line = raw.trimEnd()
        val heading = HEADING.matchEntire(line)
        val point = POINT.matchEntire(line)
        when {
            heading != null -> {
                flush()
                val text = plain(heading.groupValues[1])
                skipping = SKIPPED_HEADINGS.any { text.startsWith(it, ignoreCase = true) }
                // "RC Player 0.6.0" and "Highlights" say nothing about what kind of change follows.
                title = if (text.startsWith("RC Player") || text.startsWith("Highlights")) "Changes" else text
            }
            point != null && !skipping -> {
                points.add(plain(point.groupValues[1]))
                inPoint = true
            }
            inPoint && line.startsWith("  ") && line.isNotBlank() && !skipping ->
                points[points.lastIndex] = points.last() + " " + plain(line)
            else -> inPoint = false
        }
    }
    flush()
    return sections
}

/** Reads the bundled history: "## 0.7.0 (2027-01-02)" blocks, newest first. */
fun parseChangelog(text: String): List<ReleaseNotes> {
    val releases = mutableListOf<ReleaseNotes>()
    var header: Pair<AppVersion, String>? = null
    val body = StringBuilder()

    fun flush() {
        header?.let { (version, date) ->
            releases.add(ReleaseNotes(version, date, parseNoteSections(body.toString())))
        }
        body.clear()
    }

    COMMENT.replace(text, "").lineSequence().forEach { line ->
        val match = VERSION_HEADING.matchEntire(line.trimEnd())
        if (match == null) {
            body.appendLine(line)
        } else {
            flush()
            header = AppVersion.parse(match.groupValues[1])?.let { it to match.groupValues[2] }
        }
    }
    flush()
    return releases.sortedByDescending { it.version }
}

private fun plain(text: String): String =
    LINK.replace(text, "$1").replace("**", "").replace("`", "").trim()
