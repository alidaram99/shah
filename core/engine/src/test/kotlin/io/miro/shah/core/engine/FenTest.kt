package io.miro.shah.core.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class FenTest {
    @Test fun `start position round-trips`() {
        assertEquals(Fen.START, Fen.normalise(Fen.START))
        assertEquals(Side.WHITE, Fen.sideToMove(Fen.START))
    }

    @Test fun `four-field FEN gets clocks`() {
        assertEquals(Fen.START, Fen.normalise("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq -"))
    }

    @Test fun `malformed FENs are rejected`() {
        listOf(
            "",
            "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP w KQkq - 0 1",          // 7 ranks
            "rnbqkbnr/pppppppp/9/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1",  // bad digit
            "rnbqkbnr/ppppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1", // 9 squares
            "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR x KQkq - 0 1",  // side
            "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQ1BNR w kq - 0 1",    // no white king
            "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBKKBNR w kq - 0 1",    // two white kings
            "rnbqkbnP/pppppppp/8/8/8/8/PPPPPPP1/RNBQKBNR w KQq - 0 1",   // pawn on 8th rank
            "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq z9 0 1", // e.p. square
            "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - -1 1", // clock
            "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KXkq - 0 1",  // castling
        ).forEach { fen ->
            assertThrows("should reject: $fen", InvalidPositionException::class.java) { Fen.parse(fen) }
        }
    }

    @Test fun `side not to move in check is illegal`() {
        assertThrows(InvalidPositionException::class.java) { Fen.parse("4k3/4Q3/8/8/8/8/8/4K3 w - - 0 1") }
        // Kings next to each other.
        assertThrows(InvalidPositionException::class.java) { Fen.parse("8/8/8/3kK3/8/8/8/8 w - - 0 1") }
        // Black pawn on d2 gives check to e1, so Black cannot be the side to move.
        assertThrows(InvalidPositionException::class.java) { Fen.parse("4k3/8/8/8/8/8/3p4/4K3 b - - 0 1") }
    }

    @Test fun `castling rights without king or rook are dropped`() {
        assertEquals("4k3/8/8/8/8/8/8/4K3 w - - 0 1", Fen.normalise("4k3/8/8/8/8/8/8/4K3 w KQkq - 0 1"))
        assertEquals("r3k3/8/8/8/8/8/8/4K2R w Kq - 0 1", Fen.normalise("r3k3/8/8/8/8/8/8/4K2R w KQkq - 0 1"))
    }

    @Test fun `en passant square is kept only when possible`() {
        val afterE4 = "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq e3 0 1"
        assertEquals(afterE4, Fen.normalise(afterE4))
        // Wrong rank for the side to move.
        assertEquals("rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR w KQkq - 0 1",
            Fen.normalise("rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR w KQkq e3 0 1"))
        // No pawn that could have just moved there.
        assertEquals("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR b KQkq - 0 1",
            Fen.normalise("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR b KQkq e3 0 1"))
    }

    @Test fun `null move flips side and clears en passant`() {
        assertEquals("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR b KQkq - 0 1", Fen.nullMove(Fen.START))
        assertEquals("rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR w KQkq - 0 2",
            Fen.nullMove("rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq e3 0 1"))
    }

    @Test fun `null move is impossible in check`() {
        assertNull(Fen.nullMove("4k3/8/8/8/8/8/4r3/4K3 w - - 0 1"))       // rook
        assertNull(Fen.nullMove("4k3/8/8/8/8/8/3p4/4K3 w - - 0 1"))       // pawn
        assertNull(Fen.nullMove("4k3/8/8/8/8/5n2/8/4K3 w - - 0 1"))       // knight
        assertNull(Fen.nullMove("4k3/8/8/b7/8/8/8/4K3 w - - 0 1"))        // bishop
        assertNull(Fen.nullMove("7k/8/8/8/8/8/8/4K2R b - - 0 1"))        // rook on the h-file, Black to move
    }

    @Test fun `blocked sliders do not give check`() {
        val p = Fen.parse("4k3/8/8/8/8/8/8/r3B1K1 w - - 0 1")
        assertFalse(p.inCheck(Side.WHITE))
        val q = Fen.parse("4k3/8/8/1b6/8/3P4/8/5K2 w - - 0 1")
        assertFalse(q.inCheck(Side.WHITE))
        assertTrue(Fen.parse("4k3/8/8/1b6/8/8/8/5K2 w - - 0 1").inCheck(Side.WHITE))
    }

    @Test fun `move list syntax`() {
        Fen.checkMoves(listOf("e2e4", "e7e5", "e1g1", "a7a8q"))
        assertThrows(InvalidPositionException::class.java) { Fen.checkMoves(listOf("e2e9")) }
        assertThrows(InvalidPositionException::class.java) { Fen.checkMoves(listOf("e2e4; quit")) }
    }
}
