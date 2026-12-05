package io.miro.shah.core.chess

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PositionApiTest {
    @Test fun fenRoundTripAndImmutability() {
        val start = Position.START
        assertEquals(Position.START_FEN, start.fen)
        val child = start.play("e2e4")
        assertEquals(Position.START_FEN, start.fen) // parent unchanged
        assertEquals("rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq - 0 1", child.fen)
        assertEquals(child, Position.fromFen(child.fen))
        assertEquals(Piece(Side.WHITE, PieceKind.PAWN), child["e4"])
    }

    @Test fun sanAndUciConvertBothWays() {
        val p = Position.START.playSan("e4").playSan("e5").playSan("Nf3")
        assertEquals("Nc6", p.uciToSan("b8c6"))
        assertEquals("b8c6", p.sanToUci("Nc6"))
        assertEquals(listOf("e4", "e5", "Nf3", "Nc6", "Bb5"),
            Notation.sanLine(Position.START, listOf("e2e4", "e7e5", "g1f3", "b8c6", "f1b5")))
        assertEquals(listOf("e2e4", "e7e5", "g1f3"), Notation.uciLine(Position.START, listOf("e4", "e5", "Nf3")))
        assertEquals("1. e4 e5 2. Nf3", Notation.numbered(Position.START, listOf("e4", "e5", "Nf3")))
        assertEquals("1... e5 2. Nf3", Notation.numbered(Position.START.play("e2e4"), listOf("e5", "Nf3")))
    }

    @Test fun illegalLinesAreRefused() {
        assertNull(Notation.sanLine(Position.START, listOf("e2e4", "e2e4")))
        assertNull(Notation.uciLine(Position.START, listOf("e4", "Ke2")))
        assertFalse(Position.START.isLegal("e1e2"))
        assertTrue(runCatching { Position.START.play("e2e5") }.isFailure)
        assertTrue(runCatching { Position.START.playSan("Nf6") }.isFailure)
        assertTrue(runCatching { Position.fromFen("not a fen") }.isFailure)
    }

    @Test fun checkmateAndStalemateFlags() {
        val mate = Position.START.playSan("f3").playSan("e5").playSan("g4").playSan("Qh4#")
        assertTrue(mate.isCheckmate)
        assertTrue(mate.inCheck)
        assertEquals(Outcome.CHECKMATE, mate.status().outcome)
        assertTrue(Position.fromFen("7k/5Q2/6K1/8/8/8/8/8 b - - 0 1").isStalemate)
    }

    @Test fun nullMovePassesTheTurnUnlessInCheck() {
        val p = Position.START.play("e2e4")
        val passed = Rules.nullMove(p)!!
        assertEquals(Side.WHITE, passed.sideToMove)
        assertEquals("-", passed.fen.split(' ')[3])
        val check = Position.START.playSan("f3").playSan("e5").playSan("g4").playSan("Qh4#")
        assertNull(Rules.nullMove(check))
    }

    @Test fun gameFromMovesComputesResultFromBoard() {
        val g = Game.fromSan(listOf("f3", "e5", "g4", "Qh4#"), result = GameResult.BLACK_WINS)
        assertEquals(Outcome.CHECKMATE, g.boardOutcome())
        assertEquals(5, g.positions().size)
        assertEquals(Side.BLACK, g.sideAt(4))
        assertEquals(listOf("f2f3", "e7e5", "g2g4", "d8h4"), g.uciMoves)
    }

    @Test fun repetitionIsCountedAlongTheGame() {
        val shuffle = listOf("Nf3", "Nf6", "Ng1", "Ng8")
        val g = Game.fromSan(shuffle + shuffle + shuffle + shuffle)
        assertEquals(Outcome.FIVEFOLD_REPETITION, g.boardOutcome())
        assertEquals(Outcome.ONGOING, Game.fromSan(shuffle).boardOutcome())
    }

    @Test fun timeControlParsing() {
        assertEquals(TimeControl(600, 0), TimeControl.parse("600"))
        assertEquals(TimeControl(180, 2), TimeControl.parse("180+2"))
        assertNull(TimeControl.parse("1/86400"))
        assertNull(TimeControl.parse("-"))
    }
}
