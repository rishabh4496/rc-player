package com.rcplayer.app.ui.lab

import com.rcplayer.app.ui.components.rcSurface
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rcplayer.app.core.contracts.RcTheme
import com.rcplayer.app.core.model.AiModelRuntime
import com.rcplayer.app.core.model.AiModelSpec
import com.rcplayer.app.core.model.AiModelStatus
import java.util.Locale
import kotlin.math.roundToInt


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
) {
    val id: String get() = family.name
}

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

@Composable
internal fun AiRuntimeBadge(
    runtime: AiModelRuntime,
    modifier: Modifier = Modifier,
) {
    val p = RcTheme.palette
    val isNeural = runtime == AiModelRuntime.NCNN
    val tint = if (isNeural) p.secondaryAccent else p.accent
    val label = if (isNeural) "NCNN NEURAL" else "GPU SHADER"
    Text(
        text = label,
        modifier = modifier
            .clip(RcTheme.style.innerShape)
            .background(tint.copy(alpha = 0.14f))
            .border(0.5.dp, tint.copy(alpha = 0.36f), RcTheme.style.innerShape)
            .padding(horizontal = 7.dp, vertical = 3.dp),
        color = tint,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
internal fun AiDownloadProgressBar(
    progress: Float,
    isActive: Boolean,
    modifier: Modifier = Modifier,
) {
    val p = RcTheme.palette
    val clamped = progress.coerceIn(0f, 1f)
    val animatedProgress = if (isActive) {
        animateFloatAsState(
            targetValue = clamped,
            animationSpec = tween(180),
            label = "aiModelDownloadProgress",
        ).value
    } else {
        clamped
    }
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        LinearProgressIndicator(
            progress = { animatedProgress },
            modifier = Modifier
                .weight(1f)
                .height(4.dp)
                .clip(CircleShape),
            color = p.accent,
            trackColor = p.border.copy(alpha = 0.55f),
        )
        Text(
            text = "${(clamped * 100f).roundToInt()}%",
            color = p.accent,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
            maxLines = 1,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AiFamilyHeaderRow(
    group: AiModelFamilyGroup,
    isExpanded: Boolean,
    installedCount: Int,
    hasSelection: Boolean,
    onToggle: () -> Unit,
) {
    val p = RcTheme.palette
    val s = RcTheme.style
    val shape = s.cardShape
    val fill = p.card
    val runtime = group.models.firstOrNull()?.spec?.runtime ?: AiModelRuntime.GLSL_SHADER

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .rcSurface(shape, highlighted = hasSelection)
            .clickable(role = Role.Button, onClick = onToggle)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            imageVector = if (isExpanded) Icons.Default.ExpandMore else Icons.Default.ChevronRight,
            contentDescription = if (isExpanded) "Collapse ${group.family.title}" else "Expand ${group.family.title}",
            tint = if (hasSelection) p.accent else p.textMuted,
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = group.family.title,
                    color = p.textPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                AiRuntimeBadge(runtime = runtime)
            }
            Text(
                text = buildString {
                    append("${group.models.size} ${if (group.models.size == 1) "model" else "models"}")
                    if (installedCount > 0) append(" · $installedCount installed")
                },
                color = p.textMuted,
                fontSize = 12.sp,
                style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                maxLines = 1,
            )
        }
        if (hasSelection) {
            Text(
                text = "SELECTED",
                modifier = Modifier
                    .clip(RcTheme.style.innerShape)
                    .background(p.accent.copy(alpha = 0.16f))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                color = p.accent,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
        }
    }
}
