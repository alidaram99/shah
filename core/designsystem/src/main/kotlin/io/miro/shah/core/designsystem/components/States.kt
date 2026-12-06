package io.miro.shah.core.designsystem.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.miro.shah.core.designsystem.R
import io.miro.shah.core.designsystem.ShahLayout
import io.miro.shah.core.designsystem.ShahRadius
import io.miro.shah.core.designsystem.ShahSpace
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.icons.ShahIcons
import kotlinx.coroutines.delay

/**
 * Skeleton shimmer (DESIGN-SYSTEM §8.16): `skeleton` sweeping to `skeletonHighlight` every 1200 ms in
 * the reading direction. Static under reduce motion.
 */
@Composable
fun Modifier.shimmer(shape: Shape = RoundedCornerShape(ShahRadius.sm)): Modifier {
    val c = ShahTheme.colors
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val reduce = ShahTheme.reduceMotion
    val progress = if (reduce) null else rememberInfiniteTransition(label = "shimmer").animateFloat(
        0f, 1f, infiniteRepeatable(tween(1200, easing = LinearEasing), RepeatMode.Restart), label = "shimmerX",
    )
    return this
        .clip(shape)
        .drawWithCache {
            onDrawBehind {
                drawRect(c.skeleton)
                val p = progress?.value ?: return@onDrawBehind
                val w = size.width
                val band = maxOf(w * 0.6f, 120f)
                val x0 = -band + (w + 2 * band) * p
                val x = if (rtl) w - x0 else x0
                drawRect(
                    Brush.horizontalGradient(
                        listOf(c.skeleton, c.skeletonHighlight, c.skeleton),
                        startX = x - band / 2f, endX = x + band / 2f,
                    ),
                )
            }
        }
}

@Composable
fun SkeletonBlock(width: Dp, height: Dp, modifier: Modifier = Modifier, shape: Shape = RoundedCornerShape(ShahRadius.sm)) {
    Box(modifier.size(width, height).shimmer(shape))
}

/** Skeleton for a card/list item: title line, two text lines. */
@Composable
fun SkeletonCard(modifier: Modifier = Modifier) {
    val loading = stringResource(R.string.state_loading)
    ShahCard(modifier.semantics { contentDescription = loading }) {
        Column(verticalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
            Box(Modifier.fillMaxWidth(0.55f).height(20.dp).shimmer())
            Box(Modifier.fillMaxWidth().height(14.dp).shimmer())
            Box(Modifier.fillMaxWidth(0.8f).height(14.dp).shimmer())
        }
    }
}

/** Centred empty state: 64dp `primaryContainer` circle + 32dp icon, title, ≤2-line body, one action. */
@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    actionVariant: ButtonVariant = ButtonVariant.Secondary,
) {
    StateLayout(icon, ShahTheme.colors.primaryContainer, ShahTheme.colors.onPrimaryContainer, title, body, modifier) {
        if (actionLabel != null && onAction != null) ShahButton(actionLabel, onAction, variant = actionVariant)
    }
}

/**
 * Error state: same layout on a `dangerContainer` circle. Title says what happened in human words,
 * body says what to do, then "Try again". Technical detail only behind "Details".
 */
@Composable
fun ErrorState(
    title: String,
    body: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    onDetails: (() -> Unit)? = null,
    retrying: Boolean = false,
) {
    StateLayout(ShahIcons.Error, ShahTheme.colors.dangerContainer, ShahTheme.colors.onDangerContainer, title, body, modifier) {
        ShahButton(stringResource(R.string.action_try_again), onRetry, variant = ButtonVariant.Secondary, loading = retrying)
        if (onDetails != null) ShahButton(stringResource(R.string.action_details), onDetails, variant = ButtonVariant.Ghost)
    }
}

/** Spinner for a single short action; after 10 s adds "Still working…". Prefer skeletons for content. */
@Composable
fun LoadingState(modifier: Modifier = Modifier, label: String? = null) {
    var slow by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(10_000); slow = true }
    val c = ShahTheme.colors
    val loading = stringResource(R.string.state_loading)
    Column(
        modifier.padding(ShahSpace.xxl).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(ShahSpace.md),
    ) {
        CircularProgressIndicator(Modifier.size(32.dp).semantics { contentDescription = loading }, color = c.primary, trackColor = if (c.isDark) c.outline else c.surfaceSunken, strokeWidth = 3.dp)
        if (label != null) Text(label, style = ShahTheme.type.bodySmall, color = c.textSecondary, textAlign = TextAlign.Center)
        if (slow) Text(stringResource(R.string.state_loading_long), style = ShahTheme.type.bodySmall, color = c.textSecondary)
    }
}

@Composable
private fun StateLayout(
    icon: ImageVector,
    circle: Color,
    onCircle: Color,
    title: String,
    body: String,
    modifier: Modifier,
    actions: @Composable () -> Unit,
) {
    val c = ShahTheme.colors
    Column(
        modifier.widthIn(max = ShahLayout.maxContentWidth).padding(ShahSpace.xxl),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(64.dp).background(circle, CircleShape), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = onCircle, modifier = Modifier.size(32.dp))
        }
        Spacer(Modifier.height(ShahSpace.lg))
        Text(title, style = ShahTheme.type.title, color = c.textPrimary, textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() })
        Spacer(Modifier.height(ShahSpace.sm))
        Text(body, style = ShahTheme.type.body, color = c.textSecondary, textAlign = TextAlign.Center, maxLines = 3)
        Spacer(Modifier.height(ShahSpace.xl))
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(ShahSpace.xs)) { actions() }
    }
}

enum class BannerKind { Info, Success, Warning, Error }

/** Inline banner (top of content): container colour by kind, 20dp icon, `bodySmall` text, optional action and ✕. */
@Composable
fun InlineBanner(
    text: String,
    modifier: Modifier = Modifier,
    kind: BannerKind = BannerKind.Info,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    onDismiss: (() -> Unit)? = null,
    progress: Float? = null,
) {
    val c = ShahTheme.colors
    val (bg, fg, icon) = when (kind) {
        BannerKind.Info -> Triple(c.primaryContainer, c.onPrimaryContainer, ShahIcons.Info)
        BannerKind.Success -> Triple(c.successContainer, c.onSuccessContainer, ShahIcons.CheckCircle)
        BannerKind.Warning -> Triple(c.warningContainer, c.onWarningContainer, ShahIcons.Warning)
        BannerKind.Error -> Triple(c.dangerContainer, c.onDangerContainer, ShahIcons.Error)
    }
    Column(
        modifier
            .fillMaxWidth()
            .background(bg, RoundedCornerShape(ShahRadius.md))
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
    ) {
        Row(
            Modifier.padding(start = ShahSpace.md, end = if (onDismiss != null) 0.dp else ShahSpace.md, top = ShahSpace.xs, bottom = ShahSpace.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(20.dp))
            Spacer(Modifier.size(ShahSpace.md))
            Text(text, style = ShahTheme.type.bodySmall, color = fg, modifier = Modifier.weight(1f).padding(vertical = ShahSpace.sm))
            if (actionLabel != null && onAction != null) ShahButton(actionLabel, onAction, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
            if (onDismiss != null) ShahIconButton(ShahIcons.Close, stringResource(R.string.action_close), onDismiss, tint = fg)
        }
        if (progress != null) LinearTrack(progress, fg.copy(alpha = 0.85f), fg.copy(alpha = 0.15f), Modifier.padding(start = ShahSpace.md, end = ShahSpace.md, bottom = ShahSpace.md))
    }
}

/** "You're offline. Your games and the engine still work." — never blocks the app. */
@Composable
fun OfflineBanner(modifier: Modifier = Modifier) {
    InlineBanner(stringResource(R.string.state_offline), modifier, BannerKind.Info)
}

/** Snackbar: `surfaceInverse`, one line + optional action in `inversePrimary`. */
@Composable
fun ShahSnackbar(text: String, modifier: Modifier = Modifier, actionLabel: String? = null, onAction: (() -> Unit)? = null) {
    val c = ShahTheme.colors
    Row(
        modifier
            .fillMaxWidth()
            .background(c.surfaceInverse, RoundedCornerShape(ShahRadius.sm))
            .padding(start = ShahSpace.lg, end = ShahSpace.xs)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, style = ShahTheme.type.bodySmall, color = c.onSurfaceInverse, modifier = Modifier.weight(1f).padding(vertical = 14.dp), maxLines = 2)
        if (actionLabel != null && onAction != null) ShahGhostOn(actionLabel, c.inversePrimary, onAction)
    }
}

@Composable
private fun ShahGhostOn(text: String, color: Color, onClick: () -> Unit) {
    Box(
        Modifier
            .height(ShahLayout.minTouch)
            .clip(RoundedCornerShape(ShahRadius.sm))
            .clickableRole(onClick)
            .padding(horizontal = ShahSpace.md),
        contentAlignment = Alignment.Center,
    ) { Text(text, style = ShahTheme.type.label, color = color) }
}

@Composable
internal fun LinearTrack(progress: Float, color: Color, track: Color, modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .height(4.dp)
            .clip(CircleShape)
            .drawWithCache {
                onDrawBehind {
                    drawRect(track)
                    val w = size.width * progress.coerceIn(0f, 1f)
                    val rtl = layoutDirection == LayoutDirection.Rtl
                    drawRect(color, topLeft = Offset(if (rtl) size.width - w else 0f, 0f), size = androidx.compose.ui.geometry.Size(w, size.height))
                }
            },
    )
}

internal fun Modifier.clickableRole(onClick: () -> Unit): Modifier =
    this.clickable(role = Role.Button, onClick = onClick)
