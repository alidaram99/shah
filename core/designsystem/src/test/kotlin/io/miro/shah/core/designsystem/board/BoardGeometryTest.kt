package io.miro.shah.core.designsystem.board

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import io.miro.shah.core.designsystem.BoardOverlay
import io.miro.shah.core.designsystem.ShahBoardThemes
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

    @Test fun badgeCornerIsAlwaysTopRightWithEdgeNudge() {
        // P0-2: badgeCenter takes no RTL / layout-direction parameter and always anchors to top-right.
        val methods = Class.forName("io.miro.shah.core.designsystem.board.QualityBadgeKt")
            .declaredMethods
            .filter { it.name == "badgeCenter" }
        assertEquals(1, methods.size)
        assertTrue(methods.single().parameterTypes.none { it == Boolean::class.javaPrimitiveType || it.name.contains("LayoutDirection") })

        val diameter = 40f // overhang = 0.25 * 40 = 10f
        // Interior square e5 on 800px white board: topLeft = (400, 300), square = 100.
        // Top-right corner with 25% overhang: x = 400 + 100 + 10 - 20 = 490, y = 300 - 10 + 20 = 310.
        val e5White = badgeCenter(white, sq("e5"), diameter)
        assertEquals(490f, e5White.x, 1e-4f)
        assertEquals(310f, e5White.y, 1e-4f)

        // Flipped board: e5 topLeft = (300, 400). Badge is STILL at top-right: x = 390, y = 410.
        val e5Black = badgeCenter(black, sq("e5"), diameter)
        assertEquals(390f, e5Black.x, 1e-4f)
        assertEquals(410f, e5Black.y, 1e-4f)

        // Board-edge nudge on h8 (top-right corner of white board, topLeft = (700, 0)): clamped inside [20, 780].
        val h8Edge = badgeCenter(white, sq("h8"), diameter)
        assertEquals(780f, h8Edge.x, 1e-4f)
        assertEquals(20f, h8Edge.y, 1e-4f)

        // a8 (top-left of white board, topLeft = (0, 0)): top-right of a8 does NOT collide with top-left rank '8'; y nudged to 20.
        val a8Edge = badgeCenter(white, sq("a8"), diameter)
        assertEquals(90f, a8Edge.x, 1e-4f)
        assertEquals(20f, a8Edge.y, 1e-4f)
    }

    @Test fun coordinatesHiddenBelowMinSquareThreshold() {
        assertEquals(28.dp, BoardOverlay.coordMinSquare)
        // Small thumbnails (15dp, 23dp, 27.9dp squares) hide coordinates.
        assertFalse(shouldDrawCoordinates(CoordinatesMode.Inside, 15f, 28f))
        assertFalse(shouldDrawCoordinates(CoordinatesMode.Inside, 23f, 28f))
        assertFalse(shouldDrawCoordinates(CoordinatesMode.Inside, 27.9f, 28f))
        // >= 28dp (e.g. 28dp threshold, 35dp coach mini-board) draws coordinates.
        assertTrue(shouldDrawCoordinates(CoordinatesMode.Inside, 28f, 28f))
        assertTrue(shouldDrawCoordinates(CoordinatesMode.Inside, 35f, 28f))
        // CoordinatesMode.Off never draws coordinates even on large boards.
        assertFalse(shouldDrawCoordinates(CoordinatesMode.Off, 50f, 28f))
    }

    @Test fun lastMoveAndSelectedUsePerSquareColourTokens() {
        // P1-1: Light squares keep translucent saffron; dark squares use opaque warm gold (walnut tuned).
        for (theme in ShahBoardThemes.all) {
            assertEquals(BoardOverlay.lastMoveOnLight, BoardOverlay.lastMoveColor(theme, isLightSquare = true))
            assertEquals(BoardOverlay.selectedOnLight, BoardOverlay.selectedColor(theme, isLightSquare = true))
            assertEquals(Color(0xFFE8C45A), BoardOverlay.selectedColor(theme, isLightSquare = false))
            assertEquals(1f, BoardOverlay.lastMoveColor(theme, isLightSquare = false).alpha, 1e-4f)
            assertEquals(1f, BoardOverlay.selectedColor(theme, isLightSquare = false).alpha, 1e-4f)
        }
        assertEquals(Color(0xFFCCAD66), BoardOverlay.lastMoveColor(ShahBoardThemes.Lapis, isLightSquare = false))
        assertEquals(Color(0xFFCCAD66), BoardOverlay.lastMoveColor(ShahBoardThemes.Slate, isLightSquare = false))
        assertEquals(Color(0xFFCCAD66), BoardOverlay.lastMoveColor(ShahBoardThemes.HighContrast, isLightSquare = false))
        assertEquals(Color(0xFFC39750), BoardOverlay.lastMoveColor(ShahBoardThemes.Walnut, isLightSquare = false))
    }

    @Test fun coordinatesDrawAbovePiecesAndBelowArrowsWithCornerPad() {
        // P1-2: Coordinates layer sits after Pieces and before Arrows.
        val piecesIdx = BoardDrawOrder.indexOf(BoardDrawLayer.Pieces)
        val coordsIdx = BoardDrawOrder.indexOf(BoardDrawLayer.Coordinates)
        val arrowsIdx = BoardDrawOrder.indexOf(BoardDrawLayer.Arrows)
        assertTrue(piecesIdx in 0 until coordsIdx)
        assertTrue(coordsIdx < arrowsIdx)

        assertEquals(0.04f, BoardOverlay.coordPadOfSquare, 1e-5f)
        assertEquals(Offset(4f, 2f), coordinateRankOffset(Offset(0f, 0f), 100f))
        assertEquals(Offset(86f, 84f), coordinateFileOffset(Offset(0f, 0f), 100f, textWidthPx = 10, textHeightPx = 14))
    }

    private fun name(s: Int) = io.miro.shah.core.chess.Squares.name(s)
}
