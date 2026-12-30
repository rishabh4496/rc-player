package com.rcplayer.app.player.ai

import com.rcplayer.app.core.model.AiHookTarget
import kotlin.math.roundToInt

data class MpvShaderPass(
    val index: Int,
    val description: String,
    val hookTarget: AiHookTarget,
    val binds: List<String>,
    val saveAs: String,
    val widthScale: Int,
    val heightScale: Int,
    val components: Int,
    val rawBody: String,
    val glEs300FragmentSource: String,
)

data class ParsedMpvShader(
    val hookTarget: AiHookTarget,
    val outputScaleFactor: Int,
    val passes: List<MpvShaderPass>,
)

object MpvShaderParser {
    private val identifier = Regex("[A-Za-z_][A-Za-z0-9_]*")
    private val doubleScale = Regex("""(?:^|\s)2(?:\.0+)?\s+\*""")
    private val hookFunction = Regex("""\bvec4\s+hook\s*\(\s*(?:void)?\s*\)\s*\{""")
    private val directive = Regex("""//!([A-Z]+)(?:\s+(.*))?""")

    fun parse(source: String): ParsedMpvShader {
        require(source.isNotBlank()) { "Empty shader" }
        val lines = source.removePrefix("\uFEFF").lines()
        val headers = lines.map { directive.matchEntire(it.trim())?.groupValues }
        require(headers.none { it?.get(1) == "COMPUTE" }) { "Unsupported //!COMPUTE shader" }
        val hooks = headers.indices.filter { headers[it]?.get(1) == "HOOK" }
        require(hooks.isNotEmpty()) { "Missing //!HOOK" }
        val starts = hooks.map { if (headers.getOrNull(it - 1)?.get(1) == "DESC") it - 1 else it }
        val passes = starts.mapIndexed { index, start ->
            val end = starts.getOrElse(index + 1) { lines.size }
            val fields = headers.subList(start, end).filterNotNull().groupBy({ it[1] }, { it[2] })
            fun value(key: String) = fields[key]?.last()
            fun scale(key: String) = if (doubleScale.containsMatchIn(value(key).orEmpty())) 2 else 1
            val hook = AiHookTarget.valueOf(fields.getValue("HOOK").single())
            val save = value("SAVE") ?: hook.name
            val components = value("COMPONENTS")?.toInt() ?: 4
            require(components in 1..4) { "Invalid COMPONENTS in pass $index" }
            val body = (start until end).filter { headers[it] == null }.joinToString("\n") { lines[it] }.trim()
            require(hookFunction.containsMatchIn(body)) { "Missing vec4 hook() in pass $index" }

            val binds = fields["BIND"].orEmpty().map { if (it == "HOOKED") hook.name else it }.toMutableSet()
            val alias = "HOOKED_" in body
            if (alias || "${hook.name}_" in body) binds.add(hook.name)
            require(identifier.matches(save) && binds.all(identifier::matches)) { "Invalid texture name in pass $index" }
            MpvShaderPass(
                index, value("DESC").orEmpty(), hook, binds.toList(), save,
                scale("WIDTH"), scale("HEIGHT"), components, body,
                fragmentSource(binds, hook.name, alias, body),
            )
        }
        val target = passes.first().hookTarget
        require(passes.all { it.hookTarget == target }) { "Mixed hook targets are unsupported" }
        val available = mutableSetOf("MAIN", target.name)
        for (pass in passes) {
            for (name in pass.binds) {
                require(name in available) { "Unknown texture $name in pass ${pass.index}" }
            }
            available.add(pass.saveAs)
        }
        val output = passes.lastOrNull { it.saveAs == target.name } ?: passes.last()
        return ParsedMpvShader(target, maxOf(output.widthScale, output.heightScale), passes)
    }

    private fun fragmentSource(binds: Set<String>, hook: String, alias: Boolean, body: String) = buildString {
        appendLine("#version 300 es")
        appendLine("precision highp float;")
        appendLine("precision highp int;")
        appendLine("precision highp sampler2D;")
        appendLine("in vec2 vTexCoord;")
        appendLine("out vec4 fragColor;")
        for (name in binds) {
            appendLine("uniform sampler2D u_$name;")
            appendLine("uniform vec2 u_${name}_size;")
            appendLine("uniform vec2 u_${name}_pt;")
            appendLine("#define ${name}_pos vTexCoord")
            appendLine("#define ${name}_size u_${name}_size")
            appendLine("#define ${name}_pt u_${name}_pt")
            appendLine("#define ${name}_tex(pos) texture(u_$name, (pos))")
            appendLine("#define ${name}_texOff(off) texture(u_$name, vTexCoord + u_${name}_pt * vec2(off))")
        }
        if (alias) {
            for (suffix in listOf("pos", "size", "pt", "tex", "texOff")) {
                appendLine("#define HOOKED_$suffix ${hook}_$suffix")
            }
        }
        appendLine(body)
        appendLine("void main() { fragColor = hook(); }")
    }

    fun computeOutputDimensions(
        inputWidth: Int,
        inputHeight: Int,
        scaleFactor: Int,
        maxWidth: Int = 3840,
        maxHeight: Int = 2160,
    ): Pair<Int, Int> {
        require(inputWidth > 0 && inputHeight > 0 && scaleFactor > 0 && maxWidth >= 2 && maxHeight >= 2)
        val scale = minOf(scaleFactor.toDouble(), maxWidth.toDouble() / inputWidth, maxHeight.toDouble() / inputHeight)
        fun even(size: Int, limit: Int) = (size * scale / 2).roundToInt().coerceIn(1, limit / 2) * 2
        return even(inputWidth, maxWidth) to even(inputHeight, maxHeight)
    }
}
