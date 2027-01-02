package com.rcplayer.app.player.ai

import android.os.SystemClock
import android.content.Context
import android.opengl.GLES30.*
import androidx.media3.common.GlObjectsProvider
import androidx.media3.common.GlTextureInfo
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import com.rcplayer.app.core.model.AiHookTarget
import com.rcplayer.app.core.model.AiModelSpec
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.min
import kotlin.math.roundToInt

@UnstableApi
class MpvMultiPassGlEffect(
    val modelSpec: AiModelSpec,
    private val parsedShader: ParsedMpvShader,
    private val strengthProvider: () -> Float,
    private val onRuntimeError: (String) -> Unit = {},
    private val splitProvider: () -> Float = { 0f },
    internal val onFirstFrameDrawn: (() -> Unit)? = null,
    private val externalComparisonManaged: Boolean = false,
    private val bypassProvider: () -> Boolean = { false },
    private val totalRamMbProvider: () -> Long = { 8192L },
    private val sourceFpsProvider: () -> Float = { 0f },
    private val onOverloaded: (() -> Unit)? = null,
    private val playbackSpeedProvider: () -> Float = { 0f },
    private val lateFramesProvider: () -> Int = { 0 },
) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram =
        MpvMultiPassShaderProgram(
            useHdr = useHdr,
            shader = parsedShader,
            strengthProvider = strengthProvider,
            splitProvider = splitProvider,
            onRuntimeError = onRuntimeError,
            onFirstFrameDrawn = onFirstFrameDrawn,
            externalComparisonManaged = externalComparisonManaged,
            bypassProvider = bypassProvider,
            totalRamMbProvider = totalRamMbProvider,
            sourceFpsProvider = sourceFpsProvider,
            onOverloaded = onOverloaded,
            playbackSpeedProvider = playbackSpeedProvider,
            lateFramesProvider = lateFramesProvider,
        )
}

/**
 * The texture each pass writes, when [draws] lists which passes are drawn together. A texture stays
 * live through the draw that last samples it, and every pass of one draw needs its own.
 */
internal fun ParsedMpvShader.targetSlots(draws: List<List<MpvShaderPass>> = passes.map(::listOf)): List<Int> {
    val lastRead = mutableMapOf<String, Int>()
    draws.forEachIndexed { draw, group -> group.forEach { pass -> pass.binds.forEach { lastRead[it] = draw } } }
    lastRead[hookTarget.name] = draws.size
    val live = mutableMapOf<String, Int>()
    val scales = mutableListOf<Pair<Int, Int>>()
    return draws.flatMapIndexed { draw, group ->
        live.keys.removeAll { lastRead.getOrDefault(it, -1) < draw }
        val written = mutableMapOf<String, Int>()
        val slots = group.map { pass ->
            val scale = pass.widthScale to pass.heightScale
            val slot = scales.indices.firstOrNull {
                scales[it] == scale && it !in live.values && it !in written.values
            } ?: scales.size.also { scales.add(scale) }
            written[pass.saveAs] = slot
            slot
        }
        // Only now: until the draw is over, its passes still read the values these names had.
        live.putAll(written)
        slots
    }
}

private class GlTexture(var id: Int, var width: Int, var height: Int, var fbo: Int = 0) {
    fun set(id: Int, width: Int, height: Int, fbo: Int = 0): GlTexture {
        this.id = id
        this.width = width
        this.height = height
        this.fbo = fbo
        return this
    }
}

/** A planned draw with its linked program and render targets. */
private class PreparedDraw(
    val draw: MpvDraw,
    val program: GlProgramHandle,
    val targets: List<GlTexture>,
    val framebuffer: Int,
) {
    val attachments = IntArray(targets.size) { GL_COLOR_ATTACHMENT0 + it }
}

internal fun computeCappedMpvDimensions(
    inputWidth: Int,
    inputHeight: Int,
    widthScale: Int,
    heightScale: Int,
): Pair<Int, Int> {
    require(inputWidth > 0 && inputHeight > 0) { "Input dimensions must be positive" }
    require(widthScale in 1..2 && heightScale in 1..2) { "Only exact 1x or 2x neural scaling is supported" }
    val scaledWidth = inputWidth.toDouble() * widthScale
    val scaledHeight = inputHeight.toDouble() * heightScale
    val capScale = min(1.0, min(3840.0 / maxOf(scaledWidth, scaledHeight), 2160.0 / min(scaledWidth, scaledHeight)))
    return (scaledWidth * capScale).roundToInt().coerceAtLeast(1) to
        (scaledHeight * capScale).roundToInt().coerceAtLeast(1)
}

private class GlProgramHandle(val id: Int) {
    private val uniforms = mutableMapOf<String, Int>()
    fun location(name: String) = uniforms.getOrPut(name) { glGetUniformLocation(id, name) }

    fun bind(name: String, unit: Int, texture: GlTexture, dimensions: Boolean = false) {
        glActiveTexture(GL_TEXTURE0 + unit)
        glBindTexture(GL_TEXTURE_2D, texture.id)
        glUniform1i(location(name), unit)
        if (dimensions) {
            glUniform2f(location("${name}_size"), texture.width.toFloat(), texture.height.toFloat())
            glUniform2f(location("${name}_pt"), 1f / texture.width, 1f / texture.height)
        }
    }
}

@UnstableApi
internal class MpvMultiPassShaderProgram(
    useHdr: Boolean,
    private val shader: ParsedMpvShader,
    private val strengthProvider: () -> Float,
    private val splitProvider: () -> Float,
    private val onRuntimeError: (String) -> Unit,
    private val onFirstFrameDrawn: (() -> Unit)? = null,
    private val externalComparisonManaged: Boolean = false,
    private val bypassProvider: () -> Boolean = { false },
    private val totalRamMbProvider: () -> Long = { 8192L },
    private val sourceFpsProvider: () -> Float = { 0f },
    private val onOverloaded: (() -> Unit)? = null,
    private val playbackSpeedProvider: () -> Float = { 0f },
    private val lateFramesProvider: () -> Int = { 0 },
) : BaseGlShaderProgram(useHdr, 1) {
    private val luma = shader.hookTarget == AiHookTarget.LUMA
    private val programs = mutableListOf<GlProgramHandle>()
    private val targets = mutableListOf<GlTexture>()
    private val textures = mutableMapOf<String, GlTexture>()
    private val vao = IntArray(1)
    private val vbo = IntArray(1)
    // drawFrame is serialized on Media3's GL thread, so these query buffers can be reused.
    private val viewportState = IntArray(4)
    private val integerState = IntArray(1)
    private val originalTexture = GlTexture(0, 0, 0)
    private val destinationTexture = GlTexture(0, 0, 0, 0)
    private lateinit var input: Size
    private lateinit var output: Size
    private lateinit var blend: GlProgramHandle
    private lateinit var passthrough: GlProgramHandle
    private var prePass: GlProgramHandle? = null
    private var lumaTarget: GlTexture? = null
    private var network = emptyList<Pair<MpvDraw, GlProgramHandle>>()
    private var draws = emptyList<PreparedDraw>()
    private val framebuffers = mutableListOf<Int>()
    private var firstFrameNotified = false
    private val frameRate = SustainedFrameRateMonitor()
    private val pacer = FramePacer()
    private var timer: GpuTimer? = null
    private var useHalfFloatTargets = false

    private inline fun <T> checked(block: () -> T): T = try {
        block()
    } catch (error: Exception) {
        onRuntimeError(error.message ?: "GPU shader processing failed")
        throw VideoFrameProcessingException.from(error)
    }

    override fun configure(inputWidth: Int, inputHeight: Int): Size = checked {
        val savedFbo = integer(GL_FRAMEBUFFER_BINDING)
        val savedActiveTex = integer(GL_ACTIVE_TEXTURE)
        // allocate() binds on unit 0, so save that unit's binding, not the active one's.
        glActiveTexture(GL_TEXTURE0)
        val savedTexBinding = integer(GL_TEXTURE_BINDING_2D)
        try {
            clearTargets()
            input = Size(inputWidth, inputHeight)
            val renderer = glGetString(GL_RENDERER).orEmpty()
            val profile = AiHardwareOptimizer.classify(renderer, totalRamMb = totalRamMbProvider())
            val (width, height) = AiHardwareOptimizer.computeMpvOutputDimensions(
                inputWidth, inputHeight, shader.outputWidthScale, shader.outputHeightScale, shader.passes.size, profile,
            )
            output = Size(width, height)
            val extensions = glGetString(GL_EXTENSIONS).orEmpty()
            useHalfFloatTargets = "GL_EXT_color_buffer_float" in extensions ||
                "GL_EXT_color_buffer_half_float" in extensions
            if (programs.isEmpty()) {
                createQuad()
                if (luma) prePass = link(LUMA_PRE)
                blend = link(if (luma) LUMA_BLEND else MAIN_BLEND)
                passthrough = link(PASSTHROUGH)
                network = linkNetwork(profile.preferMediumpAlu)
                if (GpuTimer.EXTENSION in extensions) timer = GpuTimer()
            }
            pacer.forgetCosts()
            fun working(widthScale: Int, heightScale: Int) = AiHardwareOptimizer.computeMpvWorkingDimensions(
                inputWidth, inputHeight, widthScale, heightScale, shader.passes.size, profile,
            )
            // The network reads neighbouring texels, so the luma plane has to be the size it runs at.
            val (lumaWidth, lumaHeight) = working(1, 1)
            if (luma) lumaTarget = allocate(lumaWidth, lumaHeight, preferHalfFloat = false)
            val targetSlots = shader.targetSlots(network.map { it.first.passes })
            val uniqueTargets = targetSlots.distinct().sumOf { slot ->
                val pass = shader.passes[targetSlots.indexOf(slot)]
                val dimensions = working(pass.widthScale, pass.heightScale)
                dimensions.first.toLong() * dimensions.second * 8L
            }
            val lumaBytes = if (luma) lumaWidth.toLong() * lumaHeight * 8L else 0L
            require(uniqueTargets + lumaBytes <= MpvShaderParser.MAX_INTERMEDIATE_TARGET_BYTES) {
                "GPU shader intermediates exceed the ${MpvShaderParser.MAX_INTERMEDIATE_TARGET_BYTES / (1024 * 1024)} MiB allocation limit"
            }
            val pool = mutableMapOf<Int, GlTexture>()
            draws = network.map { (draw, program) ->
                val targets = draw.passes.map { pass ->
                    pool.getOrPut(targetSlots[pass.index]) {
                        val dimensions = working(pass.widthScale, pass.heightScale)
                        allocate(dimensions.first, dimensions.second)
                    }
                }
                val framebuffer = if (targets.size == 1) targets[0].fbo else sharedFramebuffer(targets)
                PreparedDraw(draw, program, targets, framebuffer)
            }
            GlUtil.checkGlError()
            output
        } catch (error: Exception) {
            destroy()
            throw error
        } finally {
            glBindFramebuffer(GL_FRAMEBUFFER, savedFbo)
            glActiveTexture(GL_TEXTURE0)
            glBindTexture(GL_TEXTURE_2D, savedTexBinding)
            glActiveTexture(savedActiveTex)
        }
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        // Read once: a hold or a seek can flip it while this frame is being drawn.
        val bypassing = bypassProvider()
        checked {
            val savedFbo = integer(GL_FRAMEBUFFER_BINDING)
            glGetIntegerv(GL_VIEWPORT, viewportState, 0)
            val savedActiveTex = integer(GL_ACTIVE_TEXTURE)
            val original = originalTexture.set(inputTexId, input.width, input.height, 0)
            val destination = destinationTexture.set(0, output.width, output.height, savedFbo)
            var maxUsedUnits = 2
            glBindVertexArray(vao[0])
            try {
                if (bypassing) {
                    frameRate.reset()
                    draw(passthrough, destination) { bind("uInput", 0, original) }
                    GlUtil.checkGlError()
                    return@checked
                }
                timer?.begin()
                textures.clear()
                textures["MAIN"] = original
                prePass?.let { program ->
                    val target = checkNotNull(lumaTarget)
                    draw(program, target) { bind("uOrig", 0, original) }
                    textures["LUMA"] = target
                }
                for (prepared in draws) {
                    val binds = prepared.draw.binds
                    if (binds.size > maxUsedUnits) maxUsedUnits = binds.size
                    // Unbind texture units before switching FBO target to avoid driver feedback warnings.
                    unbindTextureUnits(maxUsedUnits)
                    glBindFramebuffer(GL_FRAMEBUFFER, prepared.framebuffer)
                    // Every pixel is about to be overwritten, so a tiled GPU need not load the old ones.
                    glInvalidateFramebuffer(GL_FRAMEBUFFER, prepared.attachments.size, prepared.attachments, 0)
                    glViewport(0, 0, prepared.targets[0].width, prepared.targets[0].height)
                    glUseProgram(prepared.program.id)
                    binds.forEachIndexed { unit, name ->
                        val source = checkNotNull(textures[name]) { "Missing texture $name" }
                        check(prepared.targets.none { it.id == source.id }) { "Texture feedback reading $name" }
                        prepared.program.bind("u_$name", unit, source, dimensions = true)
                    }
                    glDrawArrays(GL_TRIANGLE_STRIP, 0, 4)
                    prepared.draw.passes.forEachIndexed { output, pass -> textures[pass.saveAs] = prepared.targets[output] }
                }
                unbindTextureUnits(maxUsedUnits)
                draw(blend, destination) {
                    bind("uOrig", 0, original)
                    bind(if (luma) "uEnhancedLuma" else "uEnhancedMain", 1, textures.getValue(shader.hookTarget.name))
                    val strength = strengthProvider().let { if (it.isFinite()) it.coerceIn(0f, 1f) else 0f }
                    glUniform1f(location("uStrength"), strength)
                    glUniform1f(
                        location("uPostSharp"),
                        if (output.width > input.width || output.height > input.height) strength * 1.1f else 0f,
                    )
                    val split = if (externalComparisonManaged) 0f else splitProvider().let {
                        if (it.isFinite()) it.coerceIn(0f, 1f) else 0f
                    }
                    glUniform1f(location("uSplit"), split)
                    glUniform1f(location("uOutputWidth"), output.width.toFloat())
                    glUniform2f(location("uOutputOffset"), shader.outputOffsetX, shader.outputOffsetY)
                }
                GlUtil.checkGlError()
            } finally {
                timer?.end()
                unbindTextureUnits(maxUsedUnits)
                glBindFramebuffer(GL_FRAMEBUFFER, savedFbo)
                glViewport(viewportState[0], viewportState[1], viewportState[2], viewportState[3])
                glBindVertexArray(0)
                glActiveTexture(savedActiveTex)
                glUseProgram(0)
            }
        }
        // A passed-through frame is not an enhanced one.
        if (bypassing) return
        if (!firstFrameNotified) {
            firstFrameNotified = true
            onFirstFrameDrawn?.invoke()
        }
        if (frameRate.onFrame(presentationTimeUs, sourceFpsProvider())) onOverloaded?.invoke()
    }

    override fun queueInputFrame(
        glObjectsProvider: GlObjectsProvider,
        inputTexture: GlTextureInfo,
        presentationTimeUs: Long,
    ) {
        timer?.collect(pacer::onCost)
        val speed = playbackSpeedProvider()
        pacer.onLateFrames(lateFramesProvider(), SystemClock.elapsedRealtime(), speed)
        if (bypassProvider()) {
            pacer.reset()
        } else if (!pacer.shouldDraw(presentationTimeUs, speed)) {
            // Handed straight back: enhancing it would only make the frames after it late.
            inputListener.onInputFrameProcessed(inputTexture)
            inputListener.onReadyToAcceptInputFrame()
            return
        }
        super.queueInputFrame(glObjectsProvider, inputTexture, presentationTimeUs)
    }

    override fun flush() {
        pacer.reset()
        frameRate.reset()
        super.flush()
    }

    private fun unbindTextureUnits(count: Int) {
        for (unit in 0 until count) {
            glActiveTexture(GL_TEXTURE0 + unit)
            glBindTexture(GL_TEXTURE_2D, 0)
        }
    }

    private fun draw(program: GlProgramHandle, target: GlTexture, uniforms: GlProgramHandle.() -> Unit) {
        glBindFramebuffer(GL_FRAMEBUFFER, target.fbo)
        glViewport(0, 0, target.width, target.height)
        glUseProgram(program.id)
        program.uniforms()
        glDrawArrays(GL_TRIANGLE_STRIP, 0, 4)
    }

    private fun allocate(width: Int, height: Int, preferHalfFloat: Boolean = true): GlTexture {
        val ids = IntArray(2)
        glGenTextures(1, ids, 0)
        glGenFramebuffers(1, ids, 1)
        val target = GlTexture(ids[0], width, height, ids[1])
        targets.add(target)
        GlUtil.checkGlError()
        glActiveTexture(GL_TEXTURE0)
        glBindTexture(GL_TEXTURE_2D, target.id)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
        glBindFramebuffer(GL_FRAMEBUFFER, target.fbo)

        fun tryAttach(format: Int, type: Int): Boolean {
            // Drain any stale GL errors before probing format support.
            while (glGetError() != GL_NO_ERROR) Unit
            glTexImage2D(GL_TEXTURE_2D, 0, format, width, height, 0, GL_RGBA, type, null)
            glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, target.id, 0)
            var ok = true
            while (true) {
                val err = glGetError()
                if (err == GL_NO_ERROR) break
                ok = false
            }
            return ok && glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE
        }
        if (preferHalfFloat && useHalfFloatTargets && tryAttach(GL_RGBA16F, GL_HALF_FLOAT)) {
            GlUtil.checkGlError()
            return target
        }
        check(tryAttach(GL_RGBA8, GL_UNSIGNED_BYTE)) {
            "Could not allocate an RGBA8 neural shader target for ${width}x$height"
        }
        GlUtil.checkGlError()
        return target
    }

    private fun createQuad() {
        val data = floatArrayOf(
            -1f, -1f, 0f, 0f, 1f, -1f, 1f, 0f,
            -1f, 1f, 0f, 1f, 1f, 1f, 1f, 1f,
        )
        val buffer = ByteBuffer.allocateDirect(data.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        buffer.put(data).rewind()
        glGenVertexArrays(1, vao, 0)
        glBindVertexArray(vao[0])
        glGenBuffers(1, vbo, 0)
        glBindBuffer(GL_ARRAY_BUFFER, vbo[0])
        glBufferData(GL_ARRAY_BUFFER, data.size * 4, buffer, GL_STATIC_DRAW)
        for (i in 0..1) {
            glEnableVertexAttribArray(i)
            glVertexAttribPointer(i, 2, GL_FLOAT, false, 16, i * 8)
        }
        glBindBuffer(GL_ARRAY_BUFFER, 0)
        glBindVertexArray(0)
    }

    private fun linkNetwork(mediump: Boolean): List<Pair<MpvDraw, GlProgramHandle>> = try {
        planMpvDraws(shader).map { it to linkDraw(it, mediump) }
    } catch (_: IllegalStateException) {
        // A driver that cannot build a planned program still runs the shader as it was written.
        unplannedMpvDraws(shader).map { it to linkDraw(it, mediump) }
    }

    /** The four-texel variant where the planner offers one and the driver accepts it. */
    private fun linkDraw(draw: MpvDraw, mediump: Boolean): GlProgramHandle {
        fun precision(source: String) = if (mediump) MpvShaderParser.toMediumpFragmentSource(source) else source
        draw.gatherSource?.let { gather ->
            // Both stages of a program must declare the same shading language version.
            try { return link(precision(gather), VERTEX.replace("#version 300 es", "#version 310 es")) }
            catch (_: IllegalStateException) { }
        }
        return try { link(precision(draw.source)) }
        catch (error: IllegalStateException) { if (mediump) link(draw.source) else throw error }
    }

    private fun sharedFramebuffer(outputs: List<GlTexture>): Int {
        val id = IntArray(1)
        glGenFramebuffers(1, id, 0)
        framebuffers.add(id[0])
        glBindFramebuffer(GL_FRAMEBUFFER, id[0])
        val attachments = IntArray(outputs.size) { GL_COLOR_ATTACHMENT0 + it }
        outputs.forEachIndexed { index, target ->
            glFramebufferTexture2D(GL_FRAMEBUFFER, attachments[index], GL_TEXTURE_2D, target.id, 0)
        }
        glDrawBuffers(attachments.size, attachments, 0)
        check(glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE) {
            "Could not combine ${outputs.size} neural shader targets"
        }
        return id[0]
    }

    private fun link(fragment: String, vertex: String = VERTEX): GlProgramHandle {
        val id = glCreateProgram()
        val program = GlProgramHandle(id)
        programs.add(program)
        val status = IntArray(1)
        fun attach(type: Int, source: String) {
            val stage = glCreateShader(type)
            try {
                glShaderSource(stage, source)
                glCompileShader(stage)
                glGetShaderiv(stage, GL_COMPILE_STATUS, status, 0)
                check(status[0] == GL_TRUE) { "Shader compilation failed: ${glGetShaderInfoLog(stage)}" }
                glAttachShader(id, stage)
            } finally {
                glDeleteShader(stage)
            }
        }
        attach(GL_VERTEX_SHADER, vertex)
        attach(GL_FRAGMENT_SHADER, fragment)
        glLinkProgram(id)
        glGetProgramiv(id, GL_LINK_STATUS, status, 0)
        check(status[0] == GL_TRUE) { "Shader link failed: ${glGetProgramInfoLog(id)}" }
        return program
    }

    private fun integer(key: Int): Int {
        glGetIntegerv(key, integerState, 0)
        return integerState[0]
    }

    private fun clearTargets() {
        for (target in targets) {
            glDeleteFramebuffers(1, intArrayOf(target.fbo), 0)
            glDeleteTextures(1, intArrayOf(target.id), 0)
        }
        targets.clear()
        framebuffers.forEach { glDeleteFramebuffers(1, intArrayOf(it), 0) }
        framebuffers.clear()
        textures.clear()
        lumaTarget = null
        draws = emptyList()
    }

    private fun destroy() {
        clearTargets()
        timer?.release()
        timer = null
        programs.forEach { glDeleteProgram(it.id) }
        programs.clear()
        network = emptyList()
        glDeleteBuffers(1, vbo, 0)
        glDeleteVertexArrays(1, vao, 0)
        vbo[0] = 0
        vao[0] = 0
    }

    override fun release() {
        try {
            destroy()
        } finally {
            super.release()
        }
    }
}

private const val VERTEX = """#version 300 es
layout(location = 0) in vec2 aPos;
layout(location = 1) in vec2 aTex;
out vec2 vTexCoord;
void main() {
    vTexCoord = aTex;
    gl_Position = vec4(aPos, 0.0, 1.0);
}
"""

private const val PASSTHROUGH = """#version 300 es
precision highp float;
in vec2 vTexCoord;
out vec4 fragColor;
uniform sampler2D uInput;
void main() { fragColor = texture(uInput, vTexCoord); }
"""

private const val HEADER = """#version 300 es
precision highp float;
precision highp sampler2D;
in vec2 vTexCoord;
out vec4 fragColor;
uniform sampler2D uOrig;
const vec3 weights = vec3(0.2126, 0.7152, 0.0722);
"""

private const val LUMA_PRE = HEADER + """
void main() {
    vec4 c = texture(uOrig, vTexCoord);
    fragColor = vec4(dot(c.rgb, weights), 0.0, 0.0, 1.0);
}
"""

private const val LUMA_BLEND = HEADER + """
uniform sampler2D uEnhancedLuma;
uniform float uStrength;
uniform float uPostSharp;
uniform float uSplit;
uniform float uOutputWidth;
uniform vec2 uOutputOffset;
float casLuma(vec2 uv, vec2 texel) {
    float c = texture(uEnhancedLuma, uv).r;
    float n = texture(uEnhancedLuma, uv + vec2(0.0, texel.y)).r;
    float s = texture(uEnhancedLuma, uv - vec2(0.0, texel.y)).r;
    float e = texture(uEnhancedLuma, uv + vec2(texel.x, 0.0)).r;
    float w = texture(uEnhancedLuma, uv - vec2(texel.x, 0.0)).r;
    float lo = min(c, min(min(n, s), min(e, w)));
    float hi = max(c, max(max(n, s), max(e, w)));
    float amp = sqrt(clamp(min(lo, 1.0 - hi) / max(hi, 0.0001), 0.0, 1.0));
    float weight = amp * (-uPostSharp / mix(8.0, 5.0, clamp(uPostSharp, 0.0, 1.0)));
    return clamp((c + weight * (n + s + e + w)) / max(0.0001, 1.0 + 4.0 * weight), 0.0, 1.0);
}
void main() {
    vec3 orig = texture(uOrig, vTexCoord).rgb;
    float y = dot(orig, weights);
    float cb = (orig.b - y) / 1.8556;
    float cr = (orig.r - y) / 1.5748;
    vec2 enhancedCoord = vTexCoord - uOutputOffset / vec2(textureSize(uEnhancedLuma, 0));
    vec2 enhancedTexel = 1.0 / vec2(textureSize(uEnhancedLuma, 0));
    float yHi = uPostSharp > 0.0 ? casLuma(enhancedCoord, enhancedTexel) : texture(uEnhancedLuma, enhancedCoord).r;
    vec3 rgb = vec3(yHi + 1.5748 * cr, yHi - 0.187324 * cb - 0.468124 * cr, yHi + 1.8556 * cb);
    vec3 result = vTexCoord.x < uSplit ? orig : mix(orig, clamp(rgb, 0.0, 1.0), uStrength);
    if (uSplit > 0.0 && abs(vTexCoord.x - uSplit) <= 1.5 / uOutputWidth) {
        float line = dot(result, weights) > 0.5 ? 0.0 : 1.0;
        result = vec3(line);
    }
    fragColor = vec4(result, 1.0);
}
"""

private const val MAIN_BLEND = HEADER + """
uniform sampler2D uEnhancedMain;
uniform float uStrength;
uniform float uPostSharp;
uniform float uSplit;
uniform float uOutputWidth;
uniform vec2 uOutputOffset;
vec3 casMain(vec2 uv, vec2 texel) {
    vec3 c = texture(uEnhancedMain, uv).rgb;
    vec3 n = texture(uEnhancedMain, uv + vec2(0.0, texel.y)).rgb;
    vec3 s = texture(uEnhancedMain, uv - vec2(0.0, texel.y)).rgb;
    vec3 e = texture(uEnhancedMain, uv + vec2(texel.x, 0.0)).rgb;
    vec3 w = texture(uEnhancedMain, uv - vec2(texel.x, 0.0)).rgb;
    vec3 lo = min(c, min(min(n, s), min(e, w)));
    vec3 hi = max(c, max(max(n, s), max(e, w)));
    vec3 amp = sqrt(clamp(min(lo, vec3(1.0) - hi) / max(hi, vec3(0.0001)), 0.0, 1.0));
    vec3 weight = amp * (-uPostSharp / mix(8.0, 5.0, clamp(uPostSharp, 0.0, 1.0)));
    return clamp((c + weight * (n + s + e + w)) / max(vec3(0.0001), vec3(1.0) + 4.0 * weight), 0.0, 1.0);
}
void main() {
    vec3 orig = texture(uOrig, vTexCoord).rgb;
    vec2 enhancedCoord = vTexCoord - uOutputOffset / vec2(textureSize(uEnhancedMain, 0));
    // A wider, still edge-adaptive CAS pass helps preserve Anime4K detail after
    // the 2x intermediate is downsampled to the screen's display size.
    vec2 enhancedTexel = 1.5 / vec2(textureSize(uEnhancedMain, 0));
    vec3 enhanced = uPostSharp > 0.0 ? casMain(enhancedCoord, enhancedTexel) : texture(uEnhancedMain, enhancedCoord).rgb;
    vec3 result = vTexCoord.x < uSplit ? orig : mix(orig, clamp(enhanced, 0.0, 1.0), uStrength);
    if (uSplit > 0.0 && abs(vTexCoord.x - uSplit) <= 1.5 / uOutputWidth) {
        float line = dot(result, weights) > 0.5 ? 0.0 : 1.0;
        result = vec3(line);
    }
    fragColor = vec4(result, 1.0);
}
"""
