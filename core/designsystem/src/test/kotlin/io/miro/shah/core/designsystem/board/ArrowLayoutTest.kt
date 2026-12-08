package io.miro.shah.core.designsystem.board

import androidx.compose.ui.geometry.Offset
import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.Side
import io.miro.shah.core.chess.Squares.sq
import io.miro.shah.core.designsystem.ArrowGeometry
import io.miro.shah.core.designsystem.ArrowKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ArrowLayoutTest {
    private val g = BoardGeometry(800f) // 100 px squares
    private val eps = 1e-3f

    private fun assertNear(e: Offset, a: Offset) {
        assertEquals("x", e.x, a.x, eps); assertEquals("y", e.y, a.y, eps)
    }

    @Test fun straightArrowInsetsStartAndStopsShortOfTarget() {
        val a = ArrowLayouts.layout(g, sq("e2"), sq("e4"))!!
        // e2 centre (450,650) → e4 centre (450,450); direction up.
        assertNear(Offset(450f, 650f - ArrowGeometry.startInset * 100f), a.shaft.first())
        assertNear(Offset(450f, 450f + ArrowGeometry.endInset * 100f), a.headTip)
        assertEquals(ArrowGeometry.shaft * 100f, a.shaftWidth, eps)
        // Head: length 0.42, width 0.48 squares; shaft ends at the head base.
        assertEquals(ArrowGeometry.headLength * 100f, (a.headTip - a.headBase).getDistance(), eps)
        assertEquals(ArrowGeometry.headWidth * 100f, (a.headLeft - a.headRight).getDistance(), eps)
        assertNear(a.headBase, a.shaft.last())
    }

    @Test fun knightArrowIsAnLWithTheLongLegFirst() {
        val a = ArrowLayouts.layout(g, sq("g1"), sq("f3"))!!
        assertTrue(ArrowLayouts.isKnightJump(sq("g1"), sq("f3")))
        assertEquals(3, a.shaft.size)
        assertNear(g.center(sq("g3")), a.shaft[1]) // vertical (2-square) leg first, then turn
        // Final leg points left; tip is 0.08 short of f3's centre.
        assertNear(g.center(sq("f3")) + Offset(ArrowGeometry.endInset * 100f, 0f), a.headTip)

        val b = ArrowLayouts.layout(g, sq("b1"), sq("d2"))!!
        assertNear(g.center(sq("d1")), b.shaft[1]) // horizontal 2-square leg first
    }

    @Test fun knightArrowLabelSitsOnTheFirstLeg() {
        val arrow = ArrowLayouts.layout(g, sq("g1"), sq("f3"))!!
        val label = ArrowLayouts.labelCenter(arrow)
        assertEquals(g.center(sq("g3")).x, label.x, eps)
        assertTrue(label.y in arrow.shaft[1].y..arrow.shaft.first().y)
    }

    @Test fun nonKnightDiagonalIsStraight() {
        assertFalse(ArrowLayouts.isKnightJump(sq("a1"), sq("h8")))
        assertEquals(2, ArrowLayouts.layout(g, sq("a1"), sq("h8"))!!.shaft.size)
    }

    @Test fun growProgressTruncatesFromTheStart() {
        val full = ArrowLayouts.layout(g, sq("a1"), sq("a8"))!!
        val half = ArrowLayouts.layout(g, sq("a1"), sq("a8"), progress = 0.5f)!!
        assertNear(full.shaft.first(), half.shaft.first())
        val total = (full.headTip - full.shaft.first()).getDistance()
        assertEquals(total / 2f, (half.headTip - half.shaft.first()).getDistance(), 0.01f)
        val zero = ArrowLayouts.layout(g, sq("a1"), sq("a8"), progress = 0f)!!
        assertEquals(0f, (zero.headLeft - zero.headRight).getDistance(), eps)
    }

    @Test fun sharedTargetsOffsetHeadsSideways() {
        assertEquals(listOf(0, 0, 1, 2), ArrowLayouts.sharedTargetIndices(listOf(sq("e4"), sq("d5"), sq("e4"), sq("e4"))))
        val first = ArrowLayouts.layout(g, sq("e2"), sq("e4"), targetOffsetIndex = 0)!!
        val second = ArrowLayouts.layout(g, sq("e2"), sq("e4"), targetOffsetIndex = 1)!!
        val third = ArrowLayouts.layout(g, sq("e2"), sq("e4"), targetOffsetIndex = 2)!!
        assertEquals(ArrowGeometry.sharedTargetOffset * 100f, abs(second.headTip.x - first.headTip.x), eps)
        assertEquals(ArrowGeometry.sharedTargetOffset * 100f, abs(third.headTip.x - first.headTip.x), eps)
        assertTrue((second.headTip.x - first.headTip.x) * (third.headTip.x - first.headTip.x) < 0f)
    }

    @Test fun flippedBoardFlipsArrowsInScreenSpace() {
        val b = BoardGeometry(800f, Side.BLACK)
        val w = ArrowLayouts.layout(g, sq("e2"), sq("e4"))!!
        val k = ArrowLayouts.layout(b, sq("e2"), sq("e4"))!!
        assertNear(Offset(800f - w.headTip.x, 800f - w.headTip.y), k.headTip)
    }

    @Test fun degenerateArrowsAreSkipped() {
        assertNull(ArrowLayouts.layout(g, sq("e4"), sq("e4")))
        assertNull(ArrowLayouts.layout(BoardGeometry(0f), sq("e2"), sq("e4")))
        assertNotNull(ArrowLayouts.layout(g, sq("e2"), sq("e3")))
    }

    @Test fun playedArrowMatchingLastMoveIsFilteredOut() {
        val played = BoardArrow(sq("f3"), sq("e5"), ArrowKind.Played)
        val best = BoardArrow(sq("f3"), sq("d4"), ArrowKind.Best)
        val threat = BoardArrow(sq("d8"), sq("g5"), ArrowKind.Threat)
        val visible = ArrowLayouts.visibleArrows(listOf(played, best, threat), Move.parse("f3e5"))
        assertEquals(listOf(best, threat), visible)
    }

    @Test fun playedArrowWhenNotLastMoveIsKeptAndThinnerFainter() {
        val played = BoardArrow(sq("f3"), sq("e5"), ArrowKind.Played)
        val best = BoardArrow(sq("f3"), sq("d4"), ArrowKind.Best)
        assertEquals(listOf(played, best), ArrowLayouts.visibleArrows(listOf(played, best), lastMove = null))
        assertEquals(listOf(played, best), ArrowLayouts.visibleArrows(listOf(played, best), Move.parse("c6d4")))

        assertEquals(0.12f, ArrowKind.Played.shaftOfSquare, eps)
        assertEquals(0.60f, ArrowKind.Played.color.alpha, 1f / 255f)
        assertEquals(0.17f, ArrowKind.Best.shaftOfSquare, eps)
        assertEquals(0.88f, ArrowKind.Best.color.alpha, 1f / 255f)

        val playedLayout = ArrowLayouts.layout(g, sq("f3"), sq("e5"), shaftOfSquare = ArrowKind.Played.shaftOfSquare)!!
        val bestLayout = ArrowLayouts.layout(g, sq("f3"), sq("d4"), shaftOfSquare = ArrowKind.Best.shaftOfSquare)!!
        assertEquals(12f, playedLayout.shaftWidth, eps)
        assertEquals(17f, bestLayout.shaftWidth, eps)
    }

    @Test fun legendVisibilityThresholdAndDistinctKinds() {
        val played = BoardArrow(sq("f3"), sq("e5"), ArrowKind.Played)
        val best = BoardArrow(sq("f3"), sq("d4"), ArrowKind.Best)
        val best2 = BoardArrow(sq("d1"), sq("h5"), ArrowKind.Best)
        val threat = BoardArrow(sq("d8"), sq("g5"), ArrowKind.Threat)
        val idea = BoardArrow(sq("c4"), sq("f7"), ArrowKind.Idea)
        val user = BoardArrow(sq("e2"), sq("e4"), ArrowKind.User)

        assertFalse(ArrowLayouts.shouldShowLegend(emptyList()))
        assertFalse(ArrowLayouts.shouldShowLegend(listOf(best)))
        assertFalse(ArrowLayouts.shouldShowLegend(listOf(best, best2)))
        assertFalse(ArrowLayouts.shouldShowLegend(listOf(best, user)))
        // Played equals lastMove -> only Best remains visible -> legend hidden.
        assertFalse(ArrowLayouts.shouldShowLegend(listOf(played, best), Move.parse("f3e5")))

        // Pre-move / Try again (no matching lastMove): Played + Best -> legend shown.
        assertTrue(ArrowLayouts.shouldShowLegend(listOf(played, best), lastMove = null))
        assertEquals(listOf(ArrowKind.Played, ArrowKind.Best), ArrowLayouts.legendKinds(listOf(played, best), lastMove = null))

        // Normal review: Played suppressed, Best + Threat remain -> legend shown with Best & Threat.
        assertTrue(ArrowLayouts.shouldShowLegend(listOf(played, best, threat), Move.parse("f3e5")))
        assertEquals(listOf(ArrowKind.Best, ArrowKind.Threat), ArrowLayouts.legendKinds(listOf(played, best, threat), Move.parse("f3e5")))

        // At most 3 items in legend.
        assertEquals(
            listOf(ArrowKind.Played, ArrowKind.Best, ArrowKind.Threat),
            ArrowLayouts.legendKinds(listOf(played, best, threat, idea), lastMove = null),
        )
    }

    // ---- v1.1 (DESIGN-SYSTEM-DELTAS §1.2) ----

    @Test fun shortArrowRuleAppliesBelowOnePointSixSquares() {
        assertTrue(ArrowLayouts.isShortArrow(sq("d7"), sq("d6")))   // 1 square
        assertTrue(ArrowLayouts.isShortArrow(sq("e4"), sq("f5")))   // diagonal, 1.41 squares
        assertFalse(ArrowLayouts.isShortArrow(sq("e2"), sq("e4")))  // 2 squares
        assertFalse(ArrowLayouts.isShortArrow(sq("g1"), sq("f3")))  // knight, 2.24 squares
        assertFalse(ArrowLayouts.isShortArrow(sq("e4"), sq("e4")))
        assertEquals(1.4142f, ArrowLayouts.lengthInSquares(sq("e4"), sq("f5")), 1e-3f)
    }

    @Test fun oneSquarePushHasShortInsetsAndAVisibleShaft() {
        // d7 centre (350,150) → d6 centre (350,250) on a 100 px square board; arrow points down.
        val a = ArrowLayouts.layout(g, sq("d7"), sq("d6"))!!
        assertNear(Offset(350f, 150f + 10f), a.shaft.first())   // start inset .10
        assertNear(Offset(350f, 250f - 4f), a.headTip)           // end inset .04
        val headLen = (a.headTip - a.headBase).getDistance()
        assertTrue("head <= .42 × length", headLen <= 0.42f * 100f + eps)
        val headW = (a.headLeft - a.headRight).getDistance()
        assertTrue("head width >= 1.9 × shaft", headW >= 1.9f * a.shaftWidth - eps)
        assertEquals(ArrowLayouts.shortHeadWidth(ArrowGeometry.shaft) * 100f, headW, eps)
        // The shaft is not swallowed by the head: 86 px drawn, 42 px head, 44 px shaft.
        val shaftLen = (a.shaft.last() - a.shaft.first()).getDistance()
        assertEquals(44f, shaftLen, 0.01f)
        assertNear(a.headBase, a.shaft.last())
    }

    @Test fun shortHeadWidthIsAtLeast1point9ShaftForEveryKind() {
        for (k in ArrowKind.entries) {
            val w = ArrowLayouts.shortHeadWidth(k.shaftOfSquare)
            assertTrue(k.name, w >= 1.9f * k.shaftOfSquare - 1e-6f)
            assertTrue(k.name, w <= ArrowGeometry.headWidth + 1e-6f)
        }
        // Played (shaft .12): max(.228, min(.48, .288)) = .288.
        assertEquals(0.288f, ArrowLayouts.shortHeadWidth(ArrowGeometry.playedShaft), 1e-5f)
    }

    @Test fun longArrowsKeepTheV10Geometry() {
        val a = ArrowLayouts.layout(g, sq("e2"), sq("e4"))!!
        assertEquals(ArrowGeometry.headWidth * 100f, (a.headLeft - a.headRight).getDistance(), eps)
        assertNear(Offset(450f, 650f - 22f), a.shaft.first())
    }

    @Test fun haloIsThreeUnitsEachSideOnEveryArrow() {
        assertEquals(0.03f, ArrowGeometry.haloOfSquare, 1e-6f)
        assertEquals(0.55f, ArrowGeometry.halo.alpha, 1f / 255f)
        for (k in ArrowKind.entries) {
            val a = ArrowLayouts.layout(g, sq("b1"), sq("b5"), shaftOfSquare = k.shaftOfSquare)!!
            assertEquals(k.name, 3f, a.haloWidth, eps)
        }
        assertEquals(3f, ArrowLayouts.layout(g, sq("d7"), sq("d6"))!!.haloWidth, eps)
    }

    @Test fun dangerArrowIsSolidRedAt85Percent() {
        val d = ArrowKind.Danger
        assertFalse(d.dashed)
        assertEquals(0.85f, d.color.alpha, 1f / 255f)
        assertEquals(androidx.compose.ui.graphics.Color(0xFFC62F3A), d.color.copy(alpha = 1f))
        assertEquals(ArrowGeometry.shaft, d.shaftOfSquare, eps)
        assertTrue(ArrowKind.Threat.dashed)
    }

    // ---- wave41: `%` chip collision avoidance ----

    private fun assertNoOverlapAndInBounds(
        centers: List<Offset>,
        widths: List<Float>,
        heights: List<Float>,
        boardW: Float = 800f,
        boardH: Float = 800f,
        minPad: Float = 0f,
    ) {
        assertEquals(widths.size, centers.size)
        assertEquals(heights.size, centers.size)
        for (i in centers.indices) {
            val c = centers[i]
            val hw = widths[i] / 2f
            val hh = heights[i] / 2f
            assertTrue("chip $i left out of bounds: x=${c.x} hw=$hw", c.x >= hw - eps)
            assertTrue("chip $i right out of bounds: x=${c.x} hw=$hw", c.x <= boardW - hw + eps)
            assertTrue("chip $i top out of bounds: y=${c.y} hh=$hh", c.y >= hh - eps)
            assertTrue("chip $i bottom out of bounds: y=${c.y} hh=$hh", c.y <= boardH - hh + eps)
            for (j in i + 1 until centers.size) {
                val o = centers[j]
                val dx = abs(c.x - o.x)
                val dy = abs(c.y - o.y)
                val minDx = hw + widths[j] / 2f + minPad
                val minDy = hh + heights[j] / 2f + minPad
                assertTrue(
                    "chips $i and $j overlap: c$i=$c c$j=$o dx=$dx (need $minDx) dy=$dy (need $minDy)",
                    dx >= minDx - eps || dy >= minDy - eps,
                )
            }
        }
    }

    @Test fun singleArrowResolvedCenterMatchesLabelCenter() {
        val chipW = 76f
        val chipH = 38f
        for ((from, to) in listOf("d2" to "d4", "f1" to "c4", "g1" to "f3", "e4" to "e5")) {
            val layout = ArrowLayouts.layout(g, sq(from), sq(to))!!
            val resolved = ArrowLayouts.resolveLabelCenters(listOf(layout), chipW, chipH, 800f)
            assertEquals(1, resolved.size)
            assertNear(ArrowLayouts.labelCenter(layout), resolved[0])
        }
        assertTrue(ArrowLayouts.resolveLabelCenters(emptyList<ArrowLayout>(), chipW, chipH, 800f).isEmpty())
    }

    @Test fun crossingArrows1e4f6AvoidChipOverlap() {
        // After 1. e4 f6: d4 (34%) and Bc4 (11%) cross near d3, plus Nf3 as a third explorer arrow.
        val chipW = 76f
        val chipH = 38f
        val pad = 6f
        for (orientation in listOf(Side.WHITE, Side.BLACK)) {
            val geo = BoardGeometry(800f, orientation)
            val d4 = ArrowLayouts.layout(geo, sq("d2"), sq("d4"))!!
            val bc4 = ArrowLayouts.layout(geo, sq("f1"), sq("c4"))!!
            val nf3 = ArrowLayouts.layout(geo, sq("g1"), sq("f3"))!!

            // Confirm the un-resolved 0.60 positions of d4 and Bc4 actually collide with padding.
            val rawD4 = ArrowLayouts.labelCenter(d4)
            val rawBc4 = ArrowLayouts.labelCenter(bc4)
            assertTrue("raw d4/Bc4 should collide horizontally", abs(rawD4.x - rawBc4.x) < chipW + pad)
            assertTrue("raw d4/Bc4 should collide vertically", abs(rawD4.y - rawBc4.y) < chipH + pad)

            val two = ArrowLayouts.resolveLabelCenters(listOf(d4, bc4), chipW, chipH, 800f, pad)
            assertNear(rawD4, two[0]) // priority 0 stays at preferred 0.60 position
            assertFalse("second arrow moved off colliding 0.60", abs(two[1].x - rawBc4.x) < eps && abs(two[1].y - rawBc4.y) < eps)
            assertNoOverlapAndInBounds(two, listOf(chipW, chipW), listOf(chipH, chipH), minPad = pad)

            // Determinism check and 3-arrow explorer case.
            val threeA = ArrowLayouts.resolveLabelCenters(listOf(d4, bc4, nf3), chipW, chipH, 800f, pad)
            val threeB = ArrowLayouts.resolveLabelCenters(listOf(d4, bc4, nf3), chipW, chipH, 800f, pad)
            assertEquals(threeA, threeB)
            assertNoOverlapAndInBounds(threeA, listOf(chipW, chipW, chipW), listOf(chipH, chipH, chipH), minPad = pad)
        }
    }

    @Test fun sharedTargetArrowsAvoidChipOverlap() {
        val chipW = 76f
        val chipH = 38f
        val pad = 6f
        // Two arrows into d4: d2->d4 and e3->d4 (close shafts near target).
        val targets = listOf(sq("d4"), sq("d4"))
        val idx = ArrowLayouts.sharedTargetIndices(targets)
        val a0 = ArrowLayouts.layout(g, sq("d2"), sq("d4"), targetOffsetIndex = idx[0])!!
        val a1 = ArrowLayouts.layout(g, sq("e3"), sq("d4"), targetOffsetIndex = idx[1])!!
        val centers = ArrowLayouts.resolveLabelCenters(listOf(a0, a1), chipW, chipH, 800f, pad)
        assertNear(ArrowLayouts.labelCenter(a0), centers[0])
        assertNoOverlapAndInBounds(centers, listOf(chipW, chipW), listOf(chipH, chipH), minPad = pad)

        // Two symmetric arrows into d4: c2->d4 and e2->d4, plus f3->d4.
        val idx3 = ArrowLayouts.sharedTargetIndices(listOf(sq("d4"), sq("d4"), sq("d4")))
        val s0 = ArrowLayouts.layout(g, sq("c2"), sq("d4"), targetOffsetIndex = idx3[0])!!
        val s1 = ArrowLayouts.layout(g, sq("e2"), sq("d4"), targetOffsetIndex = idx3[1])!!
        val s2 = ArrowLayouts.layout(g, sq("f3"), sq("d4"), targetOffsetIndex = idx3[2])!!
        val centers3 = ArrowLayouts.resolveLabelCenters(listOf(s0, s1, s2), chipW, chipH, 800f, pad)
        assertNoOverlapAndInBounds(centers3, listOf(chipW, chipW, chipW), listOf(chipH, chipH, chipH), minPad = pad)
    }

    @Test fun shortOneSquareArrowsAvoidChipOverlap() {
        val chipW = 76f
        val chipH = 38f
        val pad = 6f
        // Crossing 1-square diagonal arrows (d4->e5 vs e4->d5).
        val x0 = ArrowLayouts.layout(g, sq("d4"), sq("e5"))!!
        val x1 = ArrowLayouts.layout(g, sq("e4"), sq("d5"))!!
        val xCenters = ArrowLayouts.resolveLabelCenters(listOf(x0, x1), chipW, chipH, 800f, pad)
        assertNoOverlapAndInBounds(xCenters, listOf(chipW, chipW), listOf(chipH, chipH), minPad = pad)

        // Adjacent 1-square pushes (d2->d3, e2->e3, d3->e3) where on-shaft alone is tight.
        val p0 = ArrowLayouts.layout(g, sq("d2"), sq("d3"))!!
        val p1 = ArrowLayouts.layout(g, sq("e2"), sq("e3"))!!
        val p2 = ArrowLayouts.layout(g, sq("d3"), sq("e3"))!!
        val pCenters = ArrowLayouts.resolveLabelCenters(listOf(p0, p1, p2), chipW, chipH, 800f, pad)
        assertNoOverlapAndInBounds(pCenters, listOf(chipW, chipW, chipW), listOf(chipH, chipH, chipH), minPad = pad)
    }

    @Test fun boardEdgeArrowsAreClampedStrictlyInsideBoard() {
        // Wide chips along a-file, h-file, 1st rank, 8th rank where raw centers would clip the edge.
        val wideW = 140f
        val tallH = 56f
        val pad = 6f
        for ((from, to) in listOf("a1" to "a2", "h1" to "h2", "a8" to "b8", "h8" to "g8", "a1" to "b1")) {
            val l = ArrowLayouts.layout(g, sq(from), sq(to))!!
            val c = ArrowLayouts.resolveLabelCenters(listOf(l), wideW, tallH, 800f, pad)
            assertNoOverlapAndInBounds(c, listOf(wideW), listOf(tallH), minPad = pad)
        }
        // Multiple crowded arrows near the a1 corner still resolve non-overlapping and in-bounds.
        val e0 = ArrowLayouts.layout(g, sq("a1"), sq("a2"))!!
        val e1 = ArrowLayouts.layout(g, sq("b1"), sq("a2"), targetOffsetIndex = 1)!!
        val e2 = ArrowLayouts.layout(g, sq("a2"), sq("a3"))!!
        val centers = ArrowLayouts.resolveLabelCenters(listOf(e0, e1, e2), wideW, tallH, 800f, pad)
        assertNoOverlapAndInBounds(centers, listOf(wideW, wideW, wideW), listOf(tallH, tallH, tallH), minPad = pad)
    }

    @Test fun variableChipWidthsAreRespectedByLabelChipSpec() {
        val d4 = ArrowLayouts.layout(g, sq("d2"), sq("d4"))!!
        val bc4 = ArrowLayouts.layout(g, sq("f1"), sq("c4"))!!
        val specs = listOf(
            LabelChipSpec(d4, widthPx = 104f, heightPx = 38f), // e.g. "100%"
            LabelChipSpec(bc4, widthPx = 64f, heightPx = 38f), // e.g. "4%"
        )
        val pad = 6f
        val centers = ArrowLayouts.resolveLabelCenters(specs, boardWidthPx = 800f, paddingPx = pad)
        assertNoOverlapAndInBounds(centers, listOf(104f, 64f), listOf(38f, 38f), minPad = pad)
    }
}
