package io.miro.shah.core.analysis

import io.miro.shah.core.chess.Game
import io.miro.shah.core.chess.Notation
import io.miro.shah.core.chess.Position
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Runs every detector on every ply of Morphy's "Opera game" (Paris 1858, public domain). */
class WholeGameTest {
    private val opera = Game.fromSan(
        ("e4 e5 Nf3 d6 d4 Bg4 dxe5 Bxf3 Qxf3 dxe5 Bc4 Nf6 Qb3 Qe7 Nc3 c6 Bg5 b5 Nxb5 cxb5 Bxb5+ Nbd7 O-O-O Rd8 " +
            "Rxd7 Rxd7 Rd1 Qe6 Bxd7+ Nxd7 Qb8+ Nxb8 Rd8#").split(" "),
    )

    private fun lines(f: Fact): List<VerifiedLine> = when (f) {
        is TacticFact -> listOf(f.line)
        is HangingPieceFact -> listOf(f.capture)
        is MissedThreatFact -> listOf(f.before, f.threat.line)
        is SacrificeFact -> listOf(f.line)
        is EngineFact -> listOfNotNull(f.best, f.reply)
        is OnlyMoveFact -> listOfNotNull(f.second)
        is PvCauseFact -> listOf(f.line)
    }

    @Test fun everyDetectorOnEveryPlyProducesOnlyLegalLines() {
        val positions = opera.positions()
        val started = System.nanoTime()
        var facts = 0
        for (i in 1..opera.plyCount) {
            val parent = positions[i - 1]
            val move = opera.moves[i - 1].move
            val previous = opera.moves.getOrNull(i - 2)?.move
            val found = GameAnalyzer.explainError(parent, move, null, null) +
                listOfNotNull(Detectors.playedTactic(parent, move, previous, positions.getOrNull(i - 2)))
            found.forEach { println("ply $i ${opera.moves[i - 1].san}: ${it.describe()}") }
            for (f in found) for (l in lines(f)) {
                assertEquals(f.describe(), l.san, Notation.sanLine(Position.fromFen(l.startFen), l.uci))
                facts++
            }
            Understanding.move(parent, move)
        }
        val seconds = (System.nanoTime() - started) / 1e9
        println("Opera game: $facts facts on ${opera.plyCount} plies in %.2f s".format(seconds))
        assertTrue("facts found", facts > 0)
        assertTrue("took $seconds s", seconds < 60)
    }

    @Test fun theFinalCombinationIsRecognised() {
        val positions = opera.positions()
        // 16. Qb8+!! Nxb8 17. Rd8#: the queen sacrifice is a proven mate in 2.
        val qb8 = Detectors.playedTactic(positions[30], opera.moves[30].move)!!
        assertEquals(2, qb8.mateIn)
        assertEquals(listOf("Qb8+", "Nxb8", "Rd8#"), qb8.line.san)
        val rd8 = Detectors.playedTactic(positions[32], opera.moves[32].move)!!
        // King on e8, rook checks along the 8th rank, f7 pawn blocks: a back-rank mate.
        assertEquals(Motif.BACK_RANK_MATE, rd8.motif)
        assertEquals(1, rd8.mateIn)
        assertTrue(positions.last().isCheckmate)
    }
}
