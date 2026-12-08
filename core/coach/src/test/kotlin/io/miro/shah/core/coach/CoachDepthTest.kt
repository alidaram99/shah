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
    fun arabicPercentagesUseArabicSignAndAreLtrIsolatedInMoveExplanations() {
        val arCoaches = listOf(
            TemplateCoach(CoachLanguage.AR, Dialect.STANDARD),
            TemplateCoach(CoachLanguage.AR, Dialect.IRAQI),
        )
        val bareArabicPercent = Regex("(?<![\u2066\\d])\\d+٪")
        val afterE4 = Position.START.play("e2e4")
        val bestLine = requireNotNull(VerifiedLine.of(afterE4, listOf("c7c5", "g1f3")))
        val altLine = requireNotNull(VerifiedLine.of(afterE4, listOf("d7d5", "e4d5")))

        for (arCoach in arCoaches) for (you in listOf(Side.BLACK, Side.WHITE)) {
            val explainer = MoveExplainer(arCoach)
            val goodCtx = MoveContext(
                fenBefore = afterE4.fen, uci = "e7e5", verdict = Verdict.EXCELLENT,
                facts = listOf(EngineFact(winBest = 54.0, winPlayed = 53.0, loss = 1.0, best = bestLine, reply = null, bestScore = null, playedScore = null)),
                bestLine = bestLine.uci, winBest = 54.0, winPlayed = 53.0, you = you,
                alternatives = listOf(io.miro.shah.core.coach.coachmode.MoveAlternative(altLine, winChance = 44.0)),
            )
            val goodExp = explainer.explain(goodCtx)
            assertTrue("verifier ${arCoach.dialect}/$you: ${ClaimVerifier.check(goodExp, you)}", ClaimVerifier.check(goodExp, you).isEmpty())
            val goodJoined = goodExp.allSentences.joinToString("\n") { it.text }
            assertTrue(goodJoined, goodJoined.contains("\u206653٪\u2069"))
            assertTrue(goodJoined, goodJoined.contains("\u206654٪\u2069"))
            assertTrue(goodJoined, goodJoined.contains("\u206644٪\u2069"))
            assertFalse("No Latin % in Arabic explanation: $goodJoined", goodJoined.contains('%'))
            assertFalse("No bare ٪ in Arabic explanation: $goodJoined", bareArabicPercent.containsMatchIn(goodJoined))

            val errCtx = MoveContext(
                fenBefore = afterE4.fen, uci = "a7a6", verdict = Verdict.MISTAKE,
                facts = listOf(EngineFact(winBest = 54.0, winPlayed = 38.0, loss = 16.0, best = bestLine, reply = null, bestScore = null, playedScore = null)),
                bestLine = bestLine.uci, winBest = 54.0, winPlayed = 38.0, you = you,
            )
            val errExp = explainer.explain(errCtx)
            assertTrue("verifier ${arCoach.dialect}/$you: ${ClaimVerifier.check(errExp, you)}", ClaimVerifier.check(errExp, you).isEmpty())
            val errJoined = errExp.allSentences.joinToString("\n") { it.text }
            assertTrue(errJoined, errJoined.contains("\u206654٪\u2069"))
            assertTrue(errJoined, errJoined.contains("\u206638٪\u2069"))
            assertFalse("No Latin % in Arabic error explanation: $errJoined", errJoined.contains('%'))
            assertFalse("No bare ٪ in Arabic error explanation: $errJoined", bareArabicPercent.containsMatchIn(errJoined))
        }

        // ClaimVerifier must also catch ungrounded Arabic ٪ numbers.
        val bogus = io.miro.shah.core.coach.coachmode.Sentence("فرص فوزك \u206699٪\u2069.", listOf("g1"))
        val ground = mapOf("g1" to io.miro.shah.core.coach.coachmode.Ground("g1", numbers = setOf(54)))
        assertEquals(listOf("99٪"), ClaimVerifier.check(bogus, ground, Verdict.GOOD, Side.WHITE).map { it.claim })
    }

    @Test
    fun winChanceDropIsNotDuplicatedBetweenVerdictAndWhyForBothPerspectives() {
        val afterE4 = Position.START.play("e2e4")
        val afterF6 = afterE4.play("f7f6")
        val reply = requireNotNull(VerifiedLine.of(afterF6, listOf("d2d4", "e7e6", "g1f3")))
        val best = requireNotNull(VerifiedLine.of(afterE4, listOf("e7e5", "g1f3", "b8c6")))

        // Positional mistake (1. e4 f6?) tested from both Black's (own move) and White's (opponent move) perspective.
        for (you in listOf(Side.BLACK, Side.WHITE)) for (c in coaches) {
            val ctx = MoveContext(
                fenBefore = afterE4.fen, uci = "f7f6", verdict = Verdict.MISTAKE,
                facts = listOf(EngineFact(winBest = 47.0, winPlayed = 35.0, loss = 12.0, best = best, reply = reply, bestScore = null, playedScore = null)),
                bestLine = best.uci, winBest = 47.0, winPlayed = 35.0, you = you,
            )
            val e = MoveExplainer(c).explain(ctx)
            val label = "${c.language}/${c.dialect} you=$you"
            assertTrue("$label: verifier ${ClaimVerifier.check(e, you)}", ClaimVerifier.check(e, you).isEmpty())

            val p47 = if (c === en) "47%" else "\u206647٪\u2069"
            val p35 = if (c === en) "35%" else "\u206635٪\u2069"
            // Verdict lead states the win-chance drop once with the right R16 perspective.
            assertTrue("$label verdict missing $p47/$p35: ${e.short.text}", p47 in e.short.text && p35 in e.short.text)
            if (you == Side.WHITE) {
                assertTrue("$label verdict perspective: ${e.short.text}", if (c === en) "your opponent" in e.short.text else "خصمك" in e.short.text)
            } else {
                assertFalse("$label verdict must not blame opponent: ${e.short.text}", if (c === en) "opponent" in e.short.text else "خصمك" in e.short.text)
            }

            // WHY row keeps the concrete chess explanation without repeating the win-chance drop.
            val why = e.rows.first { it.kind == RowKind.WHY }.sentences.joinToString(" ") { it.text }
            assertTrue("$label WHY should keep concrete reply d4: $why", "d4" in why)
            assertFalse("$label WHY must not duplicate win-chance drop: $why", p47 in why || p35 in why)
            assertFalse("$label WHY must not repeat winning chances prose: $why",
                listOf("winning chances", "فرص الفوز", "فرص فوز", "فرصة الفوز", "فرصة فوز").any { it in why })

            if (c !== en) {
                val all = e.allSentences.joinToString("\n") { it.text }
                assertFalse("$label must not contain Latin %: $all", all.contains('%'))
            }
        }

        // Material-loss mistake without named tactic (1. e4 e5 2. d4? exd4): verdict keeps BOTH material loss and win-chance drop, WHY does not duplicate win-chance drop.
        val afterE5 = afterE4.play("e7e5")
        val afterD4 = afterE5.play("d2d4")
        val matReply = requireNotNull(VerifiedLine.of(afterD4, listOf("e5d4", "g1f3", "b8c6", "f1c4", "f8c5", "e1g1", "d7d6", "h2h3")))
        for (you in listOf(Side.WHITE, Side.BLACK)) for (c in coaches) {
            val ctx = MoveContext(
                fenBefore = afterE5.fen, uci = "d2d4", verdict = Verdict.MISTAKE,
                facts = listOf(EngineFact(winBest = 60.0, winPlayed = 40.0, loss = 20.0, best = null, reply = matReply, bestScore = null, playedScore = null)),
                winBest = 60.0, winPlayed = 40.0, you = you,
            )
            val e = MoveExplainer(c).explain(ctx)
            val label = "mat ${c.language}/${c.dialect} you=$you"
            assertTrue("$label: verifier ${ClaimVerifier.check(e, you)}", ClaimVerifier.check(e, you).isEmpty())
            val p60 = if (c === en) "60%" else "\u206660٪\u2069"
            val p40 = if (c === en) "40%" else "\u206640٪\u2069"
            assertTrue("$label verdict keeps material loss + win drop: ${e.short.text}",
                p60 in e.short.text && p40 in e.short.text && (if (c === en) "1 point" in e.short.text else "نقطة واحدة" in e.short.text))
            val why = e.rows.first { it.kind == RowKind.WHY }.sentences.joinToString(" ") { it.text }
            assertTrue("$label WHY keeps material loss detail: $why", if (c === en) "1 point" in why else "نقطة واحدة" in why)
            assertFalse("$label WHY must not duplicate win-chance drop: $why", p60 in why || p40 in why)
            if (c !== en) assertFalse("$label no Latin % in plainText", e.plainText(c).contains('%'))
        }
    }
}
