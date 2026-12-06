package io.miro.shah.core.designsystem.components.session

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.miro.shah.core.designsystem.InterFamily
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

/** Visual & semantic states of a single step node in [SessionStepper] (08-COMPONENTS-AND-TOKENS.md §1). */
enum class SessionStepState {
    Upcoming,
    Current,
    InProgress,
    Done,
    Skipped,
    Rest,
    Preparing,
}

/** Layout mode for [SessionStepper]. [Auto] switches to vertical at fontScale >= 1.5 or width < 320dp. */
enum class SessionStepperLayout {
    Auto,
    Horizontal,
    Vertical,
}

@Immutable
data class SessionStepItem(
    val number: Int,
    val label: String,
    val caption: String? = null,
    val state: SessionStepState = SessionStepState.Upcoming,
    /** Inner progress in [0f, 1f], drawn as a 3dp outer arc when [state] is [SessionStepState.InProgress]. */
    val progress: Float = 0f,
    /** Optional TalkBack detail appended to the merged step label (e.g. "1 of 3 puzzles"). */
    val progressDescription: String? = null,
)

/** Spec §1.4: switches to vertical layout at fontScale >= 1.5 or available width < 320dp. */
fun shouldUseVerticalStepperLayout(fontScale: Float, availableWidthDp: Float): Boolean =
    fontScale >= 1.5f || availableWidthDp < 320f

/** Spec §1: connector after step `i` is filled in `primary` when step `i` is [SessionStepState.Done]. */
fun stepperConnectorFilled(previousStepState: SessionStepState): Boolean =
    previousStepState == SessionStepState.Done

/**
 * Horizontal connector endpoints `(startX, endX)` in pixels joining step [columnIndex] to `columnIndex + 1`,
 * oriented in reading direction (`startX < endX` in LTR; `startX > endX` in RTL).
 * Returns `(0f, 0f)` if inputs are degenerate or the gap leaves no room.
 */
fun stepperHorizontalConnectorSpan(
    columnIndex: Int,
    stepCount: Int,
    totalWidthPx: Float,
    nodeDiameterPx: Float,
    gapPx: Float,
    isRtl: Boolean,
): Pair<Float, Float> {
    if (stepCount < 2 || columnIndex !in 0 until stepCount - 1 || totalWidthPx <= 0f) return 0f to 0f
    val colW = totalWidthPx / stepCount
    val halfSpan = nodeDiameterPx / 2f + gapPx
    return if (!isRtl) {
        val c1 = (columnIndex + 0.5f) * colW
        val c2 = (columnIndex + 1.5f) * colW
        val start = c1 + halfSpan
        val end = c2 - halfSpan
        if (end <= start) 0f to 0f else start to end
    } else {
        val c1 = totalWidthPx - (columnIndex + 0.5f) * colW
        val c2 = totalWidthPx - (columnIndex + 1.5f) * colW
        val start = c1 - halfSpan
        val end = c2 + halfSpan
        if (start <= end) 0f to 0f else start to end
    }
}

@get:StringRes
val SessionStepState.labelRes: Int
    get() = when (this) {
        SessionStepState.Upcoming -> R.string.session_step_state_upcoming
        SessionStepState.Current, SessionStepState.InProgress -> R.string.session_step_state_in_progress
        SessionStepState.Done -> R.string.session_step_state_done
        SessionStepState.Skipped -> R.string.session_step_state_skipped
        SessionStepState.Rest -> R.string.session_step_state_rest
        SessionStepState.Preparing -> R.string.session_step_state_preparing
    }

/**
 * Builds the merged TalkBack description for a step (08-COMPONENTS-AND-TOKENS.md §1):
 * e.g. "Step 2 of 4, Learn, Forks, in progress, 1 of 3 puzzles" /
 * «الخطوة 2 من 4، تعلّم، الشوكة، جارية، 1 من 3 ألغاز».
 */
fun sessionStepContentDescription(
    stepOfTotal: String,
    label: String,
    caption: String?,
    stateLabel: String,
    progressDescription: String?,
    isArabic: Boolean,
): String {
    val sep = if (isArabic) "، " else ", "
    val parts = buildList {
        add(stepOfTotal)
        add(label)
        if (!caption.isNullOrBlank()) add(caption)
        add(stateLabel)
        if (!progressDescription.isNullOrBlank()) add(progressDescription)
    }
    return parts.joinToString(sep)
}

/**
 * 4-step session progress indicator (08-COMPONENTS-AND-TOKENS.md §1, §1.4).
 *
 * Horizontal by default (equal-width columns, 32dp nodes, 38dp outer progress arc, 2dp connectors
 * with 4dp edge gaps). Automatically switches to vertical list rows (min 56dp) when `fontScale >= 1.5`
 * or width `< 320dp`.
 */
@Composable
fun SessionStepper(
    steps: List<SessionStepItem>,
    modifier: Modifier = Modifier,
    onStepClick: ((Int) -> Unit)? = null,
    layout: SessionStepperLayout = SessionStepperLayout.Auto,
    animateInitialDraw: Boolean = true,
) {
    if (steps.isEmpty()) return
    val density = LocalDensity.current
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val useVertical = when (layout) {
            SessionStepperLayout.Horizontal -> false
            SessionStepperLayout.Vertical -> true
            SessionStepperLayout.Auto -> shouldUseVerticalStepperLayout(density.fontScale, maxWidth.value)
        }
        if (useVertical) {
            VerticalSessionStepper(steps = steps, onStepClick = onStepClick)
        } else {
            HorizontalSessionStepper(
                steps = steps,
                onStepClick = onStepClick,
                animateInitialDraw = animateInitialDraw,
            )
        }
    }
}

@Composable
private fun HorizontalSessionStepper(
    steps: List<SessionStepItem>,
    onStepClick: ((Int) -> Unit)?,
    animateInitialDraw: Boolean,
) {
    val c = ShahTheme.colors
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val reduceMotion = ShahTheme.reduceMotion
    val nodeBoxSize = ShahLayout.stepperNodeProgress
    val connectorCount = (steps.size - 1).coerceAtLeast(0)

    val drawProgress = remember(connectorCount, reduceMotion, animateInitialDraw) {
        List(connectorCount) { Animatable(if (reduceMotion || !animateInitialDraw) 1f else 0f) }
    }
    LaunchedEffect(connectorCount, reduceMotion, animateInitialDraw) {
        if (reduceMotion || !animateInitialDraw) {
            drawProgress.forEach { it.snapTo(1f) }
        } else {
            drawProgress.forEachIndexed { idx, anim ->
                if (idx > 0) delay(ShahMotion.stepperDrawStaggerMs.toLong())
                anim.animateTo(1f, tween(ShahMotion.stepperDrawMs, easing = ShahEasing.Standard))
            }
        }
    }

    val fillFractions = List(connectorCount) { i ->
        val target = if (stepperConnectorFilled(steps[i].state)) 1f else 0f
        animateFloatAsState(
            targetValue = target,
            animationSpec = if (reduceMotion) tween(0) else tween(ShahDuration.medium, easing = ShahEasing.Standard),
            label = "stepperConnectorFill$i",
        ).value
    }

    Box(Modifier.fillMaxWidth()) {
        if (connectorCount > 0) {
            Canvas(
                Modifier
                    .fillMaxWidth()
                    .height(nodeBoxSize),
            ) {
                val strokePx = ShahLayout.stepperConnector.toPx()
                val nodeDiameterPx = ShahLayout.stepperNode.toPx()
                val gapPx = ShahSpace.xs.toPx()
                val y = size.height / 2f
                for (i in 0 until connectorCount) {
                    val (startX, endX) = stepperHorizontalConnectorSpan(
                        columnIndex = i,
                        stepCount = steps.size,
                        totalWidthPx = size.width,
                        nodeDiameterPx = nodeDiameterPx,
                        gapPx = gapPx,
                        isRtl = rtl,
                    )
                    if (startX == endX) continue
                    val drawn = drawProgress[i].value
                    if (drawn <= 0f) continue
                    val baseEndX = startX + (endX - startX) * drawn
                    drawLine(
                        color = c.outline,
                        start = Offset(startX, y),
                        end = Offset(baseEndX, y),
                        strokeWidth = strokePx,
                        cap = StrokeCap.Round,
                    )
                    val filled = fillFractions[i] * drawn
                    if (filled > 0f) {
                        val activeEndX = startX + (endX - startX) * filled
                        drawLine(
                            color = c.stepDone,
                            start = Offset(startX, y),
                            end = Offset(activeEndX, y),
                            strokeWidth = strokePx,
                            cap = StrokeCap.Round,
                        )
                    }
                }
            }
        }

        Row(Modifier.fillMaxWidth()) {
            steps.forEachIndexed { index, step ->
                HorizontalStepColumn(
                    step = step,
                    totalSteps = steps.size,
                    onClick = onStepClick?.let { cb -> { cb(index) } },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun HorizontalStepColumn(
    step: SessionStepItem,
    totalSteps: Int,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val c = ShahTheme.colors
    val ctx = LocalContext.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(ShahRadius.md)
    val a11y = stepContentDescription(step, totalSteps, isArabic(ctx))

    val labelColor = when (step.state) {
        SessionStepState.Skipped, SessionStepState.Rest, SessionStepState.Preparing -> c.textSecondary
        else -> c.textPrimary
    }
    val labelWeight = when (step.state) {
        SessionStepState.Current, SessionStepState.InProgress -> FontWeight.SemiBold
        else -> FontWeight.Medium
    }

    Column(
        modifier = modifier
            .defaultMinSize(minWidth = ShahLayout.minTouch, minHeight = ShahLayout.stepperMinHeight)
            .focusRing(focused, shape)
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
            .semantics(mergeDescendants = true) { contentDescription = a11y }
            .padding(horizontal = ShahSpace.xxs, vertical = ShahSpace.xxs),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        StepNode(step = step)
        Spacer(Modifier.height(5.dp))
        Text(
            text = step.label,
            style = ShahTheme.type.labelSmall.copy(fontWeight = labelWeight),
            color = labelColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
        if (!step.caption.isNullOrBlank()) {
            Spacer(Modifier.height(ShahSpace.xxs))
            Text(
                text = step.caption,
                style = ShahTheme.type.bodySmall,
                color = c.textSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun VerticalSessionStepper(
    steps: List<SessionStepItem>,
    onStepClick: ((Int) -> Unit)?,
) {
    val c = ShahTheme.colors
    val ctx = LocalContext.current
    val shape = RoundedCornerShape(ShahRadius.md)
    val nodeBoxSize = ShahLayout.stepperNodeProgress

    Column(Modifier.fillMaxWidth()) {
        steps.forEachIndexed { index, step ->
            val interaction = remember { MutableInteractionSource() }
            val pressed by interaction.collectIsPressedAsState()
            val focused by interaction.collectIsFocusedAsState()
            val a11y = stepContentDescription(step, steps.size, isArabic(ctx))
            val labelColor = when (step.state) {
                SessionStepState.Skipped, SessionStepState.Rest, SessionStepState.Preparing -> c.textSecondary
                else -> c.textPrimary
            }
            val labelWeight = when (step.state) {
                SessionStepState.Current, SessionStepState.InProgress -> FontWeight.SemiBold
                else -> FontWeight.Medium
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = ShahLayout.stepperVerticalRow)
                    .focusRing(focused, shape)
                    .clip(shape)
                    .drawWithContent {
                        if (pressed && onStepClick != null) {
                            drawRect(c.textPrimary.copy(alpha = ShahStateLayer.pressed))
                        }
                        drawContent()
                    }
                    .then(
                        if (onStepClick != null) {
                            Modifier.clickable(
                                interactionSource = interaction,
                                indication = null,
                                role = Role.Button,
                                onClick = { onStepClick(index) },
                            )
                        } else {
                            Modifier
                        },
                    )
                    .semantics(mergeDescendants = true) { contentDescription = a11y }
                    .padding(horizontal = ShahSpace.xs, vertical = ShahSpace.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StepNode(step = step)
                Spacer(Modifier.width(ShahSpace.md))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = step.label,
                        style = ShahTheme.type.labelSmall.copy(fontWeight = labelWeight),
                        color = labelColor,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!step.caption.isNullOrBlank()) {
                        Spacer(Modifier.height(ShahSpace.xxs))
                        Text(
                            text = step.caption,
                            style = ShahTheme.type.bodySmall,
                            color = c.textSecondary,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (onStepClick != null) {
                    Spacer(Modifier.width(ShahSpace.sm))
                    Icon(
                        imageVector = ShahIcons.ChevronEnd,
                        contentDescription = null,
                        tint = c.textSecondary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            if (index < steps.lastIndex) {
                val connectorColor = if (stepperConnectorFilled(step.state)) c.stepDone else c.outline
                Box(
                    Modifier
                        .padding(start = ShahSpace.xs)
                        .width(nodeBoxSize)
                        .height(ShahSpace.md),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier
                            .width(ShahLayout.stepperConnector)
                            .height(ShahSpace.md)
                            .background(connectorColor, RoundedCornerShape(percent = 50)),
                    )
                }
            }
        }
    }
}

@Composable
private fun StepNode(step: SessionStepItem) {
    val c = ShahTheme.colors
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val reduceMotion = ShahTheme.reduceMotion
    val nodeSize = ShahLayout.stepperNode
    val outerSize = ShahLayout.stepperNodeProgress
    val clampedProgress = step.progress.coerceIn(0f, 1f)
    val animatedProgress by animateFloatAsState(
        targetValue = if (step.state == SessionStepState.InProgress) clampedProgress else 0f,
        animationSpec = if (reduceMotion) tween(0) else tween(ShahDuration.medium, easing = ShahEasing.Standard),
        label = "stepNodeProgress",
    )

    Box(Modifier.size(outerSize), contentAlignment = Alignment.Center) {
        if (step.state == SessionStepState.InProgress) {
            Canvas(Modifier.fillMaxSize()) {
                val strokePx = 3.dp.toPx()
                val inset = strokePx / 2f
                val arcSize = Size(size.width - strokePx, size.height - strokePx)
                val tl = Offset(inset, inset)
                drawArc(
                    color = c.progressTrack,
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = tl,
                    size = arcSize,
                    style = Stroke(strokePx),
                )
                val sweep = 360f * animatedProgress * if (rtl) -1f else 1f
                if (sweep != 0f) {
                    drawArc(
                        color = c.primary,
                        startAngle = -90f,
                        sweepAngle = sweep,
                        useCenter = false,
                        topLeft = tl,
                        size = arcSize,
                        style = Stroke(strokePx, cap = StrokeCap.Round),
                    )
                }
            }
        }

        AnimatedContent(
            targetState = step.state,
            transitionSpec = {
                if (reduceMotion) {
                    fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                } else if (targetState == SessionStepState.Done) {
                    (fadeIn(tween(ShahDuration.short)) + scaleIn(
                        animationSpec = spring(dampingRatio = 0.55f, stiffness = 700f),
                        initialScale = ShahMotion.badgePopFromScale,
                    )) togetherWith fadeOut(tween(ShahDuration.short))
                } else {
                    fadeIn(tween(ShahDuration.short)) togetherWith fadeOut(tween(ShahDuration.short))
                }
            },
            label = "stepNodeState",
        ) { state ->
            Box(Modifier.size(nodeSize), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    val strokePx = 1.5.dp.toPx()
                    val radius = size.minDimension / 2f
                    val fill = when (state) {
                        SessionStepState.Done -> c.stepDone
                        SessionStepState.Current, SessionStepState.InProgress -> c.stepCurrent
                        else -> c.surface
                    }
                    drawCircle(color = fill, radius = radius)
                    when (state) {
                        SessionStepState.Upcoming, SessionStepState.Skipped, SessionStepState.Preparing -> {
                            drawCircle(
                                color = c.stepBorder,
                                radius = radius - strokePx / 2f,
                                style = Stroke(width = strokePx),
                            )
                        }
                        SessionStepState.Rest -> {
                            val dashPx = 3.dp.toPx()
                            drawCircle(
                                color = c.stepBorder,
                                radius = radius - strokePx / 2f,
                                style = Stroke(
                                    width = strokePx,
                                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(dashPx, dashPx)),
                                ),
                            )
                        }
                        SessionStepState.Current, SessionStepState.InProgress, SessionStepState.Done -> Unit
                    }
                }

                when (state) {
                    SessionStepState.Done -> {
                        Icon(
                            imageVector = ShahIcons.Check,
                            contentDescription = null,
                            tint = c.onPrimary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    SessionStepState.Skipped -> {
                        Icon(
                            imageVector = ShahIcons.Dash,
                            contentDescription = null,
                            tint = c.textSecondary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    SessionStepState.Preparing -> {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            color = c.primary,
                            strokeWidth = 2.dp,
                        )
                    }
                    SessionStepState.Current, SessionStepState.InProgress -> {
                        Text(
                            text = ltrIsolate(step.number.toString()),
                            style = ShahTheme.type.labelSmall.copy(
                                fontFamily = InterFamily,
                                fontFeatureSettings = "tnum",
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = c.onPrimaryContainer,
                            maxLines = 1,
                        )
                    }
                    SessionStepState.Upcoming, SessionStepState.Rest -> {
                        Text(
                            text = ltrIsolate(step.number.toString()),
                            style = ShahTheme.type.labelSmall.copy(
                                fontFamily = InterFamily,
                                fontFeatureSettings = "tnum",
                            ),
                            color = c.textSecondary,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun stepContentDescription(step: SessionStepItem, totalSteps: Int, arabic: Boolean): String {
    val stepOf = stringResource(R.string.session_step_of, step.number, totalSteps)
    val stateLabel = stringResource(step.state.labelRes)
    return sessionStepContentDescription(
        stepOfTotal = stepOf,
        label = step.label,
        caption = step.caption,
        stateLabel = stateLabel,
        progressDescription = step.progressDescription,
        isArabic = arabic,
    )
}
