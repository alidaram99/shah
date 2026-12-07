package io.miro.shah.core.designsystem.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.miro.shah.core.chess.Move
import io.miro.shah.core.designsystem.MoveQuality
import io.miro.shah.core.designsystem.board.ArrowLayouts
import io.miro.shah.core.designsystem.board.ArrowLegend
import io.miro.shah.core.designsystem.board.BoardDecorations
import io.miro.shah.core.designsystem.R
import io.miro.shah.core.designsystem.ShahEasing
import io.miro.shah.core.designsystem.ShahLayout
import io.miro.shah.core.designsystem.ShahMotion
import io.miro.shah.core.designsystem.ShahTheme
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt

/** An engine evaluation from White's point of view (the board/eval UI never invents numbers; hard rule 1). */
@Immutable
sealed interface Evaluation {
    /** Centipawns, + = White better. */
    data class Cp(val centipawns: Int) : Evaluation

    /** Mate in [moves]; positive = White mates, negative = Black mates. */
    data class Mate(val moves: Int) : Evaluation

    companion object {
        const val MIN_SHARE = 0.03f
        const val MAX_SHARE = 0.97f
    }
}

/** White's share of the bar: `1 / (1 + 10^(-cp/400))`, clamped 3%..97%; mate = 100% / 0% (DESIGN-SYSTEM §8.7). */
fun Evaluation.whiteShare(): Float = when (this) {
    is Evaluation.Cp -> (1.0 / (1.0 + 10.0.pow(-centipawns / 400.0))).toFloat().coerceIn(Evaluation.MIN_SHARE, Evaluation.MAX_SHARE)
    is Evaluation.Mate -> if (moves > 0) 1f else if (moves < 0) 0f else 0.5f
}

/**
 * Short label for the eval bar: "+1.4", "−0.8" (true minus U+2212), "0.0", "+12" (no decimal at
 * 10 or more), "M3". Always Latin digits.
 */
fun Evaluation.shortLabel(): String = when (this) {
    is Evaluation.Cp -> {
        val absCp = abs(centipawns)
        val tenths = (absCp / 10.0).roundToInt()
        if (tenths == 0) {
            "0.0"
        } else {
            val sign = if (centipawns > 0) "+" else "−"
            val magnitude = if (tenths >= 100) {
                (absCp / 100.0).roundToInt().toString()
            } else {
                "${tenths / 10}.${tenths % 10}"
            }
            "$sign$magnitude"
        }
    }
    is Evaluation.Mate -> "M${abs(moves)}"
}

/** Font size (in sp) for the dp-sized eval bar number so it stays fixed across system font scales. */
internal fun evalBarFontSizeSp(fontScale: Float): Float = 12f / fontScale.coerceAtLeast(0.5f)

/** True when White is ahead (or equal). The number sits at the leading side's end of the bar. */
val Evaluation.whiteLeads: Boolean get() = whiteShare() >= 0.5f

/**
 * Vertical eval bar (DESIGN-SYSTEM §8.7): 10dp, full board height, 1dp `outlineStrong` border, placed
 * at the board's inline-start (put it first in a Row: in RTL that is the right). The white portion is
 * at the bottom when White is at the bottom. Animates at `xlong`. [evaluation] null = loading shimmer.
 * With [showNumber] the bar widens to fit the `caption` number (a 10dp bar cannot hold "+1.4").
 */
@Composable
fun EvalBar(
    evaluation: Evaluation?,
    whiteAtBottom: Boolean,
    modifier: Modifier = Modifier,
    showNumber: Boolean = false,
) {
    val c = ShahTheme.colors
    val reduce = ShahTheme.reduceMotion
    val context = LocalContext.current
    val target = evaluation?.whiteShare() ?: 0.5f
    val share by animateFloatAsState(target, if (reduce) tween(0) else tween(ShahMotion.evalBarMs, easing = ShahEasing.Standard), label = "eval")
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val fontScale = density.fontScale.coerceAtLeast(0.5f)
    val numberStyle = ShahTheme.type.caption.copy(
        fontFamily = ShahTheme.type.notation.fontFamily,
        fontSize = evalBarFontSizeSp(fontScale).sp,
        lineHeight = (16f / fontScale).sp,
        fontFeatureSettings = "tnum",
        letterSpacing = ShahTheme.type.notation.letterSpacing,
        textAlign = TextAlign.Center,
    )
    val width: Dp = if (showNumber) ShahLayout.evalBarWidthWithNumber else ShahLayout.evalBarWidth
    val description = evaluation?.let { evalDescription(context, it) } ?: context.getString(R.string.state_loading)
    Box(
        modifier
            .width(width)
            .fillMaxHeight()
            .border(1.dp, c.outlineStrong)
            .semantics { contentDescription = description }
            .then(if (evaluation == null) Modifier.shimmer(androidx.compose.ui.graphics.RectangleShape) else Modifier),
    ) {
        if (evaluation != null) {
            Canvas(Modifier.fillMaxWidth().fillMaxHeight()) {
                val whiteH = size.height * share
                drawRect(c.evalBlack)
                val top = if (whiteAtBottom) size.height - whiteH else 0f
                drawRect(c.evalWhite, Offset(0f, top), Size(size.width, whiteH))
                if (showNumber) {
                    val layout = measurer.measure(
                        evaluation.shortLabel(),
                        numberStyle,
                        softWrap = false,
                        maxLines = 1,
                        layoutDirection = LayoutDirection.Ltr,
                    )
                    val leadsAtBottom = evaluation.whiteLeads == whiteAtBottom
                    val color = if (evaluation.whiteLeads) c.evalBlack else c.evalWhite
                    val pad = 4.dp.toPx()
                    val y = if (leadsAtBottom) size.height - layout.size.height - pad else pad
                    drawText(layout, color, Offset((size.width - layout.size.width) / 2f, y))
                }
            }
        }
    }
}

internal fun evalDescription(context: android.content.Context, e: Evaluation): String = when (e) {
    is Evaluation.Mate -> context.resources.getQuantityString(
        R.plurals.eval_a11y_mate,
        abs(e.moves),
        abs(e.moves),
        context.getString(if (e.moves > 0) R.string.side_white else R.string.side_black),
    )
    is Evaluation.Cp -> when {
        abs(e.centipawns) < 30 -> context.getString(R.string.eval_a11y_equal)
        e.centipawns > 0 -> context.getString(R.string.eval_a11y_white_better, e.shortLabel())
        else -> context.getString(R.string.eval_a11y_black_better, e.shortLabel().replace('−', '-'))
    }
}

/**
 * Board + eval bar at the board's inline-start, plus [ArrowLegend] directly under the board when
 * 2 or more distinct arrow kinds are visible (32dp height; placed below so the board never shifts).
 */
@Composable
fun BoardWithEvalBar(
    evaluation: Evaluation?,
    whiteAtBottom: Boolean,
    modifier: Modifier = Modifier,
    showEvalBar: Boolean = true,
    showNumber: Boolean = false,
    decorations: BoardDecorations = BoardDecorations.None,
    lastMove: Move? = null,
    /** R17: name even a single arrow kind under the board (Review shows the opponent's arrows next to his own). */
    legendForSingleKind: Boolean = false,
    board: @Composable (Modifier) -> Unit,
) {
    val legendKinds = remember(decorations.arrows, lastMove) {
        ArrowLayouts.legendKinds(decorations.arrows, lastMove)
    }
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().height(androidx.compose.foundation.layout.IntrinsicSize.Min)) {
            if (showEvalBar) EvalBar(evaluation, whiteAtBottom, showNumber = showNumber)
            board(Modifier.weight(1f))
        }
        if (legendKinds.size >= 2 || (legendForSingleKind && legendKinds.isNotEmpty())) {
            ArrowLegend(legendKinds, minItems = if (legendForSingleKind) 1 else 2)
        }
    }
}

/**
 * Eval graph (Review summary): x = plies, following READING direction (move 1 at the right in RTL);
 * y = advantage, top = White. Area under the curve `evalWhite`, above `evalBlack`, 1dp `outlineStrong`
 * midline, key moments as diamonds in their badge colour, current ply marker in `primary`.
 * Tap/drag scrubs ([onScrub] gets the ply, 1-based). TalkBack: summary sentence + "Open moves".
 *
 * The graph always spans the whole game. Positions the engine did not evaluate (it stops on a forced mate) are
 * never filled with invented numbers: see [EvalGraphSeries]. They are drawn as a dashed continuation (flat at the
 * last measured value, or a straight dashed line to the next measured one), with an end-cap where the measurements
 * stop. [stoppedAtMateLabel] ("Mate found, analysis stopped") / [stoppedLabel] ("Not analysed from here") label
 * that end-cap; null = no label.
 */
@Composable
fun EvalGraph(
    evaluations: List<Evaluation?>,
    modifier: Modifier = Modifier,
    keyMoments: Map<Int, MoveQuality> = emptyMap(),
    currentPly: Int? = null,
    onScrub: ((Int) -> Unit)? = null,
    onOpenMoves: (() -> Unit)? = null,
    stoppedAtMateLabel: String? = null,
    stoppedLabel: String? = null,
) {
    val c = ShahTheme.colors
    val rtl = isRtl
    val context = LocalContext.current
    val n = evaluations.size
    val series = remember(evaluations) { EvalGraphSeries.from(evaluations) }
    val swingPly = remember(series) {
        (1 until n).maxByOrNull { i -> abs((series.shares[i] ?: 0.5f) - (series.shares[i - 1] ?: 0.5f)) }?.plus(1) ?: 1
    }
    val moveCount = (n + 1) / 2
    val summary = pluralStringResource(R.plurals.eval_graph_a11y, moveCount, moveCount, (swingPly + 1) / 2)
    val openLabel = context.getString(R.string.eval_graph_open_moves)
    val scrub by rememberUpdatedState(onScrub)
    val path = remember { Path() }
    val measurer = rememberTextMeasurer()
    val capLabel = if (series.stoppedAtMate) stoppedAtMateLabel else stoppedLabel
    // The label sits on a dp-sized canvas: its text grows with the system font only up to 130%.
    val fontScale = LocalDensity.current.fontScale.coerceAtLeast(0.5f)
    val labelStyle = ShahTheme.type.caption.let { st ->
        val k = minOf(fontScale, 1.3f) / fontScale
        st.copy(fontSize = (st.fontSize.value * k).sp, lineHeight = (st.lineHeight.value * k).sp)
    }
    Canvas(
        modifier
            .fillMaxWidth()
            .height(120.dp)
            .clipToBounds()
            .semantics {
                contentDescription = if (capLabel != null && series.firstGapStart != null) "$summary $capLabel" else summary
                if (onOpenMoves != null) onClick(openLabel) { onOpenMoves(); true }
            }
            .pointerInput(n, rtl) {
                detectTapGestures { scrub?.invoke(EvalGraphGeometry.plyAt(it.x, n, size.width.toFloat(), 8.dp.toPx(), rtl)) }
            }
            .pointerInput(n, rtl) {
                detectHorizontalDragGestures { change, _ ->
                    scrub?.invoke(EvalGraphGeometry.plyAt(change.position.x, n, size.width.toFloat(), 8.dp.toPx(), rtl))
                }
            },
    ) {
        // Neutral empty-state fill when there is no data yet or before the first measured position.
        drawRect(c.surfaceSunken)
        val padX = 8.dp.toPx() // keeps the first/last diamond inside the graph
        val first = series.firstMeasured
        val span = EvalGraphGeometry.measuredSpan(first, n, size.width, padX, rtl)
        if (span == null) {
            drawLine(c.outlineStrong, Offset(0f, size.height / 2f), Offset(size.width, size.height / 2f), 1.dp.toPx())
            drawRect(c.outlineStrong, style = Stroke(1.dp.toPx()))
            return@Canvas
        }
        fun x(i: Int): Float = EvalGraphGeometry.x(i, n, size.width, padX, rtl)
        fun y(i: Int): Float = size.height * (1f - (series.shares[i] ?: 0.5f))
        val (blackLeft, blackRight) = span
        if (blackRight > blackLeft) {
            drawRect(c.evalBlack, topLeft = Offset(blackLeft, 0f), size = Size(blackRight - blackLeft, size.height))
        }
        val startEdge = if (first == 0) (if (rtl) size.width else 0f) else x(first)
        val endEdge = if (rtl) 0f else size.width
        path.rewind()
        path.moveTo(startEdge, size.height)
        path.lineTo(startEdge, y(first))
        for (i in first until n) path.lineTo(x(i), y(i))
        path.lineTo(endEdge, y(n - 1))
        path.lineTo(endEdge, size.height)
        path.close()
        drawPath(path, c.evalWhite)
        drawLine(c.outlineStrong, Offset(0f, size.height / 2f), Offset(size.width, size.height / 2f), 1.dp.toPx())
        // The curve itself, so the graph keeps a visible outline where White's share is ~100% and the fill
        // is the same colour as the page (light theme): without it the graph seems to stop early.
        val contour = Path().apply {
            moveTo(x(first), y(first))
            for (i in first + 1 until n) lineTo(x(i), y(i))
        }
        drawPath(contour, c.outlineStrong, style = Stroke(2.dp.toPx(), join = StrokeJoin.Round))
        drawRect(c.outlineStrong, style = Stroke(1.dp.toPx())) // frame: the graph's extent is always visible
        // Unmeasured stretches (after the engine stopped): dashed, with a surface halo so they read on both fills.
        val dash = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))
        var i = first + 1
        while (i < n) {
            if (series.isDashedAt(i)) {
                var e = i
                while (e + 1 < n && series.isDashedAt(e + 1)) e++
                val from = i - 1
                val to = if (e == n - 1) n - 1 else e + 1 // up to the next measured position, or the end
                val last = to == n - 1 && !series.measured[n - 1]
                val dashed = Path().apply {
                    moveTo(x(from), y(from))
                    for (k in i..to) lineTo(x(k), y(k))
                    if (last) lineTo(if (rtl) 0f else size.width, y(n - 1))
                }
                drawPath(dashed, c.surface, style = Stroke(4.dp.toPx(), pathEffect = dash))
                drawPath(dashed, c.textPrimary, style = Stroke(2.dp.toPx(), pathEffect = dash))
                i = e + 1
            } else {
                i++
            }
        }
        currentPly?.takeIf { it in 1..n }?.let { p ->
            drawLine(c.primary, Offset(x(p - 1), 0f), Offset(x(p - 1), size.height), 2.dp.toPx())
        }
        val d = 10.dp.toPx()
        for ((ply, q) in keyMoments) {
            if (ply !in 1..n) continue
            val center = Offset(x(ply - 1), y(ply - 1).coerceIn(d, size.height - d))
            rotate(45f, center) {
                drawRect(c.surface, Offset(center.x - d / 2f - 1.5f, center.y - d / 2f - 1.5f), Size(d + 3f, d + 3f))
                drawRect(q.color, Offset(center.x - d / 2f, center.y - d / 2f), Size(d, d))
            }
        }
        // End-cap where the measurements stop, and its label.
        val gapStart = series.firstGapStart
        val gapEnd = series.firstGapEnd
        if (gapStart != null && gapEnd != null && gapStart >= 1) {
            val capX = x(gapStart - 1)
            val capH = 14.dp.toPx()
            val capY = y(gapStart - 1).coerceIn(capH, size.height - capH)
            drawLine(c.surface, Offset(capX, capY - capH), Offset(capX, capY + capH), 5.dp.toPx())
            drawLine(c.textPrimary, Offset(capX, capY - capH), Offset(capX, capY + capH), 2.dp.toPx())
            if (capLabel != null) {
                val pillPad = 6.dp.toPx()
                val layout = measurer.measure(
                    capLabel, labelStyle, softWrap = false, maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    constraints = androidx.compose.ui.unit.Constraints(maxWidth = (size.width - 2 * pillPad - 8.dp.toPx()).toInt().coerceAtLeast(0)),
                )
                val pillW = layout.size.width + 2 * pillPad
                val pillH = layout.size.height + 2 * 2.dp.toPx()
                val mid = (x(gapStart - 1) + x(if (gapEnd == n - 1) n - 1 else gapEnd + 1)) / 2f
                val left = (mid - pillW / 2f).coerceIn(4.dp.toPx(), (size.width - pillW - 4.dp.toPx()).coerceAtLeast(4.dp.toPx()))
                val top = size.height - pillH - 6.dp.toPx()
                drawRoundRect(c.surface, Offset(left, top), Size(pillW, pillH), androidx.compose.ui.geometry.CornerRadius(pillH / 2f))
                drawRoundRect(c.outlineStrong, Offset(left, top), Size(pillW, pillH), androidx.compose.ui.geometry.CornerRadius(pillH / 2f), style = Stroke(1.dp.toPx()))
                drawText(layout, c.textPrimary, Offset(left + pillPad, top + 2.dp.toPx()))
            }
        }
    }
}
