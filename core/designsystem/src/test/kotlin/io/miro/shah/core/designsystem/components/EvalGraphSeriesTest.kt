package io.miro.shah.core.designsystem.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EvalGraphSeriesTest {
    private val cp0 = Evaluation.Cp(0)
    private val cp200 = Evaluation.Cp(200)

    /** The v0.1.1 walkthrough: 13 plies, evals for positions 0..10, none for 11..12, checkmate known at 13. */
    private fun forcedMateGame(): List<Evaluation?> =
        List(14) { i ->
            when {
                i <= 9 -> Evaluation.Cp(-30)
                i == 10 -> Evaluation.Mate(2)
                i == 13 -> Evaluation.Mate(1)
                else -> null
            }
        }

    @Test fun completeSeriesHasNoGap() {
        val s = EvalGraphSeries.from(listOf(cp0, cp200, cp0))
        assertNull(s.firstGapStart)
        assertNull(s.firstGapEnd)
        assertFalse(s.stoppedAtMate)
        assertEquals(listOf(true, true, true), s.measured)
        assertEquals(Evaluation.Cp(200).whiteShare(), s.shares[1]!!, 0f)
    }

    @Test fun forcedMateStopIsDrawnAcrossTheWholeGameWithoutInventedNumbers() {
        val s = EvalGraphSeries.from(forcedMateGame())
        assertEquals(14, s.size) // the series covers every position
        assertEquals(13, s.lastMeasuredIndex) // the final checkmate is measured again
        assertEquals(11, s.firstGapStart)
        assertEquals(12, s.firstGapEnd)
        assertTrue(s.stoppedAtMate)
        // 11 and 12 sit on the straight line between two mate-for-White values: pinned to the top, not 0.5.
        assertEquals(1f, s.shares[11]!!, 0f)
        assertEquals(1f, s.shares[12]!!, 0f)
        assertTrue(s.isDashedAt(11))
        assertTrue(s.isDashedAt(12))
        assertFalse(s.isDashedAt(10))
        assertFalse(s.isDashedAt(13))
        // Measured values are untouched.
        assertEquals(Evaluation.Cp(-30).whiteShare(), s.shares[9]!!, 0f)
    }

    @Test fun interiorGapIsAStraightLineBetweenTheTwoMeasuredNeighbours() {
        val s = EvalGraphSeries.from(listOf(Evaluation.Cp(-400), null, null, null, Evaluation.Cp(400)))
        val a = Evaluation.Cp(-400).whiteShare()
        val b = Evaluation.Cp(400).whiteShare()
        assertEquals(a + (b - a) * 0.25f, s.shares[1]!!, 1e-6f)
        assertEquals(a + (b - a) * 0.5f, s.shares[2]!!, 1e-6f)
        assertEquals(a + (b - a) * 0.75f, s.shares[3]!!, 1e-6f)
        assertEquals(1, s.firstGapStart)
        assertEquals(3, s.firstGapEnd)
        assertFalse(s.stoppedAtMate)
    }

    @Test fun trailingGapIsHeldFlatAtTheLastMeasuredValue() {
        val s = EvalGraphSeries.from(listOf(cp0, Evaluation.Mate(3), null, null, null))
        assertEquals(2, s.firstGapStart)
        assertEquals(4, s.firstGapEnd)
        assertTrue(s.stoppedAtMate)
        for (i in 2..4) {
            assertEquals(1f, s.shares[i]!!, 0f)
            assertTrue(s.isDashedAt(i))
        }
        assertEquals(Evaluation.Mate(3), s.lastMeasured)
    }

    @Test fun blackMateIsPinnedToTheBottomEdge() {
        val s = EvalGraphSeries.from(listOf(cp0, Evaluation.Mate(-2), null))
        assertEquals(0f, s.shares[2]!!, 0f)
        assertTrue(s.stoppedAtMate)
    }

    @Test fun nothingIsDrawnBeforeTheFirstMeasurement() {
        // Analysis still running: only the final checkmate is known. No fake 50% line, no flat fill backwards.
        val s = EvalGraphSeries.from(listOf(null, null, null, Evaluation.Mate(1)))
        assertNull(s.shares[0])
        assertNull(s.shares[1])
        assertNull(s.shares[2])
        assertEquals(1f, s.shares[3]!!, 0f)
        assertEquals(3, s.firstMeasured)
        assertNull(s.firstGapStart)
        assertFalse(s.isDashedAt(0))
    }

    @Test fun nothingMeasuredAtAll() {
        val s = EvalGraphSeries.from(listOf(null, null))
        assertEquals(-1, s.firstMeasured)
        assertEquals(-1, s.lastMeasuredIndex)
        assertNull(s.firstGapStart)
        assertNull(s.shares[0])
        assertEquals(0, EvalGraphSeries.from(emptyList()).size)
    }

    @Test fun geometrySpansTheFullRangeInBothDirections() {
        val w = 1000f
        val pad = 10f
        val n = 14
        // LTR: move 0 at the left padding, last position at the right padding.
        assertEquals(10f, EvalGraphGeometry.x(0, n, w, pad, rtl = false), 1e-3f)
        assertEquals(990f, EvalGraphGeometry.x(n - 1, n, w, pad, rtl = false), 1e-3f)
        // RTL mirrors it: move 0 at the right.
        assertEquals(990f, EvalGraphGeometry.x(0, n, w, pad, rtl = true), 1e-3f)
        assertEquals(10f, EvalGraphGeometry.x(n - 1, n, w, pad, rtl = true), 1e-3f)
        // The unmeasured tail (indices 11..13) reaches the far edge, i.e. the graph does not end at ~76%.
        assertTrue(EvalGraphGeometry.x(13, n, w, pad, rtl = false) > 0.95f * w)
        assertTrue(EvalGraphGeometry.x(13, n, w, pad, rtl = true) < 0.05f * w)
        assertEquals(pad, EvalGraphGeometry.x(0, 1, w, pad, rtl = false), 1e-3f) // a single position sits at the padding
    }

    @Test fun scrubbingMapsEdgesToFirstAndLastPlyAndRoundTrips() {
        val w = 1000f
        val pad = 10f
        val n = 14
        for (rtl in listOf(false, true)) {
            assertEquals(1, EvalGraphGeometry.plyAt(if (rtl) 2000f else -50f, n, w, pad, rtl))
            assertEquals(n, EvalGraphGeometry.plyAt(if (rtl) -50f else 2000f, n, w, pad, rtl))
            for (i in 0 until n) {
                assertEquals(i + 1, EvalGraphGeometry.plyAt(EvalGraphGeometry.x(i, n, w, pad, rtl), n, w, pad, rtl))
            }
        }
        assertEquals(1, EvalGraphGeometry.plyAt(500f, 1, w, pad, false))
    }

    @Test fun measuredSpanIsNullWhenEmptyAndOmitsUnmeasuredPrefix() {
        val w = 1000f
        val pad = 10f
        assertNull(EvalGraphGeometry.measuredSpan(-1, 14, w, pad, rtl = false))
        assertNull(EvalGraphGeometry.measuredSpan(0, 0, w, pad, rtl = false))
        // Full game measured from index 0 spans the entire width in both directions.
        assertEquals(0f to w, EvalGraphGeometry.measuredSpan(0, 14, w, pad, rtl = false))
        assertEquals(0f to w, EvalGraphGeometry.measuredSpan(0, 14, w, pad, rtl = true))
        // Analysis still running (only the final checkmate at index 13 known): prefix stays neutral.
        val ltr = EvalGraphGeometry.measuredSpan(13, 14, w, pad, rtl = false)!!
        assertEquals(990f, ltr.first, 1e-3f)
        assertEquals(1000f, ltr.second, 1e-3f)
        val rtl = EvalGraphGeometry.measuredSpan(13, 14, w, pad, rtl = true)!!
        assertEquals(0f, rtl.first, 1e-3f)
        assertEquals(10f, rtl.second, 1e-3f)
    }
}
