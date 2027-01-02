package com.rcplayer.app.player.ai

import android.content.Context
import android.opengl.GLES30.*
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import androidx.media3.effect.PassthroughShaderProgram
import com.rcplayer.app.core.model.AiModelSpec
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

internal class NcnnSlowResultTracker(private val lateResultLimit: Int = 1) {
    init {
        require(lateResultLimit > 0)
    }

    private var consecutiveLateResults = 0

    fun onResult(isCurrentGeneration: Boolean, wasLate: Boolean): Boolean {
        if (!isCurrentGeneration) return false
        consecutiveLateResults = if (wasLate) consecutiveLateResults + 1 else 0
        return consecutiveLateResults >= lateResultLimit
    }

    fun reset() {
        consecutiveLateResults = 0
    }
}

internal fun shouldUseRetainedEnhancedFrame(
    hasEnhancedFrame: Boolean,
    enhancedFrameAgeUs: Long,
    framePeriodUs: Long,
): Boolean = hasEnhancedFrame && framePeriodUs > 0L && enhancedFrameAgeUs in 0..(framePeriodUs * 3L)

/**
 * The first inference on a fresh engine also builds Vulkan pipelines and buffers, so it is far slower
 * than the ones after it. Judging it by the live budget would switch off models that run fine.
 */
internal const val NCNN_WARM_UP_BUDGET_US = 1_200_000L

internal fun shouldAbortStaleNcnnInference(
    inferenceAgeUs: Long,
    framePeriodUs: Long,
    warmingUp: Boolean = false,
): Boolean = framePeriodUs > 0L &&
    inferenceAgeUs > if (warmingUp) NCNN_WARM_UP_BUDGET_US else framePeriodUs * 3L

/** Keep model load, inference, and teardown on one process-wide thread for NCNN's OpenMP runtime. */
internal object NcnnRuntimeWorker {
    private val executor = Executors.newSingleThreadExecutor { task ->
        Thread(task, "rcplayer-ncnn-runtime").apply { isDaemon = true }
    }

    fun execute(task: () -> Unit) = executor.execute(task)
}

@UnstableApi
internal class NcnnSuperResolutionGlEffect(
    private val modelSpec: AiModelSpec,
    private val paramPath: String,
    private val weightsPath: String,
    private val strengthProvider: () -> Float,
    private val splitProvider: () -> Float,
    private val onRuntimeError: (String) -> Unit,
    private val onInferenceTooSlow: (() -> Unit)?,
    private val onFirstFrameDrawn: (() -> Unit)?,
    private val externalComparisonManaged: Boolean = false,
    private val bypassProvider: () -> Boolean = { false },
    private val totalRamMbProvider: () -> Long = { 8192L },
) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        if (useHdr) {
            // HDR frames stay untouched without triggering a runtime error or playback reload.
            return PassthroughShaderProgram()
        }
        return NcnnSuperResolutionProgram(
            modelSpec = modelSpec,
            paramPath = paramPath,
            weightsPath = weightsPath,
            strengthProvider = strengthProvider,
            splitProvider = splitProvider,
            onRuntimeError = onRuntimeError,
            onInferenceTooSlow = onInferenceTooSlow,
            onFirstFrameDrawn = onFirstFrameDrawn,
            externalComparisonManaged = externalComparisonManaged,
            bypassProvider = bypassProvider,
            totalRamMbProvider = totalRamMbProvider,
        )
    }
}

@UnstableApi
private class NcnnSuperResolutionProgram(
    private val modelSpec: AiModelSpec,
    private val paramPath: String,
    private val weightsPath: String,
    private val strengthProvider: () -> Float,
    private val splitProvider: () -> Float,
    private val onRuntimeError: (String) -> Unit,
    private val onInferenceTooSlow: (() -> Unit)?,
    private val onFirstFrameDrawn: (() -> Unit)?,
    private val externalComparisonManaged: Boolean,
    private val bypassProvider: () -> Boolean,
    private val totalRamMbProvider: () -> Long,
) : BaseGlShaderProgram(false, 1) {
    private data class InferenceResult(
        val frameTimeUs: Long,
        val width: Int,
        val height: Int,
        val pixels: ByteBuffer,
        val effectGeneration: Long,
        val isWarmUp: Boolean,
    )

    private val nativeHandle = AtomicLong(0L)
    private val effectGeneration = AtomicLong(0L)
    private val nativeReady = AtomicBoolean(false)
    private val workerBusy = AtomicBoolean(false)
    private val activeInferenceFrameTimeUs = AtomicLong(Long.MIN_VALUE)
    private val cancelRequestedFrameTimeUs = AtomicLong(Long.MIN_VALUE)
    private val nativeInitializationStarted = AtomicBoolean(false)
    private val inferenceDisabled = AtomicBoolean(false)
    private val released = AtomicBoolean(false)
    private val runtimeFailed = AtomicBoolean(false)
    private val warmedUp = AtomicBoolean(false)
    private val completedResult = AtomicReference<InferenceResult?>(null)
    private val reusableOutput = AtomicReference<ByteBuffer?>(null)
    private val vao = IntArray(1)
    private val vbo = IntArray(1)
    private val readFbo = IntArray(1)
    private val downscaleFbo = IntArray(1)
    private val downscaleTexture = IntArray(1)
    private val enhancedTexture = IntArray(1)
    private val viewportState = IntArray(4)
    private val integerState = IntArray(1)
    private var program = 0
    private var downscaleProgram = 0
    private var downscaleSamplerLocation = -1
    private var originalSamplerLocation = -1
    private var enhancedSamplerLocation = -1
    private var strengthLocation = -1
    private var splitLocation = -1
    private var outputWidthLocation = -1
    private var hasEnhancedLocation = -1
    private var input = Size(0, 0)
    private var workInput = Size(0, 0)
    private var workOutput = Size(0, 0)
    private var output = Size(0, 0)
    private var inputPixels = ByteBuffer.allocateDirect(0)
    private var hasEnhancedFrame = false
    private var enhancedFrameTimeUs = Long.MIN_VALUE
    private var firstFrameNotified = false
    private val slowResultTracker = NcnnSlowResultTracker()
    private var lastPresentationTimeUs = Long.MIN_VALUE
    private var recentFramePeriodUs = DEFAULT_FRAME_PERIOD_US

    private fun startNativeInitialization() {
        if (released.get() || !nativeInitializationStarted.compareAndSet(false, true)) return
        NcnnRuntimeWorker.execute {
            var handle = 0L
            try {
                handle = NcnnNative.create(
                    paramPath = paramPath,
                    weightsPath = weightsPath,
                    scaleFactor = modelSpec.scaleFactor,
                    inputBlob = modelSpec.ncnnInputBlob,
                    outputBlob = modelSpec.ncnnOutputBlob,
                    tilePadding = modelSpec.ncnnTilePadding,
                    outputCrop = modelSpec.ncnnOutputCrop,
                    tileSize = modelSpec.ncnnTileSize,
                    preferVulkan = true,
                )
                check(handle != 0L) { "NCNN could not load ${modelSpec.shortName}" }
                if (released.get()) {
                    NcnnNative.destroy(handle)
                } else {
                    nativeHandle.set(handle)
                    nativeReady.set(true)
                }
            } catch (error: Throwable) {
                if (handle != 0L) runCatching { NcnnNative.destroy(handle) }
                reportRuntimeError(error.message ?: "Could not initialize ${modelSpec.shortName}")
            }
        }
    }

    private inline fun <T> checked(block: () -> T): T = try {
        block()
    } catch (error: Exception) {
        reportRuntimeError(error.message ?: "NCNN frame rendering failed")
        throw VideoFrameProcessingException.from(error)
    }

    private fun reportRuntimeError(message: String) {
        if (runtimeFailed.compareAndSet(false, true)) {
            nativeReady.set(false)
            onRuntimeError(message)
        }
    }

    private fun startNativeInitializationWhenVisible(bypassing: Boolean) {
        if (!bypassing && !nativeReady.get() && !runtimeFailed.get()) startNativeInitialization()
    }

    override fun configure(inputWidth: Int, inputHeight: Int): Size = checked {
        require(inputWidth >= 16 && inputHeight >= 16) { "Invalid video frame size ${inputWidth}x$inputHeight" }
        val gpuRenderer = glGetString(GL_RENDERER)
        val profile = AiHardwareOptimizer.classify(
            gpuRenderer = gpuRenderer,
            totalRamMb = totalRamMbProvider(),
        )
        val (scaledInW, scaledInH) = AiHardwareOptimizer.computeNcnnWorkingInputSize(
            inputWidth = inputWidth,
            inputHeight = inputHeight,
            scaleFactor = modelSpec.scaleFactor,
            profile = profile,
        )
        val scaledOutW = Math.multiplyExact(scaledInW, modelSpec.scaleFactor)
        val scaledOutH = Math.multiplyExact(scaledInH, modelSpec.scaleFactor)
        // Preserve full native video clarity when the NCNN working output is smaller than the source.
        // One factor for both edges, so portrait video keeps its shape when the 4K limit applies.
        val wantedW = maxOf(inputWidth, scaledOutW)
        val wantedH = maxOf(inputHeight, scaledOutH)
        val fit = minOf(1.0, 3840.0 / maxOf(wantedW, wantedH), 2160.0 / minOf(wantedW, wantedH))
        val displayOutW = (wantedW * fit).toInt()
        val displayOutH = (wantedH * fit).toInt()
        val outputBytes = Math.multiplyExact(Math.multiplyExact(scaledOutW, scaledOutH), 4)

        val savedFramebuffer = integer(GL_FRAMEBUFFER_BINDING)
        val savedActiveTexture = integer(GL_ACTIVE_TEXTURE)
        glActiveTexture(GL_TEXTURE0)
        val savedTexture = integer(GL_TEXTURE_BINDING_2D)
        try {
            effectGeneration.incrementAndGet()
            destroyTargets()
            input = Size(inputWidth, inputHeight)
            workInput = Size(scaledInW, scaledInH)
            workOutput = Size(scaledOutW, scaledOutH)
            output = Size(displayOutW, displayOutH)
            inputPixels = directBuffer(Math.multiplyExact(Math.multiplyExact(scaledInW, scaledInH), 4))
            val recycledPixels = completedResult.getAndSet(null)?.pixels ?: reusableOutput.getAndSet(null)
            reusableOutput.set(recycledPixels?.takeIf { it.capacity() == outputBytes })
            hasEnhancedFrame = false
            enhancedFrameTimeUs = Long.MIN_VALUE
            firstFrameNotified = false
            slowResultTracker.reset()
            inferenceDisabled.set(false)
            lastPresentationTimeUs = Long.MIN_VALUE
            recentFramePeriodUs = DEFAULT_FRAME_PERIOD_US

            glGenFramebuffers(1, readFbo, 0)
            glGenFramebuffers(1, downscaleFbo, 0)
            glGenTextures(1, downscaleTexture, 0)
            glBindTexture(GL_TEXTURE_2D, downscaleTexture[0])
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
            glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, scaledInW, scaledInH, 0, GL_RGBA, GL_UNSIGNED_BYTE, null)
            glBindFramebuffer(GL_FRAMEBUFFER, downscaleFbo[0])
            glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, downscaleTexture[0], 0)
            check(glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE) {
                "Could not allocate NCNN working downscale target ${scaledInW}x$scaledInH"
            }

            glGenTextures(1, enhancedTexture, 0)
            glBindTexture(GL_TEXTURE_2D, enhancedTexture[0])
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
            glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, scaledOutW, scaledOutH, 0, GL_RGBA, GL_UNSIGNED_BYTE, null)
            if (program == 0) createPrograms()
            GlUtil.checkGlError()
            output
        } finally {
            glBindFramebuffer(GL_FRAMEBUFFER, savedFramebuffer)
            glActiveTexture(GL_TEXTURE0)
            glBindTexture(GL_TEXTURE_2D, savedTexture)
            glActiveTexture(savedActiveTexture)
        }
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        checked {
            if (lastPresentationTimeUs != Long.MIN_VALUE && presentationTimeUs > lastPresentationTimeUs) {
                recentFramePeriodUs = (presentationTimeUs - lastPresentationTimeUs).coerceIn(
                    MIN_FRAME_PERIOD_US,
                    MAX_FRAME_PERIOD_US,
                )
            }
            lastPresentationTimeUs = presentationTimeUs
            val bypassing = bypassProvider()
            startNativeInitializationWhenVisible(bypassing)
            // Only show neural output while it is no more than three source frames old. Cancel
            // NCNN work as soon as it misses that budget so Vulkan cannot starve video and UI.
            val maxAcceptAgeUs = recentFramePeriodUs * MAX_ACCEPT_FRAME_PERIODS
            if (workerBusy.get()) {
                val inFlightFrameTimeUs = activeInferenceFrameTimeUs.get()
                if (inFlightFrameTimeUs != Long.MIN_VALUE) {
                    val inferenceAgeUs = presentationTimeUs - inFlightFrameTimeUs
                    if (bypassing) {
                        requestInferenceCancellation(inFlightFrameTimeUs)
                    } else if (
                        inFlightFrameTimeUs != cancelRequestedFrameTimeUs.get() &&
                        shouldAbortStaleNcnnInference(inferenceAgeUs, recentFramePeriodUs, !warmedUp.get())
                    ) {
                        requestInferenceCancellation(inFlightFrameTimeUs)
                        if (inferenceDisabled.compareAndSet(false, true)) onInferenceTooSlow?.invoke()
                    }
                }
            }
            val savedFramebuffer = integer(GL_FRAMEBUFFER_BINDING)
            glGetIntegerv(GL_VIEWPORT, viewportState, 0)
            val savedActiveTexture = integer(GL_ACTIVE_TEXTURE)
            val savedPackAlignment = integer(GL_PACK_ALIGNMENT)
            try {
                completedResult.getAndSet(null)?.let { result ->
                    if (result.width == workOutput.width && result.height == workOutput.height) {
                        val resultAgeUs = presentationTimeUs - result.frameTimeUs
                        val isCurrentGeneration = result.effectGeneration == effectGeneration.get()
                        // The warm-up frame is shown if it is fresh, but never counts against the model.
                        // Nor does one that was cancelled or finished while enhancement was paused, such
                        // as during a hold for 2x: its age says nothing about the model's speed.
                        val resultIsLate = resultAgeUs > maxAcceptAgeUs && !result.isWarmUp &&
                            !bypassing && result.frameTimeUs != cancelRequestedFrameTimeUs.get()
                        val shouldPauseForSlowInference = slowResultTracker.onResult(
                            isCurrentGeneration = isCurrentGeneration,
                            wasLate = resultIsLate,
                        )
                        if (isCurrentGeneration && resultAgeUs in 0..maxAcceptAgeUs) {
                            glActiveTexture(GL_TEXTURE0)
                            glBindTexture(GL_TEXTURE_2D, enhancedTexture[0])
                            result.pixels.position(0)
                            glTexSubImage2D(
                                GL_TEXTURE_2D, 0, 0, 0, workOutput.width, workOutput.height,
                                GL_RGBA, GL_UNSIGNED_BYTE, result.pixels,
                            )
                            enhancedFrameTimeUs = result.frameTimeUs
                            hasEnhancedFrame = true
                            if (!firstFrameNotified) {
                                firstFrameNotified = true
                                onFirstFrameDrawn?.invoke()
                            }
                        } else if (isCurrentGeneration && resultIsLate && shouldPauseForSlowInference) {
                            if (inferenceDisabled.compareAndSet(false, true)) {
                                onInferenceTooSlow?.invoke()
                            }
                        }
                    }
                    reusableOutput.compareAndSet(null, result.pixels)
                }

                if (
                    !bypassing &&
                    nativeReady.get() && !runtimeFailed.get() && !inferenceDisabled.get() &&
                    completedResult.get() == null &&
                    workerBusy.compareAndSet(false, true)
                ) {
                    try {
                        val needsDownscale = workInput.width != input.width || workInput.height != input.height
                        val readSourceTex = if (needsDownscale) {
                            glBindFramebuffer(GL_FRAMEBUFFER, downscaleFbo[0])
                            glViewport(0, 0, workInput.width, workInput.height)
                            glBindVertexArray(vao[0])
                            glUseProgram(downscaleProgram)
                            glActiveTexture(GL_TEXTURE0)
                            glBindTexture(GL_TEXTURE_2D, inputTexId)
                            glUniform1i(downscaleSamplerLocation, 0)
                            glDrawArrays(GL_TRIANGLE_STRIP, 0, 4)
                            downscaleTexture[0]
                        } else {
                            inputTexId
                        }
                        val targetReadFbo = if (needsDownscale) {
                            downscaleFbo[0]
                        } else {
                            glBindFramebuffer(GL_FRAMEBUFFER, readFbo[0])
                            glFramebufferTexture2D(
                                GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, readSourceTex, 0,
                            )
                            check(glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE) {
                                "Could not read the decoded frame texture for NCNN inference"
                            }
                            readFbo[0]
                        }
                        glBindFramebuffer(GL_FRAMEBUFFER, targetReadFbo)
                        glPixelStorei(GL_PACK_ALIGNMENT, 1)
                        inputPixels.position(0)
                        glReadPixels(0, 0, workInput.width, workInput.height, GL_RGBA, GL_UNSIGNED_BYTE, inputPixels)
                        val framePixels = inputPixels
                        val frameWidth = workInput.width
                        val frameHeight = workInput.height
                        val frameOutputWidth = workOutput.width
                        val frameOutputHeight = workOutput.height
                        val outputBytes = Math.multiplyExact(Math.multiplyExact(frameOutputWidth, frameOutputHeight), 4)
                        val outputPixels = reusableOutput.getAndSet(null)
                            ?.takeIf { it.capacity() == outputBytes }
                            ?: directBuffer(outputBytes)
                        val handle = nativeHandle.get()
                        val requestGeneration = effectGeneration.get()
                        val requestFrameTimeUs = presentationTimeUs
                        activeInferenceFrameTimeUs.set(requestFrameTimeUs)
                        cancelRequestedFrameTimeUs.set(Long.MIN_VALUE)
                        NcnnNative.resetCancel(handle)
                        NcnnRuntimeWorker.execute {
                            try {
                                if (released.get() || handle == 0L) return@execute
                                val ok = NcnnNative.process(handle, framePixels, frameWidth, frameHeight, outputPixels)
                                if (!ok) {
                                    reusableOutput.compareAndSet(null, outputPixels)
                                    // Cancelled seeks/flushes or obsolete generations are normal, never AI ERROR.
                                    if (!released.get() &&
                                        !NcnnNative.isCancelled(handle) &&
                                        effectGeneration.get() == requestGeneration
                                    ) {
                                        reportRuntimeError("NCNN failed to process a ${frameWidth}x${frameHeight} frame")
                                    }
                                    return@execute
                                }
                                if (!released.get()) {
                                    if (effectGeneration.get() == requestGeneration) {
                                        completedResult.set(
                                            InferenceResult(
                                                frameTimeUs = requestFrameTimeUs,
                                                width = frameOutputWidth,
                                                height = frameOutputHeight,
                                                pixels = outputPixels,
                                                effectGeneration = requestGeneration,
                                                isWarmUp = !warmedUp.getAndSet(true),
                                            ),
                                        )
                                    } else {
                                        reusableOutput.compareAndSet(null, outputPixels)
                                    }
                                }
                            } catch (error: Throwable) {
                                if (!released.get() && effectGeneration.get() == requestGeneration) {
                                    reportRuntimeError(error.message ?: "NCNN frame inference failed")
                                }
                            } finally {
                                activeInferenceFrameTimeUs.compareAndSet(requestFrameTimeUs, Long.MIN_VALUE)
                                workerBusy.set(false)
                            }
                        }
                    } catch (error: Exception) {
                        activeInferenceFrameTimeUs.set(Long.MIN_VALUE)
                        workerBusy.set(false)
                        throw error
                    }
                }

                glBindFramebuffer(GL_FRAMEBUFFER, savedFramebuffer)
                glViewport(viewportState[0], viewportState[1], viewportState[2], viewportState[3])
                glPixelStorei(GL_PACK_ALIGNMENT, savedPackAlignment)
                glBindVertexArray(vao[0])
                glUseProgram(program)
                glActiveTexture(GL_TEXTURE0)
                glBindTexture(GL_TEXTURE_2D, inputTexId)
                glUniform1i(originalSamplerLocation, 0)
                glActiveTexture(GL_TEXTURE1)
                glBindTexture(GL_TEXTURE_2D, enhancedTexture[0])
                glUniform1i(enhancedSamplerLocation, 1)
                glUniform1f(strengthLocation, strengthProvider().coerceIn(0f, 1f))
                val split = if (externalComparisonManaged) 0f else splitProvider().let {
                    if (it.isFinite()) it.coerceIn(0f, 1f) else 0f
                }
                glUniform1f(splitLocation, split)
                glUniform1f(outputWidthLocation, output.width.toFloat())
                val resultAgeUs = presentationTimeUs - enhancedFrameTimeUs
                val enhancedIsCurrent = !bypassing && shouldUseRetainedEnhancedFrame(
                    hasEnhancedFrame = hasEnhancedFrame,
                    enhancedFrameAgeUs = resultAgeUs,
                    framePeriodUs = recentFramePeriodUs,
                )
                glUniform1i(hasEnhancedLocation, if (enhancedIsCurrent) 1 else 0)
                glDrawArrays(GL_TRIANGLE_STRIP, 0, 4)
                GlUtil.checkGlError()
            } finally {
                glActiveTexture(GL_TEXTURE0)
                glBindTexture(GL_TEXTURE_2D, 0)
                glActiveTexture(GL_TEXTURE1)
                glBindTexture(GL_TEXTURE_2D, 0)
                glActiveTexture(GL_TEXTURE0)
                glBindVertexArray(0)
                glUseProgram(0)
                glBindFramebuffer(GL_FRAMEBUFFER, savedFramebuffer)
                glViewport(viewportState[0], viewportState[1], viewportState[2], viewportState[3])
                glPixelStorei(GL_PACK_ALIGNMENT, savedPackAlignment)
                glActiveTexture(savedActiveTexture)
            }
        }
    }

    private fun requestInferenceCancellation(frameTimeUs: Long) {
        if (cancelRequestedFrameTimeUs.getAndSet(frameTimeUs) == frameTimeUs || released.get()) return
        nativeHandle.get().takeIf { it != 0L }?.let { handle ->
            runCatching { NcnnNative.cancel(handle) }
        }
    }

    override fun flush() {
        effectGeneration.incrementAndGet()
        nativeHandle.get().takeIf { it != 0L }?.let { handle ->
            runCatching { NcnnNative.cancel(handle) }
        }
        completedResult.getAndSet(null)?.let { reusableOutput.set(it.pixels) }
        // The cancelled request belongs to the old position; do not age it against new frames.
        activeInferenceFrameTimeUs.set(Long.MIN_VALUE)
        hasEnhancedFrame = false
        enhancedFrameTimeUs = Long.MIN_VALUE
        firstFrameNotified = false
        slowResultTracker.reset()
        inferenceDisabled.set(false)
        lastPresentationTimeUs = Long.MIN_VALUE
        recentFramePeriodUs = DEFAULT_FRAME_PERIOD_US
        super.flush()
    }

    private fun createPrograms() {
        val data = floatArrayOf(
            -1f, -1f, 0f, 0f, 1f, -1f, 1f, 0f,
            -1f, 1f, 0f, 1f, 1f, 1f, 1f, 1f,
        )
        val vertices = ByteBuffer.allocateDirect(data.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        vertices.put(data).rewind()
        glGenVertexArrays(1, vao, 0)
        glBindVertexArray(vao[0])
        glGenBuffers(1, vbo, 0)
        glBindBuffer(GL_ARRAY_BUFFER, vbo[0])
        glBufferData(GL_ARRAY_BUFFER, data.size * 4, vertices, GL_STATIC_DRAW)
        for (index in 0..1) {
            glEnableVertexAttribArray(index)
            glVertexAttribPointer(index, 2, GL_FLOAT, false, 16, index * 8)
        }
        glBindBuffer(GL_ARRAY_BUFFER, 0)
        glBindVertexArray(0)

        fun linkProgram(fragmentSource: String, label: String): Int {
            fun compile(type: Int, source: String): Int {
                val shader = glCreateShader(type)
                glShaderSource(shader, source)
                glCompileShader(shader)
                val compiled = IntArray(1)
                glGetShaderiv(shader, GL_COMPILE_STATUS, compiled, 0)
                if (compiled[0] != GL_TRUE) {
                    val log = glGetShaderInfoLog(shader)
                    glDeleteShader(shader)
                    error("$label shader compile failed: $log")
                }
                return shader
            }
            // Deleted shaders live on while a program holds them; deleting 0 does nothing.
            var vertex = 0
            var fragment = 0
            var id = 0
            var complete = false
            try {
                vertex = compile(GL_VERTEX_SHADER, VERTEX_SHADER)
                fragment = compile(GL_FRAGMENT_SHADER, fragmentSource)
                id = glCreateProgram()
                glAttachShader(id, vertex)
                glAttachShader(id, fragment)
                glLinkProgram(id)
                val linked = IntArray(1)
                glGetProgramiv(id, GL_LINK_STATUS, linked, 0)
                check(linked[0] == GL_TRUE) { "$label shader link failed: ${glGetProgramInfoLog(id)}" }
                complete = true
                return id
            } finally {
                glDeleteShader(vertex)
                glDeleteShader(fragment)
                if (!complete) glDeleteProgram(id)
            }
        }

        program = linkProgram(FRAGMENT_SHADER, "NCNN blend")
        originalSamplerLocation = glGetUniformLocation(program, "uOrig")
        enhancedSamplerLocation = glGetUniformLocation(program, "uEnhanced")
        strengthLocation = glGetUniformLocation(program, "uStrength")
        splitLocation = glGetUniformLocation(program, "uSplit")
        outputWidthLocation = glGetUniformLocation(program, "uOutputWidth")
        hasEnhancedLocation = glGetUniformLocation(program, "uHasEnhanced")
        check(
            originalSamplerLocation >= 0 && enhancedSamplerLocation >= 0 && strengthLocation >= 0 &&
                splitLocation >= 0 && outputWidthLocation >= 0 && hasEnhancedLocation >= 0,
        ) { "NCNN blend shader is missing a required uniform" }

        downscaleProgram = linkProgram(DOWNSCALE_FRAGMENT_SHADER, "NCNN downscale")
        downscaleSamplerLocation = glGetUniformLocation(downscaleProgram, "uOrig")
        check(downscaleSamplerLocation >= 0) { "NCNN downscale shader is missing uOrig" }
    }

    private fun directBuffer(capacity: Int) = ByteBuffer.allocateDirect(capacity).order(ByteOrder.nativeOrder())

    private fun integer(key: Int): Int {
        glGetIntegerv(key, integerState, 0)
        return integerState[0]
    }

    private fun destroyTargets() {
        if (readFbo[0] != 0) glDeleteFramebuffers(1, readFbo, 0)
        if (downscaleFbo[0] != 0) glDeleteFramebuffers(1, downscaleFbo, 0)
        if (downscaleTexture[0] != 0) glDeleteTextures(1, downscaleTexture, 0)
        if (enhancedTexture[0] != 0) glDeleteTextures(1, enhancedTexture, 0)
        readFbo[0] = 0
        downscaleFbo[0] = 0
        downscaleTexture[0] = 0
        enhancedTexture[0] = 0
    }

    override fun release() {
        if (!released.compareAndSet(false, true)) return
        nativeReady.set(false)
        try {
            destroyTargets()
            if (program != 0) glDeleteProgram(program)
            if (downscaleProgram != 0) glDeleteProgram(downscaleProgram)
            program = 0
            downscaleProgram = 0
            glDeleteBuffers(1, vbo, 0)
            glDeleteVertexArrays(1, vao, 0)
            nativeHandle.get().takeIf { it != 0L }?.let { handle ->
                runCatching { NcnnNative.cancel(handle) }
            }
            NcnnRuntimeWorker.execute {
                val handle = nativeHandle.getAndSet(0L)
                if (handle != 0L) runCatching { NcnnNative.destroy(handle) }
            }
        } finally {
            super.release()
        }
    }

    private companion object {
        const val DEFAULT_FRAME_PERIOD_US = 33_333L
        const val MIN_FRAME_PERIOD_US = 16_667L
        const val MAX_FRAME_PERIOD_US = 100_000L
        const val MAX_ACCEPT_FRAME_PERIODS = 3L
        const val VERTEX_SHADER = """#version 300 es
layout(location = 0) in vec2 aPos;
layout(location = 1) in vec2 aTex;
out vec2 vTexCoord;
void main() { vTexCoord = aTex; gl_Position = vec4(aPos, 0.0, 1.0); }
"""
        const val DOWNSCALE_FRAGMENT_SHADER = """#version 300 es
precision mediump float;
in vec2 vTexCoord;
out vec4 fragColor;
uniform sampler2D uOrig;
void main() { fragColor = texture(uOrig, vTexCoord); }
"""
        const val FRAGMENT_SHADER = """#version 300 es
precision mediump float;
in highp vec2 vTexCoord;
out vec4 fragColor;
uniform sampler2D uOrig;
uniform sampler2D uEnhanced;
uniform float uStrength;
uniform float uSplit;
uniform highp float uOutputWidth;
uniform int uHasEnhanced;
void main() {
    vec3 original = texture(uOrig, vTexCoord).rgb;
    vec3 enhanced = texture(uEnhanced, vTexCoord).rgb;
    vec3 improved = uHasEnhanced == 1 ? mix(original, enhanced, uStrength) : original;
    vec3 result = vTexCoord.x < uSplit ? original : improved;
    if (uSplit > 0.0 && abs(vTexCoord.x - uSplit) <= 1.5 / uOutputWidth) {
        float line = dot(result, vec3(0.2126, 0.7152, 0.0722)) > 0.5 ? 0.0 : 1.0;
        result = vec3(line);
    }
    fragColor = vec4(result, 1.0);
}
"""
    }
}
