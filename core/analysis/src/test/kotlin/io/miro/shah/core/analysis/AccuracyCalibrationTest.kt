package io.miro.shah.core.analysis

import io.miro.shah.core.chess.Game
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies the R6 Chess.com CAPS2 calibrated accuracy model (`WinChance.moveAccuracy` + `Accuracy.game`)
 * against deterministic parity vectors emitted by `tools/calibration/calibrate_accuracy.py --emit-parity-vectors`
 * and checks all required mathematical and structural invariants.
 */
class AccuracyCalibrationTest {

    @Test fun modelVersionConstantsMatchPythonReference() {
        assertEquals("r6-caps2-v1", WinChance.ACCURACY_MODEL_VERSION)
        assertEquals(WinChance.ACCURACY_MODEL_VERSION, Accuracy.MODEL_VERSION)
        assertEquals(21.516921, WinChance.ACCURACY_LOSS_ZERO, 1e-12)
        assertEquals(0.746844, WinChance.ACCURACY_LOSS_EXPONENT, 1e-12)
    }

    @Test fun moveAccuracyMatchesPythonReferenceWithin1eMinus6() {
        // Exact vectors from `python tools/calibration/calibrate_accuracy.py --emit-parity-vectors`
        val expected = listOf(
            0.0 to 100.0,
            0.25 to 96.410976781674,
            0.5 to 93.977196224316,
            1.0 to 89.893025730463,
            2.0 to 83.039306494178,
            5.0 to 66.376515860353,
            10.0 to 43.5758325012,
            15.0 to 23.62031545809,
            20.0 to 5.313599723634,
            21.516921 to 0.0,
            25.0 to 0.0,
            50.0 to 0.0,
            100.0 to 0.0,
        )
        for ((loss, refAcc) in expected) {
            assertEquals("loss=$loss", refAcc, WinChance.moveAccuracy(loss), 1e-6)
        }
    }

    @Test fun syntheticGamesMatchPythonReferenceWithin1eMinus6() {
        // Exact vectors from `python tools/calibration/calibrate_accuracy.py --emit-parity-vectors`
        val syntheticGames = listOf(
            "perfect_game" to (listOf(0.0, 0.0, 0.0, 0.0, 0.0, 0.0) to 100.0),
            "clean_club_game" to (listOf(0.0, 0.4, 1.2, 0.0, 2.5, 0.8, 0.0, 3.1, 0.0, 1.5) to 91.556868750455),
            "single_blunder_game" to (listOf(0.0, 0.0, 0.5, 1.0, 0.0, 35.0, 0.0, 0.0, 0.2, 0.0) to 79.249701010374),
            "tactical_slugfest" to (listOf(0.0, 4.5, 12.0, 2.0, 24.0, 8.5, 0.0, 15.0, 3.0, 28.0) to 41.049433386465),
            "collapse_game" to (listOf(15.0, 22.0, 30.0, 18.0, 40.0, 25.0) to 1.956543519283),
        )
        val graph = List(25) { 50.0 }
        for ((name, pair) in syntheticGames) {
            val (losses, refGameAcc) = pair
            val scoredMoves = losses.mapIndexed { idx, loss -> (2 * idx + 1) to WinChance.moveAccuracy(loss) }
            val actual = Accuracy.game(scoredMoves, graph)
            assertNotNull(name, actual)
            assertEquals(name, refGameAcc, actual!!, 1e-6)
        }
    }

    @Test fun moveAccuracyIsMonotonicallyNonIncreasingAndBounded() {
        var prev = WinChance.moveAccuracy(0.0)
        assertEquals(100.0, prev, 0.0)
        for (step in 1..1000) {
            val loss = step * 0.1
            val curr = WinChance.moveAccuracy(loss)
            assertFalse("NaN at loss=$loss", curr.isNaN())
            assertTrue("Infinite at loss=$loss", curr.isFinite())
            assertTrue("Out of bounds at loss=$loss: $curr", curr in 0.0..100.0)
            assertTrue("Not monotonic at loss=$loss: $curr > $prev", curr <= prev)
            if (loss < WinChance.ACCURACY_LOSS_ZERO) {
                assertTrue("Expected strictly decreasing before cutoff at loss=$loss", curr < prev)
            } else {
                assertEquals("Expected heavy-blunder floor 0.0 at loss=$loss", 0.0, curr, 0.0)
            }
            prev = curr
        }
    }

    @Test fun moveAccuracyHandlesSpecialAndOutOfRangeInputs() {
        assertEquals(100.0, WinChance.moveAccuracy(0.0), 0.0)
        assertEquals(100.0, WinChance.moveAccuracy(-0.0), 0.0)
        assertEquals(100.0, WinChance.moveAccuracy(-5.0), 0.0)
        assertEquals(100.0, WinChance.moveAccuracy(Double.NEGATIVE_INFINITY), 0.0)
        assertEquals(0.0, WinChance.moveAccuracy(WinChance.ACCURACY_LOSS_ZERO), 0.0)
        assertEquals(0.0, WinChance.moveAccuracy(100.0), 0.0)
        assertEquals(0.0, WinChance.moveAccuracy(1_000.0), 0.0)
        assertEquals(0.0, WinChance.moveAccuracy(Double.POSITIVE_INFINITY), 0.0)
        assertEquals(0.0, WinChance.moveAccuracy(Double.NaN), 0.0)
    }

    @Test fun gameAccuracyBoundsMinMovesAndResilience() {
        val normalGraph = List(10) { 50.0 }
        // minMoves handling
        assertNull(Accuracy.game(emptyList(), normalGraph))
        assertNull(Accuracy.game(listOf(1 to 100.0, 3 to 90.0), normalGraph, minMoves = 3))
        assertNotNull(Accuracy.game(listOf(1 to 100.0, 3 to 90.0, 5 to 80.0), normalGraph, minMoves = 3))

        // Perfect 0-loss game -> exact 100.0
        val perfect = (1..20).map { it to WinChance.moveAccuracy(0.0) }
        assertEquals(100.0, Accuracy.game(perfect, normalGraph)!!, 0.0)

        // All heavy blunders -> exact 0.0
        val blunders = (1..10).map { it to WinChance.moveAccuracy(40.0) }
        assertEquals(0.0, Accuracy.game(blunders, normalGraph)!!, 0.0)

        // Resilient to null, NaN, Infinite, or empty win graphs
        val moves = listOf(1 to 90.0, 3 to 60.0, 5 to 0.0, 7 to 100.0)
        val expected = Accuracy.game(moves, normalGraph)!!
        val nanNullGraph: List<Double?> = listOf(null, Double.NaN, Double.POSITIVE_INFINITY, null, Double.NEGATIVE_INFINITY)
        assertEquals(expected, Accuracy.game(moves, nanNullGraph)!!, 1e-12)
        assertEquals(expected, Accuracy.game(moves, emptyList())!!, 1e-12)

        // Resilient to malformed per-move accuracy values (NaN / Inf / out-of-range)
        val dirty = Accuracy.game(
            listOf(1 to Double.NaN, 3 to Double.POSITIVE_INFINITY, 5 to -10.0, 7 to 150.0),
            nanNullGraph,
        )!!
        assertTrue(dirty.isFinite() && dirty in 0.0..100.0)
        // Only the last entry (clamped to 100.0) contributes sqrt(100)=10; mean=2.5, squared=6.25.
        assertEquals(6.25, dirty, 1e-9)
    }

    @Test fun forcedMovesRemainExcludedFromGameAccuracy() {
        // White Kh1 is in check from Rf1; g2/h2 pawns block escape and g1 is attacked, so Nxf1 (d2f1) is the sole legal move.
        val startFen = "4k3/8/8/8/8/8/3N2PP/5r1K w - - 0 1"
        val startPos = Position.fromFen(startFen)
        assertEquals("Expected exactly 1 legal move (Nxf1)", 1, startPos.legalMoves().size)
        val forcedMove = startPos.legalMoves().single()
        assertEquals("d2f1", forcedMove.uci)
        val afterForced = io.miro.shah.core.chess.Rules.play(startPos, forcedMove)
        val blackReply = afterForced.legalMoves().first()
        val afterBlack = io.miro.shah.core.chess.Rules.play(afterForced, blackReply)
        // White now has multiple legal choices (non-forced).
        assertTrue(afterBlack.legalMoves().size > 1)
        val whiteChoice = afterBlack.legalMoves().first()
        val whiteBest = afterBlack.legalMoves().last()

        val game = Game.fromUci(listOf(forcedMove.uci, blackReply.uci, whiteChoice.uci), startFen = startFen)
        val positions = game.positions()
        val evals = listOf(
            // Ply 1 (White forced): even with any eval, forced move must have null accuracy and be excluded.
            EngineEval(positions[0].fen, listOf(PvLine(1, Score.Cp(300), listOf(forcedMove.uci), 12))),
            // Ply 2 (Black): best move.
            EngineEval(positions[1].fen, listOf(PvLine(1, Score.Cp(300), listOf(blackReply.uci), 12))),
            // Ply 3 (White non-forced): plays a move losing win chance from Cp(300) to Cp(0).
            EngineEval(
                positions[2].fen,
                listOf(
                    PvLine(1, Score.Cp(300), listOf(whiteBest.uci), 12),
                    PvLine(2, Score.Cp(0), listOf(whiteChoice.uci), 12),
                ),
            ),
            EngineEval(positions[3].fen, listOf(PvLine(1, Score.Cp(0), listOf(positions[3].legalMoves().first().uci), 12))),
        )
        val analysis = GameAnalyzer.analyze(game, evals)
        assertTrue(analysis.moves[0].forced)
        assertNull(analysis.moves[0].accuracy)
        assertFalse(analysis.moves[2].forced)
        assertNotNull(analysis.moves[2].accuracy)
        assertTrue(analysis.moves[2].accuracy!! < 50.0)
        // White has only 1 non-forced move (ply 3), so White's game accuracy must equal ply 3's accuracy exactly.
        assertEquals(analysis.moves[2].accuracy!!, analysis.accuracy.getValue(Side.WHITE)!!, 1e-9)
    }
}
