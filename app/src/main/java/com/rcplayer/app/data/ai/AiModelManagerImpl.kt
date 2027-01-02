package com.rcplayer.app.data.ai

import android.content.Context
import com.rcplayer.app.core.contracts.AiModelManager
import com.rcplayer.app.core.model.AiModelCatalog
import com.rcplayer.app.core.model.AiModelInstallState.*
import com.rcplayer.app.core.model.AiModelArtifact
import com.rcplayer.app.core.model.AiModelRuntime
import com.rcplayer.app.core.model.AiModelSpec
import com.rcplayer.app.core.model.AiModelStatus
import com.rcplayer.app.core.model.artifacts
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

interface ModelHttpFetcher {
    suspend fun download(url: String, destination: File, expectedBytes: Long, onProgress: (Float) -> Unit)
}

class HttpUrlConnectionModelFetcher : ModelHttpFetcher {
    override suspend fun download(
        url: String, destination: File, expectedBytes: Long, onProgress: (Float) -> Unit,
    ) = withContext(Dispatchers.IO) {
        var target = URL(url)
        val requireHttps = target.protocol.equals("https", ignoreCase = true)
        repeat(11) {
            ensureActive()
            val connection = target.openConnection() as? HttpURLConnection
                ?: throw IOException("Expected an HTTP or HTTPS model URL")
            val cancelHook = currentCoroutineContext().job.invokeOnCompletion { cause ->
                if (cause != null) {
                    CoroutineScope(Dispatchers.IO).launch { runCatching { connection.disconnect() } }
                }
            }
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 12_000
                connection.readTimeout = 20_000
                connection.setRequestProperty("User-Agent", "RCPlayer-Android/0.1")
                when (val code = connection.responseCode) {
                    301, 302, 303, 307, 308 -> {
                        val location = connection.getHeaderField("Location")
                            ?: throw IOException("HTTP $code redirect missing Location")
                        val next = URL(target, location)
                        if (requireHttps && !next.protocol.equals("https", ignoreCase = true)) {
                            throw IOException("Refusing non-HTTPS redirect")
                        }
                        target = next
                    }
                    200 -> {
                        val total = if (expectedBytes > 0) expectedBytes else connection.contentLengthLong
                        stream(connection, destination, total, onProgress)
                        return@withContext
                    }
                    else -> throw IOException("Model download failed (HTTP $code)")
                }
            } finally {
                cancelHook.dispose()
                connection.disconnect()
            }
        }
        throw IOException("Too many model download redirects")
    }

    private suspend fun stream(
        connection: HttpURLConnection,
        destination: File,
        total: Long,
        onProgress: (Float) -> Unit,
    ) {
        val context = currentCoroutineContext()
        connection.inputStream.use { input ->
            context.ensureActive()
            destination.outputStream().use { output ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                var written = 0L
                var lastProgressAtMs = 0L
                fun reportProgress(progress: Float, force: Boolean = false) {
                    val nowMs = System.nanoTime() / 1_000_000L
                    if (force || nowMs - lastProgressAtMs >= PROGRESS_INTERVAL_MS) {
                        onProgress(progress.coerceIn(0f, 1f))
                        lastProgressAtMs = nowMs
                    }
                }
                reportProgress(0f, force = true)
                while (true) {
                    context.ensureActive()
                    val count = input.read(buffer)
                    context.ensureActive()
                    if (count < 0) break
                    output.write(buffer, 0, count)
                    written += count
                    if (total > 0 && written > total) {
                        throw IOException("Model download exceeded the expected size ($total bytes)")
                    }
                    if (total > 0) reportProgress(written.toFloat() / total)
                }
            }
        }
        onProgress(1f)
    }

    private companion object {
        const val PROGRESS_INTERVAL_MS = 100L
    }
}

class AiModelManagerImpl(
    private val modelsDir: File,
    private val scope: CoroutineScope,
    private val catalog: List<AiModelSpec> = AiModelCatalog.models,
    private val fetcher: ModelHttpFetcher = HttpUrlConnectionModelFetcher(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : AiModelManager {
    constructor(context: Context, scope: CoroutineScope) : this(File(context.filesDir, "ai_models"), scope)

    private val statuses = MutableStateFlow<List<AiModelStatus>>(emptyList())
    override val modelsFlow = statuses.asStateFlow()
    private val jobs = mutableMapOf<String, Job>()
    // A cancelled writer must release the shared temporary path before a retry opens it.
    private val writers = catalog.associate { it.id to Mutex() }

    // Bumped by every status change, so a scan can tell that its result for a model is stale.
    private val revisions = mutableMapOf<String, Int>()

    init {
        // Hashing every installed model takes too long for the main thread at app start. Show what
        // is on disk by size now; the scan removes anything that fails its hash, and every read of
        // a model verifies it again before use.
        statuses.value = catalog.map { spec ->
            val present = spec.artifacts.all { artifact ->
                val file = artifact.file()
                file.isFile && file.length() > 0L && (artifact.sizeBytes <= 0 || file.length() == artifact.sizeBytes)
            }
            if (present) spec.installed() else AiModelStatus(spec)
        }
        scope.launch(ioDispatcher) { refreshInstalled() }
    }

    private fun AiModelArtifact.file() = File(modelsDir, fileName)
    private fun AiModelArtifact.partial() = File(modelsDir, "$fileName.tmp")
    private fun AiModelSpec.files() = artifacts.map { it.file() }
    private fun AiModelSpec.installed() = AiModelStatus(this, INSTALLED, 1f, files().first().absolutePath)

    private fun AiModelArtifact.matchesFile(source: File): Boolean {
        if (!source.isFile || source.length() == 0L) return false
        if (sizeBytes > 0 && source.length() != sizeBytes) return false
        val digest = MessageDigest.getInstance("SHA-256")
        var total = 0L
        try {
            source.inputStream().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                    total += count
                }
            }
        } catch (_: IOException) {
            return false
        }
        if (total == 0L || (sizeBytes > 0 && total != sizeBytes)) return false
        val hash = digest.digest().joinToString("") { "%02x".format(it) }
        return hash == sha256
    }

    private fun AiModelArtifact.verifiedBytes(source: File): ByteArray? {
        if (!source.isFile || source.length() == 0L) return null
        if (sizeBytes > 0 && source.length() != sizeBytes) return null
        val bytes = try {
            source.readBytes()
        } catch (_: IOException) {
            return null
        }
        if (sizeBytes > 0 && bytes.size.toLong() != sizeBytes) return null
        val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        return bytes.takeIf { it.isNotEmpty() && hash == sha256 }
    }

    override fun refreshInstalled() {
        val before = synchronized(this) { revisions.toMap() }
        // Hashed outside the lock: download, cancel and delete are called from the main thread.
        val verified = catalog.filter { spec ->
            spec.artifacts.all { it.matchesFile(it.file()) }
        }.mapTo(mutableSetOf()) { it.id }
        synchronized(this) {
            val current = statuses.value.associateBy { it.spec.id }
            modelsDir.listFiles()?.filter { it.name.endsWith(".tmp") }?.forEach { temp ->
                val inUse = catalog.any { spec -> spec.id in jobs && spec.artifacts.any { it.partial() == temp } }
                if (!inUse) temp.delete()
            }
            statuses.value = catalog.map { spec ->
                val known = current[spec.id]
                when {
                    known != null && (spec.id in jobs || revisions[spec.id] != before[spec.id]) -> known
                    spec.id in verified -> spec.installed()
                    else -> {
                        spec.files().forEach(File::delete)
                        AiModelStatus(spec)
                    }
                }
            }
        }
    }

    private fun publish(status: AiModelStatus) {
        revisions[status.spec.id] = (revisions[status.spec.id] ?: 0) + 1
        statuses.value = statuses.value.map { if (it.spec == status.spec) status else it }
    }

    @Synchronized
    override fun downloadModel(modelId: String) {
        val status = statuses.value.find { it.spec.id == modelId } ?: return
        if (status.isInstalled || modelId in jobs) return
        val spec = status.spec
        val job = scope.launch(ioDispatcher, start = CoroutineStart.LAZY) {
            writers.getValue(modelId).withLock {
                download(spec, coroutineContext.job)
            }
        }
        jobs[modelId] = job
        publish(AiModelStatus(spec, DOWNLOADING))
        job.invokeOnCompletion {
            synchronized(this) {
                if (jobs[modelId] === job) {
                    jobs.remove(modelId)
                    publish(AiModelStatus(spec))
                }
            }
        }
        job.start()
    }

    private suspend fun download(spec: AiModelSpec, job: Job) {
        val total = spec.artifacts.sumOf { it.sizeBytes }.coerceAtLeast(1L)
        var completed = 0L
        try {
            modelsDir.mkdirs()
            spec.artifacts.forEach { artifact ->
                val temp = artifact.partial()
                try {
                    fetcher.download(artifact.downloadUrl, temp, artifact.sizeBytes) { progress ->
                        synchronized(this) {
                            job.ensureActive()
                            val overall = (completed + (artifact.sizeBytes * progress)).toFloat() / total
                            publish(AiModelStatus(spec, DOWNLOADING, overall.coerceIn(0f, 1f)))
                        }
                    }
                    job.ensureActive()
                    if (!artifact.matchesFile(temp)) {
                        throw IOException("SHA-256 verification failed for ${artifact.fileName}")
                    }
                    synchronized(this) {
                        job.ensureActive()
                        Files.move(temp.toPath(), artifact.file().toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
                    }
                } finally {
                    temp.delete()
                }
                completed += artifact.sizeBytes
            }
            job.ensureActive()
            synchronized(this) {
                job.ensureActive()
                jobs.remove(spec.id)
                publish(spec.installed())
            }
        } catch (cancelled: CancellationException) {
            synchronized(this) {
                spec.artifacts.forEach {
                    it.partial().delete()
                    it.file().delete()
                }
            }
            throw cancelled
        } catch (error: Exception) {
            synchronized(this) {
                spec.artifacts.forEach {
                    it.partial().delete()
                    it.file().delete()
                }
                if (!job.isActive) {
                    throw CancellationException("Model download cancelled").also { it.initCause(error) }
                }
                jobs.remove(spec.id)
                publish(AiModelStatus(spec, FAILED, errorMessage = error.message ?: "Download failed"))
            }
        }
    }

    @Synchronized
    override fun cancelDownload(modelId: String) {
        val spec = catalog.find { it.id == modelId } ?: return
        val job = jobs.remove(modelId) ?: return
        job.cancel()
        spec.artifacts.forEach { it.partial().delete() }
        publish(AiModelStatus(spec))
    }

    @Synchronized
    override fun deleteModel(modelId: String) {
        val spec = catalog.find { it.id == modelId } ?: return
        jobs.remove(modelId)?.cancel()
        spec.artifacts.forEach { artifact ->
            artifact.partial().delete()
            artifact.file().delete()
        }
        publish(AiModelStatus(spec))
    }

    override fun getInstalledFile(modelId: String): File? =
        getInstalledModelFiles(modelId)?.firstOrNull()

    override fun getInstalledModelFiles(modelId: String): List<File>? {
        val spec = statuses.value.find { it.spec.id == modelId && it.isInstalled }?.spec ?: return null
        val files = spec.files()
        return files.takeIf { candidates ->
            spec.artifacts.zip(candidates).all { (artifact, file) -> artifact.matchesFile(file) }
        }
    }

    override fun readInstalledShader(modelId: String): String? {
        val status = statuses.value.find { it.spec.id == modelId && it.isInstalled } ?: return null
        val spec = status.spec.takeIf { it.runtime == AiModelRuntime.GLSL_SHADER } ?: return null
        val artifact = spec.artifacts.firstOrNull() ?: return null
        return artifact.verifiedBytes(artifact.file())?.toString(Charsets.UTF_8)
    }
}
