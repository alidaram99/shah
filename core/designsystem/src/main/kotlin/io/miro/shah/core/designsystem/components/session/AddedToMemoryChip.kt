package io.miro.shah.core.designsystem.components.session

import androidx.compose.animation.core.Animatable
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.scale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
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
import io.miro.shah.core.designsystem.icons.ShahIcons
import kotlinx.coroutines.delay

/** Pure helper returning TalkBack description for [AddedToMemoryChip]. */
fun addedToMemoryContentDescription(
    prefix: String,
    nextReviewLabel: String,
    template: String,
): String = String.format(template, prefix, nextReviewLabel)

/**
 * Assist chip shown after a fixed position or missed puzzle is scheduled into spaced repetition
 * (08-COMPONENTS-AND-TOKENS.md §5).
 *
 * Visual height >= 32dp (48dp touch target), `surfaceSunken` fill (+1dp `outline` in dark),
 * leading 16dp [ShahIcons.EventRepeat] in `primary`, `bodySmall` in `textPrimary`.
 * When [animateEntrance] is true, fades in (`short`, 150ms) after a 150ms delay (instant in reduce-motion).
 */
@Composable
fun AddedToMemoryChip(
    nextReviewLabel: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    animateEntrance: Boolean = false,
    prefixLabel: String? = null,
) {
    val c = ShahTheme.colors
    val reduceMotion = ShahTheme.reduceMotion
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val focused by interaction.collectIsFocusedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed && !reduceMotion) ShahMotion.pressScale else 1f,
        animationSpec = tween(ShahDuration.micro, easing = ShahEasing.Standard),
        label = "memoryChipPress",
    )

    val entranceAlpha = remember(animateEntrance, reduceMotion) {
        Animatable(if (animateEntrance && !reduceMotion) 0f else 1f)
    }
    LaunchedEffect(animateEntrance, reduceMotion) {
        if (animateEntrance && !reduceMotion) {
            delay(ShahMotion.memoryChipEnterDelayMs.toLong())
            entranceAlpha.animateTo(1f, tween(ShahDuration.short, easing = ShahEasing.Enter))
        } else {
            entranceAlpha.snapTo(1f)
        }
    }

    val prefix = prefixLabel ?: stringResource(R.string.memory_added_prefix)
    val visibleText = stringResource(R.string.memory_added_chip, prefix, nextReviewLabel)
    val a11y = stringResource(R.string.memory_added_a11y, prefix, nextReviewLabel)

    Box(
        modifier = modifier
            .alpha(entranceAlpha.value)
            .defaultMinSize(minHeight = ShahLayout.minTouch)
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics(mergeDescendants = true) { contentDescription = a11y },
        contentAlignment = Alignment.CenterStart,
    ) {
        Row(
            modifier = Modifier
                .scale(pressScale)
                .focusRing(focused, ShahShape.chip)
                .heightIn(min = ShahLayout.memoryChipHeight)
                .clip(ShahShape.chip)
                .drawWithContent {
                    drawRect(c.surfaceSunken)
                    if (pressed) drawRect(c.textPrimary.copy(alpha = ShahStateLayer.pressed))
                    drawContent()
                }
                .then(if (c.isDark) Modifier.border(BorderStroke(1.dp, c.outline), ShahShape.chip) else Modifier)
                .padding(horizontal = ShahSpace.md, vertical = ShahSpace.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm),
        ) {
            Icon(
                imageVector = ShahIcons.EventRepeat,
                contentDescription = null,
                tint = c.primary,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = visibleText,
                style = ShahTheme.type.bodySmall,
                color = c.textPrimary,
            )
        }
    }
}
