package com.rcplayer.app.core.model

/** "0.7.0" or "v0.5.1-beta10". A stable release is newer than its own betas. */
data class AppVersion(val major: Int, val minor: Int, val patch: Int, val beta: Int? = null) : Comparable<AppVersion> {
    override fun compareTo(other: AppVersion): Int =
        compareValuesBy(this, other, { it.major }, { it.minor }, { it.patch }, { it.beta ?: Int.MAX_VALUE })

    override fun toString(): String = "$major.$minor.$patch" + beta?.let { "-beta$it" }.orEmpty()

    companion object {
        private val PATTERN = Regex("""v?(\d{1,6})\.(\d{1,6})\.(\d{1,6})(?:-beta(\d{1,6}))?""")

        fun parse(text: String): AppVersion? = PATTERN.matchEntire(text.trim())?.let { match ->
            val (major, minor, patch, beta) = match.destructured
            AppVersion(major.toInt(), minor.toInt(), patch.toInt(), beta.toIntOrNull())
        }
    }
}

data class NoteSection(val title: String, val points: List<String>)

data class ReleaseNotes(val version: AppVersion, val date: String, val sections: List<NoteSection>)

data class AppRelease(
    val notes: ReleaseNotes,
    val prerelease: Boolean = false,
    val apkUrl: String? = null,
    val sizeBytes: Long = 0L,
    val sha256: String? = null,
) {
    val version: AppVersion get() = notes.version
}

enum class UpdatePhase {
    IDLE, CHECKING, UP_TO_DATE, AVAILABLE, DOWNLOADING, NEEDS_PERMISSION, READY_TO_INSTALL, INSTALLING,
}

data class UpdateState(
    val installed: AppVersion,
    val phase: UpdatePhase = UpdatePhase.IDLE,
    val release: AppRelease? = null,
    val history: List<ReleaseNotes> = emptyList(),
    val downloadedBytes: Long = 0L,
    val error: String? = null,
    val autoCheck: Boolean = true,
    val dismissed: AppVersion? = null,
) {
    /** A found update the user has not put off with "Later". */
    val shouldAnnounce: Boolean get() = release != null && release.version != dismissed
}
