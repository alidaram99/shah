package io.miro.shah.feature.review

import io.miro.shah.core.analysis.EngineFact
import io.miro.shah.core.analysis.Fact
import io.miro.shah.core.analysis.GameAnalyzer
import io.miro.shah.core.analysis.HangingPieceFact
import io.miro.shah.core.analysis.MissedThreatFact
import io.miro.shah.core.analysis.MoveClass
import io.miro.shah.core.analysis.Role
import io.miro.shah.core.analysis.SacrificeFact
import io.miro.shah.core.analysis.TacticFact
import io.miro.shah.core.analysis.Thresholds
import io.miro.shah.core.analysis.VerifiedLine
import io.miro.shah.core.analysis.WinChance
import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.Notation
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.coach.template.TemplateCoach
import io.miro.shah.core.data.analysis.EngineEvalMapper
import io.miro.shah.core.engine.Engine
import io.miro.shah.core.engine.EngineException
import io.miro.shah.core.engine.SearchLimit
import io.miro.shah.core.analysis.EngineEval as AnalysisEval

/** "18. Bd3" / "18... Nxe5" for one move. */
fun numberedMove(fenBefore: String, san: String): String =
    Notation.numbered(Position.fromFen(fenBefore), listOf(san))

/** Numbered SAN of a UCI line from [fen] (empty if the first move is illegal). */
fun numberedLine(fen: String, uci: List<String>): String {
    val start = Position.fromFen(fen)
    val san = Notation.sanLine(start, uci) ?: return ""
    return Notation.numbered(start, san)
}

/**
 * Which ply a SAN chip in coach text points at: the game move with the same SAN (check/annotation marks ignored)
 * nearest to [near]; null when the move is not part of the game (an alternative, a best line…) so the chip does nothing.
 */
fun plyForSan(plies: List<ReviewPly>, san: String, near: Int): Int? {
    fun bare(s: String) = s.trim().trimEnd('+', '#', '!', '?')
    val wanted = bare(san)
    return plies.filter { bare(it.san) == wanted }.minByOrNull { kotlin.math.abs(it.ply - near) }?.ply
}

fun sanOf(fen: String, uci: String): String? = runCatching { Position.fromFen(fen).uciToSan(uci) }.getOrNull()

fun MoveLabel.toMoveClass(): MoveClass? = when (this) {
    MoveLabel.BRILLIANT -> MoveClass.BRILLIANT
    MoveLabel.BEST -> MoveClass.BEST
    MoveLabel.EXCELLENT -> MoveClass.EXCELLENT
    MoveLabel.GOOD -> MoveClass.GOOD
    MoveLabel.INACCURACY -> MoveClass.INACCURACY
    MoveLabel.MISTAKE -> MoveClass.MISTAKE
    MoveLabel.MISS -> MoveClass.MISS
    MoveLabel.BLUNDER -> MoveClass.BLUNDER
    MoveLabel.GREAT -> MoveClass.GREAT
    MoveLabel.BOOK -> null
}

/** What the coach line under the board says about one move. All text comes from [TemplateCoach]. */
data class Explanation(
    val ply: Int,
    val moveText: String,
    val label: MoveLabel?,
    val labelSource: LabelSource?,
    /** Template-coach text (facts, then engine facts). Null when nothing is known about this move. */
    val body: String?,
    /** SAN of the engine's best move when it differs from the played move. */
    val bestSan: String?,
)

/**
 * Builds the explanation of a move from what was stored: the label (Shah or chesskey), verified facts and engine
 * numbers. Nothing is invented: a move without data gets no body.
 */
class ReviewExplainer(private val coach: TemplateCoach) {

    fun explain(p: ReviewPly, you: Side?): Explanation {
        val moveText = numberedMove(p.fenBefore, p.san)
        val bestFirst = p.bestUci ?: p.bestLine.firstOrNull()
        val bestSan = bestFirst?.takeIf { it != p.uci }?.let { sanOf(p.fenBefore, it) }
        val label = p.label ?: return Explanation(p.ply, moveText, null, null, null, null)
        val parts = ArrayList<String>()
        val main = p.facts.firstOrNull { it !is EngineFact }
        val cls = label.toMoveClass()
        if (label.isError) {
            if (main != null) parts += coach.fact(main, you, p.side)
            else if (cls != null) parts += coach.moveClass(cls)
            val engine = engineFact(p)
            if (engine != null) parts += coach.fact(if (main != null) engine.copy(loss = 0.0) else engine, you, p.side)
        } else {
            if (cls != null) parts += coach.moveClass(cls)
            val played = p.facts.firstOrNull { (it is TacticFact && it.role == Role.PLAYED) || it is SacrificeFact }
            if (played != null) parts += coach.fact(played, you, p.side)
        }
        val body = parts.filter { it.isNotBlank() }.joinToString(" ").ifBlank { null }
        return Explanation(p.ply, moveText, label, p.labelSource, body, bestSan.takeIf { label.isError })
    }

    /** Engine numbers as an [EngineFact] (best line + win chances), only when they were stored. */
    private fun engineFact(p: ReviewPly): EngineFact? {
        val start = Position.fromFen(p.fenBefore)
        val line = p.bestLine.ifEmpty { listOfNotNull(p.bestUci) }.takeIf { it.firstOrNull() != p.uci }
        val best = line?.let { VerifiedLine.of(start, it.take(1)) }
        val wb = p.winBest; val wp = p.winPlayed
        if (best == null && (wb == null || wp == null)) return null
        return EngineFact(
            winBest = wb ?: 0.0, winPlayed = wp ?: 0.0,
            loss = if (wb != null && wp != null) (wb - wp).coerceAtLeast(0.0) else 0.0,
            best = best, reply = null, bestScore = null, playedScore = null,
        )
    }

    /** Coach sentence for a fact (used by retry feedback and the summary card). */
    fun fact(f: Fact, you: Side?, mover: Side?): String = coach.fact(f, you, mover)
}

/**
 * Arrow roles on the review board (the UI maps them to the design system's arrow kinds). R17: [BEST] is always the
 * student's own best move, [OPPONENT_BEST] his opponent's best move / expected reply, [THREAT] the opponent's threat.
 * Every arrow comes from the engine or a rules-verified fact, never from an unverified claim.
 */
enum class ArrowRole { BEST, THREAT, PLAYED, OPPONENT_BEST;
    companion object {
        /** The role of a best-move arrow for [mover] when the student plays [me]. */
        fun bestFor(mover: Side, me: Side): ArrowRole = if (mover == me) BEST else OPPONENT_BEST
    }
}

data class ArrowSpec(val from: Int, val to: Int, val role: ArrowRole) {
    companion object {
        fun of(uci: String, role: ArrowRole): ArrowSpec? = Move.parse(uci)?.let { ArrowSpec(it.from, it.to, role) }
    }
}

/**
 * The opponent's verified threat after [p] (first move of the strongest rules-verified line the move allowed or
 * failed to stop). Facts only — no engine guess.
 */
fun threatAfter(p: ReviewPly): String? {
    val after = Position.fromFen(p.fenAfter)
    for (f in p.facts) {
        val uci = when (f) {
            is MissedThreatFact -> f.threat.line.uci.firstOrNull()
            is HangingPieceFact -> if (f.role == Role.ALLOWED) f.capture.uci.firstOrNull() else null
            is TacticFact -> if (f.role == Role.ALLOWED) f.line.uci.firstOrNull() else null
            else -> null
        }
        if (uci != null && after.isLegal(uci)) return uci
    }
    return null
}

/** The result of judging one try in "Try the best move". */
data class Judgement(
    val kind: Kind,
    /** The engine's best move in the start position (known or found now). */
    val bestUci: String?,
    /** The opponent's strongest answer to a wrong try (the refutation). */
    val replyUci: String? = null,
    /** Rules-verified facts explaining a wrong try (`GameAnalyzer.explainError`). */
    val facts: List<Fact> = emptyList(),
    /** Win-chance loss of the try against the best move (mover's view), when the engine measured it. */
    val loss: Double? = null,
) {
    enum class Kind {
        /** The best move (or a mate). */
        FOUND,
        /** Not the engine's first choice, but it keeps almost all of the advantage (≤ "excellent" loss). */
        ALSO_GOOD,
        /** Loses ground; [replyUci]/[facts] say why. */
        WRONG,
        /** Not the stored best move and the engine could not check it (no claim about why). */
        NOT_BEST_UNCHECKED,
    }
}

/**
 * Judges a try against the engine. Uses the stored best move when there is one; otherwise asks the engine.
 * Wrong tries get the engine's strongest reply and the rules-verified explanation of what it allows.
 */
class RetryJudge(
    private val engine: Engine?,
    private val limit: SearchLimit = SearchLimit.Depth(14, maxTimeMs = 1_500),
) {
    suspend fun bestMove(fen: String): String? {
        val e = engine ?: return null
        return try {
            val pos = Position.fromFen(fen)
            EngineEvalMapper.toAnalysis(e.analyse(fen, limit, multiPv = 1)).sanitized(pos).best?.firstMove
        } catch (_: EngineException) {
            null
        }
    }

    suspend fun bestLine(fen: String, maxPlies: Int = 6): List<String> {
        val e = engine ?: return emptyList()
        return try {
            val pos = Position.fromFen(fen)
            EngineEvalMapper.toAnalysis(e.analyse(fen, SearchLimit.Depth(16, maxTimeMs = 3_000), multiPv = 1))
                .sanitized(pos).best?.pv.orEmpty().take(maxPlies)
        } catch (_: EngineException) {
            emptyList()
        }
    }

    suspend fun judge(fenBefore: String, tried: String, storedBest: String?): Judgement {
        val parent = Position.fromFen(fenBefore)
        val mover = parent.sideToMove
        val child = parent.play(tried)
        if (tried == storedBest || child.isCheckmate) return Judgement(Judgement.Kind.FOUND, storedBest ?: tried)
        val e = engine ?: return Judgement(Judgement.Kind.NOT_BEST_UNCHECKED, storedBest)
        return try {
            val parentEval: AnalysisEval = EngineEvalMapper.toAnalysis(e.analyse(fenBefore, limit, multiPv = 3)).sanitized(parent)
            val best = storedBest ?: parentEval.best?.firstMove
            if (tried == best) return Judgement(Judgement.Kind.FOUND, best)
            val childEval: AnalysisEval? = if (child.legalMoves().isEmpty()) null
            else EngineEvalMapper.toAnalysis(e.analyse(child.fen, limit, multiPv = 1)).sanitized(child)
            val bestWin = parentEval.best?.score?.let { WinChance.forSide(it, mover) }
            val triedWin = when {
                childEval?.best != null -> WinChance.forSide(childEval.best!!.score, mover)
                child.legalMoves().isEmpty() -> 50.0 // stalemate
                else -> null
            }
            if (bestWin == null || triedWin == null) {
                return Judgement(Judgement.Kind.NOT_BEST_UNCHECKED, best)
            }
            val loss = (bestWin - triedWin).coerceAtLeast(0.0)
            if (loss <= Thresholds.EXCELLENT) {
                Judgement(Judgement.Kind.ALSO_GOOD, best, loss = loss)
            } else {
                val facts = runCatching { GameAnalyzer.explainError(parent, Move.parse(tried)!!, parentEval, childEval) }
                    .getOrDefault(emptyList())
                Judgement(Judgement.Kind.WRONG, best, childEval?.best?.firstMove, facts, loss)
            }
        } catch (_: EngineException) {
            Judgement(Judgement.Kind.NOT_BEST_UNCHECKED, storedBest)
        }
    }
}
