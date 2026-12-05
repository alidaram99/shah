package io.miro.shah.core.engine.uci

import io.miro.shah.core.engine.Bound
import io.miro.shah.core.engine.Score
import io.miro.shah.core.engine.Side
import io.miro.shah.core.engine.Wdl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UciParserTest {
    private val full = "info depth 20 seldepth 28 multipv 1 score cp 35 wdl 120 820 60 nodes 123456 nps 987654 " +
        "hashfull 5 tbhits 0 time 400 pv e2e4 e7e5 g1f3"

    @Test fun `cp score white to move keeps sign and all fields`() {
        val pv = UciParser.parseInfo(full, Side.WHITE)!!
        assertEquals(Score.Cp(35), pv.score)
        assertEquals(20, pv.depth)
        assertEquals(28, pv.selDepth)
        assertEquals(1, pv.rank)
        assertEquals(123456L, pv.nodes)
        assertEquals(400L, pv.timeMs)
        assertEquals(Bound.EXACT, pv.bound)
        assertEquals(Wdl(120, 820, 60), pv.wdl)
        assertEquals(listOf("e2e4", "e7e5", "g1f3"), pv.moves)
        assertEquals("e2e4", pv.firstMove)
    }

    @Test fun `cp score and wdl are flipped to White when Black is to move`() {
        val pv = UciParser.parseInfo(full, Side.BLACK)!!
        assertEquals(Score.Cp(-35), pv.score)
        assertEquals(Wdl(60, 820, 120), pv.wdl)
    }

    @Test fun `mate for the side to move`() {
        val black = UciParser.parseInfo("info depth 12 score mate 3 nodes 10 pv d8h4 g2g3 h4g3", Side.BLACK)!!
        assertEquals(Score.Mate(3, Side.BLACK), black.score)
        assertEquals(-3, (black.score as Score.Mate).signedMoves)
        val white = UciParser.parseInfo("info depth 12 score mate 1 pv d1h5", Side.WHITE)!!
        assertEquals(Score.Mate(1, Side.WHITE), white.score)
        assertEquals(1, (white.score as Score.Mate).signedMoves)
    }

    @Test fun `negative mate means the side to move gets mated`() {
        val pv = UciParser.parseInfo("info depth 9 score mate -2 pv e1e2 d8e7", Side.WHITE)!!
        assertEquals(Score.Mate(2, Side.BLACK), pv.score)
        val pv2 = UciParser.parseInfo("info depth 9 score mate -4 pv a7a6", Side.BLACK)!!
        assertEquals(Score.Mate(4, Side.WHITE), pv2.score)
    }

    @Test fun `already checkmated position reports mate 0 with no moves`() {
        val pv = UciParser.parseInfo("info depth 0 score mate 0", Side.WHITE)!!
        assertEquals(Score.Mate(0, Side.BLACK), pv.score)
        assertTrue(pv.moves.isEmpty())
        val stalemate = UciParser.parseInfo("info depth 0 score cp 0", Side.BLACK)!!
        assertEquals(Score.Cp(0), stalemate.score)
    }

    @Test fun `bounds flip with the point of view`() {
        val w = UciParser.parseInfo("info depth 15 multipv 1 score cp 50 lowerbound nodes 9 pv e2e4", Side.WHITE)!!
        assertEquals(Bound.LOWER, w.bound)
        val b = UciParser.parseInfo("info depth 15 multipv 1 score cp 50 lowerbound nodes 9 pv e7e5", Side.BLACK)!!
        assertEquals(Bound.UPPER, b.bound)
        assertEquals(Score.Cp(-50), b.score)
        val u = UciParser.parseInfo("info depth 15 score cp -20 upperbound pv e7e5", Side.BLACK)!!
        assertEquals(Bound.LOWER, u.bound)
    }

    @Test fun `multipv rank is read`() {
        val pv = UciParser.parseInfo("info depth 18 seldepth 22 multipv 3 score cp -12 nodes 5 time 7 pv d2d4 d7d5", Side.WHITE)!!
        assertEquals(3, pv.rank)
        assertEquals(Score.Cp(-12), pv.score)
    }

    @Test fun `lines without score or pv are ignored`() {
        assertNull(UciParser.parseInfo("info string NNUE evaluation using nn-ad9b42354671.nnue enabled", Side.WHITE))
        assertNull(UciParser.parseInfo("info depth 21 currmove e2e4 currmovenumber 1", Side.WHITE))
        assertNull(UciParser.parseInfo("info depth 5 score cp 10", Side.WHITE)) // depth > 0 needs a pv
        assertNull(UciParser.parseInfo("readyok", Side.WHITE))
        assertNull(UciParser.parseInfo("info nodes 10 nps 100", Side.WHITE))
    }

    @Test fun `promotion moves are kept in pv`() {
        val pv = UciParser.parseInfo("info depth 3 score cp 900 pv a7a8q b8a8", Side.WHITE)!!
        assertEquals(listOf("a7a8q", "b8a8"), pv.moves)
    }

    @Test fun `bestmove with and without ponder`() {
        assertEquals(UciBestMove("e2e4", "e7e5"), UciParser.parseBestMove("bestmove e2e4 ponder e7e5"))
        assertEquals(UciBestMove("g1f3", null), UciParser.parseBestMove("bestmove g1f3"))
        assertEquals(UciBestMove(null, null), UciParser.parseBestMove("bestmove (none)"))
        assertNull(UciParser.parseBestMove("info depth 1 score cp 3 pv e2e4"))
    }

    @Test fun `id name`() {
        assertEquals("Stockfish 15.1", UciParser.parseIdName("id name Stockfish 15.1"))
        assertNull(UciParser.parseIdName("id author the Stockfish developers"))
    }

    @Test fun `score ordinal orders mates above centipawns and shorter mates first`() {
        val ordered = listOf(
            Score.Mate(1, Side.BLACK), Score.Mate(5, Side.BLACK), Score.Cp(-900), Score.Cp(0),
            Score.Cp(250), Score.Mate(7, Side.WHITE), Score.Mate(2, Side.WHITE),
        )
        assertEquals(ordered, ordered.shuffled(java.util.Random(4)).sortedBy { it.ordinal })
    }
}
