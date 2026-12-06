package io.miro.shah.core.designsystem.board

import androidx.compose.ui.geometry.Offset
import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.Piece
import io.miro.shah.core.chess.PieceKind
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.chess.Squares.sq
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PositionTransitionTest {
    private fun board(fen: String) = BoardPosition.fromPosition(Position.fromFen(fen))

    @Test fun quietMoveSlidesOnePiece() {
        val a = Position.START
        val b = a.play("e2e4")
        val t = PositionTransition.between(BoardPosition.fromPosition(a), BoardPosition.fromPosition(b), Move.parse("e2e4"))
        assertEquals(1, t.motions.size)
        assertEquals(sq("e4"), t.motions[0].to)
        assertEquals(Offset(4f, 1f), t.motions[0].from)
        assertTrue(t.vanished.isEmpty() && t.appeared.isEmpty())
    }

    @Test fun captureFadesTheCapturedPiece() {
        val a = Position.fromFen("4k3/8/8/3p4/4P3/8/8/4K3 w - - 0 1")
        val b = a.play("e4d5")
        val t = PositionTransition.between(BoardPosition.fromPosition(a), BoardPosition.fromPosition(b), Move.parse("e4d5"))
        assertEquals(listOf(sq("d5") to Piece(Side.BLACK, PieceKind.PAWN)), t.vanished)
        assertEquals(sq("d5"), t.motions.single().to)
    }

    @Test fun castlingMovesKingAndRookTogether() {
        val a = Position.fromFen("r3k2r/8/8/8/8/8/8/R3K2R w KQkq - 0 1")
        val b = a.play("e1g1")
        val t = PositionTransition.between(BoardPosition.fromPosition(a), BoardPosition.fromPosition(b), Move.parse("e1g1"))
        assertEquals(setOf(sq("g1"), sq("f1")), t.motions.map { it.to }.toSet())
        assertTrue(t.vanished.isEmpty())
    }

    @Test fun enPassantRemovesThePassedPawn() {
        val a = Position.fromFen("4k3/8/8/3pP3/8/8/8/4K3 w - d6 0 1")
        val b = a.play("e5d6")
        val t = PositionTransition.between(BoardPosition.fromPosition(a), BoardPosition.fromPosition(b), Move.parse("e5d6"))
        assertEquals(sq("d5"), t.vanished.single().first)
    }

    @Test fun promotionCrossFadesToTheNewPiece() {
        val a = Position.fromFen("4k3/1P6/8/8/8/8/8/4K3 w - - 0 1")
        val b = a.play("b7b8q")
        val t = PositionTransition.between(BoardPosition.fromPosition(a), BoardPosition.fromPosition(b), Move.parse("b7b8q"))
        val m = t.motions.single()
        assertEquals(PieceKind.PAWN, m.piece.kind)
        assertEquals(Piece(Side.WHITE, PieceKind.QUEEN), m.promotedTo)
    }

    @Test fun multiPlyJumpPairsPiecesWithoutAMoveHint() {
        val a = Position.START
        val b = a.play("g1f3").play("g8f6").play("b1c3")
        val t = PositionTransition.between(BoardPosition.fromPosition(a), BoardPosition.fromPosition(b))
        assertEquals(setOf(sq("f3"), sq("f6"), sq("c3")), t.motions.map { it.to }.toSet())
        assertTrue(t.vanished.isEmpty() && t.appeared.isEmpty())
    }

    @Test fun dropPointIsTheStartOfADraggedMove() {
        val a = Position.START
        val drop = Offset(4.2f, 2.7f)
        val t = PositionTransition.between(BoardPosition.fromPosition(a), BoardPosition.fromPosition(a.play("e2e4")), Move.parse("e2e4"), drop)
        assertEquals(drop, t.motions.single().from)
    }

    @Test fun boardPositionParsesFenishInput() {
        val p = BoardPosition.fromFen("8/8/8/8/4P3/8/8/4K2k b")!!
        assertEquals(Piece(Side.WHITE, PieceKind.PAWN), p[sq("e4")])
        assertEquals(Side.BLACK, p.sideToMove)
        assertEquals("8/8/8/8/4P3/8/8/4K2k", p.placement())
        assertNull(BoardPosition.fromFen("8/8/8"))
        assertNull(BoardPosition.fromFen("9/8/8/8/8/8/8/8"))
        assertNull(BoardPosition.fromFen("x7/8/8/8/8/8/8/8"))
        assertEquals(BoardPosition.Start.placement(), BoardPosition.fromFen(Position.START_FEN)!!.placement())
    }

    @Test fun checkSquareComesFromThePosition() {
        val p = board("4k3/8/8/8/8/8/8/4K2R w - - 0 1")
        assertNull(p.checkSquare)
        val q = BoardPosition.fromPosition(Position.fromFen("4k3/8/8/8/8/8/8/4K2R w - - 0 1").play("h1h8"))
        assertEquals(sq("e8"), q.checkSquare)
    }
}
