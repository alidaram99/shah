package io.miro.shah.core.coach.tools

import io.miro.shah.core.analysis.AnalysisOptions
import io.miro.shah.core.analysis.EngineEval
import io.miro.shah.core.analysis.EvalRequest
import io.miro.shah.core.analysis.Fact
import io.miro.shah.core.analysis.Finding
import io.miro.shah.core.analysis.FindingCertainty
import io.miro.shah.core.analysis.GameAnalyzer
import io.miro.shah.core.analysis.MoveAnalysis
import io.miro.shah.core.analysis.MoveClass
import io.miro.shah.core.analysis.Score
import io.miro.shah.core.analysis.Understanding
import io.miro.shah.core.analysis.VerifiedLine
import io.miro.shah.core.analysis.WinChance
import io.miro.shah.core.chess.FenResult
import io.miro.shah.core.chess.Game
import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Rules
import io.miro.shah.core.chess.SanResult
import io.miro.shah.core.chess.Side
import io.miro.shah.core.chess.Squares
import io.miro.shah.core.coach.ports.CoachEngine

/** Plain-words verdict on a position, from White's win chance. */
enum class Assessment { WHITE_WINNING, WHITE_CLEARLY_BETTER, WHITE_SLIGHTLY_BETTER, EQUAL, BLACK_SLIGHTLY_BETTER, BLACK_CLEARLY_BETTER, BLACK_WINNING;
    companion object {
        fun of(whiteWin: Double): Assessment = when {
            whiteWin >= 90 -> WHITE_WINNING
            whiteWin >= 70 -> WHITE_CLEARLY_BETTER
            whiteWin >= 57 -> WHITE_SLIGHTLY_BETTER
            whiteWin > 43 -> EQUAL
            whiteWin > 30 -> BLACK_SLIGHTLY_BETTER
            whiteWin > 10 -> BLACK_CLEARLY_BETTER
            else -> BLACK_WINNING
        }
    }
}

data class AnalysedLine(val rank: Int, val line: VerifiedLine, val score: Score)

data class PositionAnalysis(
    val position: Position,
    val lines: List<AnalysedLine>,
    val assessment: Assessment?,
    /** "checkmate" / "stalemate" when the game is over on the board. */
    val terminal: String?,
    /** Pieces that can be won right now, per side (board-verified). */
    val loose: Map<Side, List<String>>,
)

data class MoveExplanation(
    val fenBefore: String,
    val san: String,
    val uci: String,
    val side: Side,
    val analysis: MoveAnalysis?,
    /** Facts from the detectors (verified on the board; engine-confirmed when [engineChecked]). */
    val facts: List<Fact>,
    val findings: List<Finding>,
    val engineChecked: Boolean,
) {
    val moveClass: MoveClass? get() = analysis?.moveClass
}

class ChessFactsException(message: String) : Exception(message)

/**
 * The fact layer shared by the AI tools and the template coach: engine numbers and detector facts for a position
 * or a move. Nothing here invents a number — without an engine, there is no classification and no evaluation.
 */
class ChessFacts(private val engine: CoachEngine?, private val depth: Int = 18) {

    fun position(fen: String): Position = when (val r = Position.parseFen(fen.trim())) {
        is FenResult.Ok -> r.position
        is FenResult.Invalid -> throw ChessFactsException("invalid FEN: ${r.reason}")
    }

    /** Reads a move written in SAN ("Nf3") or UCI ("g1f3"); throws when it is not legal in [pos]. */
    fun move(pos: Position, text: String): Move {
        val t = text.trim()
        Move.parse(t)?.let { if (pos.isLegal(it)) return it }
        return when (val r = Rules.parseSan(pos, t)) {
            is SanResult.Ok -> r.move
            is SanResult.Illegal -> throw ChessFactsException("illegal move '$t' in this position: ${r.reason}")
        }
    }

    suspend fun analyse(fen: String, lines: Int = 3): PositionAnalysis {
        val pos = position(fen)
        val loose = Side.entries.associateWith { side ->
            Understanding.features(pos)[side].hanging.mapNotNull { sq -> pos[sq]?.let { "${it.kind.name.lowercase()} on ${Squares.name(sq)}" } }
        }
        val terminal = when { pos.isCheckmate -> "checkmate"; pos.isStalemate -> "stalemate"; else -> null }
        if (terminal != null) return PositionAnalysis(pos, emptyList(), null, terminal, loose)
        val eng = engine ?: throw ChessFactsException("the engine is not available")
        val eval = eng.evaluate(pos.fen, EvalRequest(multiPv = lines.coerceIn(1, 3), depth = depth)).sanitized(pos)
        val analysed = eval.lines.mapNotNull { l -> VerifiedLine.of(pos, l.pv.take(10))?.let { AnalysedLine(l.multiPv, it, l.score) } }
        val best = eval.best?.score
        return PositionAnalysis(pos, analysed, best?.let { Assessment.of(WinChance.white(it)) }, null, loose)
    }

    suspend fun explain(fen: String, moveText: String): MoveExplanation {
        val parent = position(fen)
        val move = move(parent, moveText)
        val child = Rules.play(parent, move)
        val san = Rules.san(parent, move)
        val eng = engine
        if (eng == null) {
            val facts = GameAnalyzer.explainError(parent, move, null, null)
            val findings = Understanding.move(parent, move).findings.filter { it.certainty == FindingCertainty.VERIFIED }
            return MoveExplanation(parent.fen, san, move.uci, parent.sideToMove, null, facts, top(findings), engineChecked = false)
        }
        val parentEval: EngineEval = eng.evaluate(parent.fen, EvalRequest(multiPv = 3, depth = depth))
        val childEval: EngineEval? = if (child.legalMoves().isEmpty()) null else eng.evaluate(child.fen, EvalRequest(multiPv = 1, depth = depth))
        val game = Game.fromUci(listOf(move.uci), parent.fen)
        val analysis = GameAnalyzer.analyze(game, listOf(parentEval, childEval), AnalysisOptions()).moves.single()
        val findings = Understanding.move(parent, move, parentEval.sanitized(parent), childEval?.sanitized(child)).findings
            .filter { it.certainty != FindingCertainty.INTERPRETATION }
        return MoveExplanation(parent.fen, san, move.uci, parent.sideToMove, analysis, analysis.facts, top(findings), engineChecked = true)
    }

    private fun top(f: List<Finding>) = f.sortedByDescending { it.weight }.take(6)
}
