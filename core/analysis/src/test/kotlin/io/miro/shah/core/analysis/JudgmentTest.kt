package io.miro.shah.core.analysis

import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JudgmentTest {
    private fun d(
        loss: Double, top: Boolean = false, best: Double = 50.0, played: Double = best - loss, before: Double? = 50.0,
        bestIsMate: Boolean = false, allowsMate: Boolean = false, named: Boolean = false, sacrifice: Boolean = false,
    ) = Classifier.classify(Decision(loss, top, best, played, before, bestIsMate, allowsMate, named, sacrifice))

    @Test fun winChanceCurve() {
        assertEquals(50.0, WinChance.white(Score.Cp(0)), 1e-9)
        assertEquals(75.11, WinChance.white(Score.Cp(300)), 0.01)
        assertEquals(24.89, WinChance.white(Score.Cp(-300)), 0.01)
        assertEquals(100.0, WinChance.white(Score.Mate(3)), 0.0)
        assertEquals(0.0, WinChance.white(Score.Mate(-2)), 0.0)
        assertEquals(WinChance.white(Score.Cp(4000)), WinChance.white(Score.Cp(9000)), 0.0) // clamped
        assertEquals(24.89, WinChance.forSide(Score.Cp(300), Side.BLACK), 0.01)
    }

    @Test fun moveAccuracyCurve() {
        assertEquals(100.0, WinChance.moveAccuracy(0.0), 0.001)
        assertEquals(43.58, WinChance.moveAccuracy(10.0), 0.05)
        assertEquals(0.0, WinChance.moveAccuracy(100.0), 0.0)
    }

    @Test fun classificationThresholdBoundaries() {
        assertEquals(MoveClass.BEST, d(0.0, top = true))
        assertEquals(MoveClass.BEST, d(0.5))
        assertEquals(MoveClass.EXCELLENT, d(0.51))
        assertEquals(MoveClass.EXCELLENT, d(1.99))
        assertEquals(MoveClass.GOOD, d(2.0))
        assertEquals(MoveClass.GOOD, d(4.99))
        assertEquals(MoveClass.INACCURACY, d(5.0))
        assertEquals(MoveClass.INACCURACY, d(9.99))
        assertEquals(MoveClass.MISTAKE, d(10.0))
        assertEquals(MoveClass.MISTAKE, d(19.99))
        assertEquals(MoveClass.BLUNDER, d(20.0))
        assertEquals(MoveClass.BLUNDER, d(45.0))
    }

    @Test fun missNeedsANamedNewChanceThatWasNotKept() {
        // Opponent's blunder lifted best play from 52.8 to 97; the move kept roughly the old balance.
        assertEquals(MoveClass.MISS, d(45.3, best = 97.1, played = 51.8, before = 52.8, named = true))
        // Without a named (verified) chance it is just a blunder.
        assertEquals(MoveClass.BLUNDER, d(45.3, best = 97.1, played = 51.8, before = 52.8, named = false))
        // Falling well below the old balance too is a blunder, not a miss.
        assertEquals(MoveClass.BLUNDER, d(57.1, best = 97.1, played = 40.0, before = 52.8, named = true))
        // A mistake-sized miss.
        assertEquals(MoveClass.MISS, d(18.0, best = 75.0, played = 57.0, before = 50.0, named = true))
        assertEquals(MoveClass.MISTAKE, d(18.0, best = 75.0, played = 57.0, before = 50.0, named = false))
        // The chance was not new (already winning before) and not a mate: mistake.
        assertEquals(MoveClass.MISTAKE, d(18.0, best = 75.0, played = 57.0, before = 74.0, named = true))
        // With no earlier balance (the player's first move), only a forced mate makes it a chance.
        assertEquals(MoveClass.MISS, d(48.0, best = 100.0, played = 52.0, before = null, bestIsMate = true, named = true))
        assertEquals(MoveClass.BLUNDER, d(48.0, best = 100.0, played = 52.0, before = null, bestIsMate = false, named = true))
        // Dropping from an already winning position to equal is a blunder, even with mate on the board.
        assertEquals(MoveClass.BLUNDER, d(50.0, best = 100.0, played = 50.0, before = 95.0, bestIsMate = true, named = true))
        // Allowing mate is never a mere miss.
        assertEquals(MoveClass.BLUNDER, d(45.0, best = 97.0, played = 52.0, before = 52.0, named = true, allowsMate = true))
    }

    @Test fun brilliantIsOnlyAVerifiedSoundSacrificeOutsideAWonPosition() {
        assertEquals(MoveClass.BRILLIANT, d(0.5, top = true, best = 60.0, sacrifice = true))
        assertEquals(MoveClass.BEST, d(0.5, top = true, best = 60.0, sacrifice = false))
        assertEquals(MoveClass.BEST, d(0.0, top = true, best = 95.0, sacrifice = true))     // already winning
        assertEquals(MoveClass.EXCELLENT, d(1.5, best = 60.0, sacrifice = true))             // not accurate enough
        assertEquals(MoveClass.BEST, d(0.0, top = true, best = 40.0, sacrifice = true))      // leaves a worse position
    }

    @Test fun gameAccuracy() {
        val graph = List(11) { 50.0 }
        assertEquals(100.0, Accuracy.game((1..10).map { it to 100.0 }, graph)!!, 1e-6)
        val mixed = Accuracy.game(listOf(1 to 100.0, 3 to 50.0, 5 to 100.0), graph)!!
        assertTrue(mixed in 60.0..90.0)
        assertNull(Accuracy.game(emptyList(), graph))
        assertNull(Accuracy.game(listOf(1 to 90.0), graph, minMoves = 3))
    }

    @Test fun uciScoreConversionAndOrdering() {
        assertEquals(Score.Cp(-50), Score.fromSideToMove(Side.BLACK, cp = 50))
        assertEquals(Score.Mate(-3), Score.fromSideToMove(Side.BLACK, mate = 3))
        assertEquals(Score.Mate(2), Score.fromSideToMove(Side.WHITE, mate = 2))
        assertEquals(Score.Mate(1), Score.fromSideToMove(Side.BLACK, mate = 0)) // black to move is mated
        assertTrue(Score.Mate(2).forSide(Side.WHITE) > Score.Mate(5).forSide(Side.WHITE))
        assertTrue(Score.Mate(5).forSide(Side.WHITE) > Score.Cp(3000).forSide(Side.WHITE))
        assertEquals(Side.BLACK, Score.Mate(-1).mating)
        assertNull(Score.Cp(10).mating)
    }

    @Test fun engineEvalSanitizingCutsIllegalMoves() {
        val p = Position.START
        val raw = EngineEval("ignored", listOf(
            PvLine(1, Score.Cp(30), listOf("e2e4", "e7e5", "e1e3", "a7a6"), 20),   // illegal third move
            PvLine(2, Score.Cp(20), listOf("e2e5"), 20),                           // illegal first move
            PvLine(3, Score.Cp(10), listOf("d2d4", "d7d5"), 20),
        ))
        val clean = raw.sanitized(p)
        assertEquals(p.fen, clean.fen)
        assertEquals(listOf(listOf("e2e4", "e7e5"), listOf("d2d4", "d7d5")), clean.lines.map { it.pv })
        assertEquals(listOf(1, 2), clean.lines.map { it.multiPv })
        assertEquals("d2d4", clean.lineFor("d2d4")!!.firstMove)
    }
}
