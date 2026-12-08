package io.miro.shah.core.coach

import io.miro.shah.core.analysis.EngineFact
import io.miro.shah.core.analysis.VerifiedLine
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.coach.coachmode.MoveContext
import io.miro.shah.core.coach.agent.CoachAttachment
import io.miro.shah.core.coach.coachmode.ClaimVerifier
import io.miro.shah.core.coach.coachmode.MoveExplainer
import io.miro.shah.core.coach.coachmode.MoveExplanation
import io.miro.shah.core.coach.coachmode.QUOTED_PLIES
import io.miro.shah.core.coach.coachmode.RowKind
import io.miro.shah.core.coach.coachmode.Verdict
import io.miro.shah.core.coach.coachmode.label
import io.miro.shah.core.coach.coachmode.plainText
import io.miro.shah.core.coach.config.CoachLanguage
import io.miro.shah.core.coach.config.Dialect
import io.miro.shah.core.coach.grounding.EvidenceLedger
import io.miro.shah.core.coach.llm.ToolCall
import io.miro.shah.core.coach.prompt.CoachPrompts
import io.miro.shah.core.coach.config.CoachSettings
import io.miro.shah.core.coach.template.TemplateChat
import io.miro.shah.core.coach.template.TemplateCoach
import io.miro.shah.core.coach.tools.CoachToolbox
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * R18 (CHARTER, Ali 2026-12-07: «المدرب بعده مو وافي بالكلام والشرح»): every class, on real golden moves, gets a verdict
 * line that leads with the gain or loss and at least three grounded parts; both colours; no engine line longer than
 * [QUOTED_PLIES] plies quoted as text; the Nadeem sheet without a key gives the same layers; the LLM gets them as facts.
 */
class CoachDepthTest {
    private val coaches = listOf(TemplateCoach(CoachLanguage.EN), TemplateCoach(CoachLanguage.AR, Dialect.STANDARD), TemplateCoach(CoachLanguage.AR, Dialect.IRAQI))
    private val en = coaches[0]

    private fun groundedSentences(e: MoveExplanation, you: Side) = e.rows.flatMap { it.sentences }
        .filter { s -> s.refs.isNotEmpty() && s.refs.all { it in e.grounds } && ClaimVerifier.check(s, e.grounds, e.verdict, you).isEmpty() }

    @Test
    fun everyClassHasAVerdictLineAndAtLeastThreeGroundedParts() {
        for (v in GoldenSamples.classes) {
            val sample = requireNotNull(GoldenSamples.firstOf(v)) { "no golden move of class $v" }
            for (you in listOf(sample.move.side, sample.move.side.opposite)) for (c in coaches) {
                val ctx = sample.ctx.copy(you = you)
                val e = MoveExplainer(c).explain(ctx)
                val label = "$v ${sample.id} you=$you ${c.language}/${c.dialect}"
                assertEquals(label, v, e.verdict)
                assertTrue("$label: verdict line", e.short.text.isNotBlank() && e.short.refs.isNotEmpty())
                assertTrue("$label: verifier ${ClaimVerifier.check(e, you)}", ClaimVerifier.check(e, you).isEmpty())
                val parts = groundedSentences(e, you)
                assertTrue("$label: ≥ 3 grounded parts, got ${parts.size}: ${parts.map { it.text }}", parts.size >= 3)
                // The game is not over after the move: the explanation covers at least three different layers.
                val over = io.miro.shah.core.chess.Position.fromFen(ctx.fenBefore).play(ctx.uci).legalMoves().isEmpty()
                if (!over) assertTrue("$label: ≥ 3 layers ${e.rows.map { it.kind }}", e.rows.map { it.kind }.toSet().size >= 3)
                assertTrue("$label: a thinking habit", e.rows.any { it.kind == RowKind.THINK })
                // Errors: the verdict line says the concrete cost (points, %, mate) or the chance, in words.
                if (v.isError && c === en) assertTrue("$label: concrete verdict '${e.short.text}'",
                    Regex("\\d|checkmate").containsMatchIn(e.short.text))
            }
        }
    }

    @Test
    fun bothColoursAreSecondPerson() {
        for (v in GoldenSamples.classes) {
            val sample = GoldenSamples.firstOf(v)!!
            for (mine in listOf(true, false)) {
                val you = if (mine) sample.move.side else sample.move.side.opposite
                val enText = MoveExplainer(en).explain(sample.ctx.copy(you = you))
                val arText = MoveExplainer(coaches[1]).explain(sample.ctx.copy(you = you))
                val e = enText.allSentences.joinToString(" ") { it.text }
                val a = arText.allSentences.joinToString(" ") { it.text }
                val label = "$v ${sample.id} mine=$mine"
                for (bad in listOf("You's", "you was", "You takes", "your opponent's queen on b8 (9", "Your opponent gave up your opponent's", "White", "Black"))
                    assertFalse("$label: '$bad' in $e", e.contains(bad))
                for (bad in listOf("الخصم ", "لـأنت", "كان أنت", "الأبيض", "الأسود")) assertFalse("$label: '$bad' in $a", a.contains(bad))
                if (v.isError) {
                    if (mine) {
                        assertFalse("$label: ${enText.short.text}", enText.short.text.contains("your opponent loses"))
                        assertFalse("$label: ${arText.short.text}", arText.short.text.contains("يخسر خصمك"))
                    } else {
                        assertFalse("$label: ${enText.short.text}", Regex("\\byou lose\\b").containsMatchIn(enText.short.text))
                        assertFalse("$label: ${arText.short.text}", arText.short.text.contains("تخسر "))
                    }
                }
                val think = enText.rows.filter { it.kind == RowKind.THINK }.flatMap { it.sentences }.joinToString(" ") { it.text }
                assertFalse("$label: gendered pronoun in $think", Regex("\\b(he|him|his)\\b", RegexOption.IGNORE_CASE).containsMatchIn(think))
            }
        }
    }

    @Test
    fun noEngineLineLongerThanTheLimitIsQuotedAsText() {
        var checked = 0
        for (s in GoldenSamples.all) for (you in listOf(s.move.side, s.move.side.opposite)) for (c in coaches) {
            val e = MoveExplainer(c).explain(s.ctx.copy(you = you))
            val run = CoachDepth.longestQuotedRun(e)
            assertTrue("${s.id} ${c.language}: a quoted line of $run plies in ${e.allSentences.map { it.text }}", run <= QUOTED_PLIES)
            assertTrue("${s.id}: chat text", CoachDepth.longestQuotedRun(e.plainText(c)) <= QUOTED_PLIES)
            assertTrue("${s.id}: template line", CoachDepth.longestQuotedRun(c.move(s.move, you)) <= QUOTED_PLIES)
            // The long line is still there, as moves to step through on the board.
            for (l in e.lines) assertTrue("${s.id}: steps", l.steps.isNotEmpty())
            checked++
        }
        assertTrue("golden moves checked: $checked", checked > 300)
        assertEquals(3, CoachDepth.longestQuotedRun("1. e4 e5 2. Nf3 … then Nc6"))
    }

    @Test
    fun captionsSayWhatEachStepDoes() {
        // Ali's 4... g6? in Legal's game: the punishment line is stepped on the board with a caption per step.
        val s = GoldenSamples.all.first { it.id == "legal/8" }
        val e = MoveExplainer(en).explain(s.ctx)
        val pun = e.lines.first { it.kind == io.miro.shah.core.coach.coachmode.LineKind.PUNISHMENT }
        assertTrue(pun.steps.size > QUOTED_PLIES)
        val captioned = pun.steps.count { it.caption != null }
        assertTrue("captions: ${pun.steps.map { it.caption }}", captioned * 2 >= pun.steps.size)
    }

    @Test
    fun nadeemSheetWithoutAKeyGivesTheFullLayers() = runBlocking {
        // Fixtures: 1. e4 e5 2. Nf3 Qh4?? 3. Nxh4, Ali plays Black; ask about ply 4.
        for (c in listOf(en, coaches[1])) {
            val reply = TemplateChat(c, Fixtures.ports()).reply(if (c === en) "Why was this bad?" else "ليش هذي غلط؟", CoachAttachment(gameId = "g1", ply = 4))
            val text = reply.text
            assertTrue(text, text.contains(if (c === en) "Blunder: you lose your queen on h4 for nothing (9 points)." else "خطأ فادح: تخسر وزيرك على ⁦h4⁩ بلا مقابل (9 نقاط)."))
            for (label in RowKind.entries.filter { it != RowKind.PLAN }.map { it.labelFor(c) }) {
                if (label == RowKind.BETTER.labelFor(c) && reply.lines.none()) continue
                assertTrue("$label in $text", text.contains("\n\n$label: "))
            }
            assertTrue("lines on the board: ${reply.lines}", reply.lines.isNotEmpty() && reply.lines.all { it.engineBacked })
            assertTrue(text, CoachDepth.longestQuotedRun(text) <= QUOTED_PLIES)
        }
    }

    private fun RowKind.labelFor(c: TemplateCoach) = label(c)

    @Test
    fun theLlmGetsTheVerifiedLayersAndIsAskedToExpandThem() = runBlocking {
        val box = CoachToolbox(Fixtures.ports(), CoachLanguage.EN)
        val ledger = EvidenceLedger()
        val call = ToolCall("1", "explain_move", buildJsonObject {
            put("fen", JsonPrimitive(Fixtures.AFTER_NF3.fen)); put("move", JsonPrimitive("Qh4")); put("student_plays", JsonPrimitive("black"))
        })
        val out = Json.parseToJsonElement(box.execute(call, ledger).content).jsonObject
        assertEquals("student", out["by"]!!.jsonPrimitive.content)
        val layers = out["coach_explanation"]!!.jsonObject
        assertTrue(layers.toString(), layers["verdict_line"]!!.jsonPrimitive.content.isNotBlank())
        assertTrue(layers.toString(), layers.keys.containsAll(listOf("why", "think")))
        assertTrue(out["lines_on_board"]!!.jsonArray.isNotEmpty())
        assertTrue(out["follow_up_ideas"]!!.jsonArray.isNotEmpty())
        val prompt = CoachPrompts.system(CoachSettings(language = CoachLanguage.EN), null)
        assertTrue(prompt.contains("Explaining a move"))
        assertTrue(prompt.contains("leads with the concrete gain or loss"))
        assertTrue(prompt.contains("Quote at most 3 moves in a row"))
        assertTrue(prompt.contains("inviting a follow-up question"))
        assertEquals("coach-3", CoachPrompts.VERSION)
    }

    @Test
    fun arabicPercentagesAreLtrIsolatedInMoveExplanations() {
        val arCoach = TemplateCoach(CoachLanguage.AR, Dialect.STANDARD)
        val explainer = MoveExplainer(arCoach)
        val barePercent = Regex("(?<![\u2066\\d])\\d+%")
        val afterE4 = Position.START.play("e2e4")
        val bestLine = requireNotNull(VerifiedLine.of(afterE4, listOf("c7c5", "g1f3")))
        val goodCtx = MoveContext(
            fenBefore = afterE4.fen, uci = "e7e5", verdict = Verdict.EXCELLENT,
            facts = listOf(EngineFact(winBest = 54.0, winPlayed = 53.0, loss = 1.0, best = bestLine, reply = null, bestScore = null, playedScore = null)),
            bestLine = bestLine.uci, winBest = 54.0, winPlayed = 53.0, you = Side.BLACK,
        )
        val goodExp = explainer.explain(goodCtx)
        val goodTexts = listOf(goodExp.short.text) + goodExp.rows.flatMap { r -> r.sentences.map { it.text } }
        val goodJoined = goodTexts.joinToString("\n")
        assertTrue(goodJoined, goodJoined.contains("\u206653%\u2069"))
        assertTrue(goodJoined, goodJoined.contains("\u206654%\u2069"))
        assertFalse("No bare % in Arabic explanation: $goodJoined", barePercent.containsMatchIn(goodJoined))

        val errCtx = MoveContext(
            fenBefore = afterE4.fen, uci = "a7a6", verdict = Verdict.MISTAKE,
            facts = listOf(EngineFact(winBest = 54.0, winPlayed = 38.0, loss = 16.0, best = bestLine, reply = null, bestScore = null, playedScore = null)),
            bestLine = bestLine.uci, winBest = 54.0, winPlayed = 38.0, you = Side.BLACK,
        )
        val errExp = explainer.explain(errCtx)
        val errJoined = (listOf(errExp.short.text) + errExp.rows.flatMap { r -> r.sentences.map { it.text } }).joinToString("\n")
        assertTrue(errJoined, errJoined.contains("\u206638%\u2069"))
        assertFalse("No bare % in Arabic error explanation: $errJoined", barePercent.containsMatchIn(errJoined))
    }
}
