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
import com.rcplayer.app.core.model.AiHookTarget
import com.rcplayer.app.core.model.AiModelSpec
import java.nio.ByteBuffer
import java.nio.ByteOrder

@UnstableApi
class MpvMultiPassGlEffect(
    val modelSpec: AiModelSpec,
    private val parsedShader: ParsedMpvShader,
    private val strengthProvider: () -> Float,
    private val onRuntimeError: (String) -> Unit = {},
    private val splitProvider: () -> Float = { 0f },
    internal val onFirstFrameDrawn: (() -> Unit)? = null,
) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram =
        MpvMultiPassShaderProgram(
            useHdr = useHdr,
            shader = parsedShader,
            strengthProvider = strengthProvider,
            splitProvider = splitProvider,
            onRuntimeError = onRuntimeError,
            onFirstFrameDrawn = onFirstFrameDrawn,
        )
}

// Keep a texture live through the draw that last samples it, including in-place named updates.
internal fun ParsedMpvShader.targetSlots(): List<Int> {
    val lastRead = mutableMapOf<String, Int>()
    for (pass in passes) for (name in pass.binds) lastRead[name] = pass.index
    lastRead[hookTarget.name] = passes.size
    val live = mutableMapOf<String, Int>()
    val scales = mutableListOf<Pair<Int, Int>>()
    return passes.map { pass ->
        live.keys.removeAll { lastRead.getOrDefault(it, -1) < pass.index }
        val scale = pass.widthScale to pass.heightScale
        val slot = scales.indices.firstOrNull { scales[it] == scale && it !in live.values }
            ?: scales.size.also { scales.add(scale) }
        live[pass.saveAs] = slot
        slot
    }
}

private data class GlTexture(val id: Int, val width: Int, val height: Int, val fbo: Int = 0)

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
    private lateinit var input: Size
    private lateinit var output: Size
    private lateinit var blend: GlProgramHandle
    private var prePass: GlProgramHandle? = null
    private var lumaTarget: GlTexture? = null
    private var neural = emptyList<GlProgramHandle>()
    private var destinations = emptyList<GlTexture>()
    private var firstFrameNotified = false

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
            MpvShaderParser.estimateIntermediateAllocationBytes(inputWidth, inputHeight, shader)
            val (width, height) = MpvShaderParser.computeOutputDimensionsForScales(
                inputWidth, inputHeight, shader.outputWidthScale, shader.outputHeightScale,
            )
            output = Size(width, height)
            if (programs.isEmpty()) {
                createQuad()
                if (luma) prePass = link(LUMA_PRE)
                neural = shader.passes.map { link(it.glEs300FragmentSource) }
                blend = link(if (luma) LUMA_BLEND else MAIN_BLEND)
            }
            if (luma) lumaTarget = allocate(inputWidth, inputHeight)
            val pool = mutableMapOf<Int, GlTexture>()
            destinations = shader.targetSlots().mapIndexed { index, slot ->
                val pass = shader.passes[index]
                pool.getOrPut(slot) {
                    val dimensions = MpvShaderParser.computeOutputDimensionsForScales(
                        inputWidth, inputHeight, pass.widthScale, pass.heightScale,
                    )
                    allocate(dimensions.first, dimensions.second)
                }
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
        checked {
            val savedFbo = integer(GL_FRAMEBUFFER_BINDING)
            glGetIntegerv(GL_VIEWPORT, viewportState, 0)
            val savedActiveTex = integer(GL_ACTIVE_TEXTURE)
            val original = GlTexture(inputTexId, input.width, input.height)
            val destination = GlTexture(0, output.width, output.height, savedFbo)
            var maxUsedUnits = 2
            glBindVertexArray(vao[0])
            try {
                textures.clear()
                textures["MAIN"] = original
                prePass?.let { program ->
                    val target = checkNotNull(lumaTarget)
                    draw(program, target) { bind("uOrig", 0, original) }
                    textures["LUMA"] = target
                }
                for (pass in shader.passes) {
                    val target = destinations[pass.index]
                    if (pass.binds.size > maxUsedUnits) maxUsedUnits = pass.binds.size
                    // Unbind texture units before switching FBO target to avoid driver feedback warnings.
                    unbindTextureUnits(maxUsedUnits)
                    draw(neural[pass.index], target) {
                        pass.binds.forEachIndexed { unit, name ->
                            val source = checkNotNull(textures[name]) { "Missing $name in pass ${pass.index}" }
                            check(source.id != target.id) { "Texture feedback in ${pass.description}" }
                            bind("u_$name", unit, source, dimensions = true)
                        }
                    }
                    textures[pass.saveAs] = target
                }
                unbindTextureUnits(maxUsedUnits)
                draw(blend, destination) {
                    bind("uOrig", 0, original)
                    bind(if (luma) "uEnhancedLuma" else "uEnhancedMain", 1, textures.getValue(shader.hookTarget.name))
                    glUniform1f(location("uStrength"), strengthProvider().coerceIn(0f, 1f))
                    glUniform1f(location("uSplit"), splitProvider().let { if (it.isFinite()) it.coerceIn(0f, 1f) else 0f })
                    glUniform1f(location("uOutputWidth"), output.width.toFloat())
                    glUniform2f(location("uOutputOffset"), shader.outputOffsetX, shader.outputOffsetY)
                }
                GlUtil.checkGlError()
            } finally {
                unbindTextureUnits(maxUsedUnits)
                glBindFramebuffer(GL_FRAMEBUFFER, savedFbo)
                glViewport(viewportState[0], viewportState[1], viewportState[2], viewportState[3])
                glBindVertexArray(0)
                glActiveTexture(savedActiveTex)
                glUseProgram(0)
            }
        }
        if (!firstFrameNotified) {
            firstFrameNotified = true
            onFirstFrameDrawn?.invoke()
        }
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

    private fun allocate(width: Int, height: Int): GlTexture {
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
        check(tryAttach(GL_RGBA16F, GL_HALF_FLOAT)) {
            "RGBA16F color-renderable targets are unavailable for ${width}x$height; " +
                "neural shader processing requires float intermediates to preserve signed values"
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

    private fun link(fragment: String): GlProgramHandle {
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
        attach(GL_VERTEX_SHADER, VERTEX)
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
        textures.clear()
        lumaTarget = null
        destinations = emptyList()
    }

    private fun destroy() {
        clearTargets()
        programs.forEach { glDeleteProgram(it.id) }
        programs.clear()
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
uniform float uSplit;
uniform float uOutputWidth;
uniform vec2 uOutputOffset;
void main() {
    vec3 orig = texture(uOrig, vTexCoord).rgb;
    float y = dot(orig, weights);
    float cb = (orig.b - y) / 1.8556;
    float cr = (orig.r - y) / 1.5748;
    vec2 enhancedCoord = vTexCoord - uOutputOffset / vec2(textureSize(uEnhancedLuma, 0));
    float yHi = texture(uEnhancedLuma, enhancedCoord).r;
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
uniform float uSplit;
uniform float uOutputWidth;
uniform vec2 uOutputOffset;
void main() {
    vec3 orig = texture(uOrig, vTexCoord).rgb;
    vec2 enhancedCoord = vTexCoord - uOutputOffset / vec2(textureSize(uEnhancedMain, 0));
    vec3 enhanced = texture(uEnhancedMain, enhancedCoord).rgb;
    vec3 result = vTexCoord.x < uSplit ? orig : mix(orig, clamp(enhanced, 0.0, 1.0), uStrength);
    if (uSplit > 0.0 && abs(vTexCoord.x - uSplit) <= 1.5 / uOutputWidth) {
        float line = dot(result, weights) > 0.5 ? 0.0 : 1.0;
        result = vec3(line);
    }
    fragColor = vec4(result, 1.0);
}
"""
