package io.miro.shah.core.analysis

import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UnderstandingTest {
    private fun line(vararg san: String): Position = san.fold(Position.START) { p, s -> p.playSan(s) }
    private fun codes(u: MoveUnderstanding) = u.findings.map { it.code }.toSet()

    @Test fun startFeatures() {
        val f = Understanding.features(Position.START)
        assertEquals(Phase.OPENING, f.phase)
        assertEquals(0, f.white.material)
        assertEquals(4, f.white.undevelopedMinors)
        assertFalse(f.white.castled)
        assertEquals(3, f.black.kingShield)
        assertTrue(f.white.hanging.isEmpty())
    }

    @Test fun aSideInCheckKeepsItsDefendersSoAKingStepSavesNothing() {
        // Loose-pieces lesson after Nf6+: d5 and e7 are defended, so Kh8 must not claim to rescue them.
        val p = Position.fromFen("3rr1k1/ppp1nq1p/3b1NpB/3b4/2B5/P7/1PQ2PPP/R3R1K1 b - - 0 18")
        val hanging = Understanding.features(p).black.hanging
        val u = Understanding.move(p, p.moveFromSan("Kh8"))
        assertFalse(FindingCode.SECURES_PIECE in codes(u))
        assertTrue(hanging.toString(), hanging.none { it == 35 || it == 52 })
    }

    @Test fun forkAndCheckAreVerified() {
        val p = Position.fromFen("r3k3/8/8/1N6/8/8/8/4K3 w - - 0 1")
        val u = Understanding.move(p, p.moveFromSan("Nc7+"))
        val fork = u.findings.first { it.code == FindingCode.FORK }
        assertEquals(FindingCertainty.VERIFIED, fork.certainty)
        assertEquals(listOf("c7", "a8", "e8"), fork.squares.take(1) + fork.squares.drop(1).sorted())
        assertTrue(FindingCode.CHECK in codes(u))
    }

    @Test fun leavingTheQueenEnPriseIsStatedWithTheCapture() {
        val p = line("e4", "e5", "Nf3")
        val u = Understanding.move(p, p.moveFromSan("Qh4"))
        val f = u.findings.first { it.code == FindingCode.LEAVES_UNDEFENDED }
        assertEquals(Side.WHITE, f.side)
        assertEquals("h4", f.squares.first())
        assertEquals(listOf("Nxh4"), f.line!!.san)
        assertTrue(FindingCode.DELAYS_DEVELOPMENT in codes(u))
    }

    @Test fun engineLinesBecomeBetterMoveAndReplyAndAreReplayed() {
        val p = line("e4", "e5", "Nf3")
        val child = p.playSan("Qh4")
        val before = EngineEval(p.fen, listOf(PvLine(1, Score.Cp(30), listOf("b8c6", "f1b5", "zzzz"), 20)))
        val after = EngineEval(child.fen, listOf(PvLine(1, Score.Cp(950), listOf("f3h4"), 20)))
        val u = Understanding.move(p, p.moveFromSan("Qh4"), before, after)
        val better = u.findings.first { it.code == FindingCode.BETTER_MOVE }
        assertEquals(FindingCertainty.ENGINE, better.certainty)
        assertEquals(listOf("Nc6", "Bb5"), better.line!!.san) // the illegal tail was cut
        val reply = u.findings.first { it.code == FindingCode.STRONGEST_REPLY }
        assertEquals("Nxh4", reply.detail["move"])
        assertTrue(reply.detail.getValue("does").contains("captures"))
    }

    @Test fun castlingDevelopmentAndPins() {
        val p = line("e4", "e5", "Nf3", "Nc6", "Bc4", "Bc5")
        assertTrue(FindingCode.CASTLES in codes(Understanding.move(p, p.moveFromSan("O-O"))))
        val q = line("e4", "e5", "Nf3")
        assertTrue(FindingCode.DEVELOPS in codes(Understanding.move(q, q.moveFromSan("Nc6"))))
        val pin = line("e4", "e5", "Nf3", "Nc6", "d4", "d6")
        val bb5 = Understanding.move(pin, pin.moveFromSan("Bb5"))
        val f = bb5.findings.first { it.code == FindingCode.PIN }
        assertEquals(listOf("b5", "c6", "e8"), f.squares)
        assertEquals("true", f.detail["absolute"])
    }

    @Test fun allowsMateInOneIsFlagged() {
        val p = line("f3", "e5")
        val u = Understanding.move(p, p.moveFromSan("g4"))
        val f = u.findings.first { it.code == FindingCode.ALLOWS_MATE_IN_ONE }
        assertNotNull(f.line)
        assertEquals(listOf("Qh4#"), f.line!!.san)
    }

    @Test fun mateEndsTheFindings() {
        val p = line("f3", "e5", "g4")
        val u = Understanding.move(p, p.moveFromSan("Qh4#"))
        assertEquals(FindingCode.CHECKMATE, u.findings.first().code)
        assertFalse(FindingCode.STRONGEST_REPLY in codes(u))
    }
}
