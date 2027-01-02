/*
 * Snapdragon Game Super Resolution v1 shader portions adapted from
 * SnapdragonGameStudios/snapdragon-gsr, sgsr/v1/include/glsl/sgsr1_shader_mobile.frag.
 * Copyright (c) 2025, Qualcomm Innovation Center, Inc. All rights reserved.
 * SPDX-License-Identifier: BSD-3-Clause
 *
 * Redistribution and use in source and binary forms, with or without
 * modification, are permitted provided that the following conditions are met:
 * 1. Redistributions of source code must retain the above copyright notice,
 *    this list of conditions and the following disclaimer.
 * 2. Redistributions in binary form must reproduce the above copyright notice,
 *    this list of conditions and the following disclaimer in the documentation
 *    and/or other materials provided with the distribution.
 * 3. Neither the name of the copyright holder nor the names of its contributors
 *    may be used to endorse or promote products derived from this software
 *    without specific prior written permission.
 * THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS"
 * AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE
 * IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE
 * ARE DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT HOLDER OR CONTRIBUTORS BE
 * LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR
 * CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF
 * SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA, OR PROFITS; OR BUSINESS
 * INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF LIABILITY, WHETHER IN
 * CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE)
 * ARISING IN ANY WAY OUT OF THE USE OF THIS SOFTWARE, EVEN IF ADVISED OF THE
 * POSSIBILITY OF SUCH DAMAGE.
 *
 * AMD FidelityFX Contrast Adaptive Sharpening portions adapted from
 * GPUOpen-Effects/FidelityFX-CAS, ffx-cas/ffx_cas.h.
 * Copyright (c) 2017-2019 Advanced Micro Devices, Inc. All rights reserved.
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 * The above copyright notice and this permission notice shall be included in
 * all copies or substantial portions of the Software.
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN
 * THE SOFTWARE.
 */

@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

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
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

internal const val DEFAULT_GSR_SHARPNESS = 0.70f
internal const val COMBINED_GSR_MIN_SHARPNESS = 0.45f
internal const val COMBINED_CAS_SCALE = 0.75f

internal data class EnhancePassSharpness(
    val gsrSharpness: Float,
    val casSharpness: Float,
)

internal fun resolveEnhancePassSharpness(
    upscale: Boolean,
    casSharpness: Float,
    useHdr: Boolean = false,
    gsrBaseSharpness: Float = DEFAULT_GSR_SHARPNESS,
): EnhancePassSharpness {
    val rawCas = if (useHdr) 0f else casSharpness.finiteUnit()
    if (!upscale) {
        return EnhancePassSharpness(gsrSharpness = 0f, casSharpness = rawCas)
    }
    val baseGsr = gsrBaseSharpness.finiteUnit()
    val balancedGsr = if (rawCas > 0f) {
        baseGsr + (minOf(baseGsr, COMBINED_GSR_MIN_SHARPNESS) - baseGsr) * rawCas
    } else {
        baseGsr
    }
    return EnhancePassSharpness(
        gsrSharpness = balancedGsr,
        casSharpness = rawCas * COMBINED_CAS_SCALE,
    )
}

@UnstableApi
class EnhanceEffect(
    private val upscale: Boolean,
    private val sharpness: () -> Float,
    private val vivid: () -> Float,
    private val split: () -> Float,
    private val remaster: () -> Float = { 0f },
    private val gsrSharpness: () -> Float = { DEFAULT_GSR_SHARPNESS },
    private val onRuntimeError: (String) -> Unit = {},
    internal val onFirstFrameDrawn: (() -> Unit)? = null,
    private val casBoostProvider: () -> Float = { 0f },
    private val externalComparisonManaged: Boolean = false,
    private val bypassProvider: () -> Boolean = { false },
) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram =
        EnhanceShaderProgram(
            useHdr = useHdr,
            upscale = upscale,
            sharpnessProvider = sharpness,
            gsrSharpnessProvider = gsrSharpness,
            vividProvider = vivid,
            splitProvider = split,
            remasterProvider = remaster,
            casBoostProvider = casBoostProvider,
            externalComparisonManaged = externalComparisonManaged,
            onRuntimeError = onRuntimeError,
            onFirstFrameDrawn = onFirstFrameDrawn,
            bypassProvider = bypassProvider,
        )
}

internal data class EnhanceDimensions(val width: Int, val height: Int)

internal fun computeEnhanceDimensions(
    inputWidth: Int,
    inputHeight: Int,
    upscale: Boolean,
): EnhanceDimensions {
    require(inputWidth > 0 && inputHeight > 0) { "Input dimensions must be positive" }
    if (!upscale) return EnhanceDimensions(inputWidth, inputHeight)

    val longEdge = maxOf(inputWidth, inputHeight).toDouble()
    val scale = minOf(2.0, 2560.0 / longEdge).coerceAtLeast(1.0)
    return EnhanceDimensions(
        width = (inputWidth * scale).roundToInt().coerceAtLeast(1),
        height = (inputHeight * scale).roundToInt().coerceAtLeast(1),
    )
}

private class EnhanceTexture(var id: Int, var width: Int, var height: Int, var fbo: Int) {
    fun set(id: Int, width: Int, height: Int, fbo: Int): EnhanceTexture {
        this.id = id
        this.width = width
        this.height = height
        this.fbo = fbo
        return this
    }
}
private data class EnhanceProgram(val id: Int) {
    private val locations = mutableMapOf<String, Int>()
    fun location(name: String): Int = locations.getOrPut(name) { glGetUniformLocation(id, name) }
    fun bind(name: String, unit: Int, texture: EnhanceTexture) {
        glActiveTexture(GL_TEXTURE0 + unit)
        glBindTexture(GL_TEXTURE_2D, texture.id)
        glUniform1i(location(name), unit)
    }
}

@UnstableApi
private class EnhanceShaderProgram(
    private val useHdr: Boolean,
    private val upscale: Boolean,
    private val sharpnessProvider: () -> Float,
    private val gsrSharpnessProvider: () -> Float,
    private val vividProvider: () -> Float,
    private val splitProvider: () -> Float,
    private val remasterProvider: () -> Float,
    private val casBoostProvider: () -> Float,
    private val externalComparisonManaged: Boolean,
    private val onRuntimeError: (String) -> Unit = {},
    private val onFirstFrameDrawn: (() -> Unit)? = null,
    private val bypassProvider: () -> Boolean = { false },
) : BaseGlShaderProgram(useHdr, 1) {
    private val vao = IntArray(1)
    private val vbo = IntArray(1)
    // drawFrame is serialized on Media3's GL thread, so these query buffers can be reused.
    private val viewportState = IntArray(4)
    private val integerState = IntArray(1)
    private val originalTexture = EnhanceTexture(0, 0, 0, 0)
    private val destinationTexture = EnhanceTexture(0, 0, 0, 0)
    private val targets = mutableListOf<EnhanceTexture>()
    private var gsrProgram: EnhanceProgram? = null
    private var finishProgram: EnhanceProgram? = null
    private var intermediate: EnhanceTexture? = null
    private lateinit var input: Size
    private lateinit var output: Size
    private var halfFloat = true
    private var firstFrameNotified = false

    private inline fun <T> checked(block: () -> T): T = try {
        block()
    } catch (error: Exception) {
        onRuntimeError(error.message ?: "GPU enhancement processing failed")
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
            val dimensions = computeEnhanceDimensions(inputWidth, inputHeight, upscale)
            output = Size(dimensions.width, dimensions.height)
            if (finishProgram == null) {
                createQuad()
                if (upscale) gsrProgram = link(GSR_FRAGMENT)
                finishProgram = link(FINISH_FRAGMENT)
            }
            if (upscale) intermediate = allocate(output.width, output.height)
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
            val original = originalTexture.set(inputTexId, input.width, input.height, 0)
            val passSharpness = resolveEnhancePassSharpness(
                upscale = upscale,
                casSharpness = sharpnessProvider(),
                useHdr = useHdr,
                gsrBaseSharpness = gsrSharpnessProvider(),
            )
            val vivid = vividProvider().finiteUnit()
            val split = if (externalComparisonManaged) 0f else splitProvider().finiteUnit()
            val casBoost = if (useHdr) 0f else casBoostProvider().finiteUnit() * (if (upscale) 0.35f else 1f)
            val remaster = remasterProvider().finiteUnit()

            glBindVertexArray(vao[0])
            try {
                val source = if (upscale && !bypassProvider()) {
                    val target = checkNotNull(intermediate)
                    draw(gsrProgram ?: error("GSR program is unavailable"), target) {
                        bind("uInput", 0, original)
                        glUniform4f(
                            location("uViewportInfo"),
                            1f / input.width,
                            1f / input.height,
                            input.width.toFloat(),
                            input.height.toFloat(),
                        )
                        glUniform1f(location("uSharpness"), passSharpness.gsrSharpness)
                        glUniform1f(location("uUseHdr"), if (useHdr) 1f else 0f)
                    }
                    target
                } else {
                    original
                }

                draw(checkNotNull(finishProgram), destinationTexture.set(0, output.width, output.height, savedFbo)) {
                    bind("uInput", 0, source)
                    bind("uOriginal", 1, original)
                    glUniform2f(location("uTexelSize"), 1f / source.width, 1f / source.height)
                    glUniform1f(location("uSharpness"), maxOf(passSharpness.casSharpness, casBoost))
                    glUniform1f(location("uVivid"), if (useHdr) 0f else vivid)
                    glUniform1f(location("uRemaster"), if (useHdr) 0f else remaster)
                    glUniform1f(location("uSplit"), split)
                    glUniform1f(location("uOutputWidth"), output.width.toFloat())
                }
                GlUtil.checkGlError()
            } finally {
                unbindTextureUnits(2)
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

    private fun draw(program: EnhanceProgram, target: EnhanceTexture, uniforms: EnhanceProgram.() -> Unit) {
        glBindFramebuffer(GL_FRAMEBUFFER, target.fbo)
        glViewport(0, 0, target.width, target.height)
        glUseProgram(program.id)
        program.uniforms()
        glDrawArrays(GL_TRIANGLE_STRIP, 0, 4)
    }

    private fun allocate(width: Int, height: Int): EnhanceTexture {
        val ids = IntArray(2)
        glGenTextures(1, ids, 0)
        glGenFramebuffers(1, ids, 1)
        val target = EnhanceTexture(ids[0], width, height, ids[1])
        targets.add(target)
        glActiveTexture(GL_TEXTURE0)
        glBindTexture(GL_TEXTURE_2D, target.id)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
        glBindFramebuffer(GL_FRAMEBUFFER, target.fbo)

        fun tryAttach(format: Int, type: Int): Boolean {
            while (glGetError() != GL_NO_ERROR) Unit
            glTexImage2D(GL_TEXTURE_2D, 0, format, width, height, 0, GL_RGBA, type, null)
            glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, target.id, 0)
            var ok = true
            while (true) {
                val error = glGetError()
                if (error == GL_NO_ERROR) break
                ok = false
            }
            return ok && glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE
        }

        if (useHdr && halfFloat && tryAttach(GL_RGBA16F, GL_HALF_FLOAT)) return target
        if (useHdr) halfFloat = false
        check(tryAttach(GL_RGBA8, GL_UNSIGNED_BYTE)) { "Incomplete GPU framebuffer ${width}x$height" }
        GlUtil.checkGlError()
        return target
    }

    private fun createQuad() {
        val data = floatArrayOf(
            -1f, -1f, 0f, 0f,
            1f, -1f, 1f, 0f,
            -1f, 1f, 0f, 1f,
            1f, 1f, 1f, 1f,
        )
        val buffer = ByteBuffer.allocateDirect(data.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        buffer.put(data).rewind()
        glGenVertexArrays(1, vao, 0)
        glBindVertexArray(vao[0])
        glGenBuffers(1, vbo, 0)
        glBindBuffer(GL_ARRAY_BUFFER, vbo[0])
        glBufferData(GL_ARRAY_BUFFER, data.size * 4, buffer, GL_STATIC_DRAW)
        for (index in 0..1) {
            glEnableVertexAttribArray(index)
            glVertexAttribPointer(index, 2, GL_FLOAT, false, 16, index * 8)
        }
        glBindBuffer(GL_ARRAY_BUFFER, 0)
        glBindVertexArray(0)
    }

    private fun link(fragment: String): EnhanceProgram {
        val id = glCreateProgram()
        try {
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
            attach(GL_VERTEX_SHADER, VERTEX_SHADER)
            attach(GL_FRAGMENT_SHADER, fragment)
            glLinkProgram(id)
            glGetProgramiv(id, GL_LINK_STATUS, status, 0)
            check(status[0] == GL_TRUE) { "Shader link failed: ${glGetProgramInfoLog(id)}" }
            return EnhanceProgram(id)
        } catch (error: Exception) {
            glDeleteProgram(id)
            throw error
        }
    }

    private fun integer(key: Int): Int {
        glGetIntegerv(key, integerState, 0)
        return integerState[0]
    }

    private fun unbindTextureUnits(count: Int) {
        for (unit in 0 until count) {
            glActiveTexture(GL_TEXTURE0 + unit)
            glBindTexture(GL_TEXTURE_2D, 0)
        }
    }

    private fun clearTargets() {
        targets.forEach { target ->
            glDeleteFramebuffers(1, intArrayOf(target.fbo), 0)
            glDeleteTextures(1, intArrayOf(target.id), 0)
        }
        targets.clear()
        intermediate = null
    }

    private fun destroy() {
        clearTargets()
        gsrProgram?.let { glDeleteProgram(it.id) }
        finishProgram?.let { glDeleteProgram(it.id) }
        gsrProgram = null
        finishProgram = null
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

private fun Float.finiteUnit(): Float = if (isFinite()) coerceIn(0f, 1f) else 0f

private const val VERTEX_SHADER = """#version 300 es
layout(location = 0) in vec2 aPos;
layout(location = 1) in vec2 aTex;
out vec2 vTexCoord;
void main() {
    vTexCoord = aTex;
    gl_Position = vec4(aPos, 0.0, 1.0);
}
"""

// Snapdragon GSR v1's 12-tap Lanczos-like reconstruction and edge-directed adaptive sharpening.
private const val GSR_FRAGMENT = """#version 300 es
// Copyright (c) 2025, Qualcomm Innovation Center, Inc. All rights reserved.
// SPDX-License-Identifier: BSD-3-Clause
precision highp float;
precision highp int;
in vec2 vTexCoord;
out vec4 fragColor;
uniform sampler2D uInput;
uniform vec4 uViewportInfo;
uniform float uSharpness;
uniform float uUseHdr;
const float EdgeThreshold = 8.0 / 255.0;

float fastLanczos2(float x) {
    float wA = x - 4.0;
    float wB = x * wA - wA;
    wA *= wA;
    return wB * wA;
}
vec2 weightY(float dx, float dy, float c, float std) {
    float x = (dx * dx + dy * dy) * 0.55 + clamp(abs(c) * std, 0.0, 1.0);
    float w = fastLanczos2(x);
    return vec2(w, w * c);
}
// GLES 3.0 has no textureGather; fetch the same four texel centers explicitly.
vec4 gatherGreen(vec2 uv) {
    vec2 size = uViewportInfo.zw;
    vec2 lower = floor(uv * size - vec2(0.5));
    vec2 p00 = (lower + vec2(0.5, 0.5)) / size;
    vec2 p10 = (lower + vec2(1.5, 0.5)) / size;
    vec2 p01 = (lower + vec2(0.5, 1.5)) / size;
    vec2 p11 = (lower + vec2(1.5, 1.5)) / size;
    return vec4(
        textureLod(uInput, p01, 0.0).g,
        textureLod(uInput, p11, 0.0).g,
        textureLod(uInput, p10, 0.0).g,
        textureLod(uInput, p00, 0.0).g
    );
}
void main() {
    vec4 color = textureLod(uInput, vTexCoord, 0.0);
    vec2 imgCoord = vTexCoord * uViewportInfo.zw + vec2(-0.5, 0.5);
    vec2 imgCoordPixel = floor(imgCoord);
    vec2 coord = imgCoordPixel * uViewportInfo.xy;
    vec2 pl = imgCoord - imgCoordPixel;
    vec4 left = gatherGreen(coord);
    float edgeVote = abs(left.z - left.y) + abs(color.g - left.y) + abs(color.g - left.z);
    if (edgeVote > EdgeThreshold) {
        coord.x += uViewportInfo.x;
        vec4 right = gatherGreen(coord + vec2(uViewportInfo.x, 0.0));
        vec4 upDown;
        upDown.xy = gatherGreen(coord + vec2(0.0, -uViewportInfo.y)).wz;
        upDown.zw = gatherGreen(coord + vec2(0.0, uViewportInfo.y)).yx;

        float mean = (left.y + left.z + right.x + right.w) * 0.25;
        left -= vec4(mean);
        right -= vec4(mean);
        upDown -= vec4(mean);
        color.w = color.g - mean;
        float sum = dot(abs(left), vec4(1.0)) + dot(abs(right), vec4(1.0)) + dot(abs(upDown), vec4(1.0));
        float std = 2.181818 / max(sum, 0.00001);
        vec2 aWY = weightY(pl.x, pl.y + 1.0, upDown.x, std);
        aWY += weightY(pl.x - 1.0, pl.y + 1.0, upDown.y, std);
        aWY += weightY(pl.x - 1.0, pl.y - 2.0, upDown.z, std);
        aWY += weightY(pl.x, pl.y - 2.0, upDown.w, std);
        aWY += weightY(pl.x + 1.0, pl.y - 1.0, left.x, std);
        aWY += weightY(pl.x, pl.y - 1.0, left.y, std);
        aWY += weightY(pl.x, pl.y, left.z, std);
        aWY += weightY(pl.x + 1.0, pl.y, left.w, std);
        aWY += weightY(pl.x - 1.0, pl.y - 1.0, right.x, std);
        aWY += weightY(pl.x - 2.0, pl.y - 1.0, right.y, std);
        aWY += weightY(pl.x - 2.0, pl.y, right.z, std);
        aWY += weightY(pl.x - 1.0, pl.y, right.w, std);
        float finalY = aWY.y / max(aWY.x, 0.00001);
        float maxY = max(max(left.y, left.z), max(right.x, right.w));
        float minY = min(min(left.y, left.z), min(right.x, right.w));
        finalY = clamp(2.0 * finalY, minY, maxY);
        float deltaY = clamp(finalY - color.w, -23.0 / 255.0, 23.0 / 255.0) * uSharpness;
        color.rgb += vec3(deltaY);
        if (uUseHdr > 0.5) color.rgb = max(color.rgb, vec3(0.0));
        else color.rgb = clamp(color.rgb, 0.0, 1.0);
    }
    fragColor = vec4(color.rgb, 1.0);
}
"""

// AMD CAS sharpen-only 3x3 neighborhood path, followed by the app's SDR vivid controls and split.
internal const val FINISH_FRAGMENT = """#version 300 es
// Copyright (c) 2017-2019 Advanced Micro Devices, Inc. All rights reserved.
// SPDX-License-Identifier: MIT
precision highp float;
in vec2 vTexCoord;
out vec4 fragColor;
uniform sampler2D uInput;
uniform sampler2D uOriginal;
uniform vec2 uTexelSize;
uniform float uSharpness;
uniform float uVivid;
uniform float uRemaster;
uniform float uSplit;
uniform float uOutputWidth;
const vec3 LumaWeights = vec3(0.2126, 0.7152, 0.0722);

vec3 casChannel(vec3 north, vec3 south, vec3 east, vec3 west, vec3 center) {
    vec3 mn = min(min(west, center), min(east, min(north, south)));
    vec3 mx = max(max(west, center), max(east, max(north, south)));
    vec3 amp = sqrt(clamp(min(mn, vec3(1.0) - mx) / max(mx, vec3(0.0001)), 0.0, 1.0));
    float peak = -uSharpness / mix(8.0, 5.0, uSharpness);
    vec3 weight = amp * peak;
    return clamp((north * weight + south * weight + east * weight + west * weight + center) /
        (vec3(1.0) + 4.0 * weight), 0.0, 1.0);
}
void main() {
    vec3 original = texture(uOriginal, vTexCoord).rgb;
    vec3 baseColor = texture(uInput, vTexCoord).rgb;
    vec3 color = baseColor;
    if (uSharpness > 0.0) {
        vec3 north = texture(uInput, vTexCoord + vec2(0.0, uTexelSize.y)).rgb;
        vec3 south = texture(uInput, vTexCoord - vec2(0.0, uTexelSize.y)).rgb;
        vec3 east = texture(uInput, vTexCoord + vec2(uTexelSize.x, 0.0)).rgb;
        vec3 west = texture(uInput, vTexCoord - vec2(uTexelSize.x, 0.0)).rgb;
        color = casChannel(north, south, east, west, color);
        float centerLuma = dot(baseColor, LumaWeights);
        float neighbourLuma = dot(north + south + east + west, LumaWeights) * 0.25;
        float localDetail = clamp(centerLuma - neighbourLuma, -0.12, 0.12);
        color = clamp(color + vec3(localDetail * 0.12 * uSharpness), 0.0, 1.0);
    }
    if (uVivid > 0.0) {
        float luma = dot(color, LumaWeights);
        float shadow = 1.0 - smoothstep(0.02, 0.58, luma);
        color = vec3(luma) + (color - vec3(luma)) * (1.0 + 0.28 * uVivid);
        color = vec3(0.5) + (color - vec3(0.5)) * (1.0 + 0.14 * uVivid);
        color += vec3(0.065 * uVivid * shadow * (1.0 - luma));
        color = clamp(color, 0.0, 1.0);
    }
    if (uRemaster > 0.0) {
        // SDR -> HDR-look remaster: inverse tone mapping (highlight expansion with a soft
        // shoulder), local contrast from a 4-tap neighbourhood and wide-chroma expansion.
        // Black stays anchored, so the look reads as HDR-like pop rather than a flat gamma lift.
        float s = uRemaster;
        float y = clamp(dot(color, LumaWeights), 0.0, 1.0);
        float baseY = clamp(dot(baseColor, LumaWeights), 0.0, 1.0);
        vec3 north = texture(uInput, vTexCoord + vec2(0.0, uTexelSize.y)).rgb;
        vec3 south = texture(uInput, vTexCoord - vec2(0.0, uTexelSize.y)).rgb;
        vec3 east = texture(uInput, vTexCoord + vec2(uTexelSize.x, 0.0)).rgb;
        vec3 west = texture(uInput, vTexCoord - vec2(uTexelSize.x, 0.0)).rgb;
        float neighbourhood = dot(north + south + east + west, LumaWeights) * 0.25;
        float local = baseY - neighbourhood;
        float mapped = y + 0.46 * y * (1.0 - y) * (0.50 + 1.00 * y) + 0.30 * local;
        mapped = clamp(mapped, 0.0, 1.0);
        float curve = 1.0 + 0.18 * s;
        mapped = clamp(0.5 + (mapped - 0.5) * curve, 0.0, 1.0);
        vec3 remastered = vec3(mapped) + (color - vec3(y)) * (1.0 + 0.52 * s);
        // Mild highlight warmth and shadow coolness reinforce the extended-range look,
        // anchored at zero so pure black never lifts on OLED displays or letterbox bars.
        remastered += vec3(0.020, 0.006, -0.018) * smoothstep(0.62, 1.0, mapped) * s;
        float shadowMask = smoothstep(0.0, 0.04, mapped) * (1.0 - smoothstep(0.0, 0.22, mapped));
        remastered -= vec3(0.012, 0.004, -0.014) * shadowMask * s;
        color = mix(color, clamp(remastered, 0.0, 1.0), s);
        color = clamp(color, 0.0, 1.0);
    }
    if (vTexCoord.x < uSplit) color = original;
    if (uSplit > 0.0 && abs(vTexCoord.x - uSplit) <= 1.5 / uOutputWidth) {
        float line = dot(color, LumaWeights) > 0.5 ? 0.0 : 1.0;
        color = vec3(line);
    }
    fragColor = vec4(color, 1.0);
}
"""
