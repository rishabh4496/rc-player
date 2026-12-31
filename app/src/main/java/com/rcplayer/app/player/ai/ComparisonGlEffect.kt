@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.rcplayer.app.player.ai

import android.content.Context
import android.opengl.GLES30.*
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import com.rcplayer.app.core.model.ComparisonRenderState
import java.nio.ByteBuffer
import java.nio.ByteOrder

class SharedRawFrameHolder {
    @Volatile var textureId: Int = 0
    @Volatile var width: Int = 0
    @Volatile var height: Int = 0
    @Volatile var presentationTimeUs: Long = Long.MIN_VALUE

    fun clear() {
        textureId = 0
        width = 0
        height = 0
        presentationTimeUs = Long.MIN_VALUE
    }
}

class RawFrameCaptureGlEffect(
    private val holder: SharedRawFrameHolder,
) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram =
        RawFrameCaptureProgram(holder, useHdr)
}

class ComparisonGlEffect(
    private val holder: SharedRawFrameHolder,
    private val stateProvider: () -> ComparisonRenderState,
    private val casSharpnessProvider: () -> Float = { 0.45f },
    private val onShaderPassMs: ((Float) -> Unit)? = null,
) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram =
        ComparisonShaderProgram(holder, stateProvider, casSharpnessProvider, onShaderPassMs, useHdr)
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private class RawFrameCaptureProgram(
    private val holder: SharedRawFrameHolder,
    private val useHdr: Boolean,
) : BaseGlShaderProgram(useHdr, 1) {
    private val vao = IntArray(1)
    private val vbo = IntArray(1)
    private val captureTexture = IntArray(1)
    private val captureFbo = IntArray(1)
    private val viewport = IntArray(4)
    private val integer = IntArray(1)
    private var program = 0
    private var width = 0
    private var height = 0
    private var sampler = -1

    private inline fun <T> checked(block: () -> T): T = try {
        block()
    } catch (error: Exception) {
        throw VideoFrameProcessingException.from(error)
    }

    override fun configure(inputWidth: Int, inputHeight: Int): Size = checked {
        require(inputWidth > 0 && inputHeight > 0) { "Invalid raw frame size ${inputWidth}x$inputHeight" }
        val savedFbo = getInteger(GL_FRAMEBUFFER_BINDING)
        val savedActiveTexture = getInteger(GL_ACTIVE_TEXTURE)
        glActiveTexture(GL_TEXTURE0)
        val savedTexture = getInteger(GL_TEXTURE_BINDING_2D)
        try {
            ensureResources(inputWidth, inputHeight)
            GlUtil.checkGlError()
        } finally {
            glBindFramebuffer(GL_FRAMEBUFFER, savedFbo)
            glActiveTexture(GL_TEXTURE0)
            glBindTexture(GL_TEXTURE_2D, savedTexture)
            glActiveTexture(savedActiveTexture)
        }
        Size(inputWidth, inputHeight)
    }

    private fun ensureResources(newWidth: Int, newHeight: Int) {
        if (width == newWidth && height == newHeight && program != 0) return
        deleteCaptureTexture()
        width = newWidth
        height = newHeight
        glGenTextures(1, captureTexture, 0)
        glBindTexture(GL_TEXTURE_2D, captureTexture[0])
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
        glGenFramebuffers(1, captureFbo, 0)
        glBindFramebuffer(GL_FRAMEBUFFER, captureFbo[0])
        fun tryAttach(internalFormat: Int, type: Int): Boolean {
            while (glGetError() != GL_NO_ERROR) Unit
            glTexImage2D(GL_TEXTURE_2D, 0, internalFormat, width, height, 0, GL_RGBA, type, null)
            glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, captureTexture[0], 0)
            var valid = true
            while (true) {
                val error = glGetError()
                if (error == GL_NO_ERROR) break
                valid = false
            }
            return valid && glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE
        }
        val extensions = glGetString(GL_EXTENSIONS).orEmpty()
        val canRenderFloat = "GL_EXT_color_buffer_float" in extensions ||
            "GL_EXT_color_buffer_half_float" in extensions
        val floatAttached = useHdr && canRenderFloat && tryAttach(GL_RGBA16F, GL_HALF_FLOAT)
        check(floatAttached || tryAttach(GL_RGBA8, GL_UNSIGNED_BYTE)) {
            "Could not allocate the raw comparison frame texture"
        }
        if (vao[0] == 0) createQuad(vao, vbo)
        if (program == 0) {
            program = link(COPY_FRAGMENT)
            sampler = glGetUniformLocation(program, "uInput")
            check(sampler >= 0) { "Raw capture shader is missing its input sampler" }
        }
        holder.textureId = captureTexture[0]
        holder.width = width
        holder.height = height
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) = checked {
        val savedFbo = getInteger(GL_FRAMEBUFFER_BINDING)
        val savedActiveTexture = getInteger(GL_ACTIVE_TEXTURE)
        glGetIntegerv(GL_VIEWPORT, viewport, 0)
        try {
            glBindVertexArray(vao[0])
            glBindFramebuffer(GL_FRAMEBUFFER, captureFbo[0])
            glViewport(0, 0, width, height)
            drawCopy(inputTexId)
            holder.textureId = captureTexture[0]
            holder.width = width
            holder.height = height
            holder.presentationTimeUs = presentationTimeUs

            glBindFramebuffer(GL_FRAMEBUFFER, savedFbo)
            glViewport(viewport[0], viewport[1], viewport[2], viewport[3])
            drawCopy(inputTexId)
            GlUtil.checkGlError()
        } finally {
            glActiveTexture(GL_TEXTURE0)
            glBindTexture(GL_TEXTURE_2D, 0)
            glBindFramebuffer(GL_FRAMEBUFFER, savedFbo)
            glViewport(viewport[0], viewport[1], viewport[2], viewport[3])
            glBindVertexArray(0)
            glUseProgram(0)
            glActiveTexture(savedActiveTexture)
        }
    }

    private fun drawCopy(inputTexId: Int) {
        glUseProgram(program)
        glActiveTexture(GL_TEXTURE0)
        glBindTexture(GL_TEXTURE_2D, inputTexId)
        glUniform1i(sampler, 0)
        glDrawArrays(GL_TRIANGLE_STRIP, 0, 4)
    }

    private fun getInteger(name: Int): Int {
        glGetIntegerv(name, integer, 0)
        return integer[0]
    }

    private fun deleteCaptureTexture() {
        val oldId = captureTexture[0]
        if (oldId != 0) {
            if (holder.textureId == oldId) holder.clear()
            glDeleteTextures(1, captureTexture, 0)
            captureTexture[0] = 0
        }
        if (captureFbo[0] != 0) glDeleteFramebuffers(1, captureFbo, 0)
        captureFbo[0] = 0
    }

    override fun release() {
        try {
            deleteCaptureTexture()
            if (program != 0) glDeleteProgram(program)
            if (vbo[0] != 0) glDeleteBuffers(1, vbo, 0)
            if (vao[0] != 0) glDeleteVertexArrays(1, vao, 0)
            program = 0
            vbo[0] = 0
            vao[0] = 0
        } finally {
            super.release()
        }
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private class ComparisonShaderProgram(
    private val holder: SharedRawFrameHolder,
    private val stateProvider: () -> ComparisonRenderState,
    private val casSharpnessProvider: () -> Float,
    private val onShaderPassMs: ((Float) -> Unit)?,
    useHdr: Boolean,
) : BaseGlShaderProgram(useHdr, 1) {
    private val vao = IntArray(1)
    private val vbo = IntArray(1)
    private val viewport = IntArray(4)
    private val integer = IntArray(1)
    private val uniformLocations = mutableMapOf<String, Int>()
    private var program = 0
    private var input = Size(0, 0)
    private var frameCount = 0
    private var smoothedPassMs = 0f

    private inline fun <T> checked(block: () -> T): T = try {
        block()
    } catch (error: Exception) {
        throw VideoFrameProcessingException.from(error)
    }

    override fun configure(inputWidth: Int, inputHeight: Int): Size = checked {
        require(inputWidth > 0 && inputHeight > 0) { "Invalid comparison frame size ${inputWidth}x$inputHeight" }
        input = Size(inputWidth, inputHeight)
        if (program == 0) {
            createQuad(vao, vbo)
            program = link(COMPARISON_FRAGMENT)
        }
        input
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) = checked {
        val state = stateProvider()
        val rawId = holder.textureId
        val rawWidth = holder.width
        val rawHeight = holder.height
        val hasRaw = rawId != 0 && rawWidth > 0 && rawHeight > 0
        val savedFbo = getInteger(GL_FRAMEBUFFER_BINDING)
        val savedActiveTexture = getInteger(GL_ACTIVE_TEXTURE)
        glGetIntegerv(GL_VIEWPORT, viewport, 0)
        try {
            glBindVertexArray(vao[0])
            glUseProgram(program)
            bindTexture("uEnhanced", 0, inputTexId)
            bindTexture("uRaw", 1, if (hasRaw) rawId else inputTexId)
            uniform2f("uEnhancedSize", input.width.toFloat(), input.height.toFloat())
            uniform2f("uRawSize", if (hasRaw) rawWidth.toFloat() else input.width.toFloat(), if (hasRaw) rawHeight.toFloat() else input.height.toFloat())
            uniform2f("uOutputSize", viewport[2].toFloat(), viewport[3].toFloat())
            uniform1i("uMode", state.mode.ordinal)
            uniform1i("uRawValid", if (hasRaw) 1 else 0)
            uniform1i("uScrollVertical", if (state.scrollVertical) 1 else 0)
            uniform1f("uDividerX", finiteUnit(state.dividerX).coerceIn(0.0001f, 0.9999f))
            uniform1f("uDividerY", finiteUnit(state.dividerY).coerceIn(0.0001f, 0.9999f))
            uniform1f("uZoom", state.zoomScale.takeIf { it.isFinite() }?.coerceIn(1f, 4f) ?: 1f)
            uniform2f("uPan", finitePan(state.panX), finitePan(state.panY))
            uniform1f("uSharpness", casSharpnessProvider().let { if (it.isFinite()) it.coerceIn(0f, 1f) else 0f })

            val startNs = System.nanoTime()
            glDrawArrays(GL_TRIANGLE_STRIP, 0, 4)
            val elapsedMs = (System.nanoTime() - startNs) / 1_000_000f
            frameCount++
            smoothedPassMs = if (frameCount == 1) elapsedMs else smoothedPassMs * 0.8f + elapsedMs * 0.2f
            if (frameCount % TIMING_REPORT_INTERVAL == 0) onShaderPassMs?.invoke(smoothedPassMs)
            GlUtil.checkGlError()
        } finally {
            glActiveTexture(GL_TEXTURE0)
            glBindTexture(GL_TEXTURE_2D, 0)
            glActiveTexture(GL_TEXTURE1)
            glBindTexture(GL_TEXTURE_2D, 0)
            glActiveTexture(GL_TEXTURE0)
            glBindFramebuffer(GL_FRAMEBUFFER, savedFbo)
            glViewport(viewport[0], viewport[1], viewport[2], viewport[3])
            glBindVertexArray(0)
            glUseProgram(0)
            glActiveTexture(savedActiveTexture)
        }
    }

    private fun bindTexture(name: String, unit: Int, texture: Int) {
        glActiveTexture(GL_TEXTURE0 + unit)
        glBindTexture(GL_TEXTURE_2D, texture)
        glUniform1i(location(name), unit)
    }

    private fun location(name: String): Int = uniformLocations.getOrPut(name) { glGetUniformLocation(program, name) }
    private fun uniform1f(name: String, value: Float) = glUniform1f(location(name), value)
    private fun uniform1i(name: String, value: Int) = glUniform1i(location(name), value)
    private fun uniform2f(name: String, x: Float, y: Float) = glUniform2f(location(name), x, y)

    private fun getInteger(name: Int): Int {
        glGetIntegerv(name, integer, 0)
        return integer[0]
    }

    override fun release() {
        try {
            if (program != 0) glDeleteProgram(program)
            if (vbo[0] != 0) glDeleteBuffers(1, vbo, 0)
            if (vao[0] != 0) glDeleteVertexArrays(1, vao, 0)
            program = 0
            vbo[0] = 0
            vao[0] = 0
        } finally {
            super.release()
        }
    }
}

internal enum class ComparisonSource { ORIGINAL, ENHANCED }
internal enum class ComparisonQuadrant { TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT }
internal data class ComparisonUv(val u: Float, val v: Float)
internal data class ComparisonUvMapping(val source: ComparisonSource, val uv: ComparisonUv?)
internal data class ComparisonQuadMapping(val quadrant: ComparisonQuadrant, val uv: ComparisonUv)

/** Geometry independent of GLES, used by the shader contract tests. */
internal object ComparisonGeometry {
    fun splitSource(u: Float, dividerX: Float): ComparisonSource =
        if (u < finiteUnit(dividerX)) ComparisonSource.ORIGINAL else ComparisonSource.ENHANCED

    fun split(u: Float, v: Float, dividerX: Float): ComparisonUvMapping =
        ComparisonUvMapping(splitSource(u, dividerX), ComparisonUv(u, v))

    fun sideBySide(
        u: Float,
        v: Float,
        sourceWidth: Int,
        sourceHeight: Int,
        outputWidth: Int,
        outputHeight: Int,
    ): ComparisonUvMapping {
        require(sourceWidth > 0 && sourceHeight > 0 && outputWidth > 0 && outputHeight > 0)
        val source = if (u < 0.5f) ComparisonSource.ORIGINAL else ComparisonSource.ENHANCED
        val localU = if (source == ComparisonSource.ORIGINAL) u * 2f else (u - 0.5f) * 2f
        val viewAspect = outputWidth.toFloat() * 0.5f / outputHeight
        val sourceAspect = sourceWidth.toFloat() / sourceHeight
        val visibleWidth = minOf(1f, viewAspect / sourceAspect)
        val visibleHeight = minOf(1f, sourceAspect / viewAspect)
        val sourceU = (localU - (1f - visibleWidth) * 0.5f) / visibleWidth
        val sourceV = (v - (1f - visibleHeight) * 0.5f) / visibleHeight
        val uv = if (sourceU in 0f..1f && sourceV in 0f..1f) ComparisonUv(sourceU, sourceV) else null
        return ComparisonUvMapping(source, uv)
    }

    fun scrollSource(u: Float, v: Float, dividerX: Float, dividerY: Float, vertical: Boolean): ComparisonSource =
        if (if (vertical) v < finiteUnit(dividerY) else u < finiteUnit(dividerX)) {
            ComparisonSource.ORIGINAL
        } else {
            ComparisonSource.ENHANCED
        }

    fun scroll(
        u: Float,
        v: Float,
        dividerX: Float,
        dividerY: Float,
        vertical: Boolean,
        zoomScale: Float = 1f,
        panX: Float = 0f,
        panY: Float = 0f,
    ): ComparisonUvMapping {
        val zoom = zoomScale.takeIf { it.isFinite() }?.coerceIn(1f, 4f) ?: 1f
        val xPan = panX.takeIf { it.isFinite() }?.coerceIn(-0.75f, 0.75f) ?: 0f
        val yPan = panY.takeIf { it.isFinite() }?.coerceIn(-0.75f, 0.75f) ?: 0f
        val mapped = ComparisonUv(
            (((u - 0.5f) / zoom) + 0.5f + xPan).coerceIn(0f, 1f),
            (((v - 0.5f) / zoom) + 0.5f + yPan).coerceIn(0f, 1f),
        )
        return ComparisonUvMapping(scrollSource(u, v, dividerX, dividerY, vertical), mapped)
    }

    fun quad(u: Float, v: Float, dividerX: Float, dividerY: Float): ComparisonQuadMapping {
        val x = finiteUnit(dividerX).coerceIn(0.0001f, 0.9999f)
        val y = finiteUnit(dividerY).coerceIn(0.0001f, 0.9999f)
        val left = u < x
        val top = v >= y
        val localU = if (left) u / x else (u - x) / (1f - x)
        val localV = if (top) (v - y) / (1f - y) else v / y
        val quadrant = when {
            top && left -> ComparisonQuadrant.TOP_LEFT
            top -> ComparisonQuadrant.TOP_RIGHT
            left -> ComparisonQuadrant.BOTTOM_LEFT
            else -> ComparisonQuadrant.BOTTOM_RIGHT
        }
        return ComparisonQuadMapping(quadrant, ComparisonUv(localU.coerceIn(0f, 1f), localV.coerceIn(0f, 1f)))
    }

    private fun finiteUnit(value: Float) = if (value.isFinite()) value.coerceIn(0f, 1f) else 0.5f
}

private fun finiteUnit(value: Float) = if (value.isFinite()) value.coerceIn(0f, 1f) else 0.5f
private fun finitePan(value: Float) = if (value.isFinite()) value.coerceIn(-0.75f, 0.75f) else 0f

private fun createQuad(vao: IntArray, vbo: IntArray) {
    val vertices = floatArrayOf(
        -1f, -1f, 0f, 0f, 1f, -1f, 1f, 0f,
        -1f, 1f, 0f, 1f, 1f, 1f, 1f, 1f,
    )
    val buffer = ByteBuffer.allocateDirect(vertices.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
    buffer.put(vertices).rewind()
    glGenVertexArrays(1, vao, 0)
    glBindVertexArray(vao[0])
    glGenBuffers(1, vbo, 0)
    glBindBuffer(GL_ARRAY_BUFFER, vbo[0])
    glBufferData(GL_ARRAY_BUFFER, vertices.size * 4, buffer, GL_STATIC_DRAW)
    for (index in 0..1) {
        glEnableVertexAttribArray(index)
        glVertexAttribPointer(index, 2, GL_FLOAT, false, 16, index * 8)
    }
    glBindBuffer(GL_ARRAY_BUFFER, 0)
    glBindVertexArray(0)
}

private fun link(fragmentSource: String): Int {
    val program = glCreateProgram()
    try {
        val status = IntArray(1)
        fun attach(type: Int, source: String) {
            val shader = glCreateShader(type)
            try {
                glShaderSource(shader, source)
                glCompileShader(shader)
                glGetShaderiv(shader, GL_COMPILE_STATUS, status, 0)
                check(status[0] == GL_TRUE) { "Comparison shader compilation failed: ${glGetShaderInfoLog(shader)}" }
                glAttachShader(program, shader)
            } finally {
                glDeleteShader(shader)
            }
        }
        attach(GL_VERTEX_SHADER, COMPARISON_VERTEX)
        attach(GL_FRAGMENT_SHADER, fragmentSource)
        glLinkProgram(program)
        glGetProgramiv(program, GL_LINK_STATUS, status, 0)
        check(status[0] == GL_TRUE) { "Comparison shader link failed: ${glGetProgramInfoLog(program)}" }
        return program
    } catch (error: Exception) {
        glDeleteProgram(program)
        throw error
    }
}

private const val TIMING_REPORT_INTERVAL = 15
private const val COPY_FRAGMENT = """#version 300 es
precision highp float;
in vec2 vTexCoord;
out vec4 fragColor;
uniform sampler2D uInput;
void main() { fragColor = texture(uInput, vTexCoord); }
"""

private const val COMPARISON_VERTEX = """#version 300 es
layout(location = 0) in vec2 aPos;
layout(location = 1) in vec2 aTex;
out vec2 vTexCoord;
void main() { vTexCoord = aTex; gl_Position = vec4(aPos, 0.0, 1.0); }
"""

private const val COMPARISON_FRAGMENT = """#version 300 es
precision highp float;
precision highp int;
in vec2 vTexCoord;
out vec4 fragColor;
uniform sampler2D uRaw;
uniform sampler2D uEnhanced;
uniform vec2 uRawSize;
uniform vec2 uEnhancedSize;
uniform vec2 uOutputSize;
uniform int uMode;
uniform int uRawValid;
uniform int uScrollVertical;
uniform float uDividerX;
uniform float uDividerY;
uniform float uZoom;
uniform vec2 uPan;
uniform float uSharpness;
const int MODE_OFF = 0;
const int MODE_SPLIT = 1;
const int MODE_SIDE_BY_SIDE = 2;
const int MODE_SCROLL = 3;
const int MODE_QUAD = 4;
const vec3 LUMA = vec3(0.2126, 0.7152, 0.0722);

vec2 synchronizedUv(vec2 uv) {
    return clamp((uv - vec2(0.5)) / max(uZoom, 1.0) + vec2(0.5) + uPan, vec2(0.0), vec2(1.0));
}
vec3 rawAt(vec2 uv) { return texture(uRaw, clamp(uv, 0.0, 1.0)).rgb; }
vec3 enhancedAt(vec2 uv) { return texture(uEnhanced, clamp(uv, 0.0, 1.0)).rgb; }
bool fitUv(vec2 local, vec2 frameSize, vec2 viewportSize, out vec2 uv) {
    float imageAspect = frameSize.x / max(frameSize.y, 1.0);
    float viewportAspect = viewportSize.x / max(viewportSize.y, 1.0);
    vec2 visible = imageAspect > viewportAspect ? vec2(1.0, viewportAspect / imageAspect) : vec2(imageAspect / viewportAspect, 1.0);
    uv = (local - (vec2(1.0) - visible) * 0.5) / visible;
    return !any(lessThan(uv, vec2(0.0))) && !any(greaterThan(uv, vec2(1.0)));
}
vec3 sampleRawFit(vec2 local, vec2 viewportSize) {
    vec2 uv;
    if (!fitUv(local, uRawSize, viewportSize, uv)) return vec3(0.0);
    return rawAt(uv);
}
vec3 sampleEnhancedFit(vec2 local, vec2 viewportSize) {
    vec2 uv;
    if (!fitUv(local, uEnhancedSize, viewportSize, uv)) return vec3(0.0);
    return enhancedAt(uv);
}
vec3 casRaw(vec2 uv) {
    vec2 texel = 1.0 / max(uRawSize, vec2(1.0));
    vec3 c = rawAt(uv);
    vec3 n = rawAt(uv + vec2(0.0, texel.y));
    vec3 s = rawAt(uv - vec2(0.0, texel.y));
    vec3 e = rawAt(uv + vec2(texel.x, 0.0));
    vec3 w = rawAt(uv - vec2(texel.x, 0.0));
    vec3 lo = min(c, min(min(n, s), min(e, w)));
    vec3 hi = max(c, max(max(n, s), max(e, w)));
    vec3 amp = sqrt(clamp(min(lo, vec3(1.0) - hi) / max(hi, vec3(0.0001)), 0.0, 1.0));
    float sharp = clamp(uSharpness, 0.0, 1.0);
    vec3 weight = amp * (-sharp / mix(8.0, 5.0, sharp));
    return clamp((c + weight * (n + s + e + w)) / max(vec3(0.0001), vec3(1.0) + 4.0 * weight), 0.0, 1.0);
}
vec3 vividDetail(vec2 uv) {
    vec2 texel = 1.0 / max(uRawSize, vec2(1.0));
    vec3 c = casRaw(uv);
    vec3 n = rawAt(uv + vec2(0.0, texel.y));
    vec3 s = rawAt(uv - vec2(0.0, texel.y));
    vec3 e = rawAt(uv + vec2(texel.x, 0.0));
    vec3 w = rawAt(uv - vec2(texel.x, 0.0));
    float luma = dot(c, LUMA);
    float local = luma - dot(n + s + e + w, LUMA) * 0.25;
    vec3 color = vec3(luma) + (c - vec3(luma)) * 1.12 + vec3(local * 0.18);
    return clamp(color, 0.0, 1.0);
}
vec3 dividerColor(vec3 color, float distancePx) {
    float coverage = 1.0 - smoothstep(0.65, 1.65, distancePx);
    float ink = dot(color, LUMA) > 0.45 ? 0.0 : 1.0;
    return mix(color, vec3(ink), coverage);
}
void main() {
    vec2 uv = vTexCoord;
    vec3 color = enhancedAt(uv);
    if (uMode == MODE_SPLIT && uRawValid == 1) {
        color = uv.x < uDividerX ? rawAt(uv) : enhancedAt(uv);
        color = dividerColor(color, abs(uv.x - uDividerX) * uOutputSize.x);
    } else if (uMode == MODE_SIDE_BY_SIDE) {
        if (uv.x < 0.5) color = sampleRawFit(vec2(uv.x * 2.0, uv.y), vec2(uOutputSize.x * 0.5, uOutputSize.y));
        else color = sampleEnhancedFit(vec2((uv.x - 0.5) * 2.0, uv.y), vec2(uOutputSize.x * 0.5, uOutputSize.y));
        color = dividerColor(color, abs(uv.x - 0.5) * uOutputSize.x);
    } else if (uMode == MODE_SCROLL && uRawValid == 1) {
        vec2 zoomUv = synchronizedUv(uv);
        bool originalSide = uScrollVertical == 1 ? uv.y < uDividerY : uv.x < uDividerX;
        color = originalSide ? rawAt(zoomUv) : enhancedAt(zoomUv);
        float distancePx = uScrollVertical == 1 ? abs(uv.y - uDividerY) * uOutputSize.y : abs(uv.x - uDividerX) * uOutputSize.x;
        color = dividerColor(color, distancePx);
    } else if (uMode == MODE_QUAD) {
        bool left = uv.x < uDividerX;
        bool top = uv.y >= uDividerY;
        vec2 cellUv = vec2(left ? uv.x / max(uDividerX, 0.0001) : (uv.x - uDividerX) / max(1.0 - uDividerX, 0.0001),
            top ? (uv.y - uDividerY) / max(1.0 - uDividerY, 0.0001) : uv.y / max(uDividerY, 0.0001));
        vec2 cellSize = vec2(uOutputSize.x * (left ? uDividerX : 1.0 - uDividerX), uOutputSize.y * (top ? 1.0 - uDividerY : uDividerY));
        if (top && left) color = sampleRawFit(cellUv, cellSize);
        else if (top) {
            vec2 rawCellUv;
            color = fitUv(cellUv, uRawSize, cellSize, rawCellUv) ? casRaw(rawCellUv) : vec3(0.0);
        } else if (left) {
            vec2 rawCellUv;
            color = fitUv(cellUv, uRawSize, cellSize, rawCellUv) ? vividDetail(rawCellUv) : vec3(0.0);
        } else color = sampleEnhancedFit(cellUv, cellSize);
        color = dividerColor(color, min(abs(uv.x - uDividerX) * uOutputSize.x, abs(uv.y - uDividerY) * uOutputSize.y));
    }
    fragColor = vec4(color, 1.0);
}
"""
