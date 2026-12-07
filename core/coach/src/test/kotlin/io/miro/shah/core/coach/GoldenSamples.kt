package io.miro.shah.core.coach

import io.miro.shah.core.analysis.Bound
import io.miro.shah.core.analysis.EngineEval
import io.miro.shah.core.analysis.GameAnalyzer
import io.miro.shah.core.analysis.MoveAnalysis
import io.miro.shah.core.analysis.PvLine
import io.miro.shah.core.analysis.Sacrifice
import io.miro.shah.core.analysis.Score
import io.miro.shah.core.chess.Game
import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.coach.coachmode.MoveContext
import io.miro.shah.core.coach.coachmode.Verdict
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Real moves with recorded Stockfish output (the golden set: 34 Lichess CC0 puzzles with setup, solution, a decoy
 * try and loss-band moves, plus every move of the Legal and Opera games), run through the real [GameAnalyzer].
 * One [Sample] per analysed move; [you] is set from the mover so both perspectives can be built.
 */
object GoldenSamples {
    data class Sample(val id: String, val move: MoveAnalysis, val ctx: MoveContext)

    private val json = Json { ignoreUnknownKeys = true }
    private fun res(path: String) = requireNotNull(GoldenSamples::class.java.classLoader!!.getResource(path)) { "missing $path" }.readText()
    private fun JsonObject.s(k: String) = this[k]!!.jsonPrimitive.contentOrNull!!
    private fun String.key() = split(' ').take(4).joinToString(" ")

    private val golden by lazy { json.parseToJsonElement(res("golden/coach-golden.json")).jsonObject["positions"]!!.jsonArray.map { it.jsonObject } }
    private val engineRoot by lazy { json.parseToJsonElement(res("golden/golden-engine.json")).jsonObject }
    private val engine by lazy { engineRoot["positions"]!!.jsonArray.map { it.jsonObject }.associateBy { it.s("id") } }
    private val bands by lazy { json.parseToJsonElement(res("golden/golden-bands.json")).jsonObject["positions"]!!.jsonObject }

    private fun evalOf(e: JsonObject): Pair<String, EngineEval> = e.s("fen").key() to EngineEval(e.s("fen"), e["lines"]!!.jsonArray.map { it.jsonObject }.map { l ->
        val score = l["mate"]?.let { Score.Mate(it.jsonPrimitive.int) } ?: Score.Cp(l["cp"]!!.jsonPrimitive.int)
        PvLine(l["multiPv"]!!.jsonPrimitive.int, score, l["pv"]!!.jsonArray.map { it.jsonPrimitive.contentOrNull!! }, l["depth"]!!.jsonPrimitive.int, Bound.EXACT)
    })

    private fun evalsOf(id: String): Map<String, EngineEval> = engine[id]!!["evals"]!!.jsonArray.map { evalOf(it.jsonObject) }.toMap()

    private fun analyse(ev: Map<String, EngineEval>, start: String, moves: List<String>): List<MoveAnalysis> {
        val game = Game.fromUci(moves, start)
        return GameAnalyzer.analyze(game, game.positions().map { ev[it.fen.key()] }).moves
    }

    fun context(m: MoveAnalysis, you: Side?, verdict: Verdict? = null, opening: String? = null) = MoveContext(
        fenBefore = m.fenBefore, uci = m.uci,
        verdict = verdict ?: m.moveClass?.let { Verdict.of(it) }?.let { if (m.forced) Verdict.FORCED else it },
        facts = m.facts + listOfNotNull(m.engine), bestLine = m.engine?.best?.uci.orEmpty(), winBest = m.winBest, winPlayed = m.winPlayed,
        you = you, opening = opening, spentMs = m.spentMs,
    )

    /** Every golden move, [you] = the mover (Ali's own move). */
    val all: List<Sample> by lazy {
        val out = ArrayList<Sample>()
        for (p in golden) {
            if (p["fen_before_setup"] == null) continue
            val id = p.s("id")
            if (engine[id] == null) continue
            val start = p.s("fen_before_setup")
            val setup = p["setup_move"]!!.jsonObject.s("uci")
            val sol = p["solution"]!!.jsonObject["uci"]!!.jsonArray.first().jsonPrimitive.contentOrNull!!
            val ev = evalsOf(id)
            val ms = analyse(ev, start, listOf(setup, sol))
            out += Sample("$id/setup", ms[0], context(ms[0], ms[0].side))
            out += Sample("$id/solution", ms[1], context(ms[1], ms[1].side))
            engine[id]!!["decoy"]?.jsonPrimitive?.contentOrNull?.let { d ->
                val m = analyse(ev, start, listOf(setup, d))[1]
                out += Sample("$id/decoy", m, context(m, m.side))
            }
            for (b in bands[id]?.jsonArray.orEmpty().map { it.jsonObject }) {
                val m = analyse(ev + evalOf(b["eval"]!!.jsonObject), start, listOf(setup, b.s("uci")))[1]
                out += Sample("$id/band-${b.s("band").lowercase()}", m, context(m, m.side))
            }
        }
        val games = engineRoot["games"]!!.jsonObject
        for (name in listOf("legal", "opera")) {
            val g = games[name]!!.jsonObject
            val ev = g["evals"]!!.jsonArray.map { evalOf(it.jsonObject) }.toMap()
            val ms = analyse(ev, Position.START.fen, g["uci"]!!.jsonArray.map { it.jsonPrimitive.contentOrNull!! })
            for (m in ms) out += Sample("$name/${m.ply}", m, context(m, m.side))
            if (name == "legal") {
                // BOOK reaches the coach through imported labels: 2. Nf3 as an imported BOOK move.
                out += Sample("legal/3-book", ms[2], context(ms[2], ms[2].side, Verdict.BOOK, "King's Knight Opening"))
            } else {
                // BRILLIANT: Shah labels 16. Qb8+ BEST (already decided); the BRILLIANT path with its verified sacrifice.
                val qb8 = ms.first { it.san == "Qb8+" }
                val sac = Sacrifice.detect(Position.fromFen(qb8.fenBefore), Move.parse(qb8.uci)!!, listOf(qb8.uci) + qb8.engine!!.reply!!.uci)!!
                out += Sample("opera/31-brilliant", qb8, context(qb8, qb8.side, Verdict.BRILLIANT).let { it.copy(facts = it.facts + sac) })
            }
        }
        out
    }

    /** The ten classes of R6, first sample of each (most facts first, so the audit shows the richest case we have). */
    val classes = listOf(Verdict.BRILLIANT, Verdict.GREAT, Verdict.BEST, Verdict.EXCELLENT, Verdict.GOOD, Verdict.BOOK,
        Verdict.INACCURACY, Verdict.MISTAKE, Verdict.MISS, Verdict.BLUNDER)

    fun firstOf(v: Verdict): Sample? = all.firstOrNull { it.ctx.verdict == v }
}
