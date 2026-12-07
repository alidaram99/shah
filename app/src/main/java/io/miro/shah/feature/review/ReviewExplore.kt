package io.miro.shah.feature.review

import io.miro.shah.core.analysis.AnalysisOptions
import io.miro.shah.core.analysis.GameAnalyzer
import io.miro.shah.core.analysis.MoveAnalysis
import io.miro.shah.core.analysis.Score
import io.miro.shah.core.analysis.Thresholds
import io.miro.shah.core.analysis.WinChance
import io.miro.shah.core.chess.Game
import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Rules
import io.miro.shah.core.chess.Side
import io.miro.shah.core.coach.coachmode.MoveContext
import io.miro.shah.core.coach.coachmode.MoveExplainer
import io.miro.shah.core.coach.coachmode.MoveExplanation
import io.miro.shah.core.coach.coachmode.Threats
import io.miro.shah.core.coach.coachmode.Verdict
import io.miro.shah.core.data.analysis.EngineEvalMapper
import io.miro.shah.core.designsystem.components.Evaluation
import io.miro.shah.core.engine.Engine
import io.miro.shah.core.engine.EngineException
import io.miro.shah.core.engine.SearchLimit
import io.miro.shah.feature.anyColourMove
import io.miro.shah.core.analysis.EngineEval as AnalysisEval
import io.miro.shah.feature.variation.Row
import io.miro.shah.feature.variation.VariationTree

/**
 * R15 free exploration: one move of a variation the student plays on the board, for EITHER side. [label] and
 * [explanation] arrive when the engine has judged it (same classifier as the game analysis, R6); null = not yet.
 */
data class VarMove(
    val uci: String,
    val san: String,
    /** The position it was played in (with the turn passed when [passed]). */
    val fenBefore: String,
    val fenAfter: String,
    val label: MoveLabel? = null,
    val explanation: MoveExplanation? = null,
    /** Played out of turn: the other side did nothing first. */
    val passed: Boolean = false,
) {
    val move: Move get() = Move.parse(uci)!!
    val side: Side get() = Position.fromFen(fenBefore).sideToMove
}

/**
 * A free variation branching off the game (the game itself is never changed). [anchor] is the main-line index to
 * return to ("back to the game"); [startFen] the position the variation starts from (a game position, or a position
 * of a shown line); [cursor] 0 = the start position, i = after move i.
 */
data class Variation(
    val anchor: Int,
    val startFen: String,
    val moves: List<VarMove>,
    val cursor: Int,
    /** Kept separate from the legacy current-path fields so old callers remain source-compatible. */
    val tree: VariationTree<VarMove>? = null,
) {
    val model: VariationTree<VarMove> get() = tree ?: VariationTree.fromLine(moves, cursor)
    val fen: String get() = model.current.move?.fenAfter ?: startFen
    val current: VarMove? get() = model.current.move
    val lastMove: Move? get() = current?.move
    val atStart: Boolean get() = model.currentId == VariationTree.ROOT_ID
    val atEnd: Boolean get() = model.current.children.isEmpty()

    fun rows(): List<Row<VarMove>> = model.rows()

    private fun withModel(next: VariationTree<VarMove>): Variation = copy(
        moves = next.continuationNodeIds().mapNotNull { next.nodes.getValue(it).move },
        cursor = next.currentDepth, tree = next,
    )

    /**
     * Plays [uci] at the cursor, a move of either colour ([anyColourMove]): the same move as the next one of the
     * variation just steps into it; a different move replaces the rest of the variation from here (a new branch).
     * Null when the move is legal for neither colour.
     */
    fun play(uci: String): Variation? {
        val (from, _, passed) = anyColourMove(Position.fromFen(fen), uci) ?: return null
        val m = VarMove(uci, from.uciToSan(uci), from.fen, from.play(uci).fen, passed = passed)
        return withModel(model.play(m) { a, b -> a.uci == b.uci && a.passed == b.passed })
    }

    fun withLabel(label: MoveLabel): Variation =
        withModel(model.mapNodeMove(model.currentId) { it.copy(label = it.label ?: label) })

    fun step(delta: Int): Variation = withModel(model.step(delta))

    fun selectNode(id: Int): Variation = withModel(model.select(id))
    fun selectCursor(cursor: Int): Variation {
        val ids = model.continuationNodeIds()
        return withModel(model.select(ids.getOrNull(cursor - 1) ?: VariationTree.ROOT_ID))
    }

    /**
     * Takes the judgements of [judged], an older snapshot of this variation, node by node. Moves played and the
     * node selected while the engine was still working stay as they are.
     */
    fun withJudgements(judged: Variation): Variation {
        if (anchor != judged.anchor || startFen != judged.startFen) return this
        var next = model
        for ((id, node) in judged.model.nodes) {
            val theirs = node.move ?: continue
            val mine = next.nodes[id]?.move ?: continue
            if (mine.uci == theirs.uci && mine.fenBefore == theirs.fenBefore) next = next.mapNodeMove(id) { theirs }
        }
        return withModel(next)
    }

    fun mapMoves(transform: (VarMove) -> VarMove): Variation {
        val next = model.mapMoves(transform)
        return withModel(next)
    }

    companion object {
        /** A new variation from [startFen] starting with [uci] (null when illegal). */
        fun start(anchor: Int, startFen: String, uci: String): Variation? = Variation(anchor, startFen, emptyList(), 0).play(uci)
    }
}

/**
 * The game position [v] leaves from, for "your line after …". A try inside a question starts before the move on screen,
 * so this can be earlier than [Variation.anchor] (where "back to the game" returns).
 */
fun ReviewGame.branchIndex(v: Variation): Int = (v.anchor downTo 0).firstOrNull { fenAt(it) == v.startFen } ?: v.anchor

/** What the engine said about one position of a variation (live, cached by FEN). */
data class PositionEval(
    val fen: String,
    /** For the eval bar (White's view); null when the engine could not search. */
    val evaluation: Evaluation?,
    /** The engine's best move for the side to move (UCI, legal-checked). */
    val bestUci: String?,
    /** The engine's best line (UCI, legal prefix). */
    val bestLine: List<String> = emptyList(),
    /**
     * What the side NOT to move threatens (null-move pass), only when that threat is verified: the engine's threat
     * pass gains at least a mistake's worth of win chance, or a rules-verified tactic ([Threats.before]).
     */
    val threatUci: String? = null,
    /** The full engine record (for the classifier). */
    val record: AnalysisEval? = null,
)

/**
 * The live engine behind free exploration: evaluates a position (MultiPV 3, the same mapping as the analysis
 * pipeline) and its threat. Never invents: without an engine (or on an engine error) it returns no evaluation.
 */
class ExploreEngine(
    private val engine: Engine?,
    private val limit: SearchLimit = SearchLimit.Depth(14, maxTimeMs = 1_500),
) {
    suspend fun evaluate(fen: String, threatFor: Side?): PositionEval {
        val pos = Position.fromFen(fen)
        if (pos.legalMoves().isEmpty()) {
            val ev = if (pos.isCheckmate) Evaluation.Mate(if (pos.sideToMove == Side.WHITE) -1 else 1) else Evaluation.Cp(0)
            return PositionEval(fen, ev, null)
        }
        val e = engine ?: return PositionEval(fen, null, null, threatUci = rulesThreat(pos, threatFor))
        return try {
            val record = EngineEvalMapper.toAnalysis(e.analyse(fen, limit, multiPv = 3)).sanitized(pos)
            val best = record.best
            val line = best?.pv?.let { ReviewBuilder.legalPrefix(pos, it) }.orEmpty()
            val threat = if (threatFor != null && pos.sideToMove != threatFor) engineThreat(e, pos, best?.score, threatFor) ?: rulesThreat(pos, threatFor) else null
            PositionEval(fen, best?.score?.toEvaluation(), line.firstOrNull(), line.take(8), threat, record)
        } catch (_: EngineException) {
            PositionEval(fen, null, null, threatUci = rulesThreat(pos, threatFor))
        }
    }

    /** The engine's threat pass: kept only when it would gain the threatening side at least a mistake's worth. */
    private suspend fun engineThreat(e: Engine, pos: Position, now: Score?, threatSide: Side): String? {
        if (pos.inCheck || now == null) return null
        val passed = Rules.nullMove(pos) ?: return null
        val t = runCatching { e.threat(pos.fen, limit) }.getOrNull() ?: return null
        val rec = EngineEvalMapper.toAnalysis(t).sanitized(passed)
        val first = rec.best?.firstMove?.takeIf { passed.isLegal(it) } ?: return null
        val gain = WinChance.forSide(rec.best!!.score, threatSide) - WinChance.forSide(now, threatSide)
        return first.takeIf { gain >= Thresholds.MISTAKE }
    }

    /** A rules-verified threat (mate in one, or a board-proven gain) of [threatSide], when it is not to move. */
    private fun rulesThreat(pos: Position, threatSide: Side?): String? {
        if (threatSide == null || pos.sideToMove == threatSide) return null
        val t = runCatching { Threats.before(pos) }.getOrNull() ?: return null
        return t.line.uci.firstOrNull()?.takeIf { t.side == threatSide }
    }
}

fun Score.toEvaluation(): Evaluation = when (this) {
    is Score.Cp -> Evaluation.Cp(white)
    is Score.Mate -> Evaluation.Mate(white)
}

/**
 * Judges every move of a variation with the game's own analyzer ([GameAnalyzer], R6: the same classes, facts and
 * thresholds as the stored review) and explains it with the coach-mode explainer, addressed to [you] (R16: a move
 * the student tries for his opponent's side is "your opponent", never "you").
 */
object VariationJudge {
    fun judge(v: Variation, evals: Map<String, PositionEval>, you: Side, explainer: MoveExplainer): Variation {
        var next = v.model
        for (row in v.rows()) {
            val path = v.model.pathNodes(row.node.id).mapNotNull { it.move }
            val judged = legalSegments(path).flatMap { judgeSegment(it, evals, you, explainer) }
            val move = judged.lastOrNull() ?: continue
            val old = next.nodes[row.node.id] ?: continue
            next = next.copy(nodes = next.nodes + (row.node.id to old.copy(move = move)))
        }
        return v.copy(tree = next, moves = next.continuationNodeIds().mapNotNull { next.nodes.getValue(it).move }, cursor = next.currentDepth)
    }

    /** The line cut before every passed turn: each part is a legal game of its own. */
    fun legalSegments(moves: List<VarMove>): List<List<VarMove>> {
        val out = ArrayList<ArrayList<VarMove>>()
        for (m in moves) {
            if (out.isEmpty() || m.passed) out.add(ArrayList())
            out.last().add(m)
        }
        return out
    }

    private fun judgeSegment(moves: List<VarMove>, evals: Map<String, PositionEval>, you: Side, explainer: MoveExplainer): List<VarMove> {
        val start = moves.first().fenBefore
        val game = runCatching { Game.fromUci(moves.map { it.uci }, start) }.getOrNull() ?: return moves
        val records = (listOf(start) + moves.map { it.fenAfter }).map { evals[it]?.record }
        val analysis = runCatching { GameAnalyzer.analyze(game, records, AnalysisOptions()) }.getOrNull() ?: return moves
        return moves.mapIndexed { i, m ->
            if (m.label != null && m.explanation != null) return@mapIndexed m
            val a = analysis.moves.getOrNull(i) ?: return@mapIndexed m
            val cls = a.moveClass ?: return@mapIndexed m
            val label = when {
                a.forced -> MoveLabel.BEST
                else -> cls.toLabel()
            }
            m.copy(label = label, explanation = runCatching { explainer.explain(context(a, you)) }.getOrNull())
        }
    }

    private fun context(a: MoveAnalysis, you: Side): MoveContext {
        val verdict = if (a.forced) Verdict.FORCED else Verdict.of(a.moveClass!!)
        val facts = a.facts + listOfNotNull(a.engine)
        return MoveContext(
            fenBefore = a.fenBefore, uci = a.uci, verdict = verdict, facts = facts,
            bestLine = a.engine?.best?.uci.orEmpty(), winBest = a.winBest, winPlayed = a.winPlayed, you = you,
        )
    }

    private fun io.miro.shah.core.analysis.MoveClass.toLabel(): MoveLabel = when (this) {
        io.miro.shah.core.analysis.MoveClass.BRILLIANT -> MoveLabel.BRILLIANT
        io.miro.shah.core.analysis.MoveClass.GREAT -> MoveLabel.GREAT
        io.miro.shah.core.analysis.MoveClass.BEST -> MoveLabel.BEST
        io.miro.shah.core.analysis.MoveClass.EXCELLENT -> MoveLabel.EXCELLENT
        io.miro.shah.core.analysis.MoveClass.GOOD -> MoveLabel.GOOD
        io.miro.shah.core.analysis.MoveClass.INACCURACY -> MoveLabel.INACCURACY
        io.miro.shah.core.analysis.MoveClass.MISTAKE -> MoveLabel.MISTAKE
        io.miro.shah.core.analysis.MoveClass.MISS -> MoveLabel.MISS
        io.miro.shah.core.analysis.MoveClass.BLUNDER -> MoveLabel.BLUNDER
    }
}
