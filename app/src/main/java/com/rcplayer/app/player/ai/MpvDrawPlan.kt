package com.rcplayer.app.player.ai

import com.rcplayer.app.core.model.AiHookTarget

/*
 * Turns an mpv shader's passes into as few and as cheap GPU draws as possible, without changing what
 * they compute. mpv shaders write four channels per pass, so a 16-channel layer is four passes that
 * each fetch the same texels again. Here those passes share one draw and one set of fetches, and
 * fetches use constant texel offsets, which the GPU can issue before the shader runs.
 *
 * GPU time per 720p frame on an Adreno 732, before and after: FSRCNNX 16-0-4-1 29.5 and 13.7 ms,
 * Anime4K Upscale UL 40.8 and 26.0 ms, Anime4K Upscale VL 15.5 and 11.2 ms. The outputs match.
 */

/** One GPU draw: one pass, or several independent passes written to separate render targets. */
internal data class MpvDraw(
    val passes: List<MpvShaderPass>,
    val binds: List<String>,
    val source: String,
    /**
     * An ES 3.1 variant that reads four texels per fetch. It is only valid when the sampled texture
     * has exactly the size of the render target.
     */
    val gatherSource: String?,
)

/** OpenGL ES 3.0 guarantees this many render targets and fragment texture units. */
private const val MAX_OUTPUTS = 4
private const val MAX_BINDS = 16

/**
 * Arithmetic one program may hold, in quarters of a `mat4` product: a vector times a scalar is one,
 * a `max` or `min` two, a `mat4` product four. Past a size, the Adreno 732 compiler produces code 40
 * to 100 times slower. Programs weighing 160 `mat4` products ran at full speed and 162 did not, so
 * shared draws stop at 152, just above the 148 that FSRCNNX's layers need.
 */
private const val MAX_SHARED_ARITHMETIC = 152 * 4

private val matrixProduct = Regex("""\bmat4(?:x4)?\(""")
private val scaledVector = Regex("""\*\s*float\(""")
private val clamped = Regex("""\b(?:max|min)\(""")

private fun arithmetic(pass: MpvShaderPass): Int {
    // Macros are written out first: one `max` in a macro becomes one at every use.
    val body = expandFetchMacros(pass.rawBody)
    return matrixProduct.findAll(body).count() * 4 +
        scaledVector.findAll(body).count() +
        clamped.findAll(body).count() * 2
}

/** Range of a constant texel offset that every OpenGL ES 3.0 device accepts. */
private val OFFSETS = -8..7

private const val COORDINATE = """(-?\d+)(?:\.0*)?"""

/** `X_texOff(vec2(a, b))`, `X_texOff(0)`, or `X_tex(X_pos)`, which reads the same texel as offset 0. */
private val texelFetch = Regex(
    """\b(\w+?)_(?:texOff\(\s*(?:vec2\(\s*$COORDINATE\s*(?:,\s*$COORDINATE\s*)?\)|0(?:\.0*)?)\s*\)""" +
        """|tex\(\s*\1_pos\s*\))""",
)
private val scalarTexelFetch = Regex(
    """\bfloat\(\s*\b(\w+?)_texOff\(\s*vec2\(\s*$COORDINATE\s*,\s*$COORDINATE\s*\)\s*\)\s*\)""",
)
private val macroLine = Regex("""(?m)^[ \t]*#define[ \t]+(\w+)(?:\(([^)\n]*)\))?[ \t]+(.+)$""")

/**
 * Writes out the pass's own texture macros, such as Anime4K's `go_0(x, y)`, so that the fetches
 * inside them can be seen and shared. A macro used in any other way than with plain arguments stays.
 */
internal fun expandFetchMacros(body: String): String {
    var result = body
    for (macro in macroLine.findAll(body).toList()) {
        val (name, parameterList, replacement) = macro.destructured
        if ("_tex" !in replacement) continue
        val parameters = parameterList.split(',').map(String::trim).filter(String::isNotEmpty)
        val without = result.replace(macro.value, "")
        val arguments = if (parameters.isEmpty()) "" else """\(([^()]*)\)"""
        val use = Regex("""\b$name\b$arguments""")
        val uses = use.findAll(without).toList()
        val bare = Regex("""\b$name\b""").findAll(without).count()
        if (uses.size != bare) continue
        if (parameters.isNotEmpty() && uses.any { it.groupValues[1].split(',').size != parameters.size }) continue
        result = use.replace(without) { call ->
            val values = if (parameters.isEmpty()) emptyList() else call.groupValues[1].split(',').map(String::trim)
            parameters.foldIndexed(replacement.trim()) { index, text, parameter ->
                text.replace(Regex("""\b$parameter\b"""), Regex.escapeReplacement(values[index]))
            }
        }
    }
    return result
}
private val hookStart = Regex("""^\s*vec4\s+hook\s*\(\s*(?:void\s*)?\)\s*\{""")
private val comments = Regex("""//[^\n]*|/\*[\s\S]*?\*/""")
private val returnWord = Regex("""\breturn\b""")

/** The inside of a hook that can be pasted into `main`: its statements, then the value it returns. */
private class HookBody(val statements: String, val result: String)

/**
 * Null unless the pass is nothing but its hook function and the hook's only `return` is its last
 * statement. Only such a pass can share a draw; any other runs from its own source, unchanged.
 */
private fun MpvShaderPass.hookBody(): HookBody? {
    val code = expandFetchMacros(rawBody).replace(comments, "")
    val start = hookStart.find(code) ?: return null
    if (code.lineSequence().any { it.trimStart().startsWith('#') }) return null
    var depth = 1
    var end = start.range.last
    while (depth > 0) {
        if (++end >= code.length) return null
        if (code[end] == '{') depth++ else if (code[end] == '}') depth--
    }
    if (code.substring(end + 1).isNotBlank()) return null
    val inside = code.substring(start.range.last + 1, end)
    val returned = returnWord.findAll(inside).singleOrNull() ?: return null
    val statements = inside.substring(0, returned.range.first)
    // Not inside a block, and not the branch of an `if` without braces.
    val unconditional = statements.count { it == '{' } == statements.count { it == '}' } &&
        statements.trimEnd().let { it.isEmpty() || it.last() in ";{}" }
    val result = inside.substring(returned.range.last + 1).trim()
    if (!unconditional || result.indexOf(';') != result.lastIndex) return null
    return HookBody(statements.trim('\n').trimEnd(), result.removeSuffix(";"))
}

private fun canShareDraw(group: List<MpvShaderPass>, next: MpvShaderPass): Boolean =
    group.size < MAX_OUTPUTS &&
        group.first().widthScale == next.widthScale && group.first().heightScale == next.heightScale &&
        group.all { it.hookBody() != null } && next.hookBody() != null &&
        // Run one after another, next would see what these passes wrote. Drawn together it cannot.
        group.none { it.saveAs in next.binds || it.saveAs == next.saveAs } &&
        (group.flatMap { it.binds } + next.binds).distinct().size <= MAX_BINDS &&
        group.sumOf(::arithmetic) + arithmetic(next) <= MAX_SHARED_ARITHMETIC

/** One draw per pass from the shader's own source, for a driver that rejects the planned programs. */
internal fun unplannedMpvDraws(shader: ParsedMpvShader): List<MpvDraw> =
    shader.passes.map { MpvDraw(listOf(it), it.binds, it.glEs300FragmentSource, null) }

internal fun planMpvDraws(shader: ParsedMpvShader): List<MpvDraw> {
    val groups = mutableListOf<MutableList<MpvShaderPass>>()
    for (pass in shader.passes) {
        val group = groups.lastOrNull()
        if (group != null && canShareDraw(group, pass)) group.add(pass) else groups.add(mutableListOf(pass))
    }
    return groups.map { group ->
        val binds = group.flatMap { it.binds }.distinct()
        val bodies = group.mapNotNull { it.hookBody() }
        if (bodies.size == group.size) {
            MpvDraw(group, binds, plainSource(group, bodies, binds), gatherSource(group, bodies, binds))
        } else {
            MpvDraw(group, binds, group.single().glEs300FragmentSource, null)
        }
    }
}

/** A fetch the planner can rewrite: a bound texture at a constant offset every device accepts. */
private fun MatchResult.resolve(pass: MpvShaderPass): Triple<String, Int, Int>? {
    val name = groupValues[1].let { if (it == "HOOKED") pass.hookTarget.name else it }
    val x = groupValues[2].ifEmpty { "0" }.toIntOrNull() ?: return null
    val y = groupValues[3].ifEmpty { null }?.toIntOrNull() ?: x
    return if (name in pass.binds && x in OFFSETS && y in OFFSETS) Triple(name, x, y) else null
}

private fun variable(name: String, x: Int, y: Int) = "rc_${name}_${x}_$y".replace("-", "m")

/**
 * Four passes in one draw have their statements pasted into `main`; fewer stay as functions. Neither
 * shape wins everywhere on the Adreno 732 compiler: as functions, FSRCNNX's four-output layers ran
 * 25% slower, and pasted into `main`, Anime4K's two-output layers ran 60% slower.
 */
private fun fragmentSource(
    version: String,
    group: List<MpvShaderPass>,
    binds: List<String>,
    fetches: Map<String, String>,
    bodies: List<HookBody>,
) = buildString {
    appendLine("#version $version")
    appendLine("precision highp float;")
    appendLine("precision highp int;")
    appendLine("precision highp sampler2D;")
    appendLine("in vec2 vTexCoord;")
    val outputs = if (group.size == 1) listOf("fragColor") else group.indices.map { "fragColor$it" }
    outputs.forEachIndexed { index, output ->
        if (group.size > 1) append("layout(location = $index) ")
        appendLine("out vec4 $output;")
    }
    val alias = group.any { "HOOKED_" in it.rawBody }
    append(MpvShaderParser.textureDeclarations(binds, group.first().hookTarget.name, alias))
    val inline = group.size == MAX_OUTPUTS
    if (!inline) {
        fetches.keys.forEach { appendLine("vec4 $it;") }
        bodies.forEachIndexed { index, body ->
            appendLine("vec4 hook$index() {")
            appendLine(body.statements)
            appendLine("    return ${body.result};")
            appendLine("}")
        }
    }
    appendLine("void main() {")
    // Fetched once and read by every output.
    fetches.forEach { (name, fetch) -> appendLine(if (inline) "    vec4 $name = $fetch;" else "    $name = $fetch;") }
    bodies.zip(outputs).forEachIndexed { index, (body, output) ->
        if (inline) {
            appendLine("    {")
            appendLine(body.statements)
            appendLine("    $output = ${body.result};")
            appendLine("    }")
        } else {
            appendLine("    $output = hook$index();")
        }
    }
    appendLine("}")
}

private fun plainSource(group: List<MpvShaderPass>, bodies: List<HookBody>, binds: List<String>): String {
    val fetches = linkedMapOf<String, String>()
    val rewritten = group.zip(bodies) { pass, body ->
        fun String.sharingFetches() = texelFetch.replace(this) { match ->
            val (name, x, y) = match.resolve(pass) ?: return@replace match.value
            val variable = variable(name, x, y)
            fetches[variable] = "textureLodOffset(u_$name, vTexCoord, 0.0, ivec2($x, $y))"
            variable
        }
        HookBody(body.statements.sharingFetches(), body.result.sharingFetches())
    }
    return fragmentSource("300 es", group, binds, fetches, rewritten)
}

/** Only for layers that read single channels of the luma plane at its own size, such as feature maps. */
private fun gatherSource(group: List<MpvShaderPass>, bodies: List<HookBody>, binds: List<String>): String? {
    val luma = AiHookTarget.LUMA.name
    if (binds != listOf(luma) || group.any { it.widthScale != 1 || it.heightScale != 1 }) return null
    val cells = sortedSetOf<Pair<Int, Int>>(compareBy<Pair<Int, Int>> { it.second }.thenBy { it.first })
    group.zip(bodies).forEach { (pass, body) ->
        scalarTexelFetch.findAll(body.statements + body.result).forEach { match ->
            match.resolve(pass)?.let { (_, x, y) -> cells.add(x to y) }
        }
    }
    // Cover the offsets with 2x2 blocks. textureGather returns them in the order listed here.
    val corners = mutableListOf<Pair<Int, Int>>()
    val where = mutableMapOf<Pair<Int, Int>, String>()
    for ((x, y) in cells) {
        if ((x to y) in where) continue
        val block = listOf(x to y + 1, x + 1 to y + 1, x + 1 to y, x to y)
        block.forEachIndexed { channel, cell -> where.getOrPut(cell) { "rc_gather${corners.size}.${"xyzw"[channel]}" } }
        corners.add(x to y)
    }
    if (corners.isEmpty()) return null
    val rewritten = group.zip(bodies) { pass, body ->
        fun String.gathered() = scalarTexelFetch.replace(this) { match ->
            match.resolve(pass)?.let { (_, x, y) -> where.getValue(x to y) } ?: match.value
        }
        HookBody(body.statements.gathered(), body.result.gathered())
    }
    // A read of any other form still needs the sampler path, so this variant cannot be used.
    val otherReads = rewritten.any { body ->
        val code = body.statements + body.result
        "${luma}_tex" in code || "HOOKED_tex" in code
    }
    if (otherReads) return null
    val fetches = corners.withIndex().associate { (index, corner) ->
        val (x, y) = corner
        "rc_gather$index" to "textureGather(u_$luma, vTexCoord + u_${luma}_pt * vec2(${x + 0.5}, ${y + 0.5}))"
    }
    return fragmentSource("310 es", group, binds, fetches, rewritten)
}
