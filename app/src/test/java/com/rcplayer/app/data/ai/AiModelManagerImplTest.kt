package com.rcplayer.app.data.ai

import com.rcplayer.app.core.model.AiModelCatalog
import com.rcplayer.app.core.model.AiModelArtifact
import com.rcplayer.app.core.model.AiModelInstallState.*
import com.rcplayer.app.core.model.AiModelStatus
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.security.MessageDigest
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import org.junit.Assert.*
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AiModelManagerImplTest {
    @get:Rule val folder = TemporaryFolder()
    private val spec = AiModelCatalog.models.first().copy(
        sha256 = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
        sizeBytes = 3,
    )
    private val finalFile get() = File(folder.root, spec.fileName)
    private val partial get() = File(folder.root, spec.fileName + ".tmp")
    private val AiModelManagerImpl.status get() = modelsFlow.value.single()

    private fun TestScope.manager(
        transfer: suspend (File, (Float) -> Unit) -> Unit = { file, _ -> file.writeText("abc") },
    ) = AiModelManagerImpl(folder.root, this, listOf(spec), object : ModelHttpFetcher {
        override suspend fun download(
            url: String, destination: File, expectedBytes: Long, onProgress: (Float) -> Unit,
        ) {
            assertEquals(spec.downloadUrl, url)
            assertEquals(3L, expectedBytes)
            assertEquals(partial, destination)
            transfer(destination, onProgress)
        }
    }, StandardTestDispatcher(testScheduler))

    private fun sha256(bytes: ByteArray) =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    @Test fun emptyDirectoryShowsWholeCatalogUninstalled() = runTest {
        val models = AiModelManagerImpl(folder.root, this).modelsFlow.value
        assertEquals(AiModelCatalog.models.size, models.size)
        assertTrue(models.all { it.installState == NOT_INSTALLED })
    }

    @Test fun reportsProgressAndPersistsVerifiedShader() = runTest {
        var calls = 0
        val manager = manager { file, progress ->
            calls++
            file.writeText("a")
            progress(0.33f)
            delay(10)
            file.appendText("bc")
        }
        manager.downloadModel("unknown")
        manager.downloadModel(spec.id)
        runCurrent()
        manager.downloadModel(spec.id)
        manager.refreshInstalled()
        assertEquals(DOWNLOADING, manager.status.installState)
        assertEquals(0.33f, manager.status.downloadProgress)
        assertNull(manager.getInstalledFile(spec.id))
        advanceUntilIdle()
        assertEquals(AiModelStatus(spec, INSTALLED, 1f, finalFile.absolutePath), manager.status)
        assertEquals(finalFile, manager.getInstalledFile(spec.id))
        assertFalse(partial.exists())
        assertEquals("abc", manager.readInstalledShader(spec.id))
        manager.downloadModel(spec.id)
        advanceUntilIdle()
        assertEquals(1, calls)
        val reopened = manager()
        assertEquals(manager.status, reopened.status)
        assertEquals("abc", reopened.readInstalledShader(spec.id))
    }

    @Test fun downloadsAndVerifiesEveryNativeModelArtifact() = runTest {
        val param = "native-param".toByteArray()
        val weights = "native-weights".toByteArray()
        val nativeSpec = AiModelCatalog.models.single { it.id == "realesr_animevideov3_ncnn_x2" }.copy(
            downloadUrl = "https://models.test/test.param",
            sha256 = sha256(param),
            sizeBytes = param.size.toLong(),
            fileName = "test.param",
            additionalArtifacts = listOf(
                AiModelArtifact(
                    fileName = "test.bin",
                    downloadUrl = "https://models.test/test.bin",
                    sha256 = sha256(weights),
                    sizeBytes = weights.size.toLong(),
                ),
            ),
        )
        val bytesByUrl = mapOf(
            nativeSpec.downloadUrl to param,
            nativeSpec.additionalArtifacts.single().downloadUrl to weights,
        )
        val fetcher = object : ModelHttpFetcher {
            override suspend fun download(
                url: String, destination: File, expectedBytes: Long, onProgress: (Float) -> Unit,
            ) {
                val bytes = checkNotNull(bytesByUrl[url])
                assertEquals(bytes.size.toLong(), expectedBytes)
                destination.writeBytes(bytes)
                onProgress(1f)
            }
        }
        val manager = AiModelManagerImpl(
            folder.root,
            this,
            listOf(nativeSpec),
            fetcher,
            StandardTestDispatcher(testScheduler),
        )

        manager.downloadModel(nativeSpec.id)
        advanceUntilIdle()

        assertEquals(INSTALLED, manager.modelsFlow.value.single().installState)
        val files = checkNotNull(manager.getInstalledModelFiles(nativeSpec.id))
        assertEquals(listOf("test.param", "test.bin"), files.map { it.name })
        assertArrayEquals(param, files[0].readBytes())
        assertArrayEquals(weights, files[1].readBytes())
        assertNull(manager.readInstalledShader(nativeSpec.id))
    }

    @Test fun failedSecondNativeArtifactRemovesAlreadyMovedFirstFile() = runTest {
        val param = "native-param".toByteArray()
        val weights = "native-weights".toByteArray()
        val nativeSpec = AiModelCatalog.models.single { it.id == "realesr_animevideov3_ncnn_x2" }.copy(
            downloadUrl = "https://models.test/test.param",
            sha256 = sha256(param),
            sizeBytes = param.size.toLong(),
            fileName = "test.param",
            additionalArtifacts = listOf(
                AiModelArtifact("test.bin", "https://models.test/test.bin", sha256(weights), weights.size.toLong()),
            ),
        )
        val fetcher = object : ModelHttpFetcher {
            override suspend fun download(
                url: String, destination: File, expectedBytes: Long, onProgress: (Float) -> Unit,
            ) {
                destination.writeBytes(if (url == nativeSpec.downloadUrl) param else "wrong".toByteArray())
                onProgress(1f)
            }
        }
        val manager = AiModelManagerImpl(
            folder.root,
            this,
            listOf(nativeSpec),
            fetcher,
            StandardTestDispatcher(testScheduler),
        )

        manager.downloadModel(nativeSpec.id)
        advanceUntilIdle()

        assertEquals(FAILED, manager.modelsFlow.value.single().installState)
        assertNull(manager.getInstalledModelFiles(nativeSpec.id))
        assertFalse(File(folder.root, "test.param").exists())
        assertFalse(File(folder.root, "test.bin").exists())
        assertFalse(File(folder.root, "test.param.tmp").exists())
        assertFalse(File(folder.root, "test.bin.tmp").exists())
    }

    @Test fun rejectsWrongChecksumEvenWithCorrectSize() = runTest {
        val manager = manager { file, _ -> file.writeText("abd") }
        manager.downloadModel(spec.id)
        advanceUntilIdle()
        assertEquals(FAILED, manager.status.installState)
        assertTrue(manager.status.errorMessage.orEmpty().contains("SHA-256"))
        assertFalse(partial.exists())
        assertFalse(finalFile.exists())
    }

    @Test fun rejectsWrongSizeEvenWhenPrefixHashWouldMatch() = runTest {
        val manager = manager { file, _ -> file.writeText("abcd") }
        manager.downloadModel(spec.id)
        advanceUntilIdle()
        assertEquals(FAILED, manager.status.installState)
        assertFalse(partial.exists())
        assertFalse(finalFile.exists())

        finalFile.writeText("abc")
        assertNotNull(AiModelManagerImpl(folder.root, this, listOf(spec)).readInstalledShader(spec.id))
        finalFile.writeText("abcd")
        assertNull(AiModelManagerImpl(folder.root, this, listOf(spec)).readInstalledShader(spec.id))
    }

    @Test fun cancellationStopsTransferAndRemovesPartialFile() = runTest {
        var stopped = false
        val manager = manager { file, progress ->
            file.writeText("a")
            progress(0.33f)
            try {
                awaitCancellation()
            } finally {
                stopped = true
            }
        }
        manager.downloadModel(spec.id)
        runCurrent()
        assertTrue(partial.exists())
        manager.cancelDownload(spec.id)
        advanceUntilIdle()
        assertTrue(stopped)
        assertEquals(AiModelStatus(spec), manager.status)
        assertFalse(partial.exists())
        assertFalse(finalFile.exists())
    }

    @Test fun cancellationDuringSecondNativeArtifactRemovesFirstInstalledArtifact() = runTest {
        val param = "abc".toByteArray()
        val weights = "def".toByteArray()
        val nativeSpec = spec.copy(
            downloadUrl = "https://models.test/test.param",
            sha256 = sha256(param),
            fileName = "test.param",
            additionalArtifacts = listOf(
                AiModelArtifact("test.bin", "https://models.test/test.bin", sha256(weights), weights.size.toLong()),
            ),
        )
        var secondArtifactStarted = false
        val fetcher = object : ModelHttpFetcher {
            override suspend fun download(
                url: String,
                destination: File,
                expectedBytes: Long,
                onProgress: (Float) -> Unit,
            ) {
                if (url == nativeSpec.downloadUrl) {
                    destination.writeBytes(param)
                    onProgress(1f)
                } else {
                    secondArtifactStarted = true
                    destination.writeBytes(weights)
                    try {
                        awaitCancellation()
                    } finally {
                        throw IOException("Connection closed during cancellation")
                    }
                }
            }
        }
        val manager = AiModelManagerImpl(
            folder.root,
            this,
            listOf(nativeSpec),
            fetcher,
            StandardTestDispatcher(testScheduler),
        )
        val paramFile = File(folder.root, "test.param")
        val weightsFile = File(folder.root, "test.bin")

        manager.downloadModel(nativeSpec.id)
        runCurrent()
        assertTrue(secondArtifactStarted)
        assertTrue(paramFile.exists())

        manager.cancelDownload(nativeSpec.id)
        advanceUntilIdle()

        assertFalse(paramFile.exists())
        assertFalse(weightsFile.exists())
        assertFalse(File(folder.root, "test.param.tmp").exists())
        assertFalse(File(folder.root, "test.bin.tmp").exists())
        assertEquals(AiModelStatus(nativeSpec), manager.modelsFlow.value.single())
    }

    @Test fun deleteRemovesInstalledFileAndPath() = runTest {
        val manager = manager()
        manager.downloadModel(spec.id)
        advanceUntilIdle()
        assertTrue(finalFile.exists())
        manager.deleteModel(spec.id)
        assertFalse(finalFile.exists())
        assertEquals(AiModelStatus(spec), manager.status)
        assertNull(manager.readInstalledShader(spec.id))
    }

    @Test fun startupListsModelsAtOnceAndVerifiesThemLater() = runTest {
        finalFile.writeText("xyz") // right size, wrong content
        val manager = manager()
        // Nothing has been hashed yet: construction runs on the main thread.
        assertEquals(INSTALLED, manager.status.installState)
        assertNull(manager.readInstalledShader(spec.id))
        advanceUntilIdle()
        assertEquals(AiModelStatus(spec), manager.status)
        assertFalse(finalFile.exists())
    }

    @Test fun detectsTamperingAndCleansUpOnStartup() = runTest {
        finalFile.writeText("abc")
        val manager = manager()
        finalFile.writeText("xyz")
        assertNull(manager.readInstalledShader(spec.id))
        partial.writeText("a")
        val restarted = manager()
        advanceUntilIdle()
        assertEquals(AiModelStatus(spec), restarted.status)
        assertFalse(finalFile.exists())
        assertFalse(partial.exists())
    }

    @Test fun followsRelativeAndCrossHostRedirectsAndForwardsUserAgent() = runBlocking {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            server.soTimeout = 5000
            val codes = listOf(301, 302, 303, 307, 308, 200)
            launch(Dispatchers.IO) {
                codes.forEachIndexed { step, code ->
                    server.accept().use { socket ->
                        socket.soTimeout = 5000
                        val reader = socket.getInputStream().bufferedReader()
                        val headers = generateSequence { reader.readLine() }.takeWhile { it.isNotEmpty() }.toList()
                        assertTrue(headers.contains("User-Agent: RCPlayer-Android/0.1"))
                        assertEquals("GET /$step HTTP/1.1", headers.first())
                        val host = if (step == 0) "http://127.0.0.1:${server.localPort}" else ""
                        val response = if (code == 200) "Content-Length: 3\r\n\r\nabc"
                            else "Location: $host/${step + 1}\r\nContent-Length: 0\r\n\r\n"
                        socket.getOutputStream().write("HTTP/1.1 $code Test\r\nConnection: close\r\n$response".toByteArray())
                    }
                }
            }
            val progress = mutableListOf<Float>()
            HttpUrlConnectionModelFetcher().download(
                "http://localhost:${server.localPort}/0", partial, 3,
            ) { progress.add(it) }
            assertEquals("abc", partial.readText())
            assertEquals(1f, progress.last())
            assertTrue(progress.all { it in 0f..1f })
        }
    }
}
