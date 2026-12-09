package io.miro.shah.feature.play

import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.engine.Bound
import io.miro.shah.core.engine.EngineEval
import io.miro.shah.core.engine.PvLine
import io.miro.shah.core.engine.Score
import io.miro.shah.core.engine.Side as EngineSide
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NemesisSteeringTest {

    @Test
    fun chooseMoveIsDeterministicAcrossRepeatedCalls() {
        val pos = Position.fromFen("r1bqkbnr/pppp1ppp/2n5/4p3/2B1P3/5N2/PPPP1PPP/RNBQK2R b KQkq - 3 3")
        val first = NemesisSteering.chooseMove(pos, "FORK", engineBestUci = "g8f6")
        assertNotNull(first)
        repeat(10) {
            val again = NemesisSteering.chooseMove(pos, "FORK", engineBestUci = "g8f6")
            assertEquals(first, again)
        }
    }

    @Test
    fun steersSafelyTowardPinWhenAvailable() {
        // Black to move: Bg4 safely pins White's knight on f3 to the queen on d1 (baseline a7a6 has no pin).
        val pos = Position.fromFen("rnbqk1nr/ppp2ppp/3p4/4p3/4P3/5N2/PPPP1PPP/RNBQKB1R b KQkq - 0 4")
        val decision = NemesisSteering.chooseMove(pos, "PIN", engineBestUci = "a7a6")
        assertNotNull(decision)
        assertEquals("c8g4", decision!!.uci)
        assertTrue(decision.steered)
        assertTrue(decision.motifScore >= NemesisSteering.MIN_STEER_SCORE)
    }

    @Test
    fun steersSafelyTowardForkPressure() {
        // Black to move: Nd4 safely attacks both White's undefended pawn on c2 (forking K+R on c2) and e2,
        // or Nf3/Nb4-style fork squares. Here Black's knight on c6 can jump to d4 attacking c2 (K on e1, R on a1)
        // while White has no defender on d4 and engine baseline is quiet a7a6.
        val pos = Position.fromFen("r3k2r/ppp2ppp/2n5/4p3/4P3/8/PPP2PPP/R3K2R b KQkq - 0 1")
        // Actually give Black an immediate safe fork: knight on e5 -> c4? No, let's set up a clean safe fork:
        // Black knight on e5 -> d3+ forks White King on e1 and White Rook on b2 (d3 is undefended by White).
        val forkPos = Position.fromFen("4k3/8/8/4n3/8/8/1R6/4K3 b - - 0 1")
        val decision = NemesisSteering.chooseMove(forkPos, "FORK", engineBestUci = "e8d7")
        assertNotNull(decision)
        assertEquals("e5d3", decision!!.uci)
        assertTrue(decision.steered)
    }

    @Test
    fun steersSafelyTowardBackRankPressure() {
        // Black to move: Re8 targets White's trapped back-rank king (g1 behind f2/g2/h2), whereas a7a6 does not.
        val pos = Position.fromFen("5rk1/ppp3pp/8/8/8/8/PP3PPP/3R2K1 b - - 0 1")
        val decision = NemesisSteering.chooseMove(pos, "BACK_RANK", engineBestUci = "a7a6")
        assertNotNull(decision)
        assertTrue(decision!!.uci in setOf("f8e8", "f8f1", "f8c8"))
        assertTrue(decision.steered)
    }

    @Test
    fun safetyGateNeverThrowsAwayQueenJustToSteer() {
        // Black to move: White's knight on f3 is pinned only if Black puts the Queen on g4, where White's bishop on c1 or pawn on h3 takes it!
        // Here White has h3 pawn attacking g4 (and Queen on d1 defended), while Black's Queen is on d8.
        // Qg4 would blunder the Queen to h3xg4, so steering MUST refuse d8g4 and never hang the Queen.
        val pos = Position.fromFen("r3k2r/ppp2ppp/8/8/8/5N1P/PPP2PP1/R2QKB1R b KQkq - 0 1")
        val decision = NemesisSteering.chooseMove(pos, "PIN", engineBestUci = "e8g8")
        assertNotNull(decision)
        assertNotEquals("d8g4", decision!!.uci)
        val chosenMove = Move.parse(decision.uci)!!
        assertTrue(
            NemesisSteering.settledBotMaterial(pos, chosenMove) >=
                NemesisSteering.settledBotMaterial(pos, Move.parse("e8g8")!!) - NemesisSteering.MAX_MATERIAL_DROP_PAWNS,
        )
    }

    @Test
    fun safetyGateRespectsEngineCentipawnTolerance() {
        val pos = Position.fromFen("rnbqk1nr/ppp2ppp/3p4/4p3/4P3/5N2/PPPP1PPP/RNBQKB1R b KQkq - 0 4")
        val eval = EngineEval(
            fen = pos.fen,
            sideToMove = EngineSide.BLACK,
            lines = listOf(
                PvLine(1, Score.Cp(-10), Bound.EXACT, depth = 10, selDepth = 12, nodes = 1000, timeMs = 10, moves = listOf("g8f6")),
                PvLine(2, Score.Cp(250), Bound.EXACT, depth = 10, selDepth = 12, nodes = 1000, timeMs = 10, moves = listOf("c8g4")),
            ),
            bestMove = "g8f6",
            complete = true,
        )
        assertFalse(NemesisSteering.isWithinEngineTolerance("c8g4", eval, Side.BLACK))
        val decision = NemesisSteering.chooseMove(pos, "PIN", engineBestUci = "g8f6", engineEval = eval)
        assertNotNull(decision)
        assertNotEquals("c8g4", decision!!.uci)
    }

    @Test
    fun unknownPatternFallsBackCleanlyToEngineMove() {
        val pos = Position.START
        val decision = NemesisSteering.chooseMove(pos, "UNKNOWN_CUSTOM_PATTERN", engineBestUci = "e2e4")
        assertNotNull(decision)
        assertEquals("e2e4", decision!!.uci)
        assertFalse(decision.steered)
        assertEquals(0, decision.motifScore)
    }

    @Test
    fun detectsHumanHangingPieceRepetitionAndClearsSafeMove() {
        // White to move: playing Qc4 puts the queen on a square attacked by Black's pawn on d5? Let's use Nc3 -> Nd5?
        // Simple & unambiguous: White has Rook on a1, Black has Bishop on c6 controlling e4; White plays Re4 (undefended) vs safe Rd1.
        val pos = Position.fromFen("4k3/8/2b5/8/8/8/8/R3K3 w - - 0 1")
        // Moving Ra1->a4 is safe; moving Ra1->e1 is safe; moving Ra1->d1 is safe; moving Ra1->a6 is attacked by c6? No, c6 attacks a4/b5/d5/e4/f3/g2/h1.
        // So Ra1->a4 hangs the rook to Bc6xa4!
        assertTrue(NemesisSteering.didHumanRepeatPattern(pos, Move.parse("a1a4")!!, "HANGING_PIECE"))
        assertFalse(NemesisSteering.didHumanRepeatPattern(pos, Move.parse("a1d1")!!, "HANGING_PIECE"))
    }

    @Test
    fun detectsHumanAllowedBackRankMateAndClearsLuft() {
        // White to move: White King on g1 trapped behind f2/g2/h2; Black Rook on d8 threatens Rd1#.
        // Playing a2a3 allows Rd1# (BACK_RANK + ALLOWED_MATE), whereas h2h3 creates luft and avoids it.
        val pos = Position.fromFen("3r2k1/5ppp/8/8/8/8/P4PPP/6K1 w - - 0 1")
        assertTrue(NemesisSteering.didHumanRepeatPattern(pos, Move.parse("a2a3")!!, "BACK_RANK"))
        assertTrue(NemesisSteering.didHumanRepeatPattern(pos, Move.parse("a2a3")!!, "ALLOWED_MATE"))
        assertFalse(NemesisSteering.didHumanRepeatPattern(pos, Move.parse("h2h3")!!, "BACK_RANK"))
        assertFalse(NemesisSteering.didHumanRepeatPattern(pos, Move.parse("h2h3")!!, "ALLOWED_MATE"))
    }

    @Test
    fun detectsHumanAllowedForkRepetition() {
        // White to move: Black knight on f4 threatens Ne2+ forking White King on g1 and Queen on c1?
        // Wait: from e2, knight attacks g1 and c1!
        // If White plays a2a3, Black has Ne2+ winning the Queen on c1. If White plays Qe3 or Kf1, no fork!
        val pos = Position.fromFen("6k1/5ppp/8/8/5n2/8/P4PPP/2Q3K1 w - - 0 1")
        assertTrue(NemesisSteering.didHumanRepeatPattern(pos, Move.parse("a2a3")!!, "FORK"))
        assertFalse(NemesisSteering.didHumanRepeatPattern(pos, Move.parse("g1f1")!!, "FORK"))
    }
}
