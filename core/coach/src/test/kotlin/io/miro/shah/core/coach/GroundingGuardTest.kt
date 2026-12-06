package io.miro.shah.core.coach

import io.miro.shah.core.analysis.Score
import io.miro.shah.core.analysis.VerifiedLine
import io.miro.shah.core.chess.Position
import io.miro.shah.core.coach.config.CoachLanguage
import io.miro.shah.core.coach.grounding.EvidenceLedger
import io.miro.shah.core.coach.grounding.GroundingGuard
import io.miro.shah.core.coach.grounding.GroundingIssue
import io.miro.shah.core.coach.grounding.StreamingGuard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GroundingGuardTest {
    private val en = GroundingGuard(CoachLanguage.EN)
    private val ar = GroundingGuard(CoachLanguage.AR)

    /** After 1. e4 e5 2. Nf3 (Black to move); the engine says +0.34 with 2... Nc6 3. Bb5. */
    private val afterNf3 = Position.START.playSan("e4").playSan("e5").playSan("Nf3")
    private fun ledger() = EvidenceLedger().apply {
        addLine(VerifiedLine.of(afterNf3, listOf("b8c6", "f1b5"))!!)
        addScore(Score.Cp(34))
        addScore(Score.Mate(3))
        addPercent(63.7)
        addMaterial(3)
    }

    @Test fun inventedEvaluationsAreStripped_knownOnesKept() {
        val r = en.check("White is +0.3 here, not +1.5. Black's chances are 64%, not 80%. It is not mate in 2 but mate in 3.", ledger())
        assertEquals("White is +0.3 here, not [?]. Black's chances are 64%, not [?]. It is not [?] but mate in 3.", r.text)
        assertEquals(listOf("+1.5", "80%", "mate in 2"), r.issues.map { it.text })
        assertTrue(r.issues.all { it is GroundingIssue.UnverifiedNumber })
    }

    @Test fun evalFormsAndNonEvals() {
        val l = ledger()
        // Minus sign variants and sign perspective (Black's view of +0.34) are the same engine number.
        assertTrue(en.check("Black is −0.3 from their side.", l).clean)
        assertEquals("[?]", en.check("-2.7", l).text)
        assertTrue("#3 and M3 match the engine mate", en.check("There is #3 (M3).", l).clean)
        assertFalse(en.check("Checkmate in 4 is coming.", l).clean)
        assertFalse(en.check("It is about 1.8 pawns better for White.", l).clean)
        assertTrue("signed integer matching a material count", en.check("That is +3 for you.", l).clean)
        // Not evaluations: results, scores, dates, move numbers, castling, ranges.
        assertTrue(en.check("The game ended 1-0 on 2026-11-02 after 3-4 hard moves.", l).clean)
        // Castling is a move like any other: not legal in any known position -> removed.
        assertFalse(en.check("Then O-O-O.", l).clean)
    }

    @Test fun illegalLinesAreRemoved_legalLinesKeptAndMarkedEngineBacked() {
        val l = ledger()
        val r = en.check("Best is 2... Nc6 3. Bb5. Also 2... Nf6 3. Nxe5 works. But 2... Ke7 3. Qxf7 is impossible.", l)
        assertEquals("Best is 2... Nc6 3. Bb5. Also 2... Nf6 3. Nxe5 works. But [illegal moves removed] is impossible.", r.text)
        assertEquals(2, r.lines.size)
        assertTrue("from the engine line", r.lines[0].engineBacked)
        assertEquals(listOf("b8c6", "f1b5"), r.lines[0].line.uci)
        assertFalse("legal but not from a tool", r.lines[1].engineBacked)
        assertEquals("2... Ke7 3. Qxf7", (r.issues.single() as GroundingIssue.IllegalLine).text)
    }

    @Test fun singleMoves_checkSigns_andBareSquares() {
        val l = ledger()
        assertTrue("a single piece move legal in a known position", en.check("Play Nc6 now.", l).clean)
        assertFalse("not legal anywhere known", en.check("Play Qh5 now.", l).clean)
        assertTrue("bare squares are square names", en.check("The pawn on e4 attacks d5 and f5.", l).clean)
        val start = Position.START
        // "Nf3+" is legal but gives no check: a false claim, removed.
        assertFalse(en.check("1. Nf3+ is strong.", EvidenceLedger(), listOf(start)).clean)
        assertTrue(en.check("1. Nf3 is fine.", EvidenceLedger(), listOf(start)).clean)
        // A false mate sign is removed too.
        val scholar = Position.fromFen("r1bqkb1r/pppp1ppp/2n2n2/4p2Q/2B1P3/8/PPPP1PPP/RNB1K1NR w KQkq - 4 4")
        assertTrue(en.check("Now 4. Qxf7# ends it.", EvidenceLedger(), listOf(scholar)).clean)
        assertFalse(en.check("Now 4. Qxe5+ Be7 5. Qxe7#", EvidenceLedger(), listOf(scholar)).clean)
    }

    @Test fun arabicText_digitsNormalised_andMarkers() {
        val l = ledger()
        val r = ar.check("الأبيض أفضل بقليل (+٠٫٣)؟ لا: التقييم +2.0 والفوز ٧٠٪. الأفضل ⁦2... Nc6 3. Bb5⁩ ثم ⁦2... Qh4 3. Qxh7⁩.", l)
        assertTrue(r.text, r.text.contains("التقييم [?]"))
        assertTrue(r.text.contains("[نقلات غير صحيحة حُذفت]"))
        assertTrue("Western digits", r.text.contains("والفوز [?]"))
        assertEquals(listOf("b8c6", "f1b5"), r.lines.single().line.uci)
        assertTrue(ar.check("النتيجة: كش مات في 3 نقلات، أو مات في 3.", l).clean)
        assertFalse(ar.check("مات في 2", l).clean)
    }

    @Test fun streamingGuard_holdsUntilSentenceEnd_thenChecks() {
        val g = StreamingGuard(en, ledger())
        assertEquals("", g.push("White is +1"))
        assertEquals("", g.push(".9 after 2... Nc6"))
        assertEquals("a sentence ending in a move is not cut (could be a move number)", "", g.push(" 3. Bb5. Then"))
        val out = g.push(" it is best. Next")
        assertEquals("White is [?] after 2... Nc6 3. Bb5. Then it is best.", out)
        assertEquals(" Next sentence.", g.push(" sentence.") + g.flush())
        assertEquals(1, g.issues.size)
        assertTrue(g.lines.single().engineBacked)
    }

    @Test fun ledgerSnapshotRoundTrip() {
        val l = ledger()
        val copy = EvidenceLedger(l.snapshot())
        assertTrue(copy.knowsPawns(0.3) && copy.knowsMate(3) && copy.knowsPercent(64.0) && copy.knowsMaterial(3))
        assertTrue(copy.backs(afterNf3, listOf("b8c6", "f1b5")))
        assertFalse(copy.backs(afterNf3, listOf("g8f6")))
    }
}
