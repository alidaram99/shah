package io.miro.shah.core.designsystem.components.session

import androidx.annotation.StringRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.miro.shah.core.designsystem.R
import io.miro.shah.core.designsystem.ShahDuration
import io.miro.shah.core.designsystem.ShahEasing
import io.miro.shah.core.designsystem.ShahLayout
import io.miro.shah.core.designsystem.ShahMotion
import io.miro.shah.core.designsystem.ShahRadius
import io.miro.shah.core.designsystem.ShahSpace
import io.miro.shah.core.designsystem.ShahStateLayer
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.components.focusRing
import io.miro.shah.core.designsystem.icons.ShahIcons
import io.miro.shah.core.designsystem.isArabic
import io.miro.shah.core.designsystem.ltrIsolate
import kotlinx.coroutines.delay

/** Per-game pattern verdict shown by [RepeatMarker] (08-COMPONENTS-AND-TOKENS.md §9.1). */
enum class RepeatOutcome {
    Repeated,
    Avoided,
    Untested,
    Mixed,
}

/** Marker size: [Compact] (16dp, [RepeatTimeline]) or [Large] (20dp, [RepeatTimelineRow] / RepeatCard). */
enum class RepeatMarkerSize(val dp: Dp) {
    Compact(ShahLayout.repeatMarker),
    Large(ShahLayout.repeatMarkerLarge),
}

/** Maps per-game repeat and avoided counts from `recurrence_events` to a [RepeatOutcome]. */
fun repeatOutcomeFromCounts(repeatedCount: Int, avoidedCount: Int): RepeatOutcome = when {
    repeatedCount > 0 && avoidedCount > 0 -> RepeatOutcome.Mixed
    repeatedCount > 0 -> RepeatOutcome.Repeated
    avoidedCount > 0 -> RepeatOutcome.Avoided
    else -> RepeatOutcome.Untested
}

@Immutable
data class RepeatTimelineSlice(
    val visible: List<RepeatOutcome>,
    val hiddenCount: Int,
)

/**
 * Computes the visible window for [RepeatTimeline] (08-COMPONENTS-AND-TOKENS.md §9):
 * up to [maxNormal] (default 10) markers at standard font scale, or the last [maxLargeFont] (default 5)
 * markers plus `hiddenCount` (`+N`) when `fontScale >= 1.5`.
 */
fun sliceRepeatTimeline(
    outcomes: List<RepeatOutcome>,
    fontScale: Float,
    maxNormal: Int = 10,
    maxLargeFont: Int = 5,
): RepeatTimelineSlice {
    if (outcomes.isEmpty()) return RepeatTimelineSlice(emptyList(), 0)
    val window = outcomes.takeLast(maxNormal.coerceAtLeast(1))
    return if (fontScale >= 1.5f && window.size > maxLargeFont) {
        val visible = window.takeLast(maxLargeFont.coerceAtLeast(1))
        RepeatTimelineSlice(visible = visible, hiddenCount = window.size - visible.size)
    } else {
        RepeatTimelineSlice(visible = window, hiddenCount = 0)
    }
}

@get:StringRes
val RepeatOutcome.labelRes: Int
    get() = when (this) {
        RepeatOutcome.Repeated -> R.string.repeat_status_repeated
        RepeatOutcome.Avoided -> R.string.repeat_status_avoided
        RepeatOutcome.Untested -> R.string.repeat_status_untested
        RepeatOutcome.Mixed -> R.string.repeat_status_mixed
    }

/** Localized status label for a [RepeatOutcome]; supports the two-state fallback (DECISIONS Q-R1). */
@Composable
fun repeatOutcomeLabel(outcome: RepeatOutcome, twoStateFallback: Boolean = false): String = when {
    twoStateFallback && (outcome == RepeatOutcome.Avoided || outcome == RepeatOutcome.Untested) ->
        stringResource(R.string.repeat_status_didnt_repeat)
    else -> stringResource(outcome.labelRes)
}

/** Pure TalkBack content description builder for [RepeatTimelineRow] (05-DID-IT-REPEAT.md). */
fun repeatRowContentDescription(
    title: String,
    statusLabel: String,
    detail: String?,
    isArabic: Boolean,
): String {
    val head = "$title: $statusLabel."
    return if (!detail.isNullOrBlank()) "$head $detail" else head
}

/**
 * Distinct shape + colour marker for "Did it repeat?" (08-COMPONENTS-AND-TOKENS.md §9.1).
 *
 * - [RepeatOutcome.Repeated]: rounded square (30% corner radius, mistake shape family) in `repeatRepeated` (`warning`).
 * - [RepeatOutcome.Avoided]: filled circle in `repeatAvoided` (`success`) with an `onSuccess` check.
 * - [RepeatOutcome.Untested]: centred 6dp dot (37.5% of box) in `repeatUntested` (`outlineStrong`).
 * - [RepeatOutcome.Mixed]: rounded square split along reading direction (inline-start `warning`, inline-end `success`).
 *
 * Rule: always draw on `surface` (cards), never on `surfaceSunken`.
 */
@Composable
fun RepeatMarker(
    outcome: RepeatOutcome,
    modifier: Modifier = Modifier,
    size: RepeatMarkerSize = RepeatMarkerSize.Compact,
    contentDescription: String? = null,
) {
    val c = ShahTheme.colors
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val semanticsModifier = if (contentDescription != null) {
        Modifier.semantics { this.contentDescription = contentDescription }
    } else {
        Modifier
    }

    Canvas(modifier.size(size.dp).then(semanticsModifier)) {
        val d = this.size.minDimension
        when (outcome) {
            RepeatOutcome.Repeated -> {
                val r = d * 0.30f
                drawRoundRect(
                    color = c.repeatRepeated,
                    topLeft = Offset.Zero,
                    size = Size(d, d),
                    cornerRadius = CornerRadius(r, r),
                )
            }
            RepeatOutcome.Avoided -> {
                drawCircle(color = c.repeatAvoided, radius = d / 2f, center = Offset(d / 2f, d / 2f))
                val checkPath = Path().apply {
                    moveTo(d * 0.27f, d * 0.52f)
                    lineTo(d * 0.43f, d * 0.68f)
                    lineTo(d * 0.74f, d * 0.35f)
                }
                drawPath(
                    path = checkPath,
                    color = c.onSuccess,
                    style = Stroke(
                        width = (d * 0.13f).coerceAtLeast(1.5.dp.toPx()),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                    ),
                )
            }
            RepeatOutcome.Untested -> {
                drawCircle(color = c.repeatUntested, radius = d * 0.375f / 2f, center = Offset(d / 2f, d / 2f))
            }
            RepeatOutcome.Mixed -> {
                val r = d * 0.30f
                val clip = Path().apply {
                    addRoundRect(RoundRect(0f, 0f, d, d, CornerRadius(r, r)))
                }
                val leftColor = if (rtl) c.repeatAvoided else c.repeatRepeated
                val rightColor = if (rtl) c.repeatRepeated else c.repeatAvoided
                clipPath(clip) {
                    drawRect(color = leftColor, topLeft = Offset.Zero, size = Size(d / 2f, d))
                    drawRect(color = rightColor, topLeft = Offset(d / 2f, 0f), size = Size(d / 2f, d))
                }
            }
        }
    }
}

/**
 * Compact per-game repeat timeline for PatternCard (08-COMPONENTS-AND-TOKENS.md §9).
 *
 * Up to 10 [RepeatMarker]s (16dp each, 8dp gap), oldest at inline-start → newest at inline-end.
 * At `fontScale >= 1.5`, shows the last 5 markers + a `"+N"` caption. Not focusable on its own
 * (the enclosing card summarises it).
 */
@Composable
fun RepeatTimeline(
    outcomes: List<RepeatOutcome>,
    modifier: Modifier = Modifier,
    maxVisibleNormal: Int = 10,
    maxVisibleLargeFont: Int = 5,
    animateStagger: Boolean = false,
) {
    val c = ShahTheme.colors
    val reduceMotion = ShahTheme.reduceMotion
    val slice = sliceRepeatTimeline(
        outcomes = outcomes,
        fontScale = LocalDensity.current.fontScale,
        maxNormal = maxVisibleNormal,
        maxLargeFont = maxVisibleLargeFont,
    )
    if (slice.visible.isEmpty()) return

    Row(
        modifier = modifier.clearAndSetSemantics { hideFromAccessibility() },
        horizontalArrangement = Arrangement.spacedBy(ShahLayout.repeatTimelineGap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        slice.visible.forEachIndexed { index, outcome ->
            val itemAlpha = remember(index, animateStagger, reduceMotion) {
                Animatable(if (animateStagger && !reduceMotion) 0f else 1f)
            }
            LaunchedEffect(index, animateStagger, reduceMotion) {
                if (animateStagger && !reduceMotion) {
                    delay((index * ShahMotion.timelineStaggerMs).toLong())
                    itemAlpha.animateTo(1f, tween(ShahDuration.short, easing = ShahEasing.Enter))
                } else {
                    itemAlpha.snapTo(1f)
                }
            }
            RepeatMarker(
                outcome = outcome,
                size = RepeatMarkerSize.Compact,
                modifier = Modifier.alpha(itemAlpha.value),
            )
        }
        if (slice.hiddenCount > 0) {
            Text(
                text = ltrIsolate("+${slice.hiddenCount}"),
                style = ShahTheme.type.caption,
                color = c.textSecondary,
                maxLines = 1,
            )
        }
    }
}

/**
 * Shared row helper for D1 RepeatCard and D2 full pattern timelines (08-COMPONENTS-AND-TOKENS.md §9,
 * 05-DID-IT-REPEAT.md).
 *
 * Min height `listRowTwoLine` (72dp), leading 20dp [RepeatMarker], pattern/game title (`titleSmall`),
 * status word (`label`, coloured per [outcome]), optional detail line (`bodySmall`) with an optional
 * [leadingDetailSlot] (e.g. a `MoveChip`), and a trailing auto-mirrored chevron ONLY when [onClick]
 * is non-null. At `fontScale >= 1.5`, the status word drops beneath the title so nothing truncates.
 */
@Composable
fun RepeatTimelineRow(
    outcome: RepeatOutcome,
    title: String,
    statusLabel: String,
    modifier: Modifier = Modifier,
    detail: String? = null,
    leadingDetailSlot: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    contentDescription: String? = null,
) {
    val c = ShahTheme.colors
    val ctx = LocalContext.current
    val largeFont = LocalDensity.current.fontScale >= 1.5f
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(ShahRadius.md)

    val statusColor: Color = when (outcome) {
        RepeatOutcome.Repeated, RepeatOutcome.Mixed -> c.repeatRepeated
        RepeatOutcome.Avoided -> c.repeatAvoided
        RepeatOutcome.Untested -> c.textSecondary
    }
    val a11y = contentDescription ?: repeatRowContentDescription(
        title = title,
        statusLabel = statusLabel,
        detail = detail,
        isArabic = isArabic(ctx),
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = ShahLayout.listRowTwoLine)
            .focusRing(focused && onClick != null, shape)
            .clip(shape)
            .drawWithContent {
                if (pressed && onClick != null) {
                    drawRect(c.textPrimary.copy(alpha = ShahStateLayer.pressed))
                }
                drawContent()
            }
            .then(
                if (onClick != null) {
                    Modifier.clickable(
                        interactionSource = interaction,
                        indication = null,
                        role = Role.Button,
                        onClick = onClick,
                    )
                } else {
                    Modifier
                },
            )
            .semantics(mergeDescendants = true) { this.contentDescription = a11y }
            .padding(horizontal = ShahSpace.xs, vertical = ShahSpace.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RepeatMarker(outcome = outcome, size = RepeatMarkerSize.Large)
        Spacer(Modifier.width(ShahSpace.md))
        Column(Modifier.weight(1f)) {
            if (largeFont) {
                Text(
                    text = title,
                    style = ShahTheme.type.titleSmall,
                    color = c.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(ShahSpace.xxs))
                Text(
                    text = statusLabel,
                    style = ShahTheme.type.label,
                    color = statusColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm),
                ) {
                    Text(
                        text = title,
                        style = ShahTheme.type.titleSmall,
                        color = c.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = statusLabel,
                        style = ShahTheme.type.label,
                        color = statusColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (leadingDetailSlot != null || !detail.isNullOrBlank()) {
                Spacer(Modifier.height(ShahSpace.xs))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm),
                ) {
                    if (leadingDetailSlot != null) {
                        leadingDetailSlot()
                    }
                    if (!detail.isNullOrBlank()) {
                        Text(
                            text = detail,
                            style = ShahTheme.type.bodySmall,
                            color = c.textSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        if (onClick != null) {
            Spacer(Modifier.width(ShahSpace.sm))
            Icon(
                imageVector = ShahIcons.ChevronEnd,
                contentDescription = null,
                tint = c.textSecondary,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}
