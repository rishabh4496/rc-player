package com.rcplayer.app.player.ai

import com.rcplayer.app.core.model.AiHookTarget
import org.junit.Assert.*
import org.junit.Test

class MpvShaderParserTest {
    @Test fun parsesOfficialAnime4KRestoreSoftMAndUpscaleDenoiseSShaders() {
        fun fixture(name: String) = javaClass.getResourceAsStream("/com/rcplayer/app/player/ai/$name")!!
            .bufferedReader()
            .use { it.readText() }

        val restore = MpvShaderParser.parse(fixture("Anime4K_Restore_CNN_Soft_M.glsl"))
        assertEquals(AiHookTarget.MAIN, restore.hookTarget)
        assertEquals(8, restore.passes.size)
        assertEquals(1, restore.outputScaleFactor)
        assertEquals(1, restore.outputWidthScale)
        assertEquals(1, restore.outputHeightScale)
        assertEquals(
            225L * 1024 * 1024,
            MpvShaderParser.estimateIntermediateAllocationBytes(2560, 1440, restore),
        )
        assertThrows(IllegalArgumentException::class.java) {
            MpvShaderParser.estimateIntermediateAllocationBytes(3840, 2160, restore)
        }

        val upscaleDenoise = MpvShaderParser.parse(fixture("Anime4K_Upscale_Denoise_CNN_x2_S.glsl"))
        assertEquals(AiHookTarget.MAIN, upscaleDenoise.hookTarget)
        assertEquals(5, upscaleDenoise.passes.size)
        assertEquals(2, upscaleDenoise.outputScaleFactor)
        assertEquals(2, upscaleDenoise.outputWidthScale)
        assertEquals(2, upscaleDenoise.outputHeightScale)
    }

    @Test fun parsesOfficialNnedi3Nns16IntoFourPassTwoTimesLumaShader() {
        val source = javaClass.getResourceAsStream("/com/rcplayer/app/player/ai/nnedi3-nns16-win8x6.hook")!!
            .bufferedReader()
            .use { it.readText() }
        val shader = MpvShaderParser.parse(source)

        assertEquals(AiHookTarget.LUMA, shader.hookTarget)
        assertEquals(4, shader.passes.size)
        assertEquals(2, shader.outputWidthScale)
        assertEquals(2, shader.outputHeightScale)
        assertEquals(-0.5f, shader.outputOffsetX)
        assertEquals(-0.5f, shader.outputOffsetY)
        assertTrue(shader.passes.any { it.glEs300FragmentSource.contains("#define HOOKED_texOff LUMA_texOff") })
    }

    @Test fun animeDescriptionsStayWithFollowingHookAndMainCanBeReplaced() {
        val shader = MpvShaderParser.parse("""
            //!DESC First
            //!HOOK MAIN
            //!BIND MAIN
            //!SAVE conv2d_tf
            vec4 hook() { return MAIN_texOff(vec2(1, 0)); }

            //!DESC Last
            //!HOOK MAIN
            //!BIND conv2d_tf
            //!SAVE conv2d_last_tf
            vec4 hook() { return conv2d_tf_tex(conv2d_tf_pos); }

            //!DESC Shuffle
            //!HOOK MAIN
            //!BIND conv2d_last_tf
            //!BIND MAIN
            //!WIDTH conv2d_last_tf.w 2 *
            //!HEIGHT conv2d_last_tf.h 2 *
            //!WHEN OUTPUT.w MAIN.w / 1.2 >
            //!SAVE MAIN
            vec4 hook() { return MAIN_tex(MAIN_pos) + conv2d_last_tf_tex(MAIN_pos); }
        """.trimIndent())
        assertEquals(AiHookTarget.MAIN, shader.hookTarget)
        assertEquals(listOf("First", "Last", "Shuffle"), shader.passes.map { it.description })
        assertEquals(2, shader.outputScaleFactor)
        assertEquals(listOf("conv2d_last_tf", "MAIN"), shader.passes.last().binds)
        assertEquals("MAIN", shader.passes.last().saveAs)
        val source = shader.passes.first().glEs300FragmentSource
        assertTrue(source.startsWith("#version 300 es"))
        assertTrue(source.contains("#define MAIN_texOff(off)"))
        assertTrue(source.contains("uniform vec2 u_MAIN_pt;"))
        assertTrue(source.contains("fragColor = hook();"))
        assertFalse(source.contains("//!DESC"))
    }

    @Test fun fsrcnnxAggregationImplicitlyWritesLuma() {
        val shader = MpvShaderParser.parse("""
            //!HOOK LUMA
            //!DESC features
            //!BIND HOOKED
            //!SAVE FEATURE1
            vec4 hook() { return HOOKED_tex(HOOKED_pos); }
            //!HOOK LUMA
            //!DESC subpixel
            //!BIND FEATURE1
            //!SAVE SUBCONV1
            vec4 hook() { return FEATURE1_tex(FEATURE1_pos); }
            //!HOOK LUMA
            //!DESC aggregation
            //!BIND SUBCONV1
            //!WIDTH LUMA.w 2.0 *
            //!HEIGHT LUMA.h 2.0 *
            //!COMPONENTS 1
            vec4 hook() { return SUBCONV1_tex(LUMA_pos) + LUMA_tex(LUMA_pos); }
        """.trimIndent())
        assertEquals(AiHookTarget.LUMA, shader.hookTarget)
        assertEquals(3, shader.passes.size)
        assertEquals(2, shader.outputScaleFactor)
        assertTrue(shader.passes.first().glEs300FragmentSource.contains("#define HOOKED_tex"))
        val last = shader.passes.last()
        assertEquals("aggregation", last.description)
        assertEquals("LUMA", last.saveAs)
        assertEquals(2, last.widthScale)
        assertEquals(1, last.components)
        assertTrue(last.glEs300FragmentSource.contains("uniform sampler2D u_LUMA;"))
    }

    @Test fun exactOutputScalingMustFitBothDimensionLimits() {
        assertEquals(2560 to 1440, MpvShaderParser.computeOutputDimensions(1280, 720, 2))
        assertEquals(3840 to 2160, MpvShaderParser.computeOutputDimensions(1920, 1080, 2))
        assertEquals(1280 to 720, MpvShaderParser.computeOutputDimensions(1280, 720, 1))
        assertThrows(IllegalArgumentException::class.java) {
            MpvShaderParser.computeOutputDimensions(1921, 1080, 2)
        }
        assertThrows(IllegalArgumentException::class.java) {
            MpvShaderParser.computeOutputDimensions(3840, 2160, 2)
        }
        assertThrows(IllegalArgumentException::class.java) {
            MpvShaderParser.computeOutputDimensions(4000, 2160, 1)
        }
    }

    @Test fun orientationAgnosticFourKCapAcceptsPortraitAndRejectsOversizedFrames() {
        assertEquals(2160 to 3840, MpvShaderParser.computeOutputDimensions(1080, 1920, 2))
        assertEquals(2160 to 3840, MpvShaderParser.computeOutputDimensions(2160, 3840, 1))
        assertThrows(IllegalArgumentException::class.java) {
            MpvShaderParser.computeOutputDimensions(1080, 1921, 2)
        }
        assertThrows(IllegalArgumentException::class.java) {
            MpvShaderParser.computeOutputDimensions(1081, 1920, 2)
        }
        assertThrows(IllegalArgumentException::class.java) {
            MpvShaderParser.computeOutputDimensions(2161, 2161, 1)
        }
    }

    @Test fun outputPassCanScaleAxesIndependentlyWithoutResampling() {
        val shader = MpvShaderParser.parse("""
            //!HOOK MAIN
            //!BIND MAIN
            //!WIDTH MAIN.w 2 *
            //!SAVE MAIN
            vec4 hook() { return MAIN_tex(MAIN_pos); }
        """.trimIndent())

        assertEquals(2, shader.outputWidthScale)
        assertEquals(1, shader.outputHeightScale)
        assertEquals(3840 to 1080, MpvShaderParser.computeOutputDimensionsForScales(1920, 1080, 2, 1))
    }

    @Test fun outputPixelOffsetsAccumulateOnlyWhenTheHookedTextureIsReplaced() {
        val output = MpvShaderParser.parse("""
            //!HOOK LUMA
            //!BIND LUMA
            //!OFFSET -0.5 -0.5
            //!SAVE LUMA
            vec4 hook() { return LUMA_tex(LUMA_pos); }
            //!HOOK LUMA
            //!BIND LUMA
            //!WIDTH LUMA.w 2 *
            //!HEIGHT LUMA.h 2 *
            //!OFFSET -1.0 -1.0
            //!SAVE LUMA
            vec4 hook() { return LUMA_tex(LUMA_pos); }
        """.trimIndent())

        assertEquals(-1.5f, output.outputOffsetX)
        assertEquals(-1.5f, output.outputOffsetY)

        val intermediate = MpvShaderParser.parse("""
            //!HOOK LUMA
            //!BIND LUMA
            //!OFFSET -1.0 -1.0
            //!SAVE FEATURE
            vec4 hook() { return LUMA_tex(LUMA_pos); }
            //!HOOK LUMA
            //!BIND FEATURE
            //!SAVE LUMA
            vec4 hook() { return FEATURE_tex(FEATURE_pos); }
        """.trimIndent())

        assertEquals(0f, intermediate.outputOffsetX)
        assertEquals(0f, intermediate.outputOffsetY)
    }

    @Test fun rejectsPassPlansWhoseLiveFloatTargetsExceedTheAllocationBudget() {
        val passCount = 25
        val source = buildString {
            for (index in 0 until passCount) {
                appendLine("//!HOOK MAIN")
                appendLine("//!BIND MAIN")
                if (index == passCount - 1) {
                    repeat(passCount - 1) { appendLine("//!BIND FEATURE$it") }
                    appendLine("//!SAVE MAIN")
                } else {
                    appendLine("//!SAVE FEATURE$index")
                }
                appendLine("vec4 hook() { return MAIN_tex(MAIN_pos); }")
            }
        }
        val shader = MpvShaderParser.parse(source)
        val bytes = MpvShaderParser.estimateIntermediateAllocationBytes(1920, 1080, shader, Long.MAX_VALUE)

        assertEquals(passCount.toLong() * 1920 * 1080 * 8, bytes)
        val error = assertThrows(IllegalArgumentException::class.java) {
            MpvShaderParser.estimateIntermediateAllocationBytes(1920, 1080, shader)
        }
        assertTrue(error.message.orEmpty().contains("allocation limit"))
    }

    @Test fun targetsCanBeReusedOnlyAfterTheirLastRead() {
        val shader = MpvShaderParser.parse("""
            //!HOOK MAIN
            //!BIND MAIN
            //!SAVE A
            vec4 hook(){return MAIN_tex(MAIN_pos);}
            //!HOOK MAIN
            //!BIND A
            //!SAVE MAIN
            vec4 hook(){return A_tex(A_pos);}
            //!HOOK MAIN
            //!BIND MAIN
            //!SAVE MAIN
            vec4 hook(){return MAIN_tex(MAIN_pos);}
        """.trimIndent())
        val slots = shader.targetSlots()
        assertNotEquals(slots[0], slots[1])
        assertNotEquals(slots[1], slots[2])
        assertEquals(slots[0], slots[2])
    }
    @Test fun rejectsReadsBeforeAFeatureMapIsProduced() {
        assertThrows(IllegalArgumentException::class.java) {
            MpvShaderParser.parse("""
                //!HOOK MAIN
                //!BIND UNKNOWN
                vec4 hook() { return UNKNOWN_tex(UNKNOWN_pos); }
            """.trimIndent())
        }
    }
    @Test fun rejectsInvalidShaders() {
        for (source in listOf("", "garbage", "//!HOOK MAIN", "//!HOOK MAIN\n//!COMPONENTS 5\nvec4 hook(){return vec4(0);}")) {
            assertThrows(IllegalArgumentException::class.java) { MpvShaderParser.parse(source) }
        }
        val error = assertThrows(IllegalArgumentException::class.java) {
            MpvShaderParser.parse("//!HOOK MAIN\n//!COMPUTE 8 8")
        }
        assertTrue(error.message.orEmpty().contains("COMPUTE"))
    }
}
