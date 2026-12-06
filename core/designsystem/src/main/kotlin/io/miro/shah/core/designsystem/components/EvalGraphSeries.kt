package io.miro.shah.core.designsystem.components

import androidx.compose.runtime.Immutable
import kotlin.math.roundToInt

/**
 * What the eval graph draws for a list of evaluations, one entry per position (index 0 = start, i = after ply i).
 * The graph never invents a number (hard rule 1), so positions the engine did not evaluate are shown as such:
 *
 *  * **measured** positions are joined by the curve as usual.
 *  * **before the first measured position** nothing is drawn (there is nothing to say yet).
 *  * **between two measured positions** (e.g. the engine stopped on a forced mate, the game's final checkmate is known
 *    again) the curve runs straight from one measured value to the next, drawn dashed.
 *  * **after the last measured position** the curve is held flat at that last measured value, drawn dashed, so the
 *    graph still covers the whole game; that value is a continuation, not a measurement.
 *
 * The first unmeasured run carries an end-cap at the last measured position and, in the UI, a label: "mate found,
 * analysis stopped" when that last measured value is a mate, else "not analysed from here".
 */
@Immutable
class EvalGraphSeries private constructor(
    /** White's share (0..1) per index as drawn; `null` = draw nothing (before the first measurement). */
    val shares: List<Float?>,
    /** Per index: true when the engine measured this position. */
    val measured: List<Boolean>,
    private val evaluations: List<Evaluation?>,
) {
    /** The last measured evaluation, or null when there is none. */
    val lastMeasured: Evaluation? get() = evaluations.lastOrNull { it != null }

    val size: Int get() = shares.size

    /** Index of the first measured position, -1 when there is none. */
    val firstMeasured: Int get() = measured.indexOf(true)

    /** Index of the last measured position, -1 when there is none. */
    val lastMeasuredIndex: Int get() = measured.lastIndexOf(true)

    /**
     * Index of the first unmeasured position that follows a measured one (start of the first dashed run), or null
     * when every position after the first measurement is measured.
     */
    val firstGapStart: Int?
        get() {
            val first = firstMeasured
            if (first < 0) return null
            return (first until size).firstOrNull { !measured[it] }
        }

    /** Last index of the run that starts at [firstGapStart]. */
    val firstGapEnd: Int?
        get() {
            val start = firstGapStart ?: return null
            var e = start
            while (e + 1 < size && !measured[e + 1]) e++
            return e
        }

    /** Evaluation at the position just before the first dashed run (what the engine last said before it stopped). */
    val evalBeforeFirstGap: Evaluation? get() = firstGapStart?.let { evaluations.getOrNull(it - 1) }

    /** True when the engine's last word before the first dashed run was a forced mate. */
    val stoppedAtMate: Boolean get() = evalBeforeFirstGap is Evaluation.Mate

    /** True when position [i] is drawn dashed (an unmeasured position after the first measured one). */
    fun isDashedAt(i: Int): Boolean = i in 0 until size && !measured[i] && shares[i] != null

    companion object {
        fun from(evals: List<Evaluation?>): EvalGraphSeries {
            val n = evals.size
            val first = evals.indexOfFirst { it != null }
            val last = evals.indexOfLast { it != null }
            val shares = ArrayList<Float?>(n)
            for (i in 0 until n) {
                val own = evals[i]?.whiteShare()
                shares += when {
                    own != null -> own
                    first < 0 || i < first -> null // nothing measured yet
                    i > last -> evals[last]!!.whiteShare() // flat continuation of the last measurement
                    else -> {
                        // between two measured positions: straight line from the previous to the next measurement
                        val prev = (i - 1 downTo first).first { evals[it] != null }
                        val next = (i + 1..last).first { evals[it] != null }
                        val a = evals[prev]!!.whiteShare()
                        val b = evals[next]!!.whiteShare()
                        a + (b - a) * (i - prev).toFloat() / (next - prev)
                    }
                }
            }
            return EvalGraphSeries(shares, evals.map { it != null }, evals)
        }
    }
}

/**
 * Horizontal geometry of the eval graph, in pixels. Index 0 is the start of the game; it sits at the inline start
 * (left in LTR, right in RTL). The full range 0..n-1 spans [width] minus [pad] on both sides.
 */
object EvalGraphGeometry {
    fun x(index: Int, n: Int, width: Float, pad: Float, rtl: Boolean): Float {
        val f = if (n <= 1) 0f else index.toFloat() / (n - 1)
        return pad + (width - 2 * pad) * (if (rtl) 1f - f else f)
    }

    /**
     * Horizontal pixel span `(left, right)` covered by measured / continued evaluations, or `null` when nothing is
     * measured yet. Regions before [firstMeasured] stay neutral so an in-progress graph never reads as Black winning.
     */
    fun measuredSpan(firstMeasured: Int, n: Int, width: Float, pad: Float, rtl: Boolean): Pair<Float, Float>? {
        if (n <= 0 || firstMeasured !in 0 until n) return null
        val startEdge = if (firstMeasured == 0) (if (rtl) width else 0f) else x(firstMeasured, n, width, pad, rtl)
        val endEdge = if (rtl) 0f else width
        return minOf(startEdge, endEdge) to maxOf(startEdge, endEdge)
    }

    /** Ply (1-based, as the scrub callback wants it) under pointer position [px]: index + 1, clamped into the game. */
    fun plyAt(px: Float, n: Int, width: Float, pad: Float, rtl: Boolean): Int {
        if (n <= 1) return 1
        val fx = ((px - pad) / (width - 2 * pad)).coerceIn(0f, 1f)
        val f = if (rtl) 1f - fx else fx
        return (f * (n - 1)).roundToInt() + 1
    }
}
