package io.miro.shah.core.coach

import io.miro.shah.core.analysis.EngineFact
import io.miro.shah.core.analysis.PvCauseFact
import io.miro.shah.core.analysis.Role
import io.miro.shah.core.analysis.VerifiedLine
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.coach.coachmode.ClaimVerifier
import io.miro.shah.core.coach.coachmode.MoveContext
import io.miro.shah.core.coach.coachmode.MoveExplainer
import io.miro.shah.core.coach.coachmode.RowKind
import io.miro.shah.core.coach.coachmode.Verdict
import io.miro.shah.core.coach.config.CoachLanguage
import io.miro.shah.core.coach.config.Dialect
import io.miro.shah.core.coach.template.TemplateCoach
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The engine-based "why" says the loss or gain in words first and quotes only the start of the line; a better move
 * after the OPPONENT's error says that it was the opponent's (R16).
 */
class WhyWordingTest {
    private val en = TemplateCoach(CoachLanguage.EN)
    private val ar = TemplateCoach(CoachLanguage.AR, Dialect.STANDARD)
    private val iq = TemplateCoach(CoachLanguage.AR, Dialect.IRAQI)

    private fun line(start: Position, vararg san: String): VerifiedLine {
        var p = start
        val uci = san.map { s ->
            val after = p.playSan(s)
            p.legalMoves().first { p.play(it).fen == after.fen }.uci.also { p = after }
        }
        return VerifiedLine.of(start, uci)!!
    }

    private val long = line(Position.START, "e4", "e5", "Nf3", "Nc6", "Bb5", "a6", "Ba4", "Nf6", "O-O", "Be7")

    private fun cause(role: Role, side: Side, gain: Int? = 3, mate: Int? = null) = PvCauseFact(role, side, long, null, mate, gain)

    @Test fun aLongEngineLineIsSaidInWordsFirstAndOnlyItsStartIsQuoted() {
        val text = en.fact(cause(Role.ALLOWED, Side.BLACK), you = Side.WHITE)
        assertTrue(text, text.startsWith("You lose 3 points of material here."))
        // No-break spaces keep a move number and the "…" on the line of their move.
        // R18: at most QUOTED_PLIES (3) plies are quoted; the rest is stepped on the board.
        assertTrue(text, text.contains("The engine's line begins 1. e4 e5 2. Nf3 …"))
        assertFalse("only the first three plies: $text", text.contains("Nc6") || text.contains("Bb5") || text.contains("O-O"))
        val arabic = ar.fact(cause(Role.ALLOWED, Side.BLACK), you = Side.WHITE)
        assertTrue(arabic, arabic.startsWith("تخسر هنا 3 نقاط من القطع."))
        assertFalse(arabic, arabic.contains("Bb5"))
    }

    @Test fun theResultSaysWhoItIsFor() {
        assertTrue(en.fact(cause(Role.ALLOWED, Side.BLACK), you = Side.BLACK).startsWith("You win 3 points"))
        assertTrue(en.fact(cause(Role.MISSED, Side.WHITE), you = Side.WHITE).startsWith("You could have won 3 points"))
        assertTrue(en.fact(cause(Role.MISSED, Side.WHITE), you = Side.BLACK).startsWith("Your opponent could have won 3 points"))
        assertTrue(ar.fact(cause(Role.MISSED, Side.WHITE), you = Side.BLACK).startsWith("كان بإمكان خصمك"))
        assertTrue(en.fact(cause(Role.ALLOWED, Side.BLACK, gain = null, mate = 3), you = Side.WHITE).startsWith("This line ends with you being checkmated."))
    }

    @Test fun withoutAProvenCauseTheMaterialComesFirstAndTheLineIsShort() {
        // 1. e4 e5 2. d4 and Black wins a pawn: the reply line is long, no tactic is named.
        val parent = Position.START.playSan("e4").playSan("e5")
        val child = parent.playSan("d4")
        val reply = line(child, "exd4", "Nf3", "Nc6", "Bc4", "Bc5", "O-O", "d6", "h3")
        val facts = listOf(EngineFact(60.0, 40.0, 20.0, null, reply, null, null))
        for ((coach, first) in listOf(en to "You lose 1 point of material here.", ar to "تخسر هنا نقطة واحدة من القطع.")) {
            val e = MoveExplainer(coach).explain(MoveContext(parent.fen, "d2d4", Verdict.MISTAKE, facts, you = Side.WHITE))
            val why = e.rows.first { it.kind == RowKind.WHY }.sentences.map { it.text }
            val at = why.indexOf(first)
            assertTrue(why.toString(), at >= 0)
            assertTrue(why.toString(), why[at + 1].contains("…"))
            assertFalse("only the first three plies: $why", why.joinToString().contains("Bc4"))
            // R18: the verdict line leads with the loss in words.
            assertTrue(e.short.text, e.short.text.contains(if (coach === en) "you lose 1 point" else "تخسر نقطة واحدة"))
            assertTrue(ClaimVerifier.check(e, Side.WHITE).toString(), ClaimVerifier.check(e, Side.WHITE).isEmpty())
        }
    }

    @Test fun whatTheMoveItselfTookIsPartOfTheLoss() {
        // 4. Bxf7+ takes a pawn; after Kxf7 5. Nxe5+ Ke8 it is a bishop for two pawns: one point down, not three or two.
        val parent = listOf("e4", "e5", "Nf3", "Nc6", "Bc4", "Nd4").fold(Position.START) { p, san -> p.playSan(san) }
        val reply = line(parent.playSan("Bxf7+"), "Kxf7", "Nxe5+", "Ke8")
        val facts = listOf(EngineFact(60.0, 40.0, 20.0, null, reply, null, null))
        val e = MoveExplainer(en).explain(MoveContext(parent.fen, "c4f7", Verdict.MISTAKE, facts, you = Side.WHITE))
        assertTrue(e.rows.first { it.kind == RowKind.WHY }.sentences.any { it.text == "You lose 1 point of material here." })
        assertTrue(e.short.text, e.short.text.startsWith("Mistake: you lose 1 point"))
    }

    // ------------------------------------------------------------------ whose better move

    private val italian = Position.START.playSan("e4").playSan("e5").playSan("Nf3").playSan("Nc6").playSan("Bc4")

    private fun inaccuracy(coach: TemplateCoach, you: Side, verdict: Verdict = Verdict.INACCURACY) =
        MoveExplainer(coach).explain(MoveContext(italian.fen, "h7h6", verdict, bestLine = listOf("f8c5"), you = you))

    @Test fun theOpponentsBetterMoveIsCalledTheOpponents() {
        for (v in listOf(Verdict.INACCURACY, Verdict.MISTAKE)) {
            val e = inaccuracy(en, Side.WHITE, v)
            assertTrue(e.short.text, e.short.text.contains("Bc5 was your opponent's better move"))
            val arabic = inaccuracy(ar, Side.WHITE, v).short.text
            assertTrue(arabic, arabic.contains("أفضل لخصمك"))
            val iraqi = inaccuracy(iq, Side.WHITE, v).short.text
            assertTrue(iraqi, iraqi.contains("أحسن لخصمك"))
            assertTrue(ClaimVerifier.check(e, Side.WHITE).toString(), ClaimVerifier.check(e, Side.WHITE).isEmpty())
        }
    }

    @Test fun hisOwnBetterMoveIsNotGivenToTheOpponent() {
        assertTrue(inaccuracy(en, Side.BLACK).short.text.contains("Bc5 was better"))
        val arabic = inaccuracy(ar, Side.BLACK).short.text
        assertTrue(arabic, arabic.contains("أفضل"))
        assertFalse(arabic, arabic.contains("أفضل لخصمك"))
    }
}
