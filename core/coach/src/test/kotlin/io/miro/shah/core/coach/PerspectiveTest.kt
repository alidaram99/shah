package io.miro.shah.core.coach

import io.miro.shah.core.analysis.Detectors
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.coach.agent.CoachAgent
import io.miro.shah.core.coach.agent.CoachAttachment
import io.miro.shah.core.coach.agent.CoachSession
import io.miro.shah.core.coach.coachmode.ClaimVerifier
import io.miro.shah.core.coach.coachmode.MoveContext
import io.miro.shah.core.coach.coachmode.MoveExplainer
import io.miro.shah.core.coach.coachmode.MoveExplanation
import io.miro.shah.core.coach.coachmode.Perspective
import io.miro.shah.core.coach.coachmode.RowKind
import io.miro.shah.core.coach.coachmode.Verdict
import io.miro.shah.core.coach.config.CoachLanguage
import io.miro.shah.core.coach.config.CoachSettings
import io.miro.shah.core.coach.config.Dialect
import io.miro.shah.core.coach.config.Provider
import io.miro.shah.core.coach.llm.ChatItem
import io.miro.shah.core.coach.llm.LlmEvent
import io.miro.shah.core.coach.llm.StopReason
import io.miro.shah.core.coach.llm.Usage
import io.miro.shah.core.coach.prompt.CoachPrompts
import io.miro.shah.core.coach.template.TemplateCoach
import io.miro.shah.core.coach.tools.Assessment
import io.miro.shah.core.coach.tools.PositionAnalysis
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * R16 (CHARTER): every explanation speaks TO Ali as the player of his colour; the other colour is "your opponent" /
 * «خصمك». Pinned for Ali as White AND as Black, for his own moves and his opponent's, in the template coach, the
 * coach-mode explainer and the LLM prompt.
 */
class PerspectiveTest {
    private val en = TemplateCoach(CoachLanguage.EN)
    private val ar = TemplateCoach(CoachLanguage.AR, Dialect.STANDARD)
    private val iq = TemplateCoach(CoachLanguage.AR, Dialect.IRAQI)
    private val all = listOf(en, ar, iq)

    /** Black's 2... Qh4?? hangs the queen to 3. Nxh4. */
    private val blackBlunder = Fixtures.AFTER_NF3 to "d8h4"
    /** White's 2. Qg4?? hangs the queen to 2... Nxg4. */
    private val whiteBlunder = Position.START.playSan("e4").playSan("Nf6") to "d1g4"

    private fun explain(c: TemplateCoach, case: Pair<Position, String>, you: Side): MoveExplanation {
        val (parent, uci) = case
        val move = io.miro.shah.core.chess.Move.parse(uci)!!
        val fact = requireNotNull(Detectors.hangingAllowed(parent, move)) { "fixture must hang the queen" }
        val best = if (parent.sideToMove == Side.BLACK) "b8c6" else "b1c3"
        return MoveExplainer(c).explain(MoveContext(parent.fen, uci, Verdict.BLUNDER, listOf(fact), listOf(best), winBest = 50.0, winPlayed = 4.0, you = you))
    }

    private fun MoveExplanation.text() = allSentences.joinToString(" ") { it.text }

    /** Wording that would call Ali the opponent, or speak about "you" with the wrong verb. */
    private val brokenEn = listOf("You's", "you was", "You was", "You takes", "you takes", "Your opponent's strongest answer is", "your move left")
    private val brokenAr = listOf("الخصم", "لـأنت", "أنت يأخذه", "إنت ياخذه", "كان أنت", "أنت چان")

    /** "Explain this position" with no AI key (Nadeem from a lesson or a game): the verdict names you, not a colour. */
    @Test fun theNoKeyPositionVerdictNamesYouAndYourOpponent() {
        val white = PositionAnalysis(Position.START, emptyList(), Assessment.WHITE_WINNING, null, emptyMap())
        assertTrue(en.positionAnswer(white, Side.BLACK), en.positionAnswer(white, Side.BLACK).startsWith("Your opponent is winning."))
        assertTrue(en.positionAnswer(white, Side.WHITE).startsWith("You are winning."))
        assertTrue(ar.positionAnswer(white, Side.BLACK).startsWith("خصمك فائز."))
        assertTrue(ar.positionAnswer(white, Side.WHITE).startsWith("أنت فائز."))
        assertTrue(en.positionAnswer(white).startsWith("White is winning."))          // nobody's colour is known
        for (c in all) for (a in Assessment.entries) for (you in Side.entries) {
            val text = c.assessment(a, you)
            assertFalse(text, listOf("White", "Black", "الأبيض", "الأسود", "الخصم").any { it in text })
        }
    }

    @Test fun aFinishedPositionIsToldToYouToo() {
        val mated = listOf("f3", "e5", "g4", "Qh4").fold(Position.START) { p, san -> p.playSan(san) }   // White is mated
        for (end in listOf("checkmate", "stalemate")) for (c in all) for (you in Side.entries) {
            val text = c.positionAnswer(PositionAnalysis(mated, emptyList(), null, end, emptyMap()), you)
            assertFalse(text, listOf("White", "Black", "الأبيض", "الأسود", "الخصم").any { it in text })
            assertEquals(text, you != mated.sideToMove, "opponent" in text || "خصمك" in text)
        }
    }

    @Test fun aliAsBlack_hisOwnBlunderIsYours() = ownMove(blackBlunder, Side.BLACK, "h4")

    @Test fun aliAsWhite_hisOwnBlunderIsYours() = ownMove(whiteBlunder, Side.WHITE, "g4")

    @Test fun aliAsWhite_theOpponentsBlunderIsYourOpponents() = opponentMove(blackBlunder, Side.WHITE, "h4")

    @Test fun aliAsBlack_theOpponentsBlunderIsYourOpponents() = opponentMove(whiteBlunder, Side.BLACK, "g4")

    private fun ownMove(case: Pair<Position, String>, you: Side, sq: String) {
        for (c in all) {
            val e = explain(c, case, you)
            val t = e.text()
            assertTrue("verifier: ${ClaimVerifier.check(e, you)}", ClaimVerifier.check(e, you).isEmpty())
            if (c === en) {
                assertTrue(t, t.contains("your queen on $sq"))
                assertFalse(t, t.contains("your opponent's queen on $sq"))
                assertTrue(t, t.contains("Your opponent takes it") || t.contains("your opponent"))
                assertTrue("the thinking row speaks to him", e.rows.first { it.kind == RowKind.THINK }.sentences.first().text.startsWith("Before you"))
                brokenEn.filter { it != "Your opponent's strongest answer is" && it != "your move left" }.forEach { assertFalse("'$it' in $t", t.contains(it)) }
            } else {
                assertTrue(t, t.contains("وزيرك على"))
                assertFalse(t, t.contains("وزير خصمك على"))
                assertTrue(t, t.contains("خصمك"))
                brokenAr.forEach { assertFalse("'$it' in $t", t.contains(it)) }
            }
        }
        // The template coach (Review's line, the report, retry feedback) says the same.
        val (parent, uci) = case
        val f = Detectors.hangingAllowed(parent, io.miro.shah.core.chess.Move.parse(uci)!!)!!
        assertTrue(en.fact(f, you).contains("your queen on $sq"))
        assertTrue(en.fact(f, you).contains("Your opponent can take it"))
        assertTrue(ar.fact(f, you).contains("يستطيع خصمك أخذه"))
        assertTrue(iq.fact(f, you).contains("خصمك يگدر ياخذه"))
    }

    private fun opponentMove(case: Pair<Position, String>, you: Side, sq: String) {
        for (c in all) {
            val e = explain(c, case, you)
            val t = e.text()
            assertTrue("verifier: ${ClaimVerifier.check(e, you)}", ClaimVerifier.check(e, you).isEmpty())
            val think = e.rows.first { it.kind == RowKind.THINK }.sentences.first().text
            if (c === en) {
                assertTrue(t, t.contains("your opponent's queen on $sq"))
                assertFalse("never calls Ali's side the opponent: $t", t.contains("your queen on $sq"))
                assertTrue(t, t.contains("You can take it"))
                assertTrue(t, think.startsWith("Your opponent"))
                assertFalse(t, think.contains("Before you"))
                brokenEn.forEach { assertFalse("'$it' in $t", t.contains(it)) }
            } else {
                assertTrue(t, t.contains("وزير خصمك على"))
                assertFalse(t, t.contains("وزيرك على"))
                assertTrue(t, t.contains("تستطيع أخذه") || t.contains("تگدر تاخذه"))
                assertTrue(think, think.contains("خصمك"))
                brokenAr.forEach { assertFalse("'$it' in $t", t.contains(it)) }
            }
        }
        val (parent, uci) = case
        val f = Detectors.hangingAllowed(parent, io.miro.shah.core.chess.Move.parse(uci)!!)!!
        assertTrue(en.fact(f, you).contains("your opponent's queen on $sq"))
        assertTrue(en.fact(f, you).contains("You can take it"))
        assertTrue(ar.fact(f, you).contains("وزير خصمك على"))
        assertTrue(ar.fact(f, you).contains("يمكنك أخذه"))
    }

    @Test fun theOpponentsGoodMoveIsNotCalledYours() {
        // 1. e4 e5: a quiet good move by Black. Ali as White hears about his opponent; Ali as Black about himself.
        val parent = Position.START.playSan("e4")
        for (c in all) {
            val asWhite = MoveExplainer(c).explain(MoveContext(parent.fen, "e7e5", Verdict.GOOD, emptyList(), listOf("c7c5"), you = Side.WHITE))
            val asBlack = MoveExplainer(c).explain(MoveContext(parent.fen, "e7e5", Verdict.GOOD, emptyList(), listOf("c7c5"), you = Side.BLACK))
            val thinkW = asWhite.rows.first { it.kind == RowKind.THINK }.sentences.first().text
            val thinkB = asBlack.rows.first { it.kind == RowKind.THINK }.sentences.first().text
            assertTrue(thinkW, if (c === en) thinkW.startsWith("Your opponent found") else thinkW.contains("خصمك"))
            assertFalse(thinkB, if (c === en) thinkB.contains("Your opponent found") else thinkB.contains("خصمك"))
            assertTrue(ClaimVerifier.check(asWhite, Side.WHITE).isEmpty())
            assertTrue(ClaimVerifier.check(asBlack, Side.BLACK).isEmpty())
        }
    }

    @Test fun unknownColourIsWhiteEverywhere() {
        assertEquals(Side.WHITE, Perspective.you(null as Side?))
        assertEquals(Side.WHITE, Perspective.you(null as String?))
        assertEquals(Side.BLACK, Perspective.you("black"))
        assertEquals(Side.WHITE, Perspective.you("white"))
        assertEquals(Side.BLACK, Perspective.you(Side.BLACK))
    }

    // ------------------------------------------------------------------ the LLM prompt

    @Test fun systemPromptSpeaksToTheStudentAsHisColour() {
        val s = CoachPrompts.system(CoachSettings(language = CoachLanguage.AR), null)
        assertTrue(s.contains("second") && s.contains("person"))
        assertTrue(s.contains("\"your opponent\"") && s.contains("«خصمك»"))
        assertTrue(s.contains("Never call the student \"the opponent\""))
        assertTrue("exploring the other side is still the student", s.contains("your opponent could play"))
        assertTrue("same rule as the app when unknown", s.contains("treat White as the student"))
    }

    @Test fun attachedGameTellsTheModelWhichColourIsYou_white() = attachedNote(Side.WHITE, "the student plays White in this game", "Black \"your opponent\"")

    @Test fun attachedGameTellsTheModelWhichColourIsYou_black() = attachedNote(Side.BLACK, "the student plays Black in this game", "White \"your opponent\"")

    private fun attachedNote(side: Side, plays: String, other: String) = runBlocking {
        assertTrue(CoachPrompts.perspectiveNote(side).contains(plays))
        assertTrue(CoachPrompts.perspectiveNote(side).contains(other))
        val llm = FakeLlm({ listOf(LlmEvent.Completed("Your knight is fine.", emptyList(), StopReason.END_TURN, Usage(10, 5), null, emptyList())) })
        val settings = CoachSettings(provider = Provider.ANTHROPIC, language = CoachLanguage.EN,
            sharing = io.miro.shah.core.coach.trust.DataSharing.all(Provider.ANTHROPIC))
        CoachAgent(llm, settings, Fixtures.ports(FakeEngine(Fixtures.engineAnswers)))
            .ask(CoachSession(), "Why was this bad?", CoachAttachment(fen = Fixtures.AFTER_NF3.fen, studentSide = side)).toList()
        val user = llm.requests[0].items.first() as ChatItem.User
        assertTrue(user.text, user.text.contains(plays))
        assertTrue(llm.requests[0].system.contains("«خصمك»"))
    }
}
