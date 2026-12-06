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
}
