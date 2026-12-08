package io.miro.shah.feature.coach

import io.miro.shah.core.analysis.VerifiedLine
import io.miro.shah.core.analysis.HangingPieceFact
import io.miro.shah.core.analysis.PvCauseFact
import io.miro.shah.core.analysis.PvHit
import io.miro.shah.core.analysis.PvMotif
import io.miro.shah.core.analysis.PieceOn
import io.miro.shah.core.analysis.Role
import io.miro.shah.core.chess.PieceKind
import io.miro.shah.core.chess.Notation
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.coach.agent.CoachAttachment
import io.miro.shah.core.coach.agent.CoachEvent
import io.miro.shah.core.coach.agent.CoachMode
import io.miro.shah.core.coach.agent.CoachReply
import io.miro.shah.core.coach.agent.CoachSession
import io.miro.shah.core.coach.coachmode.MoveAlternative
import io.miro.shah.core.coach.coachmode.MoveContext
import io.miro.shah.core.coach.coachmode.Verdict
import io.miro.shah.core.coach.config.CoachLanguage
import io.miro.shah.core.coach.ports.CoachPorts
import io.miro.shah.core.coach.template.TemplateChat
import io.miro.shah.core.coach.template.TemplateCoach
import io.miro.shah.core.analysis.EngineFact
import io.miro.shah.core.coach.coachmode.RowKind
import io.miro.shah.feature.learn.lessonExplanation
import io.miro.shah.feature.today.ArrowType
import java.io.File
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class InlineMoveFeedbackTest {
    @Test fun judgedMoveTextDoesNotDeferTheReasonInEitherLanguage() {
        val surfaces = File("src/main").walkTopDown().filter { it.isFile &&
            (it.extension == "kt" || it.name.startsWith("strings") || it.path.contains("assets")) }
        val defer = Regex(
            "Ask Nadeem if you want|ask (?:Nadeem|the coach) (?:to (?:know|learn|find out)|why)|" +
                "إن أردت أن تعرف|اسأل نديم (?:لمعرفة|كي تعرف)",
            RegexOption.IGNORE_CASE,
        )
        val matches = surfaces.filter { defer.containsMatchIn(it.readText()) }.toList()
        assertTrue(matches.toString(), matches.isEmpty())
        for (dir in listOf("values", "values-ar")) {
            val resource = File("src/main/res/$dir/strings_coach.xml").readLines().single { "coach_inline_line" in it }
            // The shared tr() helper formats integer arguments as strings.
            assertTrue(resource, "%1\$s" in resource)
        }
    }

    @Test fun correctMoveExplainsThreatAndOriginalMoveInBothLanguagesAndColours() {
        for (side in Side.entries) for (arabic in listOf(false, true)) {
            val white = side == Side.WHITE
            val start = Position.fromFen(if (white) "4k3/8/8/5n2/7Q/8/8/6K1 w - - 0 1" else
                "6k1/8/8/7q/5N2/8/8/4K3 b - - 0 1")
            val best = if (white) listOf("h4e1", "e8d7") else listOf("h5e8", "e1d2")
            val original = if (white) listOf("g1f1", "f5h4") else listOf("g8f8", "f4h5")
            val context = MoveContext(start.fen, best.first(), Verdict.BEST, bestLine = best, winPlayed = 75.0, you = side,
                alternatives = listOf(MoveAlternative(requireNotNull(VerifiedLine.of(start, original)), 30.0, fromGame = true)))
            val explanation = lessonExplanation(context, arabic)
            val full = explanation.allSentences.joinToString(" ") { it.text }
            assertTrue(full, explanation.short.text.isNotBlank())
            assertTrue(full, (if (arabic) "تهديد" else "threat") in full)
            assertTrue(full, (if (arabic) "في مباراتك لعبت" else "In your game, you played") in full)
            assertTrue(full, (if (arabic) "خصمك" else "your opponent") in full)
            assertTrue(full, start.uciToSan(best.first()) in full)
            assertEquals(listOf(best, original), explanation.lines.map { line -> line.steps.map { it.uci } })
            for (line in explanation.lines) {
                assertEquals(line.steps.last().fenAfter, Notation.walk(start, line.steps.map { it.uci }).last().fen)
            }
        }
    }

    @Test fun reportedBlackMoveExplainsTheCheckAndWhyInterposingFails() = runBlocking {
        val start = Position.fromFen("r1b1k1nr/pp4pp/n3pp2/qBb5/3p1BQ1/2N1P3/PPP2PPP/R3K1NR b KQkq - 0 9")
        val kingMove = requireNotNull(VerifiedLine.of(start, "e8f8 e3d4 c5b4 e1c1 b4c3 b5c4 a5b4 c4b3".split(' ')))
        val block = requireNotNull(VerifiedLine.of(start, "c8d7 b5d7 e8d7 e1c1".split(' ')))
        val pin = PvHit(PvMotif.PIN, 3, PieceOn(Side.BLACK, PieceKind.BISHOP, "b4"),
            listOf(PieceOn(Side.WHITE, PieceKind.KNIGHT, "c3"), PieceOn(Side.WHITE, PieceKind.KING, "e1")), 5)
        val why = PvCauseFact(Role.PLAYED, Side.BLACK, kingMove, pin, null, null)
        val context = MoveContext(start.fen, "e8f8", Verdict.BEST, facts = listOf(why), you = Side.BLACK,
            continuation = kingMove.uci, alternatives = listOf(MoveAlternative(block, 21.0, fromGame = true)), winPlayed = 59.0)
        for (arabic in listOf(false, true)) {
            val explanation = lessonExplanation(context, arabic)
            val text = explanation.allSentences.joinToString(" ") { it.text }
            assertTrue(text, "b5" in explanation.short.text && "f8" in explanation.short.text)
            assertTrue(text, "Bd7" in text && "Bxd7+" in text && "Bb4" in text)
            assertTrue(text, (if (arabic) "يعود ملكك إلى الكش" else "your king in check again") in text)
            assertEquals(listOf(kingMove.uci, block.uci), explanation.lines.map { line -> line.steps.map { it.uci } })

            val language = if (arabic) CoachLanguage.AR else CoachLanguage.EN
            val answer = TemplateChat(TemplateCoach(language), CoachPorts()).reply("Explain it",
                CoachAttachment(start.fen, "reconstructed-game", 1, studentSide = Side.BLACK, moveUci = "e8f8",
                    line = kingMove.uci, moveContext = context))
            assertTrue(answer.text, "Kf8" in answer.text && "Bd7" in answer.text && "Bb4" in answer.text)
            assertEquals(listOf(kingMove, block), answer.lines.map { it.line })

            val recapture = requireNotNull(VerifiedLine.of(start.play("c8d7"), block.uci.drop(1)))
            val hanging = HangingPieceFact(Role.ALLOWED, PieceOn(Side.BLACK, PieceKind.BISHOP, "d7"),
                listOf(PieceOn(Side.WHITE, PieceKind.BISHOP, "b5")), emptyList(), recapture, 2, true)
            val wrong = lessonExplanation(MoveContext(start.fen, "c8d7", Verdict.BLUNDER, facts = listOf(hanging),
                bestLine = kingMove.uci, winBest = 59.0, winPlayed = 21.0, you = Side.BLACK), arabic)
            val whyWrong = wrong.allSentences.joinToString(" ") { it.text }
            assertTrue(whyWrong, "Bxd7+" in whyWrong)
            assertFalse(whyWrong, (if (arabic) "بلا مقابل" else "for nothing") in whyWrong)
            assertTrue(wrong.lines.any { it.steps.map { step -> step.uci } == block.uci })
        }
    }

    @Test fun lessonAndPuzzleAskSubmitTheSameCoachRequestInPlace() = runBlocking {
        // JVM test for the production route/call site wiring. The fake exercises the card's actual request handler.
        val app = File("src/main/java/io/miro/shah")
        val nav = app.resolve("navigation/ShahNavigation.kt").readText()
        for ((surface, file) in listOf("LessonScreen" to "learn/LessonScreen.kt", "PuzzleScreen" to "puzzles/PuzzleScreen.kt")) {
            val source = app.resolve("feature/$file").readText()
            val route = nav.substringAfter("                $surface(").substringBefore("\n            }")
            assertTrue("$surface must render its inline answer", "InlineCoach(" in source)
            assertTrue("$surface is missing from the graph", route != nav)
            assertFalse("$surface must not request the chat sheet", "openCoach" in route)
            assertFalse("$surface must not accept an Ask navigation callback", "onAsk =" in route || "askNadeem =" in route)
        }
        val attachment = CoachAttachment(Position.START_FEN, "own-game", 1, studentSide = Side.WHITE,
            moveUci = "e2e4", line = listOf("e2e4", "e7e5"))
        val expected = CoachReply("You take space in the centre.", CoachMode.TEMPLATE)
        val conversation = object : CoachConversation {
            override fun usesAi() = false
            override fun ask(session: CoachSession, question: String, attachment: CoachAttachment?, basic: Boolean) =
                flowOf(CoachEvent.Thinking, CoachEvent.Done(expected)).also {
                    assertEquals("Why does this move work?", question)
                    assertEquals("e2e4", attachment?.moveUci)
                    assertEquals("own-game", attachment?.gameId)
                    assertEquals(1, attachment?.ply)
                    assertEquals(Side.WHITE, attachment?.studentSide)
                    assertEquals(Position.START_FEN, attachment?.fen)
                    assertEquals(listOf("e2e4", "e7e5"), attachment?.line)
                }
        }
        assertEquals(InlineCoachAnswer.Ready(expected), answerInline(conversation, InlineCoachRequest("Why does this move work?", attachment)))
    }

    @Test fun inlineLineArrowsHighlightNextPlyWithPerspectiveColour() {
        val afterE4 = Position.START.playSan("e4")
        val afterF6 = afterE4.play("f7f6")
        val whiteNext = inlineLineArrows(afterF6, "d2d4", Side.WHITE)
        assertEquals(1, whiteNext.size)
        assertEquals(ArrowType.BEST, whiteNext.single().type)

        val blackNext = inlineLineArrows(afterE4, "f7f6", Side.WHITE)
        assertEquals(1, blackNext.size)
        assertEquals(ArrowType.OPPONENT, blackNext.single().type)

        assertTrue(inlineLineArrows(afterF6, null, Side.WHITE).isEmpty())
    }

    @Test fun offLessonOpponentMovesShowFullExplanationAcrossSharedSurfaces() {
        val app = File("src/main/java/io/miro/shah")
        val lesson = app.resolve("feature/learn/LessonScreen.kt").readText()
        assertTrue("Guided off-lesson moves must render full LessonExplanation", "if (!guided || note == null) LessonExplanation(t.context, arabic)" in lesson)
        assertFalse("Guided off-lesson moves must not truncate to first sentence only", "explanation.rows.firstOrNull()?.sentences?.firstOrNull()" in lesson)

        val rep = app.resolve("feature/repertoire/RepertoireScreen.kt").readText()
        assertTrue("Repertoire drill must render ExplanationRows inline", "ExplanationRows(explanation, null)" in rep)
        assertTrue("Repertoire drill must render InlineLines inline", "InlineLines(" in rep)
        assertFalse("Repertoire drill must not hide explanation behind Explain more toggle", "R.string.cm_more" in rep)

        for (dir in listOf("values", "values-ar")) {
            val explore = File("src/main/res/$dir/strings_explore.xml").readText()
            assertTrue("cm_row_your_reply missing in $dir", "cm_row_your_reply" in explore)
        }

        // End-to-end lessonExplanation check on an off-lesson opponent move (1. e4 f6? and 1. e4 c5)
        val afterE4 = Position.START.playSan("e4")
        val f6Reply = requireNotNull(VerifiedLine.of(afterE4.play("f7f6"), listOf("d2d4", "e7e6")))
        val best = requireNotNull(VerifiedLine.of(afterE4, listOf("e7e5", "g1f3")))
        val errCtx = MoveContext(afterE4.fen, "f7f6", Verdict.MISTAKE,
            facts = listOf(EngineFact(47.0, 35.0, 12.0, best, f6Reply, null, null)),
            bestLine = best.uci, winBest = 47.0, winPlayed = 35.0, you = Side.WHITE)
        val c5Reply = requireNotNull(VerifiedLine.of(afterE4.play("c7c5"), listOf("g1f3", "d7d6")))
        val goodCtx = MoveContext(afterE4.fen, "c7c5", Verdict.EXCELLENT,
            facts = listOf(EngineFact(50.0, 49.0, 1.0, best, c5Reply, null, null)),
            bestLine = best.uci, winBest = 50.0, winPlayed = 49.0, you = Side.WHITE)

        for (arabic in listOf(false, true)) {
            val errExp = lessonExplanation(errCtx, arabic)
            assertTrue(errExp.moverIsOpponent)
            assertTrue(errExp.rows.any { it.kind == RowKind.WHY && it.sentences.any { s -> "d4" in s.text } })
            assertTrue(errExp.lines.any { it.steps.map { s -> s.uci }.take(2) == listOf("f7f6", "d2d4") })

            val goodExp = lessonExplanation(goodCtx, arabic)
            assertTrue(goodExp.moverIsOpponent)
            assertTrue(goodExp.rows.any { it.kind == RowKind.WHY && it.sentences.any { s -> "d4" in s.text } })
        }
    }
}