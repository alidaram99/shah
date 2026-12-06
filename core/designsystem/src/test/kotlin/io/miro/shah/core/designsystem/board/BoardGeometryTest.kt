package io.miro.shah.core.designsystem.board

import androidx.compose.ui.geometry.Offset
import io.miro.shah.core.chess.Side
import io.miro.shah.core.chess.Squares.sq
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BoardGeometryTest {
    private val white = BoardGeometry(800f, Side.WHITE)
    private val black = BoardGeometry(800f, Side.BLACK)

    @Test fun squaresAreIntegerAlignedAndRemainderIsCentred() {
        val g = BoardGeometry(805f)
        assertEquals(100f, g.squarePx)
        assertEquals(2f, g.inset) // floor(5/2)
        assertEquals(800f, g.boardPx)
        val odd = BoardGeometry(413.5f)
        assertEquals(51f, odd.squarePx)
        assertEquals(odd.squarePx, odd.topLeft(sq("b1")).x - odd.topLeft(sq("a1")).x)
    }

    @Test fun whiteOrientationPutsA1BottomLeftAndH8TopRight() {
        assertEquals(Offset(0f, 700f), white.topLeft(sq("a1")))
        assertEquals(Offset(700f, 0f), white.topLeft(sq("h8")))
        assertEquals(Offset(450f, 450f), white.center(sq("e4")))
        assertEquals(Offset(450f, 550f), white.center(sq("e3")))
    }

    @Test fun blackOrientationRotatesTheBoard() {
        assertEquals(Offset(700f, 0f), black.topLeft(sq("a1")))
        assertEquals(Offset(0f, 700f), black.topLeft(sq("h8")))
        assertEquals(Offset(350f, 350f), black.center(sq("e4")))
        assertEquals(Offset(350f, 250f), black.center(sq("e3")))
    }

    @Test fun squareAtIsTheInverseOfCenterInBothOrientations() {
        for (g in listOf(white, black, BoardGeometry(413f, Side.WHITE), BoardGeometry(413f, Side.BLACK))) {
            for (s in 0 until 64) assertEquals(s, g.squareAt(g.center(s)))
        }
    }

    @Test fun hitTestEdgesAndOutside() {
        assertEquals(sq("a8"), white.squareAt(Offset(0f, 0f)))
        assertEquals(sq("h1"), white.squareAt(Offset(799.9f, 799.9f)))
        assertNull(white.squareAt(Offset(800f, 10f)))
        assertNull(white.squareAt(Offset(-0.1f, 10f)))
        assertNull(white.squareAt(Offset(10f, 900f)))
        // Exactly on a boundary belongs to the square to the right/below.
        assertEquals(sq("b8"), white.squareAt(Offset(100f, 0f)))
        // The centred inset padding is outside the grid.
        val g = BoardGeometry(806f)
        assertNull(g.squareAt(Offset(1f, 400f)))
        assertEquals(sq("a4"), g.squareAt(Offset(3f, 403f)))
    }

    @Test fun boardPointRoundTripsAndMatchesSquareCentres() {
        for (g in listOf(white, black)) {
            for (s in listOf(sq("a1"), sq("e4"), sq("h8"), sq("c7"))) {
                val bp = g.boardPointOf(g.center(s))
                assertEquals(g.boardPointOf(s).x, bp.x, 1e-4f)
                assertEquals(g.boardPointOf(s).y, bp.y, 1e-4f)
            }
            val p = Offset(3.3f, 5.7f)
            val back = g.boardPointOf(g.centerOf(p))
            assertEquals(p.x, back.x, 1e-4f)
            assertEquals(p.y, back.y, 1e-4f)
        }
    }

    @Test fun coordinateLabelSquaresFollowOrientation() {
        assertEquals(listOf("a1", "b1", "c1", "d1", "e1", "f1", "g1", "h1"), white.fileLabelSquares().map(::name))
        assertEquals(listOf("a8", "a7", "a6", "a5", "a4", "a3", "a2", "a1"), white.rankLabelSquares().map(::name))
        assertEquals(listOf("h8", "g8", "f8", "e8", "d8", "c8", "b8", "a8"), black.fileLabelSquares().map(::name))
        assertEquals(listOf("h1", "h2", "h3", "h4", "h5", "h6", "h7", "h8"), black.rankLabelSquares().map(::name))
    }

    @Test fun squareColours() {
        assertFalse(white.isLightSquare(sq("a1")))
        assertTrue(white.isLightSquare(sq("h1")))
        assertTrue(white.isLightSquare(sq("a8")))
        assertFalse(white.isLightSquare(sq("h8")))
    }

    /**
     * RTL must not mirror the board: geometry has no layout-direction input at all, so the only thing
     * that moves a square on screen is orientation. (ChessBoard also forces its subtree to LTR.)
     */
    @Test fun geometryHasNoLayoutDirectionInput() {
        val ctorParams = BoardGeometry::class.java.declaredConstructors.flatMap { it.parameterTypes.toList() }
        assertTrue(ctorParams.none { it.name.contains("LayoutDirection") })
        assertEquals(Offset(0f, 700f), BoardGeometry(800f).topLeft(sq("a1")))
    }

    private fun name(s: Int) = io.miro.shah.core.chess.Squares.name(s)
}
