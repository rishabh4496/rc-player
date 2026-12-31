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

internal class NcnnSlowResultTracker(private val lateResultLimit: Int = 3) {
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
) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        if (useHdr) {
            onRuntimeError("${modelSpec.shortName} accepts SDR frames only; the HDR frame was passed through unchanged.")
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
        )
    }
}

@UnstableApi
private class NcnnSuperResolutionProgram(
    private val modelSpec: AiModelSpec,
    paramPath: String,
    weightsPath: String,
    private val strengthProvider: () -> Float,
    private val splitProvider: () -> Float,
    private val onRuntimeError: (String) -> Unit,
    private val onInferenceTooSlow: (() -> Unit)?,
    private val onFirstFrameDrawn: (() -> Unit)?,
    private val externalComparisonManaged: Boolean,
) : BaseGlShaderProgram(false, 1) {
    private data class InferenceResult(
        val frameTimeUs: Long,
        val width: Int,
        val height: Int,
        val pixels: ByteBuffer,
        val effectGeneration: Long,
    )

    private val nativeHandle = AtomicLong(0L)
    private val effectGeneration = AtomicLong(0L)
    private val nativeReady = AtomicBoolean(false)
    private val workerBusy = AtomicBoolean(false)
    private val inferenceDisabled = AtomicBoolean(false)
    private val released = AtomicBoolean(false)
    private val runtimeFailed = AtomicBoolean(false)
    private val completedResult = AtomicReference<InferenceResult?>(null)
    private val reusableOutput = AtomicReference<ByteBuffer?>(null)
    private val vao = IntArray(1)
    private val vbo = IntArray(1)
    private val readFbo = IntArray(1)
    private val enhancedTexture = IntArray(1)
    private val viewportState = IntArray(4)
    private val integerState = IntArray(1)
    private var program = 0
    private var originalSamplerLocation = -1
    private var enhancedSamplerLocation = -1
    private var strengthLocation = -1
    private var splitLocation = -1
    private var outputWidthLocation = -1
    private var hasEnhancedLocation = -1
    private var input = Size(0, 0)
    private var output = Size(0, 0)
    private var inputPixels = ByteBuffer.allocateDirect(0)
    private var hasEnhancedFrame = false
    private var enhancedFrameTimeUs = Long.MIN_VALUE
    private var firstFrameNotified = false
    private val slowResultTracker = NcnnSlowResultTracker()
    private var lastPresentationTimeUs = Long.MIN_VALUE
    private var recentFramePeriodUs = DEFAULT_FRAME_PERIOD_US

    init {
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

    override fun configure(inputWidth: Int, inputHeight: Int): Size = checked {
        require(inputWidth > 0 && inputHeight > 0) { "Invalid video frame size ${inputWidth}x$inputHeight" }
        val outputWidth = Math.multiplyExact(inputWidth, modelSpec.scaleFactor)
        val outputHeight = Math.multiplyExact(inputHeight, modelSpec.scaleFactor)
        require(maxOf(outputWidth, outputHeight) <= 3840 && minOf(outputWidth, outputHeight) <= 2160) {
            "${modelSpec.shortName} x${modelSpec.scaleFactor} is limited to a 3840x2160 output frame"
        }
        val outputBytes = Math.multiplyExact(Math.multiplyExact(outputWidth, outputHeight), 4)
        require(outputBytes <= 64 * 1024 * 1024) { "${modelSpec.shortName} output frame exceeds the 64 MiB safety limit" }

        val savedFramebuffer = integer(GL_FRAMEBUFFER_BINDING)
        val savedActiveTexture = integer(GL_ACTIVE_TEXTURE)
        glActiveTexture(GL_TEXTURE0)
        val savedTexture = integer(GL_TEXTURE_BINDING_2D)
        try {
            effectGeneration.incrementAndGet()
            destroyTargets()
            input = Size(inputWidth, inputHeight)
            output = Size(outputWidth, outputHeight)
            inputPixels = directBuffer(Math.multiplyExact(Math.multiplyExact(inputWidth, inputHeight), 4))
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
            glGenTextures(1, enhancedTexture, 0)
            glBindTexture(GL_TEXTURE_2D, enhancedTexture[0])
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
            glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, outputWidth, outputHeight, 0, GL_RGBA, GL_UNSIGNED_BYTE, null)
            if (program == 0) createProgram()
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
            val maxEnhancedFrameAgeUs = recentFramePeriodUs
            val savedFramebuffer = integer(GL_FRAMEBUFFER_BINDING)
            glGetIntegerv(GL_VIEWPORT, viewportState, 0)
            val savedActiveTexture = integer(GL_ACTIVE_TEXTURE)
            val savedPackAlignment = integer(GL_PACK_ALIGNMENT)
            try {
                completedResult.getAndSet(null)?.let { result ->
                    if (result.width == output.width && result.height == output.height) {
                        val resultAgeUs = presentationTimeUs - result.frameTimeUs
                        val isCurrentGeneration = result.effectGeneration == effectGeneration.get()
                        val resultIsLate = resultAgeUs > maxEnhancedFrameAgeUs
                        val shouldPauseForSlowInference = slowResultTracker.onResult(
                            isCurrentGeneration = isCurrentGeneration,
                            wasLate = resultIsLate,
                        )
                        if (
                            isCurrentGeneration &&
                            resultAgeUs in 0..maxEnhancedFrameAgeUs
                        ) {
                            glActiveTexture(GL_TEXTURE0)
                            glBindTexture(GL_TEXTURE_2D, enhancedTexture[0])
                            result.pixels.position(0)
                            glTexSubImage2D(
                                GL_TEXTURE_2D, 0, 0, 0, output.width, output.height,
                                GL_RGBA, GL_UNSIGNED_BYTE, result.pixels,
                            )
                            enhancedFrameTimeUs = result.frameTimeUs
                            hasEnhancedFrame = true
                            if (!firstFrameNotified) {
                                firstFrameNotified = true
                                onFirstFrameDrawn?.invoke()
                            }
                        } else if (
                            isCurrentGeneration && resultIsLate && shouldPauseForSlowInference
                        ) {
                            if (inferenceDisabled.compareAndSet(false, true)) {
                                onInferenceTooSlow?.invoke()
                            }
                        }
                    }
                    reusableOutput.compareAndSet(null, result.pixels)
                }

                if (
                    nativeReady.get() && !runtimeFailed.get() && !inferenceDisabled.get() &&
                    completedResult.get() == null &&
                    workerBusy.compareAndSet(false, true)
                ) {
                    try {
                        glBindFramebuffer(GL_FRAMEBUFFER, readFbo[0])
                        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, inputTexId, 0)
                        check(glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE) {
                            "Could not read the decoded frame texture for NCNN inference"
                        }
                        glPixelStorei(GL_PACK_ALIGNMENT, 1)
                        inputPixels.position(0)
                        glReadPixels(0, 0, input.width, input.height, GL_RGBA, GL_UNSIGNED_BYTE, inputPixels)
                        val framePixels = inputPixels
                        val frameWidth = input.width
                        val frameHeight = input.height
                        val frameOutputWidth = output.width
                        val frameOutputHeight = output.height
                        val outputBytes = Math.multiplyExact(Math.multiplyExact(frameOutputWidth, frameOutputHeight), 4)
                        val outputPixels = reusableOutput.getAndSet(null)
                            ?.takeIf { it.capacity() == outputBytes }
                            ?: directBuffer(outputBytes)
                        val handle = nativeHandle.get()
                        val requestGeneration = effectGeneration.get()
                        NcnnRuntimeWorker.execute {
                            try {
                                check(handle != 0L) { "NCNN runtime is not ready" }
                                check(NcnnNative.process(handle, framePixels, frameWidth, frameHeight, outputPixels)) {
                                    "NCNN failed to process a ${frameWidth}x${frameHeight} frame"
                                }
                                if (!released.get()) {
                                    if (effectGeneration.get() == requestGeneration) {
                                        completedResult.set(
                                            InferenceResult(
                                                frameTimeUs = presentationTimeUs,
                                                width = frameOutputWidth,
                                                height = frameOutputHeight,
                                                pixels = outputPixels,
                                                effectGeneration = requestGeneration,
                                            ),
                                        )
                                    } else {
                                        reusableOutput.compareAndSet(null, outputPixels)
                                    }
                                }
                            } catch (error: Throwable) {
                                if (!released.get()) reportRuntimeError(error.message ?: "NCNN frame inference failed")
                            } finally {
                                workerBusy.set(false)
                            }
                        }
                    } catch (error: Exception) {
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
                val enhancedIsCurrent = shouldUseRetainedEnhancedFrame(
                    hasEnhancedFrame = hasEnhancedFrame,
                    enhancedFrameAgeUs = resultAgeUs,
                    framePeriodUs = maxEnhancedFrameAgeUs,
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

    override fun flush() {
        effectGeneration.incrementAndGet()
        completedResult.getAndSet(null)?.let { reusableOutput.set(it.pixels) }
        hasEnhancedFrame = false
        enhancedFrameTimeUs = Long.MIN_VALUE
        firstFrameNotified = false
        slowResultTracker.reset()
        inferenceDisabled.set(false)
        lastPresentationTimeUs = Long.MIN_VALUE
        recentFramePeriodUs = DEFAULT_FRAME_PERIOD_US
        super.flush()
    }

    private fun createProgram() {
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

        fun compile(type: Int, source: String): Int {
            val shader = glCreateShader(type)
            glShaderSource(shader, source)
            glCompileShader(shader)
            val compiled = IntArray(1)
            glGetShaderiv(shader, GL_COMPILE_STATUS, compiled, 0)
            check(compiled[0] == GL_TRUE) { "NCNN blend shader compile failed: ${glGetShaderInfoLog(shader)}" }
            return shader
        }
        val vertex = compile(GL_VERTEX_SHADER, VERTEX_SHADER)
        val fragment = compile(GL_FRAGMENT_SHADER, FRAGMENT_SHADER)
        program = glCreateProgram()
        glAttachShader(program, vertex)
        glAttachShader(program, fragment)
        glLinkProgram(program)
        val linked = IntArray(1)
        glGetProgramiv(program, GL_LINK_STATUS, linked, 0)
        glDeleteShader(vertex)
        glDeleteShader(fragment)
        check(linked[0] == GL_TRUE) { "NCNN blend shader link failed: ${glGetProgramInfoLog(program)}" }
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
    }

    private fun directBuffer(capacity: Int) = ByteBuffer.allocateDirect(capacity).order(ByteOrder.nativeOrder())

    private fun integer(key: Int): Int {
        glGetIntegerv(key, integerState, 0)
        return integerState[0]
    }

    private fun destroyTargets() {
        if (readFbo[0] != 0) glDeleteFramebuffers(1, readFbo, 0)
        if (enhancedTexture[0] != 0) glDeleteTextures(1, enhancedTexture, 0)
        readFbo[0] = 0
        enhancedTexture[0] = 0
    }

    override fun release() {
        if (!released.compareAndSet(false, true)) return
        try {
            destroyTargets()
            if (program != 0) glDeleteProgram(program)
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
        const val VERTEX_SHADER = """#version 300 es
layout(location = 0) in vec2 aPos;
layout(location = 1) in vec2 aTex;
out vec2 vTexCoord;
void main() { vTexCoord = aTex; gl_Position = vec4(aPos, 0.0, 1.0); }
"""
        const val FRAGMENT_SHADER = """#version 300 es
precision highp float;
in vec2 vTexCoord;
out vec4 fragColor;
uniform sampler2D uOrig;
uniform sampler2D uEnhanced;
uniform float uStrength;
uniform float uSplit;
uniform float uOutputWidth;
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
