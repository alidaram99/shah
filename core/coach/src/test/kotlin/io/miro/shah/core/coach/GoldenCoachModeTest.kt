package io.miro.shah.core.coach

import io.miro.shah.core.analysis.Bound
import io.miro.shah.core.analysis.EngineEval
import io.miro.shah.core.analysis.EngineFact
import io.miro.shah.core.analysis.GameAnalyzer
import io.miro.shah.core.analysis.HangingPieceFact
import io.miro.shah.core.analysis.MoveClass
import io.miro.shah.core.analysis.Role
import io.miro.shah.core.analysis.TacticFact
import io.miro.shah.core.analysis.VerifiedLine
import io.miro.shah.core.analysis.MoveAnalysis
import io.miro.shah.core.analysis.Fact
import io.miro.shah.core.analysis.PvCauseFact
import io.miro.shah.core.analysis.PvLine
import io.miro.shah.core.analysis.PvMotif
import io.miro.shah.core.analysis.Score
import io.miro.shah.core.chess.Game
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.coach.coachmode.ClaimVerifier
import io.miro.shah.core.coach.coachmode.DialogStep
import io.miro.shah.core.coach.coachmode.MomentDialog
import io.miro.shah.core.coach.coachmode.MoveContext
import io.miro.shah.core.coach.coachmode.MoveExplainer
import io.miro.shah.core.coach.coachmode.MoveExplanation
import io.miro.shah.core.coach.coachmode.Recall
import io.miro.shah.core.coach.coachmode.RowKind
import io.miro.shah.core.coach.coachmode.Sentence
import io.miro.shah.core.coach.coachmode.TryResult
import io.miro.shah.core.coach.coachmode.Verdict
import io.miro.shah.core.coach.config.CoachLanguage
import io.miro.shah.core.coach.config.Dialect
import io.miro.shah.core.coach.template.TemplateCoach
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.double
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Coach mode end to end on the 40 golden positions (COACH-BRAIN §6, design-majlis COACH-MODE.md §7): recorded
 * Stockfish output (record/replay, no engine needed) → [GameAnalyzer] → [MoveExplainer] → [ClaimVerifier] and
 * [MomentDialog], in English, Arabic and Iraqi Arabic.
 *
 * Hard gates: every sentence of every explanation passes the claim verifier; every explanation has a short line
 * and a thinking row; every key moment's dialog reaches DONE both by solving and by revealing; ≥ 90 % of setup
 * moves are classified as errors. A report is written to build/golden-coach-report.md.
 */
class GoldenCoachModeTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val golden = json.parseToJsonElement(res("golden/coach-golden.json")).jsonObject["positions"]!!.jsonArray.map { it.jsonObject }
    private val engine = json.parseToJsonElement(res("golden/golden-engine.json")).jsonObject["positions"]!!.jsonArray.map { it.jsonObject }
        .associateBy { it.s("id") }
    private val coaches = listOf(TemplateCoach(CoachLanguage.EN), TemplateCoach(CoachLanguage.AR, Dialect.STANDARD), TemplateCoach(CoachLanguage.AR, Dialect.IRAQI))

    private fun res(path: String) = requireNotNull(javaClass.classLoader!!.getResource(path)) { "missing $path" }.readText()
    private fun JsonObject.s(k: String) = this[k]!!.jsonPrimitive.contentOrNull!!

    private fun evalsOf(id: String): Map<String, EngineEval> = engine[id]!!["evals"]!!.jsonArray.map { it.jsonObject }.associate { e ->
        val fen = e.s("fen")
        fen.key() to EngineEval(fen, e["lines"]!!.jsonArray.map { it.jsonObject }.map { l ->
            val score = l["mate"]?.let { Score.Mate(it.jsonPrimitive.int) } ?: Score.Cp(l["cp"]!!.jsonPrimitive.int)
            PvLine(l["multiPv"]!!.jsonPrimitive.int, score, l["pv"]!!.jsonArray.map { it.jsonPrimitive.contentOrNull!! }, l["depth"]!!.jsonPrimitive.int, Bound.EXACT)
        })
    }

    private fun String.key() = split(' ').take(4).joinToString(" ")

    /** Analyses the two-ply game start → setup → [second] with the recorded evaluations. */
    private fun analyse(id: String, start: String, setup: String, second: String?): List<MoveAnalysis> {
        val ev = evalsOf(id)
        val game = Game.fromUci(listOfNotNull(setup, second), start)
        val evals = game.positions().map { ev[it.fen.key()] }
        return GameAnalyzer.analyze(game, evals).moves
    }

    private fun context(m: MoveAnalysis, you: Side, opening: String? = null, verdict: Verdict? = null) = MoveContext(
        fenBefore = m.fenBefore, uci = m.uci, verdict = verdict ?: m.moveClass?.let { Verdict.of(it) }?.let { if (m.forced) Verdict.FORCED else it },
        facts = m.facts + listOfNotNull(m.engine), bestLine = m.engine?.best?.uci.orEmpty(), winBest = m.winBest, winPlayed = m.winPlayed,
        you = you, opening = opening, spentMs = m.spentMs,
    )

    private val report = StringBuilder()
    private val samples = ArrayList<kotlinx.serialization.json.JsonObject>()

    /** Real composer + dialog output for the design prototype and COACH-MODE.md (IQ + EN). */
    private fun sample(label: String, ctx: MoveContext) {
        fun expl(c: TemplateCoach) = MoveExplainer(c).explain(ctx).let { e ->
            kotlinx.serialization.json.buildJsonObject {
                put("short", kotlinx.serialization.json.JsonPrimitive(e.short.text))
                put("rows", kotlinx.serialization.json.JsonArray(e.rows.map { r -> kotlinx.serialization.json.buildJsonObject {
                    put("kind", kotlinx.serialization.json.JsonPrimitive(r.kind.name)); put("text", kotlinx.serialization.json.JsonPrimitive(r.sentences.joinToString(" ") { it.text }))
                    put("refs", kotlinx.serialization.json.JsonArray(r.sentences.flatMap { it.refs }.distinct().map { kotlinx.serialization.json.JsonPrimitive(it) })) } }))
                put("lines", kotlinx.serialization.json.JsonArray(e.lines.map { l -> kotlinx.serialization.json.buildJsonObject {
                    put("kind", kotlinx.serialization.json.JsonPrimitive(l.kind.name)); put("title", kotlinx.serialization.json.JsonPrimitive(l.title)); put("startFen", kotlinx.serialization.json.JsonPrimitive(l.startFen))
                    put("result", kotlinx.serialization.json.JsonPrimitive(l.result?.text ?: ""))
                    put("steps", kotlinx.serialization.json.JsonArray(l.steps.map { st -> kotlinx.serialization.json.buildJsonObject {
                        put("uci", kotlinx.serialization.json.JsonPrimitive(st.uci)); put("san", kotlinx.serialization.json.JsonPrimitive(st.san)); put("numbered", kotlinx.serialization.json.JsonPrimitive(st.numbered))
                        put("caption", kotlinx.serialization.json.JsonPrimitive(st.caption ?: "")); put("badge", kotlinx.serialization.json.JsonPrimitive(st.badge?.name ?: "")); put("fen", kotlinx.serialization.json.JsonPrimitive(st.fenAfter)) } }))
                } }))
                put("terms", kotlinx.serialization.json.JsonArray(e.terms.map { t -> kotlinx.serialization.json.JsonArray(listOf(kotlinx.serialization.json.JsonPrimitive(t.word), kotlinx.serialization.json.JsonPrimitive(t.definition))) }))
                put("keySquares", kotlinx.serialization.json.JsonArray(e.keySquares.map { kotlinx.serialization.json.JsonPrimitive(it) }))
                put("best", kotlinx.serialization.json.JsonPrimitive(e.bestUci ?: "")); put("threat", kotlinx.serialization.json.JsonPrimitive(e.threatUci ?: ""))
                // the dialog, turn by turn
                if (MomentDialog.worthAsking(ctx)) {
                    val d = MomentDialog(ctx, e, c)
                    val start = d.start()
                    put("ask", kotlinx.serialization.json.buildJsonObject {
                        put("step", kotlinx.serialization.json.JsonPrimitive(start.step.name)); put("text", kotlinx.serialization.json.JsonPrimitive(start.text)); put("fen", kotlinx.serialization.json.JsonPrimitive(start.fen))
                        put("shown", kotlinx.serialization.json.JsonPrimitive(start.shownMove ?: ""))
                        put("chips", kotlinx.serialization.json.JsonArray(start.chips.map { ch -> kotlinx.serialization.json.JsonArray(listOf(kotlinx.serialization.json.JsonPrimitive(ch.id), kotlinx.serialization.json.JsonPrimitive(ch.label))) }))
                        if (start.step == DialogStep.ASK) {
                            val wrong = MomentDialog(ctx, e, c).chip(MomentDialog.NONE).feedback?.text ?: ""
                            put("wrongNone", kotlinx.serialization.json.JsonPrimitive(wrong))
                            val other = start.chips.map { it.id }.filter { id -> id != MomentDialog.NONE && MomentDialog(ctx, e, c).select(id).step == DialogStep.ASK }
                            put("wrongChip", kotlinx.serialization.json.JsonArray(other.map { id -> kotlinx.serialization.json.JsonArray(listOf(kotlinx.serialization.json.JsonPrimitive(id),
                                kotlinx.serialization.json.JsonPrimitive(MomentDialog(ctx, e, c).select(id).feedback?.text ?: ""))) }))
                            val right = start.chips.map { it.id }.firstOrNull { id -> id != MomentDialog.NONE && MomentDialog(ctx, e, c).select(id).step == DialogStep.TRY }
                            put("right", kotlinx.serialization.json.JsonPrimitive(right ?: ""))
                            right?.let { val t = d.select(it); put("rightFeedback", kotlinx.serialization.json.JsonPrimitive(t.feedback?.text ?: "")); put("tryText", kotlinx.serialization.json.JsonPrimitive(t.text)) }
                        }
                    })
                    val hints = ArrayList<kotlinx.serialization.json.JsonElement>()
                    for (i in 1..4) { val h = d.hint(); hints += kotlinx.serialization.json.buildJsonObject { put("text", kotlinx.serialization.json.JsonPrimitive(h.text)); put("marks", kotlinx.serialization.json.JsonArray(h.marks.map { m -> kotlinx.serialization.json.JsonPrimitive(m.kind.name + ":" + m.square) })) } }
                    put("hints", kotlinx.serialization.json.JsonArray(hints))
                    put("target", kotlinx.serialization.json.JsonPrimitive(d.target ?: ""))
                    val rev = d.reveal(); put("reveal", kotlinx.serialization.json.JsonPrimitive(rev.feedback?.text ?: ""))
                    val fu = d.next()
                    if (fu.step == DialogStep.FOLLOW_UP) put("followUp", kotlinx.serialization.json.buildJsonObject {
                        put("text", kotlinx.serialization.json.JsonPrimitive(fu.text)); put("fen", kotlinx.serialization.json.JsonPrimitive(fu.fen))
                        put("chips", kotlinx.serialization.json.JsonArray(fu.chips.map { ch -> kotlinx.serialization.json.JsonArray(listOf(kotlinx.serialization.json.JsonPrimitive(ch.id), kotlinx.serialization.json.JsonPrimitive(ch.label))) }))
                        val ans = d.chip(e.threatUci ?: ""); put("rightFeedback", kotlinx.serialization.json.JsonPrimitive(ans.feedback?.text ?: ""))
                    })
                    put("transfer", kotlinx.serialization.json.JsonPrimitive(d.transferTheme() ?: ""))
                }
            }
        }
        samples += kotlinx.serialization.json.buildJsonObject {
            put("id", kotlinx.serialization.json.JsonPrimitive(label)); put("fen", kotlinx.serialization.json.JsonPrimitive(ctx.fenBefore)); put("uci", kotlinx.serialization.json.JsonPrimitive(ctx.uci))
            put("san", kotlinx.serialization.json.JsonPrimitive(Position.fromFen(ctx.fenBefore).uciToSan(ctx.uci))); put("verdict", kotlinx.serialization.json.JsonPrimitive(ctx.verdict?.name ?: ""))
            put("you", kotlinx.serialization.json.JsonPrimitive(ctx.you?.name ?: "")); put("winBest", kotlinx.serialization.json.JsonPrimitive(ctx.winBest)); put("winPlayed", kotlinx.serialization.json.JsonPrimitive(ctx.winPlayed))
            put("facts", kotlinx.serialization.json.JsonArray(ctx.facts.map { kotlinx.serialization.json.JsonPrimitive(it.describe()) }))
            put("iq", expl(coaches[2])); put("en", expl(coaches[0]))
        }
    }

    private fun dumpSamples(name: String) {
        File("build").mkdirs()
        File("build/$name").writeText(Json { prettyPrint = false }.encodeToString(kotlinx.serialization.json.JsonArray.serializer(), kotlinx.serialization.json.JsonArray(samples)))
    }
    private val issues = ArrayList<String>()

    private fun check(label: String, ctx: MoveContext): List<MoveExplanation> = coaches.map { c ->
        val e = MoveExplainer(c).explain(ctx)
        ClaimVerifier.check(e, ctx.you).forEach { issues += "$label [${c.language}/${c.dialect}] ${it.kind} '${it.claim}' in: ${it.sentence}" }
        assertTrue("$label: short line", e.short.text.isNotBlank())
        if (e.verdict != Verdict.FORCED) assertTrue("$label: thinking row", e.rows.any { it.kind == RowKind.THINK })
        assertTrue("$label: ≤ 5 sentences in WHY", (e.rows.firstOrNull { it.kind == RowKind.WHY }?.sentences?.size ?: 0) <= 5)
        if (c.language == CoachLanguage.EN) {
            val thinkText = e.rows.filter { it.kind == RowKind.THINK }.flatMap { it.sentences }.joinToString(" ") { it.text }
            assertTrue("$label: gendered opponent pronoun in THINK: $thinkText", !Regex("""\b(he|him|his)\b""", RegexOption.IGNORE_CASE).containsMatchIn(thinkText))
        }
        if (c.language == CoachLanguage.AR) {
            // Every move and square inside Arabic text is isolated left-to-right.
            val text = e.allSentences.joinToString(" ") { it.text }
            val bad = Regex("[KQRBN]x?[a-h][1-8]|(?<![A-Za-z])[a-h][1-8]").findAll(text)
                .filter { m -> text.lastIndexOf('⁦', m.range.first) <= text.lastIndexOf('⁩', m.range.first) }.map { it.value }.toList()
            assertTrue("$label: un-isolated notation $bad in $text", bad.isEmpty())
        }
        e
    }

    @Test
    fun everyGoldenPositionIsExplainedGroundedAndRunsTheDialog() {
        val classes = HashMap<String, Int>()
        var missing = 0; var puzzles = 0
        var setupErrors = 0
        var withCause = 0
        var mentionHit = 0; var mentionTotal = 0
        report.appendLine("| id | setup | class | cause | solver | class | decoy | class | dialog (ask/try) |")
        report.appendLine("|---|---|---|---|---|---|---|---|---|")
        for (p in golden) {
            if (p["fen_before_setup"] == null) continue
            val id = p.s("id")
            if (engine[id] == null) { missing++; continue }
            puzzles++
            val start = p.s("fen_before_setup")
            val setup = p["setup_move"]!!.jsonObject.s("uci")
            val sol = p["solution"]!!.jsonObject["uci"]!!.jsonArray.first().jsonPrimitive.contentOrNull!!
            val moves = analyse(id, start, setup, sol)
            val m1 = moves[0]; val m2 = moves[1]
            val setter = Position.fromFen(start).sideToMove
            val ctx1 = context(m1, setter)
            val e1 = check("$id setup", ctx1)
            sample("$id/setup", ctx1)
            if (m1.moveClass?.isError == true) setupErrors++
            val cause = m1.facts.isNotEmpty()
            if (cause) withCause++
            classes.merge(ctx1.verdict.toString(), 1, Int::plus)
            val ctx2 = context(m2, setter.opposite)
            check("$id solution", ctx2)
            sample("$id/solution", ctx2)
            classes.merge(ctx2.verdict.toString(), 1, Int::plus)

            // must_mention squares (from the draft's expectations) in the setup explanation, when a cause was found
            val must = p["expected"]?.jsonObject?.get("must_mention_in_explanation")?.jsonArray?.map { it.jsonPrimitive.contentOrNull!! }.orEmpty()
            if (cause && must.isNotEmpty()) {
                val text = e1[0].allSentences.joinToString(" ") { it.text } + " " + e1[0].lines.joinToString(" ") { l -> l.steps.joinToString(" ") { it.uci } }
                mentionTotal += must.size; mentionHit += must.count { it in text }
            }

            // The "missed" try for the solver.
            val decoy = engine[id]!!["decoy"]?.jsonPrimitive?.contentOrNull
            var decoyCls = "-"
            if (decoy != null) {
                val d = analyse(id, start, setup, decoy)[1]
                val ctxD = context(d, setter.opposite)
                check("$id decoy", ctxD)
                sample("$id/decoy", ctxD)
                decoyCls = ctxD.verdict.toString()
                classes.merge(decoyCls, 1, Int::plus)
                dialogRuns("$id decoy", ctxD)
            }
            val dlg = if (MomentDialog.worthAsking(ctx1)) dialogRuns("$id setup", ctx1) else "-"
            if (MomentDialog.worthAsking(ctx2)) dialogRuns("$id solution", ctx2)
            report.appendLine("| $id | ${m1.san} | ${ctx1.verdict} | ${m1.facts.joinToString(",") { it::class.simpleName!!.removeSuffix("Fact") }.ifEmpty { "-" }} | ${m2.san} | ${ctx2.verdict} | ${decoy ?: "-"} | $decoyCls | $dlg |")
        }
        report.appendLine()
        report.appendLine("Classes seen: ${classes.toSortedMap()}")
        report.appendLine("Puzzle setup moves classified as errors: $setupErrors / $puzzles; with a verified cause: $withCause / $puzzles")
        report.appendLine("must_mention squares present (setup moves with a cause): $mentionHit / $mentionTotal")
        report.appendLine("Claim-verifier issues: ${issues.size}")
        issues.take(40).forEach { report.appendLine("- $it") }
        File("build").mkdirs(); File("build/golden-coach-report.md").writeText(report.toString())
        dumpSamples("coach-mode-samples-puzzles.json")
        println(report)
        assertEquals("unsupported claims:\n" + issues.take(20).joinToString("\n"), 0, issues.size)
    }


    @Test
    fun walkedCausesAreGroundedAfterPersistence() {
        val cases = mapOf(
            "P10-skewer" to PvMotif.SKEWER,
            "P29-promotion" to PvMotif.PROMOTION,
            "P30-enPassant" to PvMotif.EN_PASSANT,
            "P31-quietMove" to PvMotif.MATE_THREAT,
            "P32-defensiveMove" to PvMotif.ATTACK_AND_CAPTURE,
        )
        val serializer = ListSerializer(Fact.serializer())
        for ((id, motif) in cases) {
            val p = golden.single { it.s("id") == id }
            val start = p.s("fen_before_setup")
            val setup = p["setup_move"]!!.jsonObject.s("uci")
            val move = analyse(id, start, setup, null).single()
            val ctx = context(move, Position.fromFen(start).sideToMove)
            val stored = json.decodeFromString(serializer, json.encodeToString(serializer, ctx.facts))
            assertEquals(ctx.facts, stored)
            val cause = stored.filterIsInstance<PvCauseFact>().first { it.role == Role.ALLOWED }
            assertEquals(motif, cause.hit?.motif)
            assertEquals(setup, cause.line.uci.first())
            for (e in check(id, ctx.copy(facts = stored))) {
                val grounded = e.rows.first { it.kind == RowKind.WHY }.sentences.first { "pvCause" in it.refs }
                val invented = Sentence("A smothered mate.", grounded.refs)
                assertTrue(ClaimVerifier.check(invented, e.grounds, e.verdict, ctx.you).any { it.kind == "motif" })
            }
            if (motif == PvMotif.SKEWER) {
                val legacy = ctx.copy(facts = stored.filterIsInstance<EngineFact>())
                assertTrue(check("$id legacy", legacy).all { "pvCause" in it.grounds })
                val engine = legacy.facts.filterIsInstance<EngineFact>().single()
                val parent = Position.fromFen(start)
                val reply = requireNotNull(engine.reply)
                val shortened = VerifiedLine.of(parent.play(setup), reply.uci.take(1))
                val withoutPayoff = legacy.copy(facts = listOf(engine.copy(reply = shortened)))
                val explanations = check("$id truncated", withoutPayoff)
                assertTrue(explanations.all { "pvCause" !in it.grounds })
                assertTrue(explanations.first().allSentences.any { "cause is unverified" in it.text })
            }
        }
        assertTrue(issues.joinToString("\n"), issues.isEmpty())
    }

    @Test fun recaptureIsDescribedAsACapture() {
        val parent = listOf("e4", "e5", "Bc4", "Nc6").fold(Position.START) { pos, san -> pos.playSan(san) }
        val context = errorWithReply(parent, "c4f7", "e8f7")
        val explanation = explainWave25(context)
        assertTrue(explanation.allSentences.any { "takes your bishop" in it.text })
        assertTrue(explanation.allSentences.none { "for free" in it.text })
    }

    @Test fun checkingKnightCaptureRespectsTheRooksDefenders() {
        val context = errorWithReply(looseRookPosition(), "g8h8", "f6e8")
        val explanation = explainWave25(context)
        assertTrue(explanation.allSentences.any { "captures your rook" in it.text && "Nxe8" in it.text })
        assertTrue(explanation.allSentences.none { "has no defender" in it.text })
        val loose = Position.fromFen("4r1k1/7p/5N2/8/8/8/8/6K1 b - - 0 18")
        val undefended = explainWave25(errorWithReply(loose, "g8h8", "f6e8"))
        assertTrue(undefended.allSentences.toString(), undefended.allSentences.any { "Nxe8" in it.text })
        assertTrue(undefended.allSentences.toString(), undefended.allSentences.any { "rook" in it.text })
        assertTrue(undefended.allSentences.none { "cause is unverified" in it.text })
        assertTrue(explanation.allSentences.none { "cause is unverified" in it.text })
    }

    @Test fun defenderBehindTheCapturingPieceCounts() {
        val pos = Position.fromFen("6k1/7p/8/4n3/8/4R3/7K/4r3 b - - 0 1")
        val explanation = explainWave25(errorWithReply(pos, "g8f8", "e3e5"))
        assertTrue(explanation.allSentences.toString(), explanation.allSentences.none { "has no defender" in it.text })
    }

    @Test fun arabicDevelopmentCountsReadNaturally() {
        val start = Position.START
        val two = listOf("Nf3", "Nf6", "g3", "g6", "Bg2", "Bg7").fold(start) { pos, san -> pos.playSan(san) }
        val one = listOf("Nc3", "Nc6").fold(two) { pos, san -> pos.playSan(san) }
        for ((position, wording) in listOf(start to "4 قطع خفيفة", two to "قطعتان خفيفتان", one to "قطعة خفيفة واحدة")) {
            val e = explainWave25(MoveContext(position.fen, "a2a3", Verdict.GOOD, you = Side.WHITE), CoachLanguage.AR)
            assertTrue(e.allSentences.toString(), e.rows.any { row ->
                row.kind == RowKind.PLAN && row.sentences.any { wording in it.text }
            })
        }
    }

    @Test fun thinkingHabitRefersToLookingForTheReply() {
        val pos = Position.fromFen("4k3/8/8/8/8/2n5/8/R3K3 w - - 0 1")
        val ctx = errorWithReply(pos, "a1a2", "c3a2")
        val capture = requireNotNull(io.miro.shah.core.analysis.Detectors.hangingAllowed(pos, ctx.move))
        val e = explainWave25(ctx.copy(facts = listOf(capture) + ctx.facts))
        assertTrue(e.allSentences.any { "looking for the strongest reply reveals" in it.text && "Nxa2" in it.text })
        assertTrue(e.allSentences.none { "that check finds" in it.text })
    }

    private fun looseRookPosition() = Position.fromFen("3rr1k1/ppp1nq1p/3b1NpB/3b4/2B5/P7/1PQ2PPP/R3R1K1 b - - 0 18")

    private fun errorWithReply(pos: Position, uci: String, vararg reply: String): MoveContext =
        MoveContext(pos.fen, uci, Verdict.BLUNDER, listOf(
            EngineFact(60.0, 20.0, 40.0, null, requireNotNull(VerifiedLine.of(pos.play(uci), reply.toList())), null, null),
        ), you = pos.sideToMove)

    private fun explainWave25(ctx: MoveContext, lang: CoachLanguage = CoachLanguage.EN) =
        MoveExplainer(TemplateCoach(lang, Dialect.STANDARD)).explain(ctx)

    private val games = json.parseToJsonElement(res("golden/golden-engine.json")).jsonObject["games"]!!.jsonObject

    /** A whole recorded game through the analyzer (every move has an engine record). */
    private fun game(name: String): List<MoveAnalysis> {
        val g = games[name]!!.jsonObject
        val ev = g["evals"]!!.jsonArray.map { it.jsonObject }.associate { e ->
            e.s("fen").key() to EngineEval(e.s("fen"), e["lines"]!!.jsonArray.map { it.jsonObject }.map { l ->
                val score = l["mate"]?.let { Score.Mate(it.jsonPrimitive.int) } ?: Score.Cp(l["cp"]!!.jsonPrimitive.int)
                PvLine(l["multiPv"]!!.jsonPrimitive.int, score, l["pv"]!!.jsonArray.map { it.jsonPrimitive.contentOrNull!! }, l["depth"]!!.jsonPrimitive.int, Bound.EXACT)
            })
        }
        val game = Game.fromUci(g["uci"]!!.jsonArray.map { it.jsonPrimitive.contentOrNull!! })
        return GameAnalyzer.analyze(game, game.positions().map { ev[it.fen.key()] }).moves
    }

    /** Moves picked by loss band in each puzzle position (EXCELLENT … MISS candidates), classified by the analyzer. */
    @Test
    fun bandMovesAreClassifiedAndExplained() {
        val bands = json.parseToJsonElement(res("golden/golden-bands.json")).jsonObject["positions"]!!.jsonObject
        val seen = HashMap<String, Int>()
        val sb = StringBuilder("\n## Band moves\n\n| id | band | move | class | short (IQ) |\n|---|---|---|---|---|\n")
        for (p in golden) {
            if (p["fen_before_setup"] == null) continue
            val id = p.s("id")
            val start = p.s("fen_before_setup"); val setup = p["setup_move"]!!.jsonObject.s("uci")
            val setter = Position.fromFen(start).sideToMove
            for (b in bands[id]?.jsonArray.orEmpty().map { it.jsonObject }) {
                val e = b["eval"]!!.jsonObject
                val extra = e.s("fen").key() to EngineEval(e.s("fen"), e["lines"]!!.jsonArray.map { it.jsonObject }.map { l ->
                    val score = l["mate"]?.let { Score.Mate(it.jsonPrimitive.int) } ?: Score.Cp(l["cp"]!!.jsonPrimitive.int)
                    PvLine(l["multiPv"]!!.jsonPrimitive.int, score, l["pv"]!!.jsonArray.map { it.jsonPrimitive.contentOrNull!! }, l["depth"]!!.jsonPrimitive.int, Bound.EXACT)
                })
                val ev = evalsOf(id) + extra
                val game = Game.fromUci(listOf(setup, b.s("uci")), start)
                val m = GameAnalyzer.analyze(game, game.positions().map { ev[it.fen.key()] }).moves[1]
                val ctx = context(m, setter.opposite)
                val es = check("$id band ${b.s("band")}", ctx)
                seen.merge(ctx.verdict.toString(), 1, Int::plus)
                sample("$id/band-${b.s("band").lowercase()}", ctx)
                if (MomentDialog.worthAsking(ctx)) dialogRuns("$id band", ctx)
                sb.appendLine("| $id | ${b.s("band")} | ${m.san} | ${ctx.verdict} | ${es[2].short.text.replace("⁦", "").replace("⁩", "").replace("|", "/")} |")
            }
        }
        sb.appendLine().appendLine("Band classes: ${seen.toSortedMap()}")
        File("build").mkdirs(); File("build/golden-coach-bands.md").writeText(sb.toString())
        dumpSamples("coach-mode-samples-bands.json")
        assertEquals("unsupported claims:\n" + issues.take(20).joinToString("\n"), 0, issues.size)
        assertTrue("band moves analysed: $seen", seen.values.sum() >= 10)
    }

    /** Explain-every-move: every move of the Legal and Opera games, both sides, three languages, all grounded. */
    @Test
    fun everyMoveOfTheGoldenGamesIsExplained() {
        val sb = StringBuilder("\n## Whole games (every move)\n\n| game | ply | move | class | short (IQ) |\n|---|---|---|---|---|\n")
        for (name in listOf("legal", "opera")) {
            val moves = game(name)
            assertTrue("$name analysed", moves.all { it.moveClass != null })
            for (m in moves) {
                val ctx = context(m, if (name == "legal" && m.side == Side.BLACK) Side.BLACK else Side.WHITE)
                val es = check("$name ${m.ply}", ctx)
                sample("$name/${m.ply}", ctx)
                sb.appendLine("| $name | ${m.ply} | ${m.san} | ${ctx.verdict} | ${es[2].short.text.replace("\u2066", "").replace("\u2069", "").replace("|", "/")} |")
            }
        }
        val gameClasses = (game("legal") + game("opera")).mapNotNull { it.moveClass?.name }.toSet()
        for (v in listOf("GREAT", "BEST", "EXCELLENT", "GOOD", "INACCURACY", "MISTAKE", "BLUNDER")) assertTrue("game class $v seen: $gameClasses", v in gameClasses)
        // The six game positions of the golden draft.
        val legal = game("legal"); val opera = game("opera")
        val bxd1 = legal.first { it.san == "Bxd1" }
        assertEquals("G-LEGAL-1: Bxd1 allows mate", MoveClass.BLUNDER, bxd1.moveClass)
        assertTrue("G-LEGAL-1: the allowed mate is a verified fact", bxd1.facts.any { it is TacticFact && it.mateIn != null })
        val text1 = MoveExplainer(coaches[0]).explain(context(bxd1, Side.BLACK)).allSentences.joinToString(" ") { it.text }
        assertTrue("G-LEGAL-1 mentions f7: $text1", "f7" in text1)
        val nxe5 = legal.first { it.san == "Nxe5" }
        assertTrue("G-LEGAL-2: Nxe5 is not an error (${nxe5.moveClass})", nxe5.moveClass?.isError != true)
        val qb8 = opera.first { it.san == "Qb8+" }
        assertTrue("G-OPERA-1: Qb8+ is brilliant/great/best (${qb8.moveClass})", qb8.moveClass in setOf(MoveClass.BRILLIANT, MoveClass.GREAT, MoveClass.BEST))
        val text2 = MoveExplainer(coaches[0]).explain(context(qb8, Side.WHITE)).allSentences.joinToString(" ") { it.text }
        assertTrue("G-OPERA-1 mentions b8: $text2", "b8" in text2)
        assertEquals("G-OPERA-2: Rd8# is best", MoveClass.BEST, opera.last().moveClass)
        for (neg in listOf(opera.first { it.san == "Qxf3" }, opera.first { it.san == "dxe5" && it.side == Side.BLACK })) {
            assertTrue("negative control ${neg.san}: no played tactic", neg.facts.none { it is TacticFact && it.role == Role.PLAYED })
            assertTrue("negative control ${neg.san}: no hanging piece", neg.facts.none { it is HangingPieceFact })
        }
        // BOOK reaches the coach through imported labels (Shah has no opening book yet): 2. Nf3 as an imported BOOK move.
        val nf3 = legal[2]
        val bookCtx = context(nf3, Side.WHITE, opening = "King's Knight Opening", verdict = Verdict.BOOK)
        check("legal 3 as BOOK", bookCtx); sample("legal/3-book", bookCtx)
        // BRILLIANT copy illustration: Shah labels 16. Qb8+ BEST (mate in 2 either way = already decided, §2.1 rule c).
        // The composer's BRILLIANT path is shown on the same move with the board-verified sacrifice fact.
        val qb8m = io.miro.shah.core.chess.Move.parse(qb8.uci)!!
        val sac = io.miro.shah.core.analysis.Sacrifice.detect(Position.fromFen(qb8.fenBefore), qb8m, listOf(qb8.uci) + qb8.engine!!.reply!!.uci)
        assertTrue("Qb8+ is a board-verified sacrifice", sac != null)
        val brilliantCtx = context(qb8, Side.WHITE, verdict = Verdict.BRILLIANT).let { it.copy(facts = it.facts + sac!!) }
        check("opera 31 as BRILLIANT", brilliantCtx); sample("opera/31-brilliant-illustration", brilliantCtx)
        File("build").mkdirs(); File("build/golden-coach-games.md").writeText(sb.toString())
        dumpSamples("coach-mode-samples-games.json")
        assertEquals("unsupported claims:\n" + issues.take(20).joinToString("\n"), 0, issues.size)
    }

    /** Runs the dialog twice: solved straight away, and through every hint to the reveal. Returns "ask/try" kinds. */
    private fun dialogRuns(label: String, ctx: MoveContext): String {
        val c = coaches[2]
        val e = MoveExplainer(c).explain(ctx)
        val d1 = MomentDialog(ctx, e, c)
        var turn = d1.start()
        val asked = turn.step == DialogStep.ASK
        if (asked) {
            // "No threat" is never right: the dialog only asks about facts that exist.
            val wrong = d1.chip(MomentDialog.NONE)
            assertEquals("$label: a wrong answer keeps asking", DialogStep.ASK, wrong.step)
            assertTrue("$label: wrong answer gets a reason", wrong.feedback?.good == false && wrong.feedback!!.text.isNotBlank())
            val right = turn.chips.map { it.id }.firstOrNull { id -> id != MomentDialog.NONE && MomentDialog(ctx, e, c).select(id).step == DialogStep.TRY }
            assertTrue("$label: the ask has a right chip", right != null)
            turn = d1.select(right!!)
            assertEquals("$label: right answer moves to TRY", DialogStep.TRY, turn.step)
        }
        val target = d1.target
        if (target != null) {
            turn = d1.tried(TryResult(target, TryResult.Kind.BEST))
            assertEquals("$label: solved → EXPLAIN", DialogStep.EXPLAIN, turn.step)
            assertTrue("$label: explain has the explanation", turn.explanation != null)
        } else turn = d1.skip()
        var guard = 0
        while (turn.step != DialogStep.DONE && guard++ < 6) {
            turn = when (turn.step) {
                DialogStep.FOLLOW_UP -> if (turn.feedback == null) d1.chip(turn.chips.first().id) else d1.next()
                DialogStep.TRANSFER -> d1.chip(MomentDialog.DONE)
                else -> d1.next()
            }
        }
        assertEquals("$label: reaches DONE", DialogStep.DONE, turn.step)
        if (!asked && target != null) assertEquals("$label: solved at once = easy", Recall.EASY, d1.recall())

        // Reveal path: every hint, then the reveal.
        val d2 = MomentDialog(ctx, e, c)
        d2.start()
        if (asked) d2.skip() else {
            var level = 0
            while (d2.current.step == DialogStep.TRY && level < 6) { d2.hint(); level++ }
            assertEquals("$label: hints end in EXPLAIN", DialogStep.EXPLAIN, d2.current.step)
            assertEquals("$label: revealed = again", Recall.AGAIN, d2.recall())
        }
        return (if (asked) "ask" else "-") + "/" + (if (target != null) "try" else "-")
    }

    @Test
    fun verifierRejectsMutatedClaims() {
        val p = golden.first { it.s("id") == "P04-fork" }
        val m = analyse("P04-fork", p.s("fen_before_setup"), p["setup_move"]!!.jsonObject.s("uci"), null)[0]
        val ctx = context(m, Position.fromFen(p.s("fen_before_setup")).sideToMove)
        val c = coaches[2]
        val e = MoveExplainer(c).explain(ctx)
        assertTrue(ClaimVerifier.check(e, ctx.you).isEmpty())
        val s = e.rows.first { it.kind == RowKind.WHY }.sentences.first()
        val sq = Regex("[a-h][1-8]").find(s.text)!!.value
        val other = listOf("a1", "h8", "d4", "e5").first { it != sq && it !in e.grounds.values.flatMap { g -> g.squares } }
        val wrongClass = if (e.verdict == Verdict.BLUNDER) " نقلة خرافية." else " خطأ فادح."
        val mutations = listOf(
            s.copy(text = s.text.replace(sq, other)),
            s.copy(text = s.text + " وهاي شوكة."),
            s.copy(text = s.text + wrongClass),
            s.copy(text = s.text + " تخسر 7 نقاط."),
            s.copy(text = s.text + " العب Qh5."),
        )
        for (mu in mutations) assertTrue("mutation must fail: ${mu.text}", ClaimVerifier.check(mu, e.grounds, e.verdict, ctx.you).isNotEmpty())
    }

    @Test
    fun revealWordingSaysBetterMoveForErrorsInEnAndAr() {
        val p = golden.first { it.s("id") == "P04-fork" }
        val m = analyse("P04-fork", p.s("fen_before_setup"), p["setup_move"]!!.jsonObject.s("uci"), null)[0]
        val ctx = context(m, Position.fromFen(p.s("fen_before_setup")).sideToMove)
        val expected = listOf("The better move was ", "النقلة الأفضل كانت ", "النقلة الأحسن چانت ")
        for ((c, prefix) in coaches.zip(expected)) {
            val e = MoveExplainer(c).explain(ctx)
            val d = MomentDialog(ctx, e, c)
            val start = d.start()
            if (start.step == DialogStep.ASK) {
                val right = start.chips.map { it.id }.first { id -> id != MomentDialog.NONE && MomentDialog(ctx, e, c).select(id).step == DialogStep.TRY }
                d.select(right)
            }
            val rev = d.reveal()
            val msg = rev.feedback?.text.orEmpty()
            assertTrue("expected prefix '$prefix' in '$msg'", msg.startsWith(prefix))
        }
        // Positive (GREAT) moment still asks for the played move.
        val posCtx = ctx.copy(verdict = Verdict.GREAT)
        val posExpected = listOf("The move was ", "النقلة كانت ", "النقلة چانت ")
        for ((c, prefix) in coaches.zip(posExpected)) {
            val e = MoveExplainer(c).explain(posCtx)
            val d = MomentDialog(posCtx, e, c)
            d.start()
            val msg = d.reveal().feedback?.text.orEmpty()
            assertTrue("expected positive prefix '$prefix' in '$msg'", msg.startsWith(prefix))
        }
    }
}
