package io.miro.shah.core.analysis

import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.PieceKind
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PvWalkerTest {
    private fun walk(fen: String, uci: String) = requireNotNull(PvWalker.walk(Position.fromFen(fen), uci.split(' ')))

    @Test fun followsTheKingForTwoChecksBeforeTheSkeweredRookFalls() {
        // Golden P10.
        val result = walk("8/7r/3k4/4p3/2K5/8/R7/8 w - - 0 56", "a2a6 d6e7 a6a7 e7d6 a7h7")
        val skewer = result.hits.first { it.motif == PvMotif.SKEWER }
        assertEquals(3, skewer.ply)
        assertEquals(5, skewer.payoffPly)
        assertEquals(listOf("e7", "h7"), skewer.targets.map { it.square })
        assertEquals(listOf(0, 0, 0, 0, 5), result.materialTrace)
        assertEquals(5, result.settledNet)
        assertEquals(5, result.gainPly)
    }

    @Test fun underpromotionForkHasACapturedTarget() {
        // Golden P06, recorded Stockfish reply. The whole line needs the later promotion for its payoff.
        val fen = "8/8/8/8/8/5Q1p/4K1pk/8 b - - 5 65"
        val result = walk(fen, "g2g1n e2f2 g1f3 f2f3 h2g1 f3g3 h3h2 g3f3 h2h1q")
        val fork = result.hits.first { it.motif == PvMotif.FORK }
        assertEquals(1, fork.ply)
        assertEquals(3, fork.payoffPly)
        assertTrue(fork.targets.any { it.square == "f3" })
        assertFalse(walk(fen, "g2g1n e2f2").hits.any { it.motif == PvMotif.FORK })
    }

    @Test fun enPassantRecordsTheVictimsActualSquare() {
        // Golden P30, including the played move in the refutation.
        val parent = Position.fromFen("8/8/5k2/p5p1/1p2K1B1/1PP5/P7/8 w - - 0 50")
        val played = requireNotNull(Move.parse("a2a4"))
        val ep = requireNotNull(Move.parse("b4a3"))
        val result = requireNotNull(PvWalker.refutation(parent, played, listOf(ep.uci, "c3c4", "a3a2", "e4d5", "a2a1q")))
        assertEquals(Side.BLACK, result.beneficiary)
        assertEquals(played.uci, result.line.uci.first())
        assertEquals("a4", result.steps[1].captured?.square)
        assertEquals(listOf(0, 1, 1, 1, 1, 9), result.materialTrace)
        assertTrue(ep in Board.captures(parent.play(played)))
        assertTrue(result.hits.any { it.motif == PvMotif.EN_PASSANT && it.ply == 2 })
    }

    @Test fun quietMoveCreatesAVerifiableMateThreat() {
        // Golden P31. Bh4 blocks the new mate threat and loses material.
        val result = walk("rn1q1rk1/p1p1bp2/1p2p1pQ/4pb2/3P4/1PP5/P4P2/RNB1K1R1 w Q - 0 19",
            "g1h1 e7h4 h1h4 d8h4 h6h4")
        val hit = result.hits.first { it.motif == PvMotif.MATE_THREAT }
        assertEquals(1, hit.ply)
        assertEquals(listOf("h6h7"), hit.threat?.uci)
        assertEquals(3, hit.payoffPly)
    }

    @Test fun rookAttacksAndCapturesTheQueenAfterAnIntermediateCheck() {
        // Golden P32, recorded Stockfish reply.
        val parent = Position.fromFen("rnb1k2r/pppp1p1p/3b1p2/8/2BP1p2/5N2/PPP3qP/R1BQKR2 b Qkq - 1 11")
        val played = requireNotNull(Move.parse("e8g8"))
        val reply = "f1g1 f8e8 c4e2 g2g6 e1f2 g8f8 g1g6 h7g6 d1g1 f8g7 g1g4".split(' ')
        val result = requireNotNull(PvWalker.refutation(parent, played, reply))
        assertTrue(result.steps.any { it.captured?.let { victim -> victim.square == "g6" && victim.kind == PieceKind.QUEEN } == true })
        assertTrue("trace=${result.materialTrace}, settled=${result.settledNet}, hits=${result.hits}",
            result.hits.any { it.motif == PvMotif.ATTACK_AND_CAPTURE })
    }

    @Test fun captureSearchExcludesEnPassantThatExposesTheKing() {
        val pinned = Position.fromFen("7k/8/8/r4pPK/8/8/8/8 w - f6 0 1")
        assertFalse(Board.captures(pinned).any { it.uci == "g5f6" })
        assertNull(PvWalker.walk(pinned, listOf("g5f6")))
    }

    @Test fun deepMateMustActuallyFinishOnTheBoard() {
        // Golden P26.
        val fen = "r5k1/5ppp/1q6/2p5/1p6/r3NQP1/5P1P/R5K1 w - - 0 32"
        val pv = "f3a8 a3a8 a1a8 b6b8 a8b8"
        assertEquals(3, walk(fen, pv).mateInLine)
        val hits = walk(fen, pv).hits
        assertTrue(hits.any { it.motif == PvMotif.BACK_RANK_MATE })
        assertTrue(hits.any { it.motif == PvMotif.X_RAY && it.payoffPly == 3 })
        assertNull(walk(fen, pv.substringBeforeLast(' ')).mateInLine)
        assertNull(PvWalker.walk(Position.fromFen(fen), listOf("f3a8", "a8a9")))
    }

    @Test fun anUnfinishedExchangeIsNotSettledMaterial() {
        val result = walk("4k3/8/4p3/3n4/8/8/8/3RK3 w - - 0 1", "d1d5")
        assertEquals(3, result.observedNet)
        assertTrue(requireNotNull(result.settledNet) < 2)
        assertFalse(result.hits.any { it.motif == PvMotif.HANGING_PIECE })
    }

    @Test fun catchesHangingPieceButDoesNotCallEveryCaptureOne() {
        val result = walk("4k3/8/8/3n4/8/8/8/3RK3 w - - 0 1", "d1d5")
        assertEquals(3, result.observedNet)
        assertNotNull(result.hits.singleOrNull { it.motif == PvMotif.HANGING_PIECE })
        assertFalse(result.steps[0].forcedReply)
    }
}
