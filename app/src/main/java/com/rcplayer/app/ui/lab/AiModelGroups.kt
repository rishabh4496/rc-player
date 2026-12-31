package com.rcplayer.app.ui.lab

import com.rcplayer.app.core.model.AiModelRuntime
import com.rcplayer.app.core.model.AiModelSpec
import com.rcplayer.app.core.model.AiModelStatus
import java.util.Locale

internal enum class AiModelFamily(val title: String) {
    ANIME4K("Anime4K"),
    FSRCNN("FSRCNN"),
    NNEDI3("NNEDI3"),
    REAL_ESRGAN("Real-ESRGAN"),
    REAL_CUGAN("Real-CUGAN"),
    OTHER("Other models"),
}

internal data class AiModelFamilyGroup(
    val family: AiModelFamily,
    val models: List<AiModelStatus>,
)

internal val AiModelSpec.family: AiModelFamily
    get() = when {
        id.startsWith("anime4k_") -> AiModelFamily.ANIME4K
        id.startsWith("fsrcnn") -> AiModelFamily.FSRCNN
        id.startsWith("nnedi3") -> AiModelFamily.NNEDI3
        id.startsWith("realesr") -> AiModelFamily.REAL_ESRGAN
        id.startsWith("realcugan") -> AiModelFamily.REAL_CUGAN
        else -> AiModelFamily.OTHER
    }

/**
 * Groups the picker in a stable order. A family-name search reveals all of its variants;
 * a more specific search keeps only matching rows inside that family.
 */
internal fun groupAiModels(
    models: List<AiModelStatus>,
    query: String = "",
): List<AiModelFamilyGroup> {
    val normalizedQuery = normalizeModelSearch(query)
    val grouped = models.groupBy { it.spec.family }
    return AiModelFamily.entries.mapNotNull { family ->
        val familyModels = grouped[family].orEmpty()
        if (familyModels.isEmpty()) return@mapNotNull null

        val visibleModels = when {
            normalizedQuery.isEmpty() -> familyModels
            normalizeModelSearch(family.title).contains(normalizedQuery) -> familyModels
            else -> familyModels.filter { it.spec.matchesModelSearch(normalizedQuery) }
        }
        visibleModels.takeIf { it.isNotEmpty() }?.let { AiModelFamilyGroup(family, it) }
    }
}

private fun AiModelSpec.matchesModelSearch(normalizedQuery: String): Boolean =
    normalizeModelSearch(
        listOf(
            id,
            displayName,
            shortName,
            subtitle,
            repoName,
            license,
            if (runtime == AiModelRuntime.NCNN) "NCNN Vulkan neural inference" else "GPU GLSL shader",
        ).joinToString(" "),
    ).contains(normalizedQuery)

private fun normalizeModelSearch(value: String): String =
    value.lowercase(Locale.ROOT).filter(Char::isLetterOrDigit)
