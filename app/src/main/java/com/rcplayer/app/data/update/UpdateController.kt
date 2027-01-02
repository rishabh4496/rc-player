package com.rcplayer.app.data.update

import com.rcplayer.app.core.model.AppRelease
import com.rcplayer.app.core.model.AppVersion
import com.rcplayer.app.core.model.ReleaseNotes
import com.rcplayer.app.core.model.UpdatePhase
import com.rcplayer.app.core.model.UpdateState
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The parts of installing that need Android. */
interface PackageInstallGateway {
    fun canInstall(): Boolean

    /** Why [apk] must not be installed over this app, or null if it may. */
    suspend fun problemWith(apk: File): String?

    suspend fun install(apk: File)

    /** Brings back a confirmation the system is still waiting on. False if there is none. */
    fun showPendingPrompt(): Boolean
}

interface UpdatePreferences {
    var autoCheck: Boolean
    var dismissed: String?

    /** The downloaded version waiting for the install permission. */
    var pendingInstall: String?
}

class UpdateController(
    installed: AppVersion,
    private val loadBundledNotes: suspend () -> List<ReleaseNotes>,
    private val feed: ReleaseFeed,
    private val store: UpdatePackageStore,
    private val installer: PackageInstallGateway,
    private val preferences: UpdatePreferences,
    private val scope: CoroutineScope,
    private val nowMs: () -> Long = System::currentTimeMillis,
) {
    private val mutableState = MutableStateFlow(
        UpdateState(
            installed = installed,
            autoCheck = preferences.autoCheck,
            dismissed = preferences.dismissed?.let(AppVersion::parse),
        ),
    )
    val state = mutableState.asStateFlow()

    private var bundled = emptyList<ReleaseNotes>()
    private var checkedAtMs: Long? = null
    private var checkJob: Job? = null
    private var downloadJob: Job? = null

    init {
        scope.launch {
            bundled = runCatching { loadBundledNotes() }.getOrDefault(emptyList())
            // A check can finish first, so anything it already listed is kept.
            mutableState.update { current ->
                current.copy(history = mergeHistory(bundled, current.history.map { AppRelease(it) }))
            }
            runCatching { store.prune(installed) }
        }
    }

    private val busy get() = state.value.phase in setOf(UpdatePhase.DOWNLOADING, UpdatePhase.INSTALLING)

    fun check() {
        if (busy || checkJob?.isActive == true) return
        val before = state.value.phase
        checkJob = scope.launch {
            mutableState.update { it.copy(phase = UpdatePhase.CHECKING, error = null) }
            try {
                val releases = feed.releases()
                checkedAtMs = nowMs()
                val found = newestUpdate(releases, state.value.installed)
                val ready = found != null && store.downloaded(found) != null
                if (preferences.pendingInstall != found?.version?.toString()) preferences.pendingInstall = null
                // Android can close the app while the user is granting the permission.
                val waiting = ready && preferences.pendingInstall != null
                mutableState.update {
                    it.copy(
                        phase = when {
                            found == null -> UpdatePhase.UP_TO_DATE
                            waiting -> UpdatePhase.NEEDS_PERMISSION
                            ready -> UpdatePhase.READY_TO_INSTALL
                            else -> UpdatePhase.AVAILABLE
                        },
                        release = found,
                        history = mergeHistory(bundled, releases),
                    )
                }
                if (waiting && installer.canInstall()) install()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                mutableState.update {
                    it.copy(
                        phase = if (it.release != null) before else UpdatePhase.IDLE,
                        error = error.readable("Could not check for updates. Check your internet connection."),
                    )
                }
            }
        }
    }

    /** On opening the app, and on coming back to it after a while. */
    fun checkIfStale() {
        if (!state.value.autoCheck) return
        val last = checkedAtMs
        if (last == null || nowMs() - last >= RECHECK_AFTER_MS) check()
    }

    fun onForeground() {
        when {
            state.value.phase == UpdatePhase.NEEDS_PERMISSION && installer.canInstall() -> install()
            // An install that was asked for is finished even with automatic checks off.
            checkedAtMs == null && preferences.pendingInstall != null -> check()
            else -> checkIfStale()
        }
    }

    /** Downloads the found release and installs it. */
    fun downloadAndInstall() {
        val release = state.value.release ?: return
        if (busy || downloadJob?.isActive == true) return
        checkJob?.cancel()
        val cancelled = downloadJob
        downloadJob = scope.launch {
            // A cancelled download may still be writing the partial file this one continues.
            cancelled?.join()
            mutableState.update { it.copy(phase = UpdatePhase.DOWNLOADING, error = null, downloadedBytes = 0L) }
            try {
                var shown = 0L
                val apk = store.download(release) { bytes ->
                    // Progress arrives every 64 KB; the screen needs far fewer updates.
                    if (bytes - shown >= PROGRESS_STEP || bytes >= release.sizeBytes) {
                        shown = bytes
                        mutableState.update { it.copy(downloadedBytes = bytes) }
                    }
                }
                startInstall(release, apk)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                fail(UpdatePhase.AVAILABLE, error.readable("The download failed."))
            }
        }
    }

    fun cancelDownload() {
        if (state.value.phase != UpdatePhase.DOWNLOADING) return
        downloadJob?.cancel()
        mutableState.update { it.copy(phase = UpdatePhase.AVAILABLE) }
    }

    /** Installs a package that is already downloaded. */
    fun install() {
        val release = state.value.release ?: return
        when (state.value.phase) {
            UpdatePhase.DOWNLOADING -> return
            // A second session would abandon the one being installed, so only bring its prompt back.
            UpdatePhase.INSTALLING -> {
                installer.showPendingPrompt()
                return
            }
            else -> if (downloadJob?.isActive == true) return
        }
        downloadJob = scope.launch {
            try {
                val apk = store.downloaded(release)
                if (apk == null) fail(UpdatePhase.AVAILABLE, "The download is gone. Download it again.")
                else startInstall(release, apk)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                fail(UpdatePhase.READY_TO_INSTALL, error.readable("The update could not be installed."))
            }
        }
    }

    private suspend fun startInstall(release: AppRelease, apk: File) {
        val problem = installer.problemWith(apk)
        if (problem != null) {
            apk.delete()
            fail(UpdatePhase.AVAILABLE, problem)
            return
        }
        if (!installer.canInstall()) {
            preferences.pendingInstall = release.version.toString()
            mutableState.update { it.copy(phase = UpdatePhase.NEEDS_PERMISSION, error = null) }
            return
        }
        preferences.pendingInstall = null
        mutableState.update { it.copy(phase = UpdatePhase.INSTALLING, error = null) }
        try {
            installer.install(apk)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            fail(UpdatePhase.READY_TO_INSTALL, error.readable("The update could not be installed."))
        }
    }

    /** [message] is null when the user declined the system's confirmation. */
    fun onInstallFailed(message: String?, discardPackage: Boolean = false) {
        val release = state.value.release ?: return
        if (discardPackage) {
            scope.launch { runCatching { store.delete(release) } }
            mutableState.update { it.copy(phase = UpdatePhase.AVAILABLE, error = message) }
        } else {
            mutableState.update { it.copy(phase = UpdatePhase.READY_TO_INSTALL, error = message) }
        }
    }

    /** "Later": stop announcing this version. It stays on the Updates screen. */
    fun dismiss() {
        val version = state.value.release?.version ?: return
        preferences.dismissed = version.toString()
        preferences.pendingInstall = null
        mutableState.update { it.copy(dismissed = version) }
    }

    fun setAutoCheck(enabled: Boolean) {
        preferences.autoCheck = enabled
        mutableState.update { it.copy(autoCheck = enabled) }
        if (enabled) checkIfStale()
    }

    private fun fail(phase: UpdatePhase, message: String) {
        mutableState.update { it.copy(phase = phase, error = message) }
    }

    private fun Exception.readable(fallback: String): String = when (this) {
        is java.net.UnknownHostException, is java.net.ConnectException, is java.net.SocketTimeoutException -> fallback
        else -> message?.takeIf(String::isNotBlank) ?: fallback
    }

    private companion object {
        const val RECHECK_AFTER_MS = 15 * 60 * 1000L
        const val PROGRESS_STEP = 256 * 1024L
    }
}
