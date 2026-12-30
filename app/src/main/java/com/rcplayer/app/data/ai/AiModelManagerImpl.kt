package com.rcplayer.app.data.ai

import android.content.Context
import com.rcplayer.app.core.contracts.AiModelManager
import com.rcplayer.app.core.model.AiModelCatalog
import com.rcplayer.app.core.model.AiModelInstallState.*
import com.rcplayer.app.core.model.AiModelSpec
import com.rcplayer.app.core.model.AiModelStatus
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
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
            val cancelHook = currentCoroutineContext().job.invokeOnCompletion {
                runCatching { connection.disconnect() }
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
                onProgress(0f)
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
                    if (total > 0) onProgress((written.toFloat() / total).coerceAtMost(1f))
                }
            }
        }
        onProgress(1f)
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

    init {
        refreshInstalled()
    }

    private fun AiModelSpec.file() = File(modelsDir, fileName)
    private fun AiModelSpec.partial() = File(modelsDir, "$fileName.tmp")
    private fun AiModelSpec.installed() = AiModelStatus(this, INSTALLED, 1f, file().absolutePath)

    private fun AiModelSpec.verifiedBytes(source: File): ByteArray? {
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

    @Synchronized
    override fun refreshInstalled() {
        val active = statuses.value.filter { it.spec.id in jobs }
        modelsDir.listFiles()?.filter { it.name.endsWith(".tmp") }?.forEach { temp ->
            if (active.none { it.spec.partial() == temp }) temp.delete()
        }
        statuses.value = catalog.map { spec ->
            active.find { it.spec == spec } ?: if (spec.verifiedBytes(spec.file()) != null) {
                spec.installed()
            } else {
                spec.file().delete()
                AiModelStatus(spec)
            }
        }
    }

    private fun publish(status: AiModelStatus) {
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
        val temp = spec.partial()
        try {
            modelsDir.mkdirs()
            fetcher.download(spec.downloadUrl, temp, spec.sizeBytes) { progress ->
                synchronized(this) {
                    job.ensureActive()
                    publish(AiModelStatus(spec, DOWNLOADING, progress.coerceIn(0f, 1f)))
                }
            }
            job.ensureActive()
            if (spec.verifiedBytes(temp) == null) {
                throw IOException("SHA-256 verification failed for ${spec.fileName}")
            }
            synchronized(this) {
                job.ensureActive()
                Files.move(temp.toPath(), spec.file().toPath(), ATOMIC_MOVE)
                jobs.remove(spec.id)
                publish(spec.installed())
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            synchronized(this) {
                job.ensureActive()
                temp.delete()
                jobs.remove(spec.id)
                publish(AiModelStatus(spec, FAILED, errorMessage = error.message ?: "Download failed"))
            }
        } finally {
            temp.delete()
        }
    }

    @Synchronized
    override fun cancelDownload(modelId: String) {
        val spec = catalog.find { it.id == modelId } ?: return
        val job = jobs.remove(modelId) ?: return
        job.cancel()
        spec.partial().delete()
        publish(AiModelStatus(spec))
    }

    @Synchronized
    override fun deleteModel(modelId: String) {
        val spec = catalog.find { it.id == modelId } ?: return
        jobs.remove(modelId)?.cancel()
        spec.partial().delete()
        spec.file().delete()
        publish(AiModelStatus(spec))
    }

    override fun getInstalledFile(modelId: String): File? =
        statuses.value.find { it.spec.id == modelId && it.isInstalled }?.spec?.file()?.takeIf { it.isFile }

    override fun readInstalledShader(modelId: String): String? {
        val file = getInstalledFile(modelId) ?: return null
        return catalog.first { it.id == modelId }.verifiedBytes(file)?.toString(Charsets.UTF_8)
    }
}
