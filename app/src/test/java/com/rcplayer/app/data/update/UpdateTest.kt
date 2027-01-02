@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.rcplayer.app.data.update

import com.rcplayer.app.core.model.AppRelease
import com.rcplayer.app.core.model.AppVersion
import com.rcplayer.app.core.model.NoteSection
import com.rcplayer.app.core.model.ReleaseNotes
import com.rcplayer.app.core.model.UpdatePhase
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.security.MessageDigest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private fun v(text: String) = AppVersion.parse(text)!!

private fun release(version: String, apk: String? = "https://example.test/app.apk", pre: Boolean = false) =
    AppRelease(
        notes = ReleaseNotes(v(version), "2027-01-02", listOf(NoteSection("Fixed", listOf("Fix in $version")))),
        prerelease = pre,
        apkUrl = apk,
        sizeBytes = 3,
    )

class UpdateParsingTest {
    @Test fun versionsSortWithBetasBeforeTheirStableRelease() {
        val ordered = listOf("0.5.0", "0.5.1-beta6", "0.5.1-beta10", "0.5.1", "0.6.0-beta2", "0.6.0", "0.10.0")
        assertEquals(ordered, ordered.map(::v).shuffled().sorted().map { it.toString() })
        assertEquals(v("0.6.0"), v("v0.6.0"))
        assertNull(AppVersion.parse("nightly"))
    }

    @Test fun noteSectionsKeepThePointsAndDropBuildRecords() {
        val sections = parseNoteSections(
            """
            # RC Player 0.6.3
            ## Highlights
            - The **panels** scroll with a [finger](https://example.test).
              A second line of the same point.
            ### Known limitations
            - NCNN pauses above `1.0x`.
            ## Validation
            - 567 tests passed.
            """.trimIndent(),
        )
        assertEquals(listOf("Changes", "Known limitations"), sections.map { it.title })
        assertEquals(listOf("The panels scroll with a finger. A second line of the same point."), sections[0].points)
        assertEquals(listOf("NCNN pauses above 1.0x."), sections[1].points)
    }

    @Test fun bundledHistoryCoversEveryPublishedVersionWithPoints() {
        val history = parseChangelog(File("src/main/assets/changelog.md").readText())
        val published = listOf(
            "0.1.0", "0.2.0", "0.3.0", "0.4.0", "0.5.0", "0.5.1-beta6", "0.5.1-beta7", "0.5.1-beta8",
            "0.5.1-beta9", "0.5.1-beta10", "0.5.1-beta11", "0.5.1-beta12", "0.5.1-beta13", "0.5.1-beta14",
            "0.5.1-beta15", "0.6.0-beta1", "0.6.0-beta2", "0.6.0", "0.6.1", "0.6.2", "0.6.3",
        )
        assertTrue(history.map { it.version }.containsAll(published.map(::v)))
        assertTrue(history.all { notes -> notes.sections.isNotEmpty() })
        assertEquals(history.map { it.version }.sortedDescending(), history.map { it.version })
    }

    @Test fun releaseListReadsTheApkAndSkipsDrafts() {
        val releases = parseReleases(
            """[
              {"tag_name":"v0.8.0","draft":true,"assets":[]},
              {"tag_name":"v0.7.0","published_at":"2027-01-03T10:00:00Z","body":"## Fixed\n- One","assets":[
                {"name":"notes.txt","browser_download_url":"https://e.test/n"},
                {"name":"RC.apk","browser_download_url":"https://e.test/rc.apk","size":5,"digest":"sha256:ab"}]},
              {"tag_name":"v0.6.9","body":null,"assets":[
                {"name":"RC.apk","browser_download_url":"http://e.test/rc.apk"}]}
            ]""",
        )
        assertEquals(listOf("0.7.0", "0.6.9"), releases.map { it.version.toString() })
        assertEquals("https://e.test/rc.apk", releases[0].apkUrl)
        assertEquals("ab", releases[0].sha256)
        assertEquals("2027-01-03", releases[0].notes.date)
        // A plain-HTTP package is never offered, and a missing body is no notes at all.
        assertNull(releases[1].apkUrl)
        assertTrue(releases[1].notes.sections.isEmpty())
    }

    @Test fun onlyANewerStableReleaseWithAnApkIsAnUpdate() {
        val releases = listOf(
            release("0.6.3"), release("0.7.0"), release("0.8.0", apk = null), release("0.9.0-beta1", pre = true),
        )
        assertEquals(v("0.7.0"), newestUpdate(releases, v("0.6.3"))?.version)
        assertNull(newestUpdate(releases, v("0.7.0")))
    }

    @Test fun bundledNotesWinOverPublishedOnes() {
        val bundled = ReleaseNotes(v("0.7.0"), "2027-01-02", listOf(NoteSection("New", listOf("Bundled"))))
        val merged = mergeHistory(listOf(bundled), listOf(release("0.7.0"), release("0.8.0")))
        assertEquals(listOf(v("0.8.0"), v("0.7.0")), merged.map { it.version })
        assertEquals(bundled, merged[1])
    }
}

class UpdateControllerTest {
    private class Store : UpdatePackageStore {
        var ready: File? = null
        var gate: CompletableDeferred<File>? = null
        var failure: Exception? = null
        var deleted = mutableListOf<AppVersion>()
        override suspend fun downloaded(release: AppRelease) = ready
        override suspend fun download(release: AppRelease, onBytes: (Long) -> Unit): File {
            failure?.let { throw it }
            onBytes(release.sizeBytes)
            return gate?.await() ?: File("app.apk")
        }
        override suspend fun delete(release: AppRelease) {
            deleted += release.version
            ready = null
        }
        override suspend fun prune(installed: AppVersion) = Unit
    }

    private class Installer : PackageInstallGateway {
        var allowed = true
        var problem: String? = null
        var prompts = 0
        val installed = mutableListOf<File>()
        override fun canInstall() = allowed
        override suspend fun problemWith(apk: File) = problem
        override suspend fun install(apk: File) { installed += apk }
        override fun showPendingPrompt(): Boolean {
            prompts++
            return false
        }
    }

    private class Preferences : UpdatePreferences {
        override var autoCheck = true
        override var dismissed: String? = null
        override var pendingInstall: String? = null
    }

    private val store = Store()
    private val installer = Installer()
    private val preferences = Preferences()
    private var releases = listOf(release("0.7.0"))
    private var feedError: Exception? = null
    private var checks = 0
    private var now = 0L

    private fun TestScope.controller(): UpdateController = UpdateController(
        installed = v("0.6.3"),
        loadBundledNotes = { emptyList() },
        feed = { checks++; feedError?.let { throw it }; releases },
        store = store,
        installer = installer,
        preferences = preferences,
        scope = this,
        nowMs = { now },
    )

    @Test fun openingTheAppFindsAndAnnouncesANewVersion() = runTest {
        val updates = controller()
        updates.onForeground()
        advanceUntilIdle()
        assertEquals(UpdatePhase.AVAILABLE, updates.state.value.phase)
        assertTrue(updates.state.value.shouldAnnounce)
        updates.dismiss()
        assertFalse(updates.state.value.shouldAnnounce)
        assertEquals("0.7.0", preferences.dismissed)
        // Put off, not forgotten: it is still there to install.
        assertNotNull(updates.state.value.release)
    }

    @Test fun rechecksOnlyAfterAWhile() = runTest {
        val updates = controller()
        updates.checkIfStale()
        advanceUntilIdle()
        now = 60_000
        updates.checkIfStale()
        advanceUntilIdle()
        assertEquals(1, checks)
        now = 16 * 60_000
        updates.checkIfStale()
        advanceUntilIdle()
        assertEquals(2, checks)
    }

    @Test fun automaticCheckingCanBeTurnedOff() = runTest {
        preferences.autoCheck = false
        val updates = controller()
        updates.onForeground()
        advanceUntilIdle()
        assertEquals(0, checks)
        updates.check()
        advanceUntilIdle()
        assertEquals(1, checks)
    }

    @Test fun downloadGoesStraightOnToInstall() = runTest {
        val updates = controller()
        updates.check()
        advanceUntilIdle()
        updates.downloadAndInstall()
        advanceUntilIdle()
        assertEquals(listOf(File("app.apk")), installer.installed)
        assertEquals(UpdatePhase.INSTALLING, updates.state.value.phase)
        // A later check must not pull the screen out of the installation.
        updates.check()
        advanceUntilIdle()
        assertEquals(UpdatePhase.INSTALLING, updates.state.value.phase)
        updates.onInstallFailed(null)
        assertEquals(UpdatePhase.READY_TO_INSTALL, updates.state.value.phase)
    }

    @Test fun waitsForPermissionThenInstallsOnReturn() = runTest {
        installer.allowed = false
        val updates = controller()
        updates.check()
        advanceUntilIdle()
        updates.downloadAndInstall()
        advanceUntilIdle()
        assertEquals(UpdatePhase.NEEDS_PERMISSION, updates.state.value.phase)
        installer.allowed = true
        store.ready = File("app.apk")
        updates.onForeground()
        advanceUntilIdle()
        assertEquals(1, installer.installed.size)
    }

    @Test fun permissionGrantedWhileTheAppWasClosedStillInstalls() = runTest {
        preferences.autoCheck = false
        preferences.pendingInstall = "0.7.0"
        store.ready = File("app.apk")
        val updates = controller()
        updates.onForeground()
        advanceUntilIdle()
        assertEquals(listOf(File("app.apk")), installer.installed)
        assertNull(preferences.pendingInstall)
    }

    @Test fun aRestartStillWaitingForPermissionSaysSo() = runTest {
        installer.allowed = false
        preferences.pendingInstall = "0.7.0"
        store.ready = File("app.apk")
        val updates = controller()
        updates.onForeground()
        advanceUntilIdle()
        assertEquals(UpdatePhase.NEEDS_PERMISSION, updates.state.value.phase)
        assertTrue(installer.installed.isEmpty())
    }

    @Test fun tappingInstallAgainNeverStartsASecondSession() = runTest {
        store.ready = File("app.apk")
        val updates = controller()
        updates.check()
        advanceUntilIdle()
        updates.install()
        updates.install()
        advanceUntilIdle()
        updates.install()
        advanceUntilIdle()
        assertEquals(1, installer.installed.size)
        assertEquals(1, installer.prompts)
    }

    @Test fun aPackageThatFailsItsChecksIsNotInstalled() = runTest {
        installer.problem = "Signed with a different key"
        val updates = controller()
        updates.check()
        advanceUntilIdle()
        updates.downloadAndInstall()
        advanceUntilIdle()
        assertTrue(installer.installed.isEmpty())
        assertEquals("Signed with a different key", updates.state.value.error)
        assertEquals(UpdatePhase.AVAILABLE, updates.state.value.phase)
    }

    @Test fun cancellingADownloadGoesBackToAvailable() = runTest {
        store.gate = CompletableDeferred()
        val updates = controller()
        updates.check()
        advanceUntilIdle()
        updates.downloadAndInstall()
        runCurrent()
        assertEquals(UpdatePhase.DOWNLOADING, updates.state.value.phase)
        updates.cancelDownload()
        advanceUntilIdle()
        assertEquals(UpdatePhase.AVAILABLE, updates.state.value.phase)
        assertTrue(installer.installed.isEmpty())
    }

    @Test fun conflictingInstallDiscardsBadPackageAndReturnsToAvailable() = runTest {
        store.ready = File("app.apk")
        val updates = controller()
        updates.check()
        advanceUntilIdle()
        updates.install()
        advanceUntilIdle()
        updates.onInstallFailed("Signed with a different key", discardPackage = true)
        advanceUntilIdle()
        assertEquals(UpdatePhase.AVAILABLE, updates.state.value.phase)
        assertEquals(listOf(v("0.7.0")), store.deleted)
        assertNull(store.ready)
    }

    @Test fun failuresAreShownAndCanBeRetried() = runTest {
        feedError = IOException("GitHub is limiting requests right now.")
        val updates = controller()
        updates.check()
        advanceUntilIdle()
        assertEquals(UpdatePhase.IDLE, updates.state.value.phase)
        assertEquals("GitHub is limiting requests right now.", updates.state.value.error)
        feedError = null
        store.failure = IOException("The connection dropped.")
        updates.check()
        advanceUntilIdle()
        updates.downloadAndInstall()
        advanceUntilIdle()
        assertEquals(UpdatePhase.AVAILABLE, updates.state.value.phase)
        assertEquals("The connection dropped.", updates.state.value.error)
    }
}

class UpdatePackageStoreTest {
    @get:Rule val folder = TemporaryFolder()

    private val content = "0123456789".toByteArray()
    private fun sha(bytes: ByteArray) =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    /** Serves [responses] one connection at a time and records the request headers. */
    private fun serve(
        responses: List<Pair<String, ByteArray>>,
        block: suspend (base: String, requests: List<List<String>>) -> Unit,
    ) = runBlocking {
        ServerSocket(0, 4, InetAddress.getByName("127.0.0.1")).use { server ->
            server.soTimeout = 5000
            val requests = mutableListOf<List<String>>()
            val job = launch(Dispatchers.IO) {
                responses.forEach { (head, body) ->
                    server.accept().use { socket ->
                        val reader = socket.getInputStream().bufferedReader()
                        requests += generateSequence { reader.readLine() }.takeWhile { it.isNotEmpty() }.toList()
                        socket.getOutputStream().apply {
                            write("$head\r\nConnection: close\r\n\r\n".toByteArray())
                            write(body)
                            flush()
                        }
                    }
                }
            }
            block("http://127.0.0.1:${server.localPort}/app.apk", requests)
            job.join()
        }
    }

    private fun published(url: String, sha256: String = sha(content)) =
        release("0.7.0", apk = url).copy(sizeBytes = content.size.toLong(), sha256 = sha256)

    @Test fun downloadFollowsARedirectAndVerifies() = serve(
        listOf(
            "HTTP/1.1 302 Found\r\nLocation: /real\r\nContent-Length: 0" to ByteArray(0),
            "HTTP/1.1 200 OK\r\nContent-Length: 10" to content,
        ),
    ) { url, _ ->
        val store = HttpUpdatePackageStore(folder.root)
        var seen = 0L
        val apk = store.download(published(url)) { seen = it }
        assertArrayEquals(content, apk.readBytes())
        assertEquals(10L, seen)
        assertEquals(apk, store.downloaded(published(url)))
    }

    @Test fun aPartialDownloadContinuesWhereItStopped() = serve(
        listOf("HTTP/1.1 206 Partial Content\r\nContent-Range: bytes 4-9/10\r\nContent-Length: 6" to content.copyOfRange(4, 10)),
    ) { url, requests ->
        File(folder.root, "rc-player-0.7.0.apk.part").writeBytes(content.copyOfRange(0, 4))
        val apk = HttpUpdatePackageStore(folder.root).download(published(url)) {}
        assertArrayEquals(content, apk.readBytes())
        assertTrue(requests.single().contains("Range: bytes=4-"))
    }

    @Test fun stalePartialDownloadRecoversFromHttp416AndMismatchedContentRange() = serve(
        listOf(
            "HTTP/1.1 416 Range Not Satisfiable\r\nContent-Length: 0" to ByteArray(0),
            "HTTP/1.1 200 OK\r\nContent-Length: 10" to content,
        ),
    ) { url, requests ->
        File(folder.root, "rc-player-0.7.0.apk.part").writeBytes(content.copyOfRange(0, 4))
        val apk = HttpUpdatePackageStore(folder.root).download(published(url)) {}
        assertArrayEquals(content, apk.readBytes())
        assertEquals(2, requests.size)
        assertTrue(requests[0].contains("Range: bytes=4-"))
        assertFalse(requests[1].any { it.startsWith("Range:") })
    }

    @Test fun mismatched206ContentRangeRestartsCleanlyFromZero() = serve(
        listOf(
            "HTTP/1.1 206 Partial Content\r\nContent-Range: bytes 0-9/10\r\nContent-Length: 10" to content,
            "HTTP/1.1 200 OK\r\nContent-Length: 10" to content,
        ),
    ) { url, requests ->
        File(folder.root, "rc-player-0.7.0.apk.part").writeBytes(content.copyOfRange(0, 4))
        val apk = HttpUpdatePackageStore(folder.root).download(published(url)) {}
        assertArrayEquals(content, apk.readBytes())
        assertEquals(2, requests.size)
    }

    @Test fun nonLoopbackHttpHostStartingWith127IsRejected() = runBlocking {
        try {
            HttpUpdatePackageStore(folder.root).download(published("http://127.example.com/app.apk")) {}
            fail("expected non-loopback HTTP host to be rejected")
        } catch (expected: IOException) {
            assertTrue(expected.message.orEmpty().contains("HTTPS"))
        }
    }

    @Test fun aWrongFileIsDeleted() = serve(
        listOf("HTTP/1.1 200 OK\r\nContent-Length: 10" to content),
    ) { url, _ ->
        try {
            HttpUpdatePackageStore(folder.root).download(published(url, sha256 = sha("other".toByteArray()))) {}
            fail("expected the checksum to be rejected")
        } catch (expected: IOException) {
            assertTrue(folder.root.listFiles().orEmpty().isEmpty())
        }
    }

    @Test fun pruneRemovesOnlyPackagesThatAreNotNewer() = runBlocking {
        listOf("rc-player-0.6.3.apk", "rc-player-0.7.0.apk", "rc-player-0.8.0.apk.part", "junk")
            .forEach { File(folder.root, it).writeText("x") }
        HttpUpdatePackageStore(folder.root).prune(v("0.7.0"))
        assertEquals(listOf("rc-player-0.8.0.apk.part"), folder.root.list()!!.toList())
    }
}
