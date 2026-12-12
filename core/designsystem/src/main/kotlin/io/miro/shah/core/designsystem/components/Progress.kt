package io.miro.shah.core.designsystem.components

import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.miro.shah.core.chess.Piece
import io.miro.shah.core.designsystem.R
import io.miro.shah.core.designsystem.ShahDuration
import io.miro.shah.core.designsystem.ShahEasing
import io.miro.shah.core.designsystem.ShahLayout
import io.miro.shah.core.designsystem.ShahMotion
import io.miro.shah.core.designsystem.ShahRadius
import io.miro.shah.core.designsystem.ShahSpace
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.board.PieceSet
import io.miro.shah.core.designsystem.board.rememberPiecePainters
import io.miro.shah.core.designsystem.icons.ShahIcons
import io.miro.shah.core.designsystem.formatSignedNumber
import io.miro.shah.core.designsystem.ltrIsolate

enum class RingSize(val diameter: Dp, val stroke: Dp) { Inline(40.dp, 4.dp), Card(72.dp, 6.dp), Header(120.dp, 8.dp) }

/**
 * Progress ring (§8.9): track `surfaceSunken`, progress `primary`; complete → `accent` with a check.
 * Starts at 12 o'clock, clockwise in LTR, counter-clockwise in RTL. 700 ms the first time, `medium` after.
 */
@Composable
fun ProgressRing(done: Int, total: Int, modifier: Modifier = Modifier, size: RingSize = RingSize.Card) {
    val c = ShahTheme.colors
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val reduce = ShahTheme.reduceMotion
    val target = if (total <= 0) 0f else (done.toFloat() / total).coerceIn(0f, 1f)
    val anim = remember { Animatable(0f) }
    val first = remember { booleanArrayOf(true) }
    LaunchedEffect(target) {
        val ms = if (reduce) 0 else if (first[0]) ShahMotion.progressRingFirstMs else ShahDuration.medium
        first[0] = false
        anim.animateTo(target, tween(ms, easing = ShahEasing.Standard))
    }
    val complete = total > 0 && done >= total
    val label = LocalContext.current.getString(R.string.progress_a11y, done, total)
    Box(modifier.size(size.diameter).semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.stroke.toPx()
            val inset = w / 2f
            val arcSize = androidx.compose.ui.geometry.Size(this.size.width - w, this.size.height - w)
            val tl = androidx.compose.ui.geometry.Offset(inset, inset)
            drawArc(if (c.isDark) c.outline else c.surfaceSunken, 0f, 360f, false, tl, arcSize, style = Stroke(w))
            val sweep = 360f * anim.value * (if (rtl) -1f else 1f)
            drawArc(if (complete) c.accent else c.primary, -90f, sweep, false, tl, arcSize, style = Stroke(w, cap = StrokeCap.Round))
        }
        if (complete) Icon(ShahIcons.Check, contentDescription = null, tint = c.accentText, modifier = Modifier.size(size.diameter * 0.4f))
        else Text(
            ltrIsolate("$done/$total"),
            style = if (size == RingSize.Inline) ShahTheme.type.labelSmall.copy(fontFamily = ShahTheme.type.notation.fontFamily) else ShahTheme.type.number.copy(fontSize = if (size == RingSize.Card) 20.sp else 28.sp),
            color = c.textPrimary,
        )
    }
}

/** A clock value; [millis] is the remaining time. Under 20 s the active clock turns `dangerContainer`. */
@Immutable
data class ClockState(val millis: Long, val active: Boolean)

/**
 * Player strip (§8.15), 48dp: avatar (initial on `primaryContainer`, or the engine icon), name
 * (`titleSmall`) + rating (`notation`, `textSecondary`), captured pieces (16dp, same type overlapping
 * 6dp) with "+2" material, clock pill at the end. Mirrors in RTL; digits stay LTR.
 */
@Composable
fun PlayerStrip(
    name: String,
    modifier: Modifier = Modifier,
    rating: Int? = null,
    isEngine: Boolean = false,
    captured: List<Piece> = emptyList(),
    materialAdvantage: Int = 0,
    clock: ClockState? = null,
    pieceSet: PieceSet = PieceSet.Default,
) {
    val c = ShahTheme.colors
    Row(
        modifier.fillMaxWidth().heightIn(min = ShahLayout.playerStrip).padding(horizontal = ShahSpace.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(32.dp).background(c.primaryContainer, CircleShape), contentAlignment = Alignment.Center) {
            if (isEngine) Icon(ShahIcons.Engine, contentDescription = null, tint = c.onPrimaryContainer, modifier = Modifier.size(20.dp))
            else Text(name.take(1).uppercase(), style = ShahTheme.type.label, color = c.onPrimaryContainer)
        }
        Spacer(Modifier.width(ShahSpace.sm))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(name, style = ShahTheme.type.titleSmall, color = c.textPrimary, maxLines = if (LocalDensity.current.fontScale > 1f) Int.MAX_VALUE else 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (rating != null) {
                    Spacer(Modifier.width(ShahSpace.xs))
                    Text(ltrIsolate("($rating)"), style = ShahTheme.type.notation.copy(fontSize = 13.sp), color = c.textSecondary)
                }
            }
            if (captured.isNotEmpty() || materialAdvantage > 0) CapturedRow(captured, materialAdvantage, pieceSet)
        }
        if (clock != null) ClockPill(clock)
    }
}

@Composable
private fun CapturedRow(captured: List<Piece>, advantage: Int, set: PieceSet) {
    val c = ShahTheme.colors
    val painters = rememberPiecePainters(set)
    val groups = captured.sortedByDescending { it.kind.value }.groupBy { it.kind }
    Row(verticalAlignment = Alignment.CenterVertically) {
        for ((_, pieces) in groups) {
            Box(Modifier.width(16.dp + 10.dp * (pieces.size - 1)).height(16.dp)) {
                pieces.forEachIndexed { i, p ->
                    Image(painters[p], contentDescription = null, modifier = Modifier.size(16.dp).offset(x = 10.dp * i))
                }
            }
            Spacer(Modifier.width(2.dp))
        }
        if (advantage > 0) Text(formatSignedNumber(advantage), style = ShahTheme.type.caption.copy(fontFamily = ShahTheme.type.notation.fontFamily), color = c.textSecondary)
    }
}

@Composable
private fun ClockPill(clock: ClockState) {
    val c = ShahTheme.colors
    val low = clock.active && clock.millis < 20_000
    val bg = when { low -> c.dangerContainer; clock.active -> c.surface; else -> c.surfaceSunken }
    val fg = when { low -> c.onDangerContainer; clock.active -> c.textPrimary; else -> c.textSecondary }
    val total = (clock.millis + 999) / 1000
    val text = if (clock.millis < 10_000) "0:%02d.%d".format(clock.millis / 1000, (clock.millis % 1000) / 100) else "%d:%02d".format(total / 60, total % 60)
    Box(
        Modifier
            .background(bg, RoundedCornerShape(ShahRadius.sm))
            .drawBehind {
                if (clock.active && !low) drawRect(c.primary, topLeft = androidx.compose.ui.geometry.Offset(0f, size.height - 2.dp.toPx()), size = androidx.compose.ui.geometry.Size(size.width, 2.dp.toPx()))
            }
            .padding(horizontal = ShahSpace.md, vertical = ShahSpace.xs),
    ) {
        Text(ltrIsolate(text), style = ShahTheme.type.number.copy(fontSize = 20.sp, lineHeight = 26.sp), color = fg)
    }
}

/** Onboarding step indicator (3 dots, `primary` for current/done), reading-direction order. */
@Composable
fun StepDots(current: Int, total: Int, modifier: Modifier = Modifier) {
    val c = ShahTheme.colors
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        repeat(total) { i ->
            Box(Modifier.size(if (i == current) 20.dp else 8.dp, 8.dp).background(if (i <= current) c.primary else c.outlineStrong, CircleShape))
        }
    }
}
