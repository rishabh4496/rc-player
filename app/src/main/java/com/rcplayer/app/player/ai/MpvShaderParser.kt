package com.rcplayer.app.player.ai

import com.rcplayer.app.core.model.AiHookTarget

data class MpvShaderPass(
    val index: Int,
    val description: String,
    val hookTarget: AiHookTarget,
    val binds: List<String>,
    val saveAs: String,
    val widthScale: Int,
    val heightScale: Int,
    val components: Int,
    val offsetX: Float,
    val offsetY: Float,
    val rawBody: String,
    val glEs300FragmentSource: String,
)

data class ParsedMpvShader(
    val hookTarget: AiHookTarget,
    val outputScaleFactor: Int,
    val passes: List<MpvShaderPass>,
    val outputWidthScale: Int = outputScaleFactor,
    val outputHeightScale: Int = outputScaleFactor,
    val outputOffsetX: Float = 0f,
    val outputOffsetY: Float = 0f,
)

object MpvShaderParser {
    private val identifier = Regex("[A-Za-z_][A-Za-z0-9_]*")
    private val doubleScale = Regex("""(?:^|\s)2(?:\.0+)?(?:\s+\*|\s+HOOKED\.[wh]\s+\*)""")
    private val hookFunction = Regex("""\bvec4\s+hook\s*\(\s*(?:void)?\s*\)\s*\{""")
    private val directive = Regex("""//!([A-Z]+)(?:\s+(.*))?""")

    /** Uses mediump arithmetic while keeping sampling coordinates and pixel-size uniforms precise. */
    fun toMediumpFragmentSource(highpSource: String): String = highpSource
        .replaceFirst(Regex("precision\\s+highp\\s+float\\s*;"), "precision mediump float;")
        .replace(Regex("(?m)^in\\s+vec2\\s+vTexCoord\\s*;"), "in highp vec2 vTexCoord;")
        .replace(Regex("(?m)^uniform\\s+vec2\\s+u_[A-Za-z0-9_]+_(?:size|pt)\\s*;")) {
            it.value.replaceFirst("uniform vec2", "uniform highp vec2")
        }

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
            fun offset(): Pair<Float, Float> = value("OFFSET")?.let { directive ->
                val parts = directive.trim().split(Regex("\\s+"))
                require(parts.size == 2) { "Unsupported //!OFFSET in pass $index" }
                val x = parts[0].toFloatOrNull()?.takeIf { it.isFinite() }
                    ?: throw IllegalArgumentException("Invalid //!OFFSET in pass $index")
                val y = parts[1].toFloatOrNull()?.takeIf { it.isFinite() }
                    ?: throw IllegalArgumentException("Invalid //!OFFSET in pass $index")
                x to y
            } ?: (0f to 0f)
            val hook = AiHookTarget.valueOf(fields.getValue("HOOK").single())
            val save = value("SAVE") ?: hook.name
            val components = value("COMPONENTS")?.toInt() ?: 4
            require(components in 1..4) { "Invalid COMPONENTS in pass $index" }
            val outputOffset = offset()
            val body = (start until end).filter { headers[it] == null }.joinToString("\n") { lines[it] }.trim()
            require(hookFunction.containsMatchIn(body)) { "Missing vec4 hook() in pass $index" }

            val binds = fields["BIND"].orEmpty().map { if (it == "HOOKED") hook.name else it }.toMutableSet()
            val alias = "HOOKED_" in body
            if (alias || "${hook.name}_" in body) binds.add(hook.name)
            require(identifier.matches(save) && binds.all(identifier::matches)) { "Invalid texture name in pass $index" }
            MpvShaderPass(
                index, value("DESC").orEmpty(), hook, binds.toList(), save,
                scale("WIDTH"), scale("HEIGHT"), components,
                outputOffset.first, outputOffset.second, body,
                fragmentSource(binds, hook.name, alias, body),
            )
        }
        val target = passes.first().hookTarget
        require(passes.all { it.hookTarget == target }) { "Mixed hook targets are unsupported" }
        var hookedWidthScale = 1
        var hookedHeightScale = 1
        val resolvedPasses = passes.map { pass ->
            val widthScale = hookedWidthScale * pass.widthScale
            val heightScale = hookedHeightScale * pass.heightScale
            require(widthScale in 1..2 && heightScale in 1..2) {
                "Only exact 1x or 2x neural scaling is supported in pass ${pass.index}"
            }
            val resolved = pass.copy(widthScale = widthScale, heightScale = heightScale)
            if (resolved.saveAs == target.name) {
                hookedWidthScale = widthScale
                hookedHeightScale = heightScale
            }
            resolved
        }
        val available = mutableSetOf("MAIN", target.name)
        for (pass in resolvedPasses) {
            for (name in pass.binds) {
                require(name in available) { "Unknown texture $name in pass ${pass.index}" }
            }
            available.add(pass.saveAs)
        }
        val output = resolvedPasses.lastOrNull { it.saveAs == target.name } ?: resolvedPasses.last()
        val (outputOffsetX, outputOffsetY) = resolvedPasses
            .filter { it.saveAs == target.name }
            .fold(0f to 0f) { (x, y), pass ->
                (x + pass.offsetX) to (y + pass.offsetY)
            }
        return ParsedMpvShader(
            target,
            maxOf(output.widthScale, output.heightScale),
            resolvedPasses,
            output.widthScale,
            output.heightScale,
            outputOffsetX,
            outputOffsetY,
        )
    }

    private fun fragmentSource(binds: Set<String>, hook: String, alias: Boolean, body: String) = buildString {
        appendLine("#version 300 es")
        appendLine("precision highp float;")
        appendLine("precision highp int;")
        appendLine("precision highp sampler2D;")
        appendLine("in vec2 vTexCoord;")
        appendLine("out vec4 fragColor;")
        append(textureDeclarations(binds, hook, alias))
        appendLine(body)
        appendLine("void main() { fragColor = hook(); }")
    }

    /** The samplers and mpv texture macros a pass body is written against. */
    internal fun textureDeclarations(binds: Collection<String>, hook: String, alias: Boolean) = buildString {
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
    }

    fun computeOutputDimensions(
        inputWidth: Int,
        inputHeight: Int,
        scaleFactor: Int,
        maxWidth: Int = 3840,
        maxHeight: Int = 2160,
    ): Pair<Int, Int> = computeOutputDimensionsForScales(
        inputWidth, inputHeight, scaleFactor, scaleFactor, maxWidth, maxHeight,
    )

    fun computeOutputDimensionsForScales(
        inputWidth: Int,
        inputHeight: Int,
        widthScale: Int,
        heightScale: Int,
        maxWidth: Int = 3840,
        maxHeight: Int = 2160,
    ): Pair<Int, Int> {
        require(inputWidth > 0 && inputHeight > 0) { "Input dimensions must be positive" }
        require(widthScale in 1..2 && heightScale in 1..2) { "Only exact 1x or 2x neural scaling is supported" }
        require(maxWidth > 0 && maxHeight > 0) { "Output limits must be positive" }

        val width = inputWidth.toLong() * widthScale
        val height = inputHeight.toLong() * heightScale
        val maxLongEdge = maxOf(maxWidth, maxHeight).toLong()
        val maxShortEdge = minOf(maxWidth, maxHeight).toLong()
        require(maxOf(width, height) <= maxLongEdge && minOf(width, height) <= maxShortEdge) {
            "Exact ${widthScale}x-by-${heightScale}x neural output requires ${width}x${height}, " +
                "exceeding the supported ${maxWidth}x${maxHeight} limit"
        }
        return width.toInt() to height.toInt()
    }

    const val MAX_INTERMEDIATE_TARGET_BYTES = 256L * 1024L * 1024L

    /** Estimates every distinct render target in the pass lifetime plan, plus the optional luma target. */
    fun estimateIntermediateAllocationBytes(
        inputWidth: Int,
        inputHeight: Int,
        shader: ParsedMpvShader,
        maxBytes: Long = MAX_INTERMEDIATE_TARGET_BYTES,
    ): Long {
        require(maxBytes > 0) { "Intermediate allocation limit must be positive" }
        require(shader.passes.isNotEmpty()) { "Shader has no passes" }

        val slotSizes = mutableMapOf<Int, Pair<Int, Int>>()
        val slots = shader.targetSlots()
        shader.passes.forEachIndexed { index, pass ->
            val dimensions = computeOutputDimensionsForScales(
                inputWidth, inputHeight, pass.widthScale, pass.heightScale,
            )
            slotSizes.putIfAbsent(slots[index], dimensions)
        }

        fun rgba16fBytes(width: Int, height: Int): Long =
            Math.multiplyExact(Math.multiplyExact(width.toLong(), height.toLong()), 8L)

        var bytes = slotSizes.values.fold(0L) { total, (width, height) ->
            Math.addExact(total, rgba16fBytes(width, height))
        }
        if (shader.hookTarget == AiHookTarget.LUMA) {
            bytes = Math.addExact(bytes, rgba16fBytes(inputWidth, inputHeight))
        }
        require(bytes <= maxBytes) {
            "Neural shader intermediates require ${bytes / (1024 * 1024)} MiB, " +
                "exceeding the ${maxBytes / (1024 * 1024)} MiB allocation limit"
        }
        return bytes
    }
}
