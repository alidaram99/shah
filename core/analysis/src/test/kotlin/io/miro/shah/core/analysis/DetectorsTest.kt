package io.miro.shah.core.analysis

import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.PieceKind
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DetectorsTest {
    private fun pos(fen: String) = Position.fromFen(fen)
    private fun line(vararg san: String): Position = san.fold(Position.START) { p, s -> p.playSan(s) }
    private fun Position.m(san: String): Move = moveFromSan(san)

    // ------------------------------------------------------------------ hanging piece

    @Test fun hangingAllowed_queenIntoKnight() {
        val p = line("e4", "e5", "Nf3")
        val f = Detectors.hangingAllowed(p, p.m("Qh4"))
        assertNotNull(f); f!!
        assertEquals(PieceOn(Side.BLACK, PieceKind.QUEEN, "h4"), f.piece)
        assertEquals(listOf(PieceOn(Side.WHITE, PieceKind.KNIGHT, "f3")), f.attackers)
        assertTrue(f.defenders.isEmpty())
        assertEquals(listOf("Nxh4"), f.capture.san)
        assertEquals(9, f.materialLost)
        assertEquals("3. Nxh4", f.capture.text)
    }

    @Test fun hangingAllowed_negatives() {
        val p = line("e4", "e5", "Nf3")
        assertNull(Detectors.hangingAllowed(p, p.m("Nc6")))
        // An even trade (bishop for knight) is not a hanging piece.
        val ruy = line("e4", "e5", "Nf3", "Nc6", "Bb5", "a6")
        assertNull(Detectors.hangingAllowed(ruy, ruy.m("Bxc6")))
        // A defended piece attacked only by an equal piece is not hanging.
        val q = line("e4", "e5", "Nf3", "Nc6")
        assertNull(Detectors.hangingAllowed(q, q.m("Bc4")))
    }

    @Test fun hangingAllowed_vetoedByEngineThatPrefersAnotherReply() {
        val p = line("e4", "e5", "Nf3")
        val child = p.play(p.m("Qh4"))
        val disagree = EngineEval(child.fen, listOf(PvLine(1, Score.Cp(20), listOf("b1c3"), 18)))
        assertNull(Detectors.hangingAllowed(p, p.m("Qh4"), disagree))
        val agree = EngineEval(child.fen, listOf(PvLine(1, Score.Cp(900), listOf("f3h4"), 18)))
        assertTrue(Detectors.hangingAllowed(p, p.m("Qh4"), agree)!!.engineEndorsed)
    }

    @Test fun hangingMissed_freeQueenNotTaken() {
        val p = line("e4", "e5", "Nf3", "Qh4")
        val f = Detectors.hangingMissed(p, p.m("Nc3"))
        assertNotNull(f); f!!
        assertEquals(Role.MISSED, f.role)
        assertEquals(PieceOn(Side.BLACK, PieceKind.QUEEN, "h4"), f.piece)
        assertEquals("Nxh4", f.capture.san.first())
        assertNull(Detectors.hangingMissed(p, p.m("Nxh4")))
    }

    // ------------------------------------------------------------------ missed tactics

    @Test fun missedFork_knightForksKingAndRook() {
        val p = pos("r3k3/8/8/1N6/8/8/8/4K3 w - - 0 1")
        val t = Detectors.missedTactic(p, p.m("Ke2"))
        assertNotNull(t); t!!
        assertEquals(Motif.FORK, t.motif)
        assertEquals(Role.MISSED, t.role)
        assertEquals(PieceOn(Side.WHITE, PieceKind.KNIGHT, "c7"), t.attacker)
        assertTrue(t.targets.containsAll(listOf(PieceOn(Side.BLACK, PieceKind.KING, "e8"), PieceOn(Side.BLACK, PieceKind.ROOK, "a8"))))
        assertEquals("Nc7+", t.line.san.first())
        assertEquals("Nxa8", t.line.san[2])
        assertEquals(5, t.materialGain)
        // Playing the fork is not a miss, and without the fork square there is nothing to find.
        assertNull(Detectors.missedTactic(p, p.m("Nc7+")))
        val none = pos("r3k3/8/8/8/8/8/1N6/4K3 w - - 0 1")
        assertNull(Detectors.missedTactic(none, none.m("Ke2")))
    }

    @Test fun missedPin_rookPinsQueenToKing() {
        val p = pos("4k3/8/8/4q3/8/8/5PPP/R2R2K1 w - - 0 1")
        val t = Detectors.missedTactic(p, p.m("h3"))
        assertNotNull(t); t!!
        assertEquals(Motif.PIN, t.motif)
        assertTrue(t.line.san.first(), t.line.san.first().matches(Regex("R[ad]?e1")))
        assertTrue(t.targets.contains(PieceOn(Side.BLACK, PieceKind.QUEEN, "e5")))
        assertTrue(t.targets.contains(PieceOn(Side.BLACK, PieceKind.KING, "e8")))
        assertTrue(t.materialGain!! >= 4)
    }

    @Test fun missedSkewer_checkThenTakeTheQueen() {
        val p = pos("4q3/8/8/4k3/8/8/8/R5K1 w - - 0 1")
        val t = Detectors.missedTactic(p, p.m("Kg2"))
        assertNotNull(t); t!!
        assertEquals(Motif.SKEWER, t.motif)
        assertEquals("Re1+", t.line.san.first())
        assertEquals("Rxe8", t.line.san[2])
        assertEquals(9, t.materialGain)
    }

    @Test fun missedDiscoveredAttack_knightChecksAndBishopHitsQueen() {
        val p = pos("8/2k5/5q2/8/3N4/8/8/B3K3 w - - 0 1")
        val t = Detectors.missedTactic(p, p.m("Kd2"))
        assertNotNull(t); t!!
        assertEquals(Motif.DISCOVERED_ATTACK, t.motif)
        assertEquals(PieceOn(Side.WHITE, PieceKind.BISHOP, "a1"), t.attacker)
        assertEquals(listOf(PieceOn(Side.BLACK, PieceKind.QUEEN, "f6")), t.targets)
        assertTrue(t.materialGain!! >= 6)
    }

    @Test fun missedBackRankMate_andNegativeWithLuft() {
        val p = pos("6k1/5ppp/8/8/8/8/5PPP/3R2K1 w - - 0 1")
        val t = Detectors.missedTactic(p, p.m("h3"))
        assertNotNull(t); t!!
        assertEquals(Motif.BACK_RANK_MATE, t.motif)
        assertEquals(1, t.mateIn)
        assertEquals(listOf("Rd8#"), t.line.san)
        val luft = pos("6k1/5pp1/7p/8/8/8/5PPP/3R2K1 w - - 0 1")
        assertNull(Detectors.missedTactic(luft, luft.m("h3")))
    }

    @Test fun missedMateInOne_scholar() {
        val p = line("e4", "e5", "Bc4", "Nc6", "Qh5", "Nf6")
        val t = Detectors.missedTactic(p, p.m("d3"))
        assertNotNull(t); t!!
        assertEquals(Motif.MATE_IN_1, t.motif)
        assertEquals(listOf("Qxf7#"), t.line.san)
        assertNull(Detectors.missedTactic(p, p.m("Qxf7#")))
    }

    @Test fun missedMateInTwo_smotheredMate() {
        // (With the rook on a8 instead, Qxa8 would already be a back-rank mate in 1.)
        val p = pos("5r1k/6pp/7N/3Q4/8/8/8/6K1 w - - 0 1")
        val t = Detectors.missedTactic(p, p.m("Qd4"))
        assertNotNull(t); t!!
        assertEquals(Motif.MATE_IN_2, t.motif)
        assertEquals(2, t.mateIn)
        assertEquals(listOf("Qg8+", "Rxg8", "Nf7#"), t.line.san)
        assertNull(Detectors.missedTactic(p, p.m("Qg8+")))
    }

    @Test fun missedTrappedPiece_bishopOnA7() {
        val p = pos("3r2k1/B1p2ppp/1p6/8/8/7P/5PP1/6K1 b - - 0 1")
        val t = Detectors.missedTactic(p, p.m("Kf8"))
        assertNotNull(t); t!!
        assertEquals(Motif.TRAPPED_PIECE, t.motif)
        assertEquals("Ra8", t.line.san.first())
        assertEquals(listOf(PieceOn(Side.WHITE, PieceKind.BISHOP, "b6")).map { it.kind }, t.targets.map { it.kind })
        // Without the c7 pawn the bishop escapes by taking on b6: nothing to find.
        val free = pos("3r2k1/B4ppp/1p6/8/8/7P/5PP1/6K1 b - - 0 1")
        assertNull(Detectors.missedTactic(free, free.m("Kf8")))
    }

    @Test fun missedTacticVetoedWhenEngineDisagrees() {
        val p = pos("r3k3/8/8/1N6/8/8/8/4K3 w - - 0 1")
        val engine = EngineEval(p.fen, listOf(PvLine(1, Score.Cp(500), listOf("e1e2"), 20), PvLine(2, Score.Cp(-300), listOf("b5c7"), 20)))
        assertNull(Detectors.missedTactic(p, p.m("Kd1"), engine))
        val agree = EngineEval(p.fen, listOf(PvLine(1, Score.Cp(500), listOf("b5c7", "e8d7", "c7a8"), 20)))
        assertTrue(Detectors.missedTactic(p, p.m("Kd1"), agree)!!.engineEndorsed)
    }

    // ------------------------------------------------------------------ threats and allowed tactics

    @Test fun missedThreat_bishopAttackedByPawnIgnored() {
        val p = pos("6k1/5pp1/7p/6B1/8/8/P4PPP/6K1 w - - 0 1")
        val f = Detectors.missedThreat(p, p.m("a3"))
        assertNotNull(f); f!!
        assertEquals(listOf("hxg5"), f.before.san.take(1))
        assertEquals("hxg5", f.threat.line.san.first())
        assertEquals(Side.BLACK, f.threat.side)
        assertEquals(3, f.threat.materialGain)
        assertNull(Detectors.missedThreat(p, p.m("Bf4")))
        assertNull(Detectors.missedThreat(p, p.m("Be3")))
    }

    @Test fun missedThreat_mateThreatIgnored() {
        // Black threatens Qxg2# (queen g6 supported by... the knight on h4). White plays a2-a3.
        val p = pos("6k1/5ppp/6q1/8/7n/8/P4PPP/R5K1 w - - 0 1")
        val f = Detectors.missedThreat(p, p.m("a3"))
        assertNotNull(f); f!!
        assertEquals(1, f.threat.mateIn)
        assertEquals(listOf("Qxg2#"), f.threat.line.san)
        // g3 blocks... no: g2-g3 attacks the knight and leaves g2 empty: check the threat is gone.
        assertNull(Detectors.missedThreat(p, p.m("g3")))
    }

    @Test fun allowedFork_queenStepsOntoForkSquare() {
        val p = pos("6k1/5ppp/8/4n3/8/8/PP5P/3Q2K1 w - - 0 1")
        val t = Detectors.allowedTactic(p, p.m("Qd2"))
        assertNotNull(t); t!!
        assertEquals(Motif.FORK, t.motif)
        assertEquals(Role.ALLOWED, t.role)
        assertEquals(Side.BLACK, t.side)
        assertEquals("Nf3+", t.line.san.first())
        assertTrue(t.line.san[2].startsWith("Nxd2"))
        assertEquals(9, t.materialGain)
        assertNull(Detectors.allowedTactic(p, p.m("Qc2")))
    }

    @Test fun allowedTactic_recaptureIsNotATactic() {
        val p = line("e4", "e5", "Nf3", "Nc6", "Bb5", "a6")
        assertNull(Detectors.allowedTactic(p, p.m("Bxc6")))
    }

    @Test fun playedTacticAndSacrifice() {
        val p = pos("r3k3/8/8/1N6/8/8/8/4K3 w - - 0 1")
        val t = Detectors.playedTactic(p, p.m("Nc7+"))
        assertEquals(Motif.FORK, t!!.motif)
        assertEquals(Role.PLAYED, t.role)
        val greek = line("e4", "e6", "d4", "d5", "Nc3", "Nf6", "e5", "Nfd7", "Nf3", "Be7", "Bd3", "O-O")
        val pv = io.miro.shah.core.chess.Notation.uciLine(greek, listOf("Bxh7+", "Kxh7", "Ng5+", "Kg8", "Qh5"))!!
        val s = Sacrifice.detect(greek, greek.m("Bxh7+"), pv)
        assertNotNull(s); s!!
        assertEquals(PieceOn(Side.WHITE, PieceKind.BISHOP, "h7"), s.piece)
        assertEquals(2, s.invested)
        val ruy = line("e4", "e5", "Nf3", "Nc6", "Bb5", "a6")
        val trade = io.miro.shah.core.chess.Notation.uciLine(ruy, listOf("Bxc6", "dxc6", "O-O", "f6", "d4"))!!
        assertNull(Sacrifice.detect(ruy, ruy.m("Bxc6"), trade))
    }

    @Test fun everyFactLineIsLegalAndMatchesSan() {
        val p = pos("r3k3/8/8/1N6/8/8/8/4K3 w - - 0 1")
        val t = Detectors.missedTactic(p, p.m("Ke2"))!!
        assertEquals(t.line.san, io.miro.shah.core.chess.Notation.sanLine(Position.fromFen(t.line.startFen), t.line.uci))
        assertTrue(t.describe().contains("Nc7+"))
    }
}
