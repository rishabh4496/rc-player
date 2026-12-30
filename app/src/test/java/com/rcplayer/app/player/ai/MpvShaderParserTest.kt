package com.rcplayer.app.player.ai

import com.rcplayer.app.core.model.AiHookTarget
import org.junit.Assert.*
import org.junit.Test

class MpvShaderParserTest {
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

    @Test fun scalesEvenlyWithinBothLimits() {
        assertEquals(2560 to 1440, MpvShaderParser.computeOutputDimensions(1280, 720, 2))
        assertEquals(3840 to 2160, MpvShaderParser.computeOutputDimensions(1920, 1080, 2))
        assertEquals(3840 to 2160, MpvShaderParser.computeOutputDimensions(3840, 2160, 2))
        assertEquals(1280 to 720, MpvShaderParser.computeOutputDimensions(1280, 720, 1))
        assertEquals(1620 to 2160, MpvShaderParser.computeOutputDimensions(1200, 1600, 2))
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
