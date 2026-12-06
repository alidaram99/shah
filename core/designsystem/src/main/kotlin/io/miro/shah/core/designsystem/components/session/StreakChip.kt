package io.miro.shah.core.designsystem.components.session

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.scale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.miro.shah.core.designsystem.InterFamily
import io.miro.shah.core.designsystem.R
import io.miro.shah.core.designsystem.ShahDuration
import io.miro.shah.core.designsystem.ShahEasing
import io.miro.shah.core.designsystem.ShahLayout
import io.miro.shah.core.designsystem.ShahMotion
import io.miro.shah.core.designsystem.ShahShape
import io.miro.shah.core.designsystem.ShahSpace
import io.miro.shah.core.designsystem.ShahStateLayer
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.components.focusRing
import io.miro.shah.core.designsystem.formatDayCount
import io.miro.shah.core.designsystem.icons.ShahIcons
import io.miro.shah.core.designsystem.ltrIsolate

/** Pure helper returning the TalkBack label for [StreakChip] given localized templates. */
fun streakChipContentDescription(
    formattedDays: String,
    countedToday: Boolean,
    countedTemplate: String,
    notCountedTemplate: String,
): String = String.format(if (countedToday) countedTemplate else notCountedTemplate, formattedDays)

/**
 * Streak chip (08-COMPONENTS-AND-TOKENS.md §3, 01-TODAY-SESSION-HUB.md §1.7).
 *
 * Hidden when [streakDays] <= 0. Visual height 32dp inside a 48dp touch target, `surfaceSunken` fill
 * (+1dp `outline` in dark). Crown dots are tinted `streak` (`accent`, decorative on light) when
 * [countedToday] is true, or `outlineStrong` when today is not yet counted (no warning color).
 * Supports one-time count-up + saffron dot pulse (`1 -> 1.15 -> 1`, 450ms); instant in reduce-motion.
 */
@Composable
fun StreakChip(
    streakDays: Int,
    countedToday: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    animatePulse: Boolean = false,
) {
    if (streakDays <= 0) return
    val c = ShahTheme.colors
    val reduceMotion = ShahTheme.reduceMotion
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val focused by interaction.collectIsFocusedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed && !reduceMotion) ShahMotion.pressScale else 1f,
        animationSpec = tween(ShahDuration.micro, easing = ShahEasing.Standard),
        label = "streakPress",
    )

    var lastDays by remember { mutableIntStateOf(streakDays) }
    val dotScale = remember { Animatable(1f) }
    LaunchedEffect(streakDays, animatePulse, reduceMotion) {
        val incremented = streakDays > lastDays
        lastDays = streakDays
        if ((incremented || animatePulse) && !reduceMotion) {
            val halfMs = ShahMotion.streakPulseMs / 2
            dotScale.animateTo(ShahMotion.streakPulseScale, tween(halfMs, easing = ShahEasing.Enter))
            dotScale.animateTo(1f, tween(ShahMotion.streakPulseMs - halfMs, easing = ShahEasing.Standard))
        } else {
            dotScale.snapTo(1f)
        }
    }

    val daysText = formatDayCount(streakDays)
    val a11y = if (countedToday) {
        stringResource(R.string.streak_a11y, daysText)
    } else {
        stringResource(R.string.streak_a11y_not_counted_today, daysText)
    }
    val iconTint = if (countedToday) c.streak else c.outlineStrong

    Box(
        modifier = modifier
            .defaultMinSize(minWidth = ShahLayout.minTouch, minHeight = ShahLayout.minTouch)
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics(mergeDescendants = true) { contentDescription = a11y },
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .scale(pressScale)
                .focusRing(focused, ShahShape.chip)
                .heightIn(min = ShahLayout.streakChipHeight)
                .clip(ShahShape.chip)
                .drawWithContent {
                    drawRect(c.surfaceSunken)
                    if (pressed) drawRect(c.textPrimary.copy(alpha = ShahStateLayer.pressed))
                    drawContent()
                }
                .then(if (c.isDark) Modifier.border(BorderStroke(1.dp, c.outline), ShahShape.chip) else Modifier)
                .padding(horizontal = ShahSpace.md, vertical = ShahSpace.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(ShahSpace.xs),
        ) {
            Icon(
                imageVector = ShahIcons.CrownDots,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier
                    .size(16.dp)
                    .scale(dotScale.value),
            )
            AnimatedContent(
                targetState = streakDays,
                transitionSpec = {
                    if (reduceMotion) {
                        fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                    } else {
                        (slideInVertically(tween(ShahDuration.medium, easing = ShahEasing.Standard)) { it } +
                            fadeIn(tween(ShahDuration.medium))) togetherWith
                            (slideOutVertically(tween(ShahDuration.medium, easing = ShahEasing.Standard)) { -it } +
                                fadeOut(tween(ShahDuration.short)))
                    }
                },
                label = "streakCount",
            ) { days ->
                Text(
                    text = ltrIsolate(days.toString()),
                    style = ShahTheme.type.label.copy(
                        fontFamily = InterFamily,
                        fontFeatureSettings = "tnum",
                    ),
                    color = c.textPrimary,
                    maxLines = 1,
                )
            }
        }
    }
}
