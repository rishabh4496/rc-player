package com.rcplayer.app.data.smb

import com.hierynomus.mserref.NtStatus
import com.hierynomus.mssmb2.SMB2MessageCommandCode
import com.hierynomus.mssmb2.SMBApiException
import com.rcplayer.app.core.model.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

internal val config = SmbShareConfig("nas", "Home", "server", "movies")

internal class FakeAdapter : SmbClientAdapter {
    var entries = emptyList<SmbEntry>()
    var failure: Exception? = null
    var open: (String) -> SmbFileHandle = { error("Unexpected open") }
    override fun openFile(config: SmbShareConfig, relativePath: String) = open(relativePath)
    override suspend fun testConnection(config: SmbShareConfig) =
        failure?.let { Result.failure<Unit>(it) } ?: Result.success(Unit)
    override suspend fun listDirectory(config: SmbShareConfig, relativePath: String) =
        failure?.let { Result.failure<List<SmbEntry>>(it) } ?: Result.success(entries)
}

class SmbRepositoryImplTest {
    private val adapter = FakeAdapter()
    private val repository = SmbRepositoryImpl(adapter)

    @Test fun filtersOnlySupportedVideoFilesAndDirectories() = runBlocking {
        val videos = listOf("a.MP4", "B.mkv", "c.webm", "d.mov", "e.avi", "f.ts", "g.m2ts",
            "h.m4v", "i.3gp", "j.flv", "映画 1.wmv")
        adapter.entries = List(600) { SmbEntry("$it." + listOf("txt", "jpg", "nfo")[it % 3], "", false) } +
            videos.reversed().map { SmbEntry(it, it, false) } +
            listOf(".", "Zoo", "..", "art").map { SmbEntry(it, it, true) }
        assertEquals(listOf("art", "Zoo") + videos, repository.listDirectory(config).getOrThrow().map { it.name })
    }

    @Test fun roundTripsEncodedSegments() {
        val path = "New films/雪 #50%+.mkv"
        val uri = repository.buildSmbUri("nas", path)
        assertEquals("smb://nas/New%20films/%E9%9B%AA%20%2350%25%2B.mkv", uri)
        assertEquals("nas" to path, SmbRepositoryImpl.parseSmbUri(uri))
        assertNull(SmbRepositoryImpl.parseSmbUri("smb://nas/bad%ZZ"))
    }

    @Test fun identifiesSmbVideoHints() {
        val name = "Movie.DV.2160p.mkv"
        val item = repository.toVideoItem(config, SmbEntry(name, "Films/$name", false, 123))
        assertTrue(item.isHdrCandidate)
        assertEquals("2160p", item.resolutionLabel)
        assertEquals(MediaSourceType.SMB, item.sourceType)
        assertEquals("nas", item.smbShareId)
        assertEquals("Films", item.folderPath)
        assertEquals(123L, item.sizeBytes)
    }

    @Test fun mapsWrappedAndDirectFailures() = runBlocking {
        fun status(code: NtStatus) = SMBApiException(code.value, SMB2MessageCommandCode.SMB2_SESSION_SETUP, null)
        for ((failure, expected) in listOf(
            IllegalStateException(IOException("lost")) to SmbError.Disconnected("lost"),
            status(NtStatus.STATUS_LOGON_FAILURE) to SmbError.AuthFailed,
            status(NtStatus.STATUS_ACCESS_DENIED) to SmbError.AuthFailed,
            status(NtStatus.STATUS_BAD_NETWORK_NAME) to SmbError.ShareNotFound,
            status(NtStatus.STATUS_OBJECT_NAME_NOT_FOUND) to SmbError.ShareNotFound,
            IOException(SocketTimeoutException()) to SmbError.HostUnreachable,
            ConnectException() to SmbError.HostUnreachable,
            UnknownHostException() to SmbError.HostUnreachable,
        )) {
            adapter.failure = failure
            assertEquals(expected, (repository.testConnection(config).exceptionOrNull() as SmbOperationException).error)
            assertEquals(expected, (repository.listDirectory(config).exceptionOrNull() as SmbOperationException).error)
        }
    }
}
