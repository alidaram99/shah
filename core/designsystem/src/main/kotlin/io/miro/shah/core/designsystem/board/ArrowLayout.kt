package io.miro.shah.core.designsystem.board

import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.Offset
import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.Squares
import io.miro.shah.core.designsystem.ArrowGeometry
import io.miro.shah.core.designsystem.ArrowKind
import io.miro.shah.core.designsystem.labelRes
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * The laid-out geometry of one arrow, in pixels. Pure, so it is unit-tested.
 *
 * [shaft] is the centre-line polyline the shaft is stroked along (2 points for straight arrows, 3 for
 * a knight's L). The head is the triangle [headTip], [headLeft], [headRight]. The shaft ends at the
 * head base so translucent colours never overlap (they are drawn in one layer anyway).
 *
 * [haloWidth] is how far the white halo extends on each side of the shaft and head (v1.1: drawn on
 * every arrow, 3 units of 100 per square).
 */
@Immutable
data class ArrowLayout(
    val shaft: List<Offset>,
    val headTip: Offset,
    val headLeft: Offset,
    val headRight: Offset,
    val shaftWidth: Float,
    val haloWidth: Float = 0f,
) {
    val headBase: Offset get() = (headLeft + headRight) / 2f
}

/** One labelled arrow and the rendered pixel dimensions of its `%` chip. */
@Immutable
data class LabelChipSpec(
    val layout: ArrowLayout,
    val widthPx: Float,
    val heightPx: Float,
)

object ArrowLayouts {

    /** True when from→to is a knight jump (drawn as an L, long leg first — BOARD.md §4). */
    fun isKnightJump(from: Int, to: Int): Boolean {
        val df = abs(Squares.file(to) - Squares.file(from))
        val dr = abs(Squares.rank(to) - Squares.rank(from))
        return (df == 1 && dr == 2) || (df == 2 && dr == 1)
    }

    /** Centre-to-centre length of a from→to arrow in squares (straight line, also for knight jumps). */
    fun lengthInSquares(from: Int, to: Int): Float {
        val df = (Squares.file(to) - Squares.file(from)).toFloat()
        val dr = (Squares.rank(to) - Squares.rank(from)).toFloat()
        return sqrt(df * df + dr * dr)
    }

    /** v1.1 short-arrow rule applies below [ArrowGeometry.shortBelowSquares] (1-square pushes, d7–d6). */
    fun isShortArrow(from: Int, to: Int): Boolean = from != to && lengthInSquares(from, to) < ArrowGeometry.shortBelowSquares

    /**
     * Head width for a short arrow, in squares: at least 1.9 × shaft, otherwise min([ArrowGeometry.headWidth], 2.4 × shaft)
     * (prototype `lib2.js arrowSVG`).
     */
    fun shortHeadWidth(shaftOfSquare: Float): Float =
        maxOf(shaftOfSquare * ArrowGeometry.shortHeadMinOfShaft, minOf(ArrowGeometry.headWidth, shaftOfSquare * ArrowGeometry.shortHeadMaxOfShaft))

    /**
     * Lays out an arrow from [from] to [to].
     *
     * Arrows shorter than 1.6 squares use the short-arrow rule (DESIGN-SYSTEM-DELTAS §1.2): start inset
     * 0.10, end inset 0.04, head length <= 0.42 × length and head width >= 1.9 × shaft.
     *
     * @param progress 0..1 growth (180 ms grow animation); 1 = full arrow.
     * @param targetOffsetIndex 0 for the first arrow into a target; 1, 2… shift the head sideways by
     *   [ArrowGeometry.sharedTargetOffset] squares (alternating sides) when arrows share a target.
     */
    fun layout(
        geometry: BoardGeometry,
        from: Int,
        to: Int,
        progress: Float = 1f,
        targetOffsetIndex: Int = 0,
        shaftOfSquare: Float = ArrowGeometry.shaft,
    ): ArrowLayout? {
        if (from == to || geometry.squarePx <= 0f) return null
        val sq = geometry.squarePx
        val start0 = geometry.center(from)
        var end0 = geometry.center(to)
        val short = isShortArrow(from, to)
        val startInset = if (short) ArrowGeometry.shortStartInset else ArrowGeometry.startInset
        val endInset = if (short) ArrowGeometry.shortEndInset else ArrowGeometry.endInset

        val corner: Offset? = if (isKnightJump(from, to)) {
            val df = Squares.file(to) - Squares.file(from)
            // Long leg first: move along the axis with |delta| == 2, then turn.
            val cornerSquare = if (abs(df) == 2) Squares.of(Squares.file(to), Squares.rank(from))
            else Squares.of(Squares.file(from), Squares.rank(to))
            geometry.center(cornerSquare)
        } else null

        // Direction of the final leg (towards the target), used for head and shared-target offset.
        val lastFrom = corner ?: start0
        val dir = (end0 - lastFrom).unit()
        if (targetOffsetIndex > 0) {
            val perp = Offset(-dir.y, dir.x)
            val k = (targetOffsetIndex + 1) / 2
            val sign = if (targetOffsetIndex % 2 == 1) 1f else -1f
            end0 += perp * (sign * k * ArrowGeometry.sharedTargetOffset * sq)
        }

        val firstDir = ((corner ?: end0) - start0).unit()
        val start = start0 + firstDir * (startInset * sq)
        val tip = end0 - dir * (endInset * sq)

        val full = if (corner != null) listOf(start, corner, tip) else listOf(start, tip)
        val total = full.zipWithNext { a, b -> (b - a).getDistance() }.sum()
        val headLen = if (short) minOf(ArrowGeometry.headLength, ArrowGeometry.shortHeadOfLength * lengthInSquares(from, to)) * sq
        else ArrowGeometry.headLength * sq
        val headWidth = (if (short) shortHeadWidth(shaftOfSquare) else ArrowGeometry.headWidth) * sq
        val p = progress.coerceIn(0f, 1f)
        val visible = total * p
        // Head shrinks with the arrow when the arrow is shorter than its head (early in the grow).
        val effHead = minOf(headLen, visible)
        val truncated = truncate(full, visible)
        val tipNow = truncated.last()
        val lastDir = (truncated.last() - truncated[truncated.size - 2]).unitOr(dir)
        val base = tipNow - lastDir * effHead
        val halfW = headWidth / 2f * (effHead / headLen)
        val perp = Offset(-lastDir.y, lastDir.x)
        val shaft = truncate(full, (visible - effHead).coerceAtLeast(0f))
        return ArrowLayout(
            shaft = shaft,
            headTip = tipNow,
            headLeft = base + perp * halfW,
            headRight = base - perp * halfW,
            shaftWidth = shaftOfSquare * sq,
            haloWidth = ArrowGeometry.haloOfSquare * sq,
        )
    }

    /**
     * Arrows to draw on the board: suppresses [ArrowKind.Played] when its from/to already matches
     * [lastMove] (the last-move square tint + badge already show it), and caps to [ArrowGeometry.maxVisible].
     */
    fun visibleArrows(arrows: List<BoardArrow>, lastMove: Move?): List<BoardArrow> =
        arrows
            .filterNot { it.kind == ArrowKind.Played && lastMove != null && it.from == lastMove.from && it.to == lastMove.to }
            .take(ArrowGeometry.maxVisible)

    /** Distinct labelled arrow kinds for [ArrowLegend] (at most [ArrowGeometry.maxVisible] = 3). */
    fun legendKinds(arrows: List<BoardArrow>, lastMove: Move? = null): List<ArrowKind> =
        visibleArrows(arrows, lastMove)
            .map { it.kind }
            .filter { it.labelRes != null }
            .distinct()
            .take(ArrowGeometry.maxVisible)

    /** True when [ArrowLegend] should be shown (at least 2 distinct arrow kinds visible). */
    fun shouldShowLegend(arrows: List<BoardArrow>, lastMove: Move? = null): Boolean =
        legendKinds(arrows, lastMove).size >= 2

    /** Index of each arrow among arrows sharing its target (0 = first). */
    fun sharedTargetIndices(targets: List<Int>): List<Int> {
        val seen = HashMap<Int, Int>()
        return targets.map { t ->
            val n = seen[t] ?: 0
            seen[t] = n + 1
            n
        }
    }

    private val ON_SHAFT_FRACTIONS = floatArrayOf(0.60f, 0.45f, 0.72f, 0.35f, 0.80f, 0.25f, 0.88f, 0.15f, 0.95f)
    private val PERP_FRACTIONS = floatArrayOf(0.60f, 0.45f, 0.72f, 0.35f, 0.80f)
    private val PERP_SCALES = floatArrayOf(0.60f, -0.60f, 1.05f, -1.05f, 1.55f, -1.55f, 2.10f, -2.10f)

    private data class PlacedChip(val cx: Float, val cy: Float, val halfW: Float, val halfH: Float)

    /** Position the label along the arrow's centre line, including a knight's bend. */
    fun labelCenter(layout: ArrowLayout): Offset {
        val points = layout.shaft + layout.headTip
        val length = points.zipWithNext { a, b -> (b - a).getDistance() }.sum()
        return truncate(points, length * 0.60f).last()
    }

    /**
     * Resolves deterministic, non-overlapping chip centres for labelled arrows in priority order.
     *
     * Arrow 0 keeps its preferred 0.60 shaft position (clamped inside board bounds). Later arrows
     * search candidate fractions along their own shaft first, then small perpendicular offsets,
     * picking the first candidate whose padded bounding box is collision-free (or the minimum-overlap
     * fallback if crowded). Every centre is clamped strictly inside `[halfW..boardW-halfW, halfH..boardH-halfH]`.
     */
    fun resolveLabelCenters(
        specs: List<LabelChipSpec>,
        boardWidthPx: Float,
        boardHeightPx: Float = boardWidthPx,
        paddingPx: Float = (minOf(boardWidthPx, boardHeightPx) / 8f) * 0.06f,
    ): List<Offset> {
        if (specs.isEmpty()) return emptyList()
        val pad = paddingPx.coerceAtLeast(0f)
        val placed = ArrayList<PlacedChip>(specs.size)
        val out = ArrayList<Offset>(specs.size)

        for (spec in specs) {
            val halfW = spec.widthPx.coerceAtLeast(0f) / 2f
            val halfH = spec.heightPx.coerceAtLeast(0f) / 2f
            val minX = minOf(halfW, boardWidthPx / 2f)
            val maxX = maxOf(boardWidthPx - halfW, boardWidthPx / 2f)
            val minY = minOf(halfH, boardHeightPx / 2f)
            val maxY = maxOf(boardHeightPx - halfH, boardHeightPx / 2f)
            fun clamp(p: Offset) = Offset(p.x.coerceIn(minX, maxX), p.y.coerceIn(minY, maxY))

            val points = spec.layout.shaft + spec.layout.headTip
            val totalLen = points.zipWithNext { a, b -> (b - a).getDistance() }.sum()
            val preferred = clamp(sampleAt(points, totalLen, 0.60f).first)

            val chosen = if (placed.isEmpty()) {
                preferred
            } else {
                var free: Offset? = null
                var bestFallback = preferred
                var bestRaw = Float.POSITIVE_INFINITY
                var bestPad = Float.POSITIVE_INFINITY
                var bestDistSq = Float.POSITIVE_INFINITY

                fun consider(candidate: Offset): Boolean {
                    var rawOverlap = 0f
                    var paddedOverlap = 0f
                    for (p in placed) {
                        val dxRaw = (halfW + p.halfW) - abs(candidate.x - p.cx)
                        val dyRaw = (halfH + p.halfH) - abs(candidate.y - p.cy)
                        if (dxRaw > 0f && dyRaw > 0f) rawOverlap += dxRaw * dyRaw
                        val dxPad = (halfW + p.halfW + pad) - abs(candidate.x - p.cx)
                        val dyPad = (halfH + p.halfH + pad) - abs(candidate.y - p.cy)
                        if (dxPad > 0f && dyPad > 0f) paddedOverlap += dxPad * dyPad
                    }
                    if (paddedOverlap == 0f) {
                        free = candidate
                        return true
                    }
                    val dxPref = candidate.x - preferred.x
                    val dyPref = candidate.y - preferred.y
                    val distSq = dxPref * dxPref + dyPref * dyPref
                    val better = when {
                        rawOverlap < bestRaw - 1e-3f -> true
                        abs(rawOverlap - bestRaw) <= 1e-3f && paddedOverlap < bestPad - 1e-3f -> true
                        abs(rawOverlap - bestRaw) <= 1e-3f && abs(paddedOverlap - bestPad) <= 1e-3f && distSq < bestDistSq -> true
                        else -> false
                    }
                    if (better) {
                        bestFallback = candidate
                        bestRaw = rawOverlap
                        bestPad = paddedOverlap
                        bestDistSq = distSq
                    }
                    return false
                }

                for (f in ON_SHAFT_FRACTIONS) {
                    val c = clamp(sampleAt(points, totalLen, f).first)
                    if (consider(c)) break
                }
                if (free == null) {
                    outer@ for (scale in PERP_SCALES) {
                        for (f in PERP_FRACTIONS) {
                            val (base, dir) = sampleAt(points, totalLen, f)
                            val perp = Offset(-dir.y, dir.x)
                            val perpExtent = abs(perp.x) * (halfW * 2f) + abs(perp.y) * (halfH * 2f) + pad
                            val c = clamp(clamp(base) + perp * (scale * perpExtent))
                            if (consider(c)) break@outer
                        }
                    }
                }
                free ?: bestFallback
            }

            placed += PlacedChip(chosen.x, chosen.y, halfW, halfH)
            out += chosen
        }
        return out
    }

    /** Convenience overload when all arrow chips share the same pixel dimensions on a square board. */
    fun resolveLabelCenters(
        layouts: List<ArrowLayout>,
        chipWidthPx: Float,
        chipHeightPx: Float,
        boardSizePx: Float,
        paddingPx: Float = (boardSizePx / 8f) * 0.06f,
    ): List<Offset> = resolveLabelCenters(
        specs = layouts.map { LabelChipSpec(it, chipWidthPx, chipHeightPx) },
        boardWidthPx = boardSizePx,
        boardHeightPx = boardSizePx,
        paddingPx = paddingPx,
    )

    private fun sampleAt(points: List<Offset>, totalLen: Float, fraction: Float): Pair<Offset, Offset> {
        var left = totalLen * fraction
        var fallbackDir = Offset(1f, 0f)
        for (i in 1 until points.size) {
            val a = points[i - 1]
            val b = points[i]
            val seg = (b - a).getDistance()
            if (seg > 0f) {
                val dir = Offset((b.x - a.x) / seg, (b.y - a.y) / seg)
                fallbackDir = dir
                if (left <= seg) return (a + dir * left) to dir
                left -= seg
            }
        }
        return points.last() to fallbackDir
    }

    internal fun truncate(points: List<Offset>, length: Float): List<Offset> {
        val out = ArrayList<Offset>(points.size)
        out += points.first()
        var left = length
        for (i in 1 until points.size) {
            val a = points[i - 1]
            val b = points[i]
            val seg = (b - a).getDistance()
            if (left >= seg) {
                out += b; left -= seg
            } else {
                out += a + (b - a).unitOr(Offset.Zero) * left
                return out
            }
        }
        return out
    }

    private fun Offset.unit(): Offset {
        val d = sqrt(x * x + y * y)
        return if (d == 0f) Offset.Zero else Offset(x / d, y / d)
    }

    private fun Offset.unitOr(fallback: Offset): Offset {
        val d = sqrt(x * x + y * y)
        return if (d == 0f) fallback else Offset(x / d, y / d)
    }
}
