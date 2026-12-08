package io.miro.shah.core.coach

import io.miro.shah.core.analysis.Detectors
import io.miro.shah.core.analysis.EngineFact
import io.miro.shah.core.analysis.VerifiedLine
import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.coach.coachmode.ClaimVerifier
import io.miro.shah.core.coach.coachmode.LineKind
import io.miro.shah.core.coach.coachmode.MoveContext
import io.miro.shah.core.coach.coachmode.MoveExplainer
import io.miro.shah.core.coach.coachmode.RowKind
import io.miro.shah.core.coach.coachmode.Verdict
import io.miro.shah.core.coach.coachmode.followUps
import io.miro.shah.core.coach.coachmode.label
import io.miro.shah.core.coach.coachmode.plainText
import io.miro.shah.core.coach.config.CoachLanguage
import io.miro.shah.core.coach.config.Dialect
import io.miro.shah.core.coach.template.TemplateCoach
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * R20 + R16: off-lesson opponent moves in interactive opening courses, lessons, review, and repertoire drill
 * must always give a concrete, verified reason on the same card (never just verdict + best reply), label the
 * reply row as "Your reply" / «ردّك», and pass ClaimVerifier in both languages and colours.
 */
class OpponentCourseWhyTest {
    private val en = TemplateCoach(CoachLanguage.EN)
    private val ar = TemplateCoach(CoachLanguage.AR, Dialect.STANDARD)
    private val iq = TemplateCoach(CoachLanguage.AR, Dialect.IRAQI)
    private val coaches = listOf(en, ar, iq)
    private val barePercent = Regex("(?<![\u2066\\d])\\d+[%٪]")

    private fun line(start: Position, vararg san: String): VerifiedLine {
        var p = start
        val uci = san.map { s ->
            val after = p.playSan(s)
            p.legalMoves().first { p.play(it).fen == after.fen }.uci.also { p = after }
        }
        return requireNotNull(VerifiedLine.of(start, uci))
    }

    @Test fun goodOffLessonOpponentOpeningMovesExplainWhatTheyDo() {
        val afterE4 = Position.START.playSan("e4")
        val cases = listOf(
            Triple("c7c5", "d4", "d4"),
            Triple("e7e6", "d5", "f8"),
            Triple("g7g6", "f8", "f8"),
            Triple("e7e5", "e5", "e5"),
        )
        for ((uci, enSq, arSq) in cases) {
            val child = afterE4.play(uci)
            val reply = line(child, "Nf3", "Nc6")
            val best = line(afterE4, "e5", "Nf3")
            val facts = listOf(EngineFact(50.0, 49.0, 1.0, best, reply, null, null))
            val ctx = MoveContext(afterE4.fen, uci, Verdict.EXCELLENT, facts, bestLine = best.uci, winBest = 50.0, winPlayed = 49.0, you = Side.WHITE)
            for (c in coaches) {
                val e = MoveExplainer(c).explain(ctx)
                assertTrue("moverIsOpponent for $uci", e.moverIsOpponent)
                assertTrue("verifier ${c.language} $uci: ${ClaimVerifier.check(e, Side.WHITE)}", ClaimVerifier.check(e, Side.WHITE).isEmpty())
                val why = e.rows.firstOrNull { it.kind == RowKind.WHY }
                assertNotNull("$uci must have a WHY row (${c.language})", why)
                val whyText = why!!.sentences.joinToString(" ") { it.text }
                assertTrue("$uci WHY (${c.language}): $whyText", (if (c === en) enSq else arSq) in whyText)
                val oppRow = e.rows.firstOrNull { it.kind == RowKind.OPPONENT }
                assertNotNull(oppRow)
                assertEquals(if (c === en) "Your reply" else "ردّك", RowKind.OPPONENT.label(c, e.moverIsOpponent))
                val plain = e.plainText(c)
                assertTrue(plain, plain.contains(if (c === en) "Your reply:" else "ردّك:"))
                assertTrue(e.followUps(c).any { it == if (c === en) "What is my best reply here?" else "ما أفضل رد لي هنا؟" })
                if (c !== en) {
                    assertFalse("No Latin % in Arabic: $plain", plain.contains('%'))
                    assertFalse("No bare ٪ in Arabic: $plain", barePercent.containsMatchIn(plain))
                }
            }
        }
    }

    @Test fun quietGoodOpponentMoveWithNoBoardIdeaNeverInventsAndUsesWinChance() {
        val afterE4 = Position.START.playSan("e4")
        val child = afterE4.play("a7a6")
        val reply = line(child, "d4", "d5")
        val facts = listOf(EngineFact(50.0, 48.0, 2.0, null, reply, null, null))
        val ctx = MoveContext(afterE4.fen, "a7a6", Verdict.GOOD, facts, winBest = 50.0, winPlayed = 48.0, you = Side.WHITE)
        for (c in coaches) {
            val e = MoveExplainer(c).explain(ctx)
            assertTrue(ClaimVerifier.check(e, Side.WHITE).isEmpty())
            val why = e.rows.firstOrNull { it.kind == RowKind.WHY }
            assertNotNull("WHY row present for quiet good move", why)
            val text = why!!.sentences.joinToString(" ") { it.text }
            assertTrue(text, if (c === en) "your opponent's winning chances at 48%" in text else "خصمك" in text && "\u206648٪\u2069" in text)
            if (c !== en) {
                assertFalse(text, text.contains('%'))
                assertFalse(text, barePercent.containsMatchIn(text))
            }
        }
    }

    @Test fun positionalOpponentMistakeGivesConcreteReplyReasonAndRefutationLine() {
        // 1. e4 f6? (off-lesson opponent mistake in an opening course, no immediate free piece)
        val afterE4 = Position.START.playSan("e4")
        val child = afterE4.play("f7f6")
        val reply = line(child, "d4", "e6", "Nf3")
        val best = line(afterE4, "e5", "Nf3", "Nc6")
        val facts = listOf(EngineFact(47.0, 35.0, 12.0, best, reply, null, null))
        val ctx = MoveContext(afterE4.fen, "f7f6", Verdict.MISTAKE, facts, bestLine = best.uci, winBest = 47.0, winPlayed = 35.0, you = Side.WHITE)
        for (c in coaches) {
            val e = MoveExplainer(c).explain(ctx)
            assertTrue(e.moverIsOpponent)
            assertTrue("verifier ${c.language}: ${ClaimVerifier.check(e, Side.WHITE)}", ClaimVerifier.check(e, Side.WHITE).isEmpty())
            val why = e.rows.first { it.kind == RowKind.WHY }.sentences.joinToString(" ") { it.text }
            assertTrue("WHY mentions concrete reply d4 ($why)", "d4" in why)
            assertTrue("WHY says what d4 does ($why)", if (c === en) "centre" in why else "المركز" in why || "النص" in why)
            assertFalse("No unverified boilerplate on positional mistake ($why)", "unverified" in why || "غير مؤكّد" in why || "مو مؤكّد" in why)
            val opp = e.rows.first { it.kind == RowKind.OPPONENT }.sentences.joinToString(" ") { it.text }
            assertFalse("Reply idea is not repeated verbatim in OPPONENT row ($opp)", if (c === en) "centre" in opp else "المركز" in opp || "النص" in opp)
            val pun = e.lines.firstOrNull { it.kind == LineKind.PUNISHMENT }
            assertNotNull("Punishment line present", pun)
            assertEquals(listOf("f7f6", "d2d4"), pun!!.steps.take(2).map { it.uci })
            assertEquals("d2d4", e.threatUci)
            assertEquals("e7e5", e.bestUci)
            val p47 = if (c === en) "47%" else "\u206647٪\u2069"
            val p35 = if (c === en) "35%" else "\u206635٪\u2069"
            assertTrue("Verdict carries win-chance drop (${e.short.text})", p47 in e.short.text && p35 in e.short.text)
            assertFalse("WHY does not duplicate win-chance drop ($why)", p47 in why || p35 in why)
            if (c !== en) {
                assertFalse("No Latin % in Arabic: ${e.plainText(c)}", e.plainText(c).contains('%'))
                assertFalse("No bare ٪ in Arabic: ${e.plainText(c)}", barePercent.containsMatchIn(e.plainText(c)))
            }
        }
    }

    @Test fun opponentEarlyQueenErrorStatesDevelopmentDrawbackAndReply() {
        // 1. e4 e5 2. Nf3 Qf6? (delays development while minor pieces are undeveloped)
        val parent = Position.START.playSan("e4").playSan("e5").playSan("Nf3")
        val child = parent.play("d8f6")
        val reply = line(child, "Nc3", "c6")
        val best = line(parent, "Nc6", "Bc4")
        val facts = listOf(EngineFact(49.0, 40.0, 9.0, best, reply, null, null))
        val ctx = MoveContext(parent.fen, "d8f6", Verdict.INACCURACY, facts, bestLine = best.uci, winBest = 49.0, winPlayed = 40.0, you = Side.WHITE)
        for (c in coaches) {
            val e = MoveExplainer(c).explain(ctx)
            assertTrue("verifier ${c.language}: ${ClaimVerifier.check(e, Side.WHITE)}", ClaimVerifier.check(e, Side.WHITE).isEmpty())
            val why = e.rows.first { it.kind == RowKind.WHY }.sentences.joinToString(" ") { it.text }
            assertTrue("WHY mentions early queen drawback ($why)", if (c === en) "minor pieces are still undeveloped" in why else "قطع خصمك الخفيفة" in why)
            assertTrue("WHY mentions reply Nc3 ($why)", "Nc3" in why)
        }
    }

    @Test fun opponentHangingPieceBlunderInItalianExplainsLoosePieceAndTake() {
        // 1. e4 e5 2. Nf3 Nc6 3. Bc4 Qg5? hangs the queen on g5 to 4. Nxg5
        val parent = listOf("e4", "e5", "Nf3", "Nc6", "Bc4").fold(Position.START) { p, s -> p.playSan(s) }
        val child = parent.play("d8g5")
        val hanging = requireNotNull(Detectors.hangingAllowed(parent, Move.parse("d8g5")!!))
        val reply = line(child, "Nxg5", "Nh6")
        val best = line(parent, "Bc5", "c3")
        val facts = listOf(hanging, EngineFact(49.0, 5.0, 44.0, best, reply, null, null))
        val ctx = MoveContext(parent.fen, "d8g5", Verdict.BLUNDER, facts, bestLine = best.uci, winBest = 49.0, winPlayed = 5.0, you = Side.WHITE)
        for (c in coaches) {
            val e = MoveExplainer(c).explain(ctx)
            assertTrue(e.moverIsOpponent)
            assertTrue("verifier ${c.language}: ${ClaimVerifier.check(e, Side.WHITE)}", ClaimVerifier.check(e, Side.WHITE).isEmpty())
            val why = e.rows.first { it.kind == RowKind.WHY }.sentences.joinToString(" ") { it.text }
            assertTrue("WHY mentions g5 hanging ($why)", "g5" in why && "Nxg5" in why)
            assertTrue("WHY addresses player as you ($why)", if (c === en) "You can take it" in why else "تستطيع أخذه" in why || "تگدر تاخذه" in why)
            assertEquals("f3g5", e.threatUci)
            assertTrue(e.lines.any { it.kind == LineKind.PUNISHMENT && it.steps.take(2).map { s -> s.uci } == listOf("d8g5", "f3g5") })
        }
    }

    @Test fun blackPlayerPerspectiveOnWhiteOpponentOffLessonMoves() {
        // User plays Black; opponent plays White off-lesson 1. f3? allowing 1... e5
        val child = Position.START.play("f2f3")
        val reply = line(child, "e5", "e4")
        val best = line(Position.START, "e4", "e5")
        val facts = listOf(EngineFact(52.0, 42.0, 10.0, best, reply, null, null))
        val ctx = MoveContext(Position.START.fen, "f2f3", Verdict.MISTAKE, facts, bestLine = best.uci, winBest = 52.0, winPlayed = 42.0, you = Side.BLACK)
        for (c in coaches) {
            val e = MoveExplainer(c).explain(ctx)
            assertTrue(e.moverIsOpponent)
            assertTrue("verifier ${c.language}: ${ClaimVerifier.check(e, Side.BLACK)}", ClaimVerifier.check(e, Side.BLACK).isEmpty())
            val all = e.plainText(c)
            assertFalse("No colour names in $all", listOf("White", "Black", "الأبيض", "الأسود").any { it in all })
            assertTrue("Addresses opponent ($all)", if (c === en) "your opponent" in all.lowercase() else "خصمك" in all)
            assertTrue("Mentions your reply e5 ($all)", "e5" in all)
            assertTrue("Uses Your reply / ردّك label ($all)", all.contains(if (c === en) "Your reply:" else "ردّك:"))
        }
    }
}