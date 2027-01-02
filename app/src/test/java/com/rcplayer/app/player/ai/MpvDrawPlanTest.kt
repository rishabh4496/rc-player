package com.rcplayer.app.player.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MpvDrawPlanTest {
    private fun pass(
        save: String,
        body: String,
        vararg binds: String,
        hook: String = "MAIN",
    ): String = buildString {
        appendLine("//!HOOK $hook")
        binds.forEach { appendLine("//!BIND $it") }
        appendLine("//!SAVE $save")
        appendLine(body.trimIndent())
    }

    private fun shader(vararg passes: String) = MpvShaderParser.parse(passes.joinToString("\n"))

    private fun reading(save: String, source: String = "MAIN", x: Int = -1) = pass(
        save,
        "vec4 hook() { return ${source}_texOff(vec2($x.0, 0.0)) * 0.5; }",
        source,
    )

    private fun output(vararg sources: String) = pass(
        "MAIN",
        "vec4 hook() { return ${sources.joinToString(" + ") { "${it}_tex(${it}_pos)" }}; }",
        *sources,
    )

    private fun String.count(text: String) = split(text).size - 1

    @Test fun independentPassesShareOneDrawAndFetchEachTexelOnce() {
        val draws = planMpvDraws(shader(reading("a"), reading("b"), reading("c"), reading("d"), output("a", "b", "c", "d")))

        assertEquals(listOf(4, 1), draws.map { it.passes.size })
        val layer = draws.first().source
        assertTrue(layer.contains("layout(location = 3) out vec4 fragColor3;"))
        assertEquals(1, layer.count("textureLodOffset(u_MAIN, vTexCoord, 0.0, ivec2(-1, 0))"))
        // Four outputs: the statements are pasted into main.
        assertFalse(layer.contains("vec4 hook0()"))
        assertTrue(layer.contains("fragColor0 = rc_MAIN_m1_0 * 0.5;"))
    }

    @Test fun fewerThanFourPassesStayFunctions() {
        val layer = planMpvDraws(shader(reading("a"), reading("b"), output("a", "b"))).first().source

        assertTrue(layer.contains("vec4 hook1() {"))
        assertTrue(layer.contains("fragColor1 = hook1();"))
        assertEquals(1, layer.count("textureLodOffset(u_MAIN"))
    }

    @Test fun aPassThatReadsTheLayerBeforeItStartsANewDraw() {
        val draws = planMpvDraws(shader(reading("a"), reading("b", source = "a"), output("b")))

        assertEquals(listOf(1, 1, 1), draws.map { it.passes.size })
    }

    @Test fun aPassWithAnEarlyReturnKeepsItsOwnSource() {
        val branching = pass(
            "b",
            """
            vec4 hook() {
                if (MAIN_pos.x > 0.5) return vec4(0.0);
                return MAIN_texOff(vec2(1.0, 0.0));
            }
            """,
            "MAIN",
        )
        val parsed = shader(reading("a"), branching, output("a", "b"))
        val draws = planMpvDraws(parsed)

        assertEquals(3, draws.size)
        assertEquals(parsed.passes[1].glEs300FragmentSource, draws[1].source)
    }

    @Test fun passesTooLargeForOneProgramAreNotMerged() {
        fun heavy(save: String) = pass(
            save,
            "vec4 hook() {\n    vec4 r = vec4(0.0);\n" +
                "    r += mat4(1.0) * MAIN_tex(MAIN_pos);\n".repeat(80) +
                "    return r;\n}",
            "MAIN",
        )

        val draws = planMpvDraws(shader(heavy("a"), heavy("b"), output("a", "b")))

        assertEquals(listOf(1, 1, 1), draws.map { it.passes.size })
    }

    @Test fun offsetsNoDeviceMustAcceptAreLeftAsWritten() {
        val layer = planMpvDraws(shader(reading("a", x = 9), output("a"))).first().source

        assertTrue(layer.contains("MAIN_texOff(vec2(9.0, 0.0))"))
        assertFalse(layer.contains("textureLodOffset"))
    }

    @Test fun lumaLayersReadFourTexelsAtOnce() {
        val body = "vec4 hook() { return vec4(float(LUMA_texOff(vec2(0.0, 0.0))), float(LUMA_texOff(vec2(1.0, 0.0))), " +
            "float(LUMA_texOff(vec2(0.0, 1.0))), float(LUMA_texOff(vec2(1.0, 1.0)))); }"
        val draw = planMpvDraws(shader(pass("LUMA", body, "HOOKED", hook = "LUMA"))).single()
        val gather = checkNotNull(draw.gatherSource)

        assertEquals(1, gather.count("textureGather("))
        assertTrue(gather.contains("textureGather(u_LUMA, vTexCoord + u_LUMA_pt * vec2(0.5, 0.5))"))
        // textureGather order: (0,1), (1,1), (1,0), (0,0).
        assertTrue(gather.contains("vec4(rc_gather0.w, rc_gather0.z, rc_gather0.x, rc_gather0.y)"))
    }

    @Test fun lumaLayersWithAnyOtherReadHaveNoGatherVariant() {
        val body = "vec4 hook() { return vec4(float(LUMA_texOff(vec2(1.0, 0.0)))) + LUMA_tex(LUMA_pos * 0.5); }"

        assertNull(planMpvDraws(shader(pass("LUMA", body, "HOOKED", hook = "LUMA"))).single().gatherSource)
    }

    @Test fun textureMacrosAreWrittenOutSoTheirFetchesCanBeShared() {
        val body = """
            #define go_0(x, y) (MAIN_texOff(vec2(x, y)))
            vec4 hook() { return go_0(-1.0, 0.0) + go_0(1.0, 0.0); }
        """.trimIndent()

        val expanded = expandFetchMacros(body)

        assertFalse(expanded.contains("go_0"))
        assertTrue(expanded.contains("(MAIN_texOff(vec2(-1.0, 0.0))) + (MAIN_texOff(vec2(1.0, 0.0)))"))
    }

    @Test fun targetsOfOneDrawAreDistinctAndFreedOnceLastRead() {
        val parsed = shader(
            reading("a"),
            reading("b"),
            reading("c", source = "a"),
            reading("d", source = "c"),
            output("b", "d"),
        )
        val draws = planMpvDraws(parsed)
        assertEquals(listOf(2, 1, 1, 1), draws.map { it.passes.size })

        val (a, b, c, d, out) = parsed.targetSlots(draws.map { it.passes })

        assertEquals(3, setOf(a, b, c).size)
        // Nothing reads a once c is drawn, so d takes its texture. b is still waiting for the output.
        assertEquals(a, d)
        // Likewise the output takes c's, whose last reader was d.
        assertEquals(c, out)
    }
}
