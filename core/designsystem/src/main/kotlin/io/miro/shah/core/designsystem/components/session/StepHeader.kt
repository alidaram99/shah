package io.miro.shah.core.designsystem.components.session

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.miro.shah.core.designsystem.R
import io.miro.shah.core.designsystem.ShahDuration
import io.miro.shah.core.designsystem.ShahEasing
import io.miro.shah.core.designsystem.ShahElevation
import io.miro.shah.core.designsystem.ShahLayout
import io.miro.shah.core.designsystem.ShahMotion
import io.miro.shah.core.designsystem.ShahSpace
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.components.ShahIconButton
import io.miro.shah.core.designsystem.icons.ShahIcons
import kotlinx.coroutines.launch

/** State of a single segment in [SessionProgressBar] (08-COMPONENTS-AND-TOKENS.md §2). */
enum class SessionSegmentState {
    Upcoming,
    InProgress,
    Done,
    Skipped,
    Rest,
}

@Immutable
data class SessionSegment(
    val state: SessionSegmentState,
    /** Inner progress in [0f, 1f], used when [state] is [SessionSegmentState.InProgress]. */
    val progress: Float = 0f,
)

@Immutable
data class SessionProgress(
    val segments: List<SessionSegment>,
)

/** Computes the active fill fraction in [0f, 1f] for a single [SessionSegment]. */
fun sessionSegmentFillFraction(segment: SessionSegment): Float = when (segment.state) {
    SessionSegmentState.Done -> 1f
    SessionSegmentState.InProgress -> segment.progress.coerceIn(0f, 1f)
    SessionSegmentState.Upcoming, SessionSegmentState.Skipped, SessionSegmentState.Rest -> 0f
}

/**
 * Small top bar for session steps (08-COMPONENTS-AND-TOKENS.md §2):
 * 64dp height, close icon (✕, not mirrored) at inline-start, heading title start-aligned after close,
 * optional info and overflow icon buttons at inline-end. Elevation e0 at rest, e2 after scroll.
 * When [progress] is provided, renders [SessionProgressBar] directly underneath, inset by `screenPadding`.
 */
@Composable
fun StepHeader(
    title: String,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    elevated: Boolean = false,
    onInfo: (() -> Unit)? = null,
    onOverflow: (() -> Unit)? = null,
    titleContentDescription: String? = null,
    progress: SessionProgress? = null,
    trailingActions: (@Composable RowScope.() -> Unit)? = null,
) {
    val c = ShahTheme.colors
    val largeFont = LocalDensity.current.fontScale >= 1.5f

    Column(
        modifier
            .fillMaxWidth()
            .then(
                if (elevated && !c.isDark) {
                    Modifier.shadow(
                        ShahElevation.e2,
                        RoundedCornerShape(0.dp),
                        ambientColor = ShahElevation.shadowColor,
                        spotColor = ShahElevation.shadowColor,
                    )
                } else {
                    Modifier
                },
            )
            .background(if (elevated && c.isDark) c.surfaceRaised else c.bg),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(ShahLayout.topBarHeight)
                .padding(horizontal = ShahSpace.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ShahIconButton(
                icon = ShahIcons.Close,
                contentDescription = stringResource(R.string.action_close),
                onClick = onClose,
            )
            Text(
                text = title,
                style = ShahTheme.type.titleSmall,
                color = c.textPrimary,
                maxLines = if (largeFont) 2 else 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = ShahSpace.xs)
                    .semantics {
                        heading()
                        if (titleContentDescription != null) {
                            contentDescription = titleContentDescription
                        }
                    },
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (onInfo != null) {
                    ShahIconButton(
                        icon = ShahIcons.Info,
                        contentDescription = stringResource(R.string.session_step_info),
                        onClick = onInfo,
                    )
                }
                if (onOverflow != null) {
                    ShahIconButton(
                        icon = ShahIcons.MoreVert,
                        contentDescription = stringResource(R.string.action_more),
                        onClick = onOverflow,
                    )
                }
                if (trailingActions != null) {
                    trailingActions()
                }
            }
        }
        if (progress != null && progress.segments.isNotEmpty()) {
            SessionProgressBar(
                segments = progress.segments,
                modifier = Modifier.padding(
                    start = ShahLayout.screenPadding,
                    end = ShahLayout.screenPadding,
                    bottom = ShahSpace.sm,
                ),
            )
        }
        if (elevated && c.isDark) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(c.outline))
        }
    }
}

/**
 * Segmented session progress bar (08-COMPONENTS-AND-TOKENS.md §2).
 *
 * 4 segments (or `segments.size`), height `sessionProgressHeight` (4dp), gap `sessionProgressGap` (4dp),
 * full radius. Track uses `progressTrack` (`surfaceSunken` light / `outline` dark), fill uses `primary`.
 * In RTL, segments are ordered from inline-start (right) and each segment fills from its inline-start edge.
 * On completion of a segment, a 6dp end-dot pops (`badgePop`) and fades over 450ms (skipped in reduce-motion).
 * Hidden from TalkBack (progress is announced as part of [StepHeader]'s heading).
 */
@Composable
fun SessionProgressBar(
    segments: List<SessionSegment>,
    modifier: Modifier = Modifier,
    animate: Boolean = true,
) {
    if (segments.isEmpty()) return
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clearAndSetSemantics { hideFromAccessibility() },
        horizontalArrangement = Arrangement.spacedBy(ShahLayout.sessionProgressGap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        segments.forEach { segment ->
            SessionProgressSegmentBar(
                segment = segment,
                animate = animate,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun SessionProgressSegmentBar(
    segment: SessionSegment,
    animate: Boolean,
    modifier: Modifier = Modifier,
) {
    val c = ShahTheme.colors
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val reduceMotion = ShahTheme.reduceMotion
    val target = sessionSegmentFillFraction(segment)
    val animatedFill by animateFloatAsState(
        targetValue = target,
        animationSpec = if (reduceMotion || !animate) tween(0) else tween(ShahDuration.medium, easing = ShahEasing.Standard),
        label = "sessionSegmentFill",
    )

    var previousState by remember { mutableStateOf(segment.state) }
    val dotScale = remember { Animatable(0f) }
    val dotAlpha = remember { Animatable(0f) }
    LaunchedEffect(segment.state, reduceMotion, animate) {
        val justCompleted = previousState != SessionSegmentState.Done && segment.state == SessionSegmentState.Done
        previousState = segment.state
        if (justCompleted && animate && !reduceMotion) {
            dotScale.snapTo(ShahMotion.badgePopFromScale)
            dotAlpha.snapTo(1f)
            launch { dotScale.animateTo(1f, ShahMotion.badgePop(false)) }
            launch { dotAlpha.animateTo(0f, tween(ShahMotion.progressEndDotFadeMs, easing = ShahEasing.Exit)) }
        } else {
            dotScale.snapTo(0f)
            dotAlpha.snapTo(0f)
        }
    }

    Canvas(modifier.height(6.dp)) {
        val barH = ShahLayout.sessionProgressHeight.toPx()
        val barTop = (size.height - barH) / 2f
        val corner = CornerRadius(barH / 2f, barH / 2f)
        drawRoundRect(
            color = c.progressTrack,
            topLeft = Offset(0f, barTop),
            size = Size(size.width, barH),
            cornerRadius = corner,
        )
        val fillW = (size.width * animatedFill).coerceIn(0f, size.width)
        if (fillW > 0f) {
            val left = if (rtl) size.width - fillW else 0f
            drawRoundRect(
                color = c.primary,
                topLeft = Offset(left, barTop),
                size = Size(fillW, barH),
                cornerRadius = corner,
            )
        }
        val alpha = dotAlpha.value
        val scale = dotScale.value
        if (alpha > 0f && scale > 0f) {
            val dotRadius = 3.dp.toPx() * scale
            val endX = if (rtl) dotRadius else size.width - dotRadius
            drawCircle(
                color = c.primary.copy(alpha = alpha),
                radius = dotRadius,
                center = Offset(endX, size.height / 2f),
            )
        }
    }
}
