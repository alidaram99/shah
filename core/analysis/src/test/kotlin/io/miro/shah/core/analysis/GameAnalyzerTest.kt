package io.miro.shah.core.analysis

import io.miro.shah.core.chess.Game
import io.miro.shah.core.chess.Pgn
import io.miro.shah.core.chess.PieceKind
import io.miro.shah.core.chess.Side
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The engine records here are hand-written stand-ins for Stockfish output, shaped like `:core:engine` will return. */
class GameAnalyzerTest {
    private fun eval(game: Game, ply: Int, vararg lines: Pair<Score, List<String>>): EngineEval =
        EngineEval(game.positions()[ply].fen, lines.mapIndexed { i, (s, pv) -> PvLine(i + 1, s, pv, 18) })

    private val queenBlunder = Game.fromSan(listOf("e4", "e5", "Nf3", "Qh4", "Nxh4"))
    private fun queenBlunderEvals(g: Game) = listOf(
        eval(g, 0, Score.Cp(30) to listOf("e2e4")),
        eval(g, 1, Score.Cp(30) to listOf("e7e5")),
        eval(g, 2, Score.Cp(30) to listOf("g1f3")),
        eval(g, 3, Score.Cp(30) to listOf("b8c6", "f1b5"), Score.Cp(45) to listOf("d7d6"), Score.Cp(950) to listOf("d8h4", "f3h4")),
        eval(g, 4, Score.Cp(950) to listOf("f3h4")),
        eval(g, 5, Score.Cp(950) to listOf("b8c6")),
    )

    @Test fun blunderIsClassifiedAndExplainedWithVerifiedFacts() {
        val a = GameAnalyzer.analyze(queenBlunder, queenBlunderEvals(queenBlunder))
        assertTrue(a.complete)
        val qh4 = a.moves[3]
        assertEquals("Qh4", qh4.san)
        assertEquals(MoveClass.BLUNDER, qh4.moveClass)
        assertTrue(qh4.loss!! > 40)
        val hanging = qh4.facts.filterIsInstance<HangingPieceFact>().single()
        assertEquals(PieceKind.QUEEN, hanging.piece.kind)
        assertEquals(listOf("Nxh4"), hanging.capture.san)
        assertTrue(hanging.engineEndorsed)
        assertTrue(Theme.HANGING_PIECE in qh4.themes)
        assertEquals("Nc6", qh4.engine!!.best!!.san.first())
        assertEquals(listOf("Nxh4"), qh4.engine!!.reply!!.san)
        assertEquals(MoveClass.BEST, a.moves[4].moveClass)
        assertEquals(1, a.counts.getValue(Side.BLACK).getValue(MoveClass.BLUNDER))
        assertTrue(a.accuracy.getValue(Side.WHITE)!! > a.accuracy.getValue(Side.BLACK)!!)
        val moment = a.keyMoments.first { it.side == Side.BLACK }
        assertEquals(4, moment.ply)
        assertEquals(MomentKind.BLUNDER, moment.kind)
        assertTrue(moment.explained)
        assertTrue(moment.facts.first() is HangingPieceFact)
    }

    @Test fun analysisRoundTripsThroughJson() {
        val a = GameAnalyzer.analyze(queenBlunder, queenBlunderEvals(queenBlunder))
        val json = kotlinx.serialization.json.Json { allowStructuredMapKeys = true }
        val text = json.encodeToString(GameAnalysis.serializer(), a)
        assertEquals(a, json.decodeFromString(GameAnalysis.serializer(), text))
        assertTrue(text.contains("HangingPieceFact"))
    }

    @Test fun notTakingAFreeQueenIsAMiss() {
        val g = Game.fromSan(listOf("e4", "e5", "Nf3", "Qh4", "Nc3", "Qf6"))
        val evals = queenBlunderEvals(queenBlunder).take(4) + listOf(
            eval(g, 4, Score.Cp(950) to listOf("f3h4"), Score.Cp(20) to listOf("b1c3", "h4f6")),
            eval(g, 5, Score.Cp(20) to listOf("h4f6")),
            eval(g, 6, Score.Cp(20) to listOf("d2d4")),
        )
        val a = GameAnalyzer.analyze(g, evals)
        val nc3 = a.moves[4]
        assertEquals(MoveClass.MISS, nc3.moveClass)
        val missed = nc3.facts.filterIsInstance<HangingPieceFact>().single { it.role == Role.MISSED }
        assertEquals("Nxh4", missed.capture.san.first())
        assertTrue(Theme.MISSED_FREE_PIECE in nc3.themes)
        assertTrue(a.keyMoments.any { it.ply == 5 && it.kind == MomentKind.MISSED_WIN })
    }

    @Test fun allowingMateInOne() {
        val g = Game.fromSan(listOf("f3", "e5", "g4", "Qh4#"))
        val evals = listOf(
            eval(g, 0, Score.Cp(30) to listOf("e2e4")),
            eval(g, 1, Score.Cp(-40) to listOf("e7e5")),
            eval(g, 2, Score.Cp(-50) to listOf("b1c3"), Score.Mate(-1) to listOf("g2g4", "d8h4")),
            eval(g, 3, Score.Mate(-1) to listOf("d8h4")),
            null, // terminal: the board decides
        )
        val a = GameAnalyzer.analyze(g, evals)
        assertTrue(a.complete)
        val g4 = a.moves[2]
        assertEquals(MoveClass.BLUNDER, g4.moveClass)
        val mate = g4.facts.filterIsInstance<TacticFact>().single { it.role == Role.ALLOWED }
        assertEquals(1, mate.mateIn)
        assertEquals(listOf("Qh4#"), mate.line.san)
        assertTrue(Theme.ALLOWED_MATE in g4.themes)
        assertEquals(MoveClass.BEST, a.moves[3].moveClass)
        assertEquals(0.0, a.winGraph.last()!!, 0.0)
    }

    @Test fun missingEngineRecordsLeaveMovesUnclassified() {
        val a = GameAnalyzer.analyze(queenBlunder, listOf(null, null))
        assertFalse(a.complete)
        assertTrue(a.moves.all { it.moveClass == null && it.facts.isEmpty() })
        assertNull(a.accuracy.getValue(Side.WHITE))
    }

    @Test fun illegalEngineLinesNeverReachTheReport() {
        val evals = queenBlunderEvals(queenBlunder).toMutableList()
        evals[3] = eval(queenBlunder, 3, Score.Cp(30) to listOf("b8c6", "e1e8"), Score.Cp(950) to listOf("d8h4", "f3h4"))
        val a = GameAnalyzer.analyze(queenBlunder, evals)
        assertEquals(listOf("Nc6"), a.moves[3].engine!!.best!!.san)
    }

    @Test fun clocksGiveTimeSpent() {
        val g = Pgn.readGame("""
            [Event "Live Chess"]
            [Result "1-0"]
            [TimeControl "600+5"]

            1. e4 {[%clk 0:10:03]} 1... e5 {[%clk 0:10:04]} 2. Nf3 {[%clk 0:09:50]} 2... Qh4 {[%clk 0:09:00]} 3. Nxh4 {[%clk 0:09:51]} 1-0
        """.trimIndent())
        val a = GameAnalyzer.analyze(g, queenBlunderEvals(g))
        assertEquals(listOf(2_000L, 1_000L, 18_000L, 69_000L, 4_000L), a.moves.map { it.spentMs })
        assertEquals(540_000L, a.moves[3].clockMs)
    }

    @Test fun phases() {
        val start = Phases.of(listOf(io.miro.shah.core.chess.Position.START))
        assertEquals(listOf(Phase.OPENING), start)
        val end = Phases.of(listOf(io.miro.shah.core.chess.Position.fromFen("6k1/5ppp/8/8/8/8/5PPP/3R2K1 w - - 0 1")))
        assertEquals(listOf(Phase.ENDGAME), end)
        // Once entered, a phase is never left.
        val seq = Phases.of(listOf(
            io.miro.shah.core.chess.Position.fromFen("6k1/5ppp/8/8/8/8/5PPP/3R2K1 w - - 0 1"),
            io.miro.shah.core.chess.Position.START,
        ))
        assertEquals(listOf(Phase.ENDGAME, Phase.ENDGAME), seq)
    }

    private fun move(ply: Int, side: Side, cls: MoveClass, loss: Double, facts: List<Fact> = emptyList()) =
        MoveAnalysis(ply, side, "a2a3", "a3", "", Phase.MIDDLEGAME, cls, false, 50.0, 50.0 - loss, loss,
            WinChance.moveAccuracy(loss), null, facts, emptySet(), null, null)

    @Test fun keyMomentsPreferExplainedAndSpreadOut() {
        val p = io.miro.shah.core.chess.Position.START
        val fact = HangingPieceFact(Role.ALLOWED, PieceOn(Side.WHITE, PieceKind.KNIGHT, "f3"), emptyList(), emptyList(),
            VerifiedLine.of(p, listOf("e2e4"))!!, 3, true)
        val moves = listOf(
            move(10, Side.WHITE, MoveClass.BLUNDER, 40.0),                       // biggest, but unexplained
            move(12, Side.WHITE, MoveClass.MISTAKE, 12.0, listOf(fact)),         // explained, adjacent to 10
            move(20, Side.WHITE, MoveClass.BLUNDER, 25.0, listOf(fact)),
            move(30, Side.WHITE, MoveClass.INACCURACY, 6.0),
            move(31, Side.BLACK, MoveClass.BLUNDER, 30.0, listOf(fact)),
        )
        val graph = List(40) { 50.0 }
        val white = KeyMoments.select(moves, graph, Side.WHITE, limit = 2)
        assertEquals(listOf(12, 20), white.map { it.ply })
        assertTrue(white.all { it.explained })
        val all = KeyMoments.select(moves, graph, null, limit = 3)
        assertEquals(listOf(12, 20, 31), all.map { it.ply })
        // When nothing is explained, engine-only moments are still offered, biggest first.
        val bare = KeyMoments.select(moves.map { it.copy(facts = emptyList()) }, graph, Side.WHITE, limit = 1)
        assertEquals(listOf(10), bare.map { it.ply })
        assertFalse(bare.single().explained)
    }
}
