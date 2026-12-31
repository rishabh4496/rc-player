package com.rcplayer.app.player.ai

import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES30.*
import androidx.media3.effect.BaseGlShaderProgram
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.rcplayer.app.core.model.ComparisonMode
import com.rcplayer.app.core.model.ComparisonRenderState
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AiEnhancementMetricsTest {
    @Test fun casSplitAndQuadProgramsCompileAndProducePixelDifferences() {
        val egl = OffscreenEgl()
        val textures = mutableListOf<Int>()
        val framebuffers = mutableListOf<Int>()
        val programs = mutableListOf<BaseGlShaderProgram>()
        try {
            val width = 32
            val height = 24
            val originalBytes = steppedFrame(width, height)
            val originalTexture = createTexture(width, height, originalBytes).also(textures::add)
            val rawBytes = solidFrame(width, height, 230, 45, 25)
            val rawTexture = createTexture(width, height, rawBytes).also(textures::add)
            val outputTexture = createEmptyTexture(width, height).also(textures::add)
            val outputFbo = createFramebuffer(outputTexture).also(framebuffers::add)
            val context = InstrumentationRegistry.getInstrumentation().targetContext

            val enhance = EnhanceEffect(
                upscale = false,
                sharpness = { 0f },
                vivid = { 0f },
                split = { 0f },
                casBoostProvider = { 1f },
            ).toGlShaderProgram(context, useHdr = false) as BaseGlShaderProgram
            programs += enhance
            enhance.configure(width, height)
            render(enhance, originalTexture, outputFbo, width, height)
            val sharpened = readRgb(width, height)
            val sharpenMetrics = ImageQualityMetrics.compare(rgbOnly(originalBytes), sharpened, width, height)
            assertTrue("CAS should change edge pixels", sharpenMetrics.mae > 0.0)

            val holder = SharedRawFrameHolder().apply {
                textureId = rawTexture
                this.width = width
                this.height = height
                presentationTimeUs = 0L
            }
            val split = ComparisonGlEffect(
                holder = holder,
                stateProvider = { ComparisonRenderState(mode = ComparisonMode.SPLIT_VERTICAL, dividerX = 0.5f) },
            ).toGlShaderProgram(context, useHdr = false) as BaseGlShaderProgram
            programs += split
            split.configure(width, height)
            render(split, originalTexture, outputFbo, width, height)
            val splitPixels = readRgb(width, height)
            val splitMetrics = ImageQualityMetrics.compare(rgbOnly(rawBytes), splitPixels, width, height)
            assertTrue("Split should show both source textures", splitMetrics.mae > 0.0)

            val quad = ComparisonGlEffect(
                holder = holder,
                stateProvider = { ComparisonRenderState(mode = ComparisonMode.QUAD_VIEW) },
            ).toGlShaderProgram(context, useHdr = false) as BaseGlShaderProgram
            programs += quad
            quad.configure(width, height)
            render(quad, originalTexture, outputFbo, width, height)
            val quadPixels = readRgb(width, height)
            val quadMetrics = ImageQualityMetrics.compare(rgbOnly(rawBytes), quadPixels, width, height)
            assertTrue("Quad view should show the enhanced quadrant", quadMetrics.mae > 0.0)
        } finally {
            programs.asReversed().forEach { runCatching { it.release() } }
            if (framebuffers.isNotEmpty()) glDeleteFramebuffers(framebuffers.size, framebuffers.toIntArray(), 0)
            if (textures.isNotEmpty()) glDeleteTextures(textures.size, textures.toIntArray(), 0)
            egl.close()
        }
    }

    private fun render(program: BaseGlShaderProgram, inputTexture: Int, framebuffer: Int, width: Int, height: Int) {
        glBindFramebuffer(GL_FRAMEBUFFER, framebuffer)
        glViewport(0, 0, width, height)
        program.drawFrame(inputTexture, 0L)
        glFinish()
    }

    private fun createTexture(width: Int, height: Int, pixels: ByteArray): Int {
        val texture = IntArray(1)
        glGenTextures(1, texture, 0)
        glBindTexture(GL_TEXTURE_2D, texture[0])
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
        val buffer = ByteBuffer.allocateDirect(pixels.size).order(ByteOrder.nativeOrder())
        buffer.put(pixels).position(0)
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, width, height, 0, GL_RGBA, GL_UNSIGNED_BYTE, buffer)
        return texture[0]
    }

    private fun createEmptyTexture(width: Int, height: Int): Int {
        val texture = IntArray(1)
        glGenTextures(1, texture, 0)
        glBindTexture(GL_TEXTURE_2D, texture[0])
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST)
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, width, height, 0, GL_RGBA, GL_UNSIGNED_BYTE, null)
        return texture[0]
    }

    private fun createFramebuffer(texture: Int): Int {
        val framebuffer = IntArray(1)
        glGenFramebuffers(1, framebuffer, 0)
        glBindFramebuffer(GL_FRAMEBUFFER, framebuffer[0])
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, texture, 0)
        check(glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE)
        return framebuffer[0]
    }

    private fun readRgb(width: Int, height: Int): ByteArray {
        val rgba = ByteBuffer.allocateDirect(width * height * 4).order(ByteOrder.nativeOrder())
        glReadPixels(0, 0, width, height, GL_RGBA, GL_UNSIGNED_BYTE, rgba)
        val result = ByteArray(width * height * 3)
        for (pixel in 0 until width * height) {
            result[pixel * 3] = rgba.get(pixel * 4)
            result[pixel * 3 + 1] = rgba.get(pixel * 4 + 1)
            result[pixel * 3 + 2] = rgba.get(pixel * 4 + 2)
        }
        return result
    }

    private fun rgbOnly(rgba: ByteArray): ByteArray = ByteArray(rgba.size / 4 * 3).also { rgb ->
        for (pixel in 0 until rgba.size / 4) {
            rgb[pixel * 3] = rgba[pixel * 4]
            rgb[pixel * 3 + 1] = rgba[pixel * 4 + 1]
            rgb[pixel * 3 + 2] = rgba[pixel * 4 + 2]
        }
    }

    private fun steppedFrame(width: Int, height: Int): ByteArray = ByteArray(width * height * 4).also { pixels ->
        for (y in 0 until height) for (x in 0 until width) {
            val value = when {
                x < width / 3 -> 64
                x < width * 2 / 3 -> 128
                else -> 192
            }.toByte()
            val index = (y * width + x) * 4
            pixels[index] = value
            pixels[index + 1] = value
            pixels[index + 2] = value
            pixels[index + 3] = 0xff.toByte()
        }
    }

    private fun solidFrame(width: Int, height: Int, red: Int, green: Int, blue: Int): ByteArray =
        ByteArray(width * height * 4).also { pixels ->
            for (pixel in 0 until width * height) {
                val index = pixel * 4
                pixels[index] = red.toByte()
                pixels[index + 1] = green.toByte()
                pixels[index + 2] = blue.toByte()
                pixels[index + 3] = 0xff.toByte()
            }
        }

    private class OffscreenEgl : AutoCloseable {
        private val display: EGLDisplay
        private val context: EGLContext
        private val surface: EGLSurface

        init {
            display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            check(display != EGL14.EGL_NO_DISPLAY) { "Could not get EGL display" }
            val versions = IntArray(2)
            check(EGL14.eglInitialize(display, versions, 0, versions, 1)) { "Could not initialize EGL" }
            val configs = arrayOfNulls<EGLConfig>(1)
            val count = IntArray(1)
            val configAttributes = intArrayOf(
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT,
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_NONE,
            )
            check(EGL14.eglChooseConfig(display, configAttributes, 0, configs, 0, configs.size, count, 0) && count[0] > 0) {
                "No EGL config supports an ES3 pbuffer"
            }
            context = EGL14.eglCreateContext(
                display, configs[0], EGL14.EGL_NO_CONTEXT,
                intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0,
            )
            check(context != EGL14.EGL_NO_CONTEXT) { "Could not create GLES 3 context" }
            surface = EGL14.eglCreatePbufferSurface(
                display, configs[0], intArrayOf(EGL14.EGL_WIDTH, 64, EGL14.EGL_HEIGHT, 64, EGL14.EGL_NONE), 0,
            )
            check(surface != EGL14.EGL_NO_SURFACE) { "Could not create EGL pbuffer" }
            check(EGL14.eglMakeCurrent(display, surface, surface, context)) { "Could not make EGL context current" }
        }

        override fun close() {
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            EGL14.eglDestroySurface(display, surface)
            EGL14.eglDestroyContext(display, context)
            EGL14.eglTerminate(display)
        }

        private companion object {
            const val EGL_OPENGL_ES3_BIT = 0x40
        }
    }
}
