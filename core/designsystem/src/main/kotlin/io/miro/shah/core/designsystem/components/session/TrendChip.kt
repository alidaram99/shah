package io.miro.shah.core.designsystem.components.session

import androidx.annotation.StringRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.miro.shah.core.designsystem.R
import io.miro.shah.core.designsystem.ShahColors
import io.miro.shah.core.designsystem.ShahDuration
import io.miro.shah.core.designsystem.ShahEasing
import io.miro.shah.core.designsystem.ShahLayout
import io.miro.shah.core.designsystem.ShahMotion
import io.miro.shah.core.designsystem.ShahShape
import io.miro.shah.core.designsystem.ShahSpace
import io.miro.shah.core.designsystem.ShahStateLayer
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.components.focusRing
import io.miro.shah.core.designsystem.icons.ShahIcons

/** Pattern trend states shown in [TrendChip] (08-COMPONENTS-AND-TOKENS.md §7). */
enum class PatternTrend {
    Improving,
    Steady,
    Attention,
    CameBack,
    TooEarly,
    Mastered,
}

/** Visual size of [TrendChip]: [Normal] (28dp, PatternCard) or [Large] (36dp, M2 detail). */
enum class TrendChipSize {
    Normal,
    Large,
}

/**
 * Maps `:core:data` `player_patterns.trend` strings (`NEW`, `RISING`, `STEADY`, `FALLING`, `GONE`)
 * and mastery flags to a UI [PatternTrend].
 *
 * Note: mistake-rate `FALLING` means quality is [PatternTrend.Improving]; mistake-rate `RISING`
 * means [PatternTrend.Attention].
 */
fun classifyPatternTrend(
    rawTrend: String?,
    isMastered: Boolean = false,
    cameBack: Boolean = false,
): PatternTrend {
    if (cameBack) return PatternTrend.CameBack
    if (isMastered) return PatternTrend.Mastered
    return when (rawTrend?.trim()?.uppercase()) {
        "FALLING", "IMPROVING" -> PatternTrend.Improving
        "STEADY" -> PatternTrend.Steady
        "RISING", "ATTENTION" -> PatternTrend.Attention
        "CAME_BACK" -> PatternTrend.CameBack
        "GONE", "MASTERED" -> PatternTrend.Mastered
        else -> PatternTrend.TooEarly
    }
}

/**
 * Classifies a pattern trend from mistake-per-game rates in two rolling windows (DECISIONS Q-M1:
 * default `minGamesPerWindow = 6`). Lower [recentRate] than [previousRate] means improving.
 */
fun classifyTrendFromRates(
    recentRate: Double,
    previousRate: Double,
    recentGames: Int,
    previousGames: Int,
    minGamesPerWindow: Int = 6,
    isMastered: Boolean = false,
    cameBack: Boolean = false,
    tolerance: Double = 0.05,
): PatternTrend = when {
    cameBack -> PatternTrend.CameBack
    isMastered -> PatternTrend.Mastered
    recentGames < minGamesPerWindow || previousGames < minGamesPerWindow -> PatternTrend.TooEarly
    recentRate <= previousRate - tolerance -> PatternTrend.Improving
    recentRate >= previousRate + tolerance -> PatternTrend.Attention
    else -> PatternTrend.Steady
}

@get:StringRes
val PatternTrend.labelRes: Int
    get() = when (this) {
        PatternTrend.Improving -> R.string.trend_improving
        PatternTrend.Steady -> R.string.trend_steady
        PatternTrend.Attention -> R.string.trend_attention
        PatternTrend.CameBack -> R.string.trend_came_back
        PatternTrend.TooEarly -> R.string.trend_too_early
        PatternTrend.Mastered -> R.string.trend_mastered
    }

@Composable
fun patternTrendLabel(trend: PatternTrend): String = stringResource(trend.labelRes)

internal data class TrendChipColors(val container: Color, val content: Color, val darkOutline: Boolean)

internal fun ShahColors.trendChipColors(trend: PatternTrend): TrendChipColors = when (trend) {
    PatternTrend.Improving -> TrendChipColors(trendImprovingContainer, onTrendImprovingContainer, darkOutline = false)
    PatternTrend.Steady, PatternTrend.TooEarly -> TrendChipColors(trendSteadyContainer, onTrendSteadyContainer, darkOutline = true)
    PatternTrend.Attention, PatternTrend.CameBack -> TrendChipColors(trendAttentionContainer, onTrendAttentionContainer, darkOutline = false)
    PatternTrend.Mastered -> TrendChipColors(primaryContainer, onPrimaryContainer, darkOutline = false)
}

internal fun trendChipIcon(trend: PatternTrend): ImageVector = when (trend) {
    PatternTrend.Improving -> ShahIcons.TrendingUp
    PatternTrend.Steady -> ShahIcons.TrendingFlat
    PatternTrend.Attention -> ShahIcons.TrendingDown
    PatternTrend.CameBack -> ShahIcons.Replay
    PatternTrend.TooEarly -> ShahIcons.HourglassEmpty
    PatternTrend.Mastered -> ShahIcons.EightPointStar
}

/**
 * Trend pill for Coach memory pattern cards & detail screens (08-COMPONENTS-AND-TOKENS.md §7).
 *
 * Normal variant: min height 28dp (`labelSmall`, 16dp icon). Large variant (M2): min height 36dp
 * (`label`, 18dp icon). When [onClick] is provided, expands its touch target to 48dp.
 * Trend arrows mirror automatically in RTL because they lie on the reading-direction time axis.
 */
@Composable
fun TrendChip(
    trend: PatternTrend,
    modifier: Modifier = Modifier,
    size: TrendChipSize = TrendChipSize.Normal,
    onClick: (() -> Unit)? = null,
    label: String? = null,
) {
    val c = ShahTheme.colors
    val colors = c.trendChipColors(trend)
    val icon = trendChipIcon(trend)
    val text = label ?: patternTrendLabel(trend)
    val reduceMotion = ShahTheme.reduceMotion

    val minHeight = if (size == TrendChipSize.Large) ShahLayout.trendChipHeightLarge else ShahLayout.trendChipHeight
    val hPad = if (size == TrendChipSize.Large) ShahSpace.md else 10.dp
    val vPad = if (size == TrendChipSize.Large) 6.dp else ShahSpace.xs
    val iconSize = if (size == TrendChipSize.Large) 18.dp else 16.dp
    val textStyle = if (size == TrendChipSize.Large) ShahTheme.type.label else ShahTheme.type.labelSmall

    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val focused by interaction.collectIsFocusedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed && onClick != null && !reduceMotion) ShahMotion.pressScale else 1f,
        animationSpec = tween(ShahDuration.micro, easing = ShahEasing.Standard),
        label = "trendPress",
    )

    val outerModifier = if (onClick != null) {
        modifier
            .defaultMinSize(minHeight = ShahLayout.minTouch)
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics(mergeDescendants = true) { contentDescription = text }
    } else {
        modifier.semantics(mergeDescendants = true) { contentDescription = text }
    }

    Box(modifier = outerModifier, contentAlignment = Alignment.Center) {
        Row(
            modifier = Modifier
                .scale(pressScale)
                .focusRing(focused && onClick != null, ShahShape.chip)
                .heightIn(min = minHeight)
                .clip(ShahShape.chip)
                .drawWithContent {
                    drawRect(colors.container)
                    if (pressed && onClick != null) {
                        drawRect(colors.content.copy(alpha = ShahStateLayer.pressed))
                    }
                    drawContent()
                }
                .then(
                    if (c.isDark && colors.darkOutline) {
                        Modifier.border(BorderStroke(1.dp, c.outline), ShahShape.chip)
                    } else {
                        Modifier
                    },
                )
                .padding(horizontal = hPad, vertical = vPad),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (size == TrendChipSize.Large) 6.dp else ShahSpace.xs),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = colors.content,
                modifier = Modifier.size(iconSize),
            )
            Text(
                text = text,
                style = textStyle,
                color = colors.content,
            )
        }
    }
}
