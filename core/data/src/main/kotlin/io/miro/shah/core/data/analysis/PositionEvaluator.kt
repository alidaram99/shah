package io.miro.shah.core.data.analysis

import io.miro.shah.core.analysis.Bound
import io.miro.shah.core.analysis.EngineEval
import io.miro.shah.core.analysis.PvLine
import io.miro.shah.core.analysis.Score
import io.miro.shah.core.engine.Engine
import io.miro.shah.core.engine.SearchLimit
import io.miro.shah.core.engine.Side as EngineSide
import io.miro.shah.core.engine.Bound as EngineBound
import io.miro.shah.core.engine.EngineEval as EngineResult
import io.miro.shah.core.engine.Score as EngineScore

/** Search settings of Shah's background analysis ("Analysis quality" in Settings maps onto these). */
data class AnalysisSettings(
    val depth: Int = 16,
    val multiPv: Int = 3,
    /** Wall-time cap per position so one hard position cannot stall the queue. */
    val maxTimeMs: Long = 4_000,
)

/**
 * The pipeline's engine boundary: one MultiPV search of a position, in `:core:analysis` terms (scores from White's
 * point of view). [identity] names the engine *and* the search settings; cached searches are reused only for the
 * same identity, and it is stored as the analysis' engine provenance.
 */
interface PositionEvaluator {
    suspend fun identity(): String
    suspend fun evaluate(fen: String): EngineEval
}

/** [PositionEvaluator] over the on-device Stockfish of `:core:engine`. */
class EnginePositionEvaluator(
    private val engine: Engine,
    private val settings: AnalysisSettings = AnalysisSettings(),
) : PositionEvaluator {
    override suspend fun identity(): String {
        engine.start()
        val id = engine.identity?.key ?: "unknown-engine"
        return "$id;d${settings.depth};mpv${settings.multiPv}"
    }

    override suspend fun evaluate(fen: String): EngineEval =
        EngineEvalMapper.toAnalysis(engine.analyse(fen, SearchLimit.Depth(settings.depth, settings.maxTimeMs), settings.multiPv))
}

/** `:core:engine` result → `:core:analysis` model (both already White's point of view). */
object EngineEvalMapper {
    fun toAnalysis(e: EngineResult): EngineEval = EngineEval(
        fen = e.fen,
        lines = e.lines.mapNotNull { l ->
            val score = when (val s = l.score) {
                is EngineScore.Cp -> Score.Cp(s.value)
                // "mate 0" = the searched position is already mate: GameAnalyzer reads that from the board.
                is EngineScore.Mate -> if (s.moves == 0) null else Score.Mate(if (s.winner == EngineSide.WHITE) s.moves else -s.moves)
            } ?: return@mapNotNull null
            if (l.moves.isEmpty()) return@mapNotNull null
            PvLine(
                multiPv = l.rank, score = score, pv = l.moves, depth = l.depth,
                bound = when (l.bound) { EngineBound.EXACT -> Bound.EXACT; EngineBound.LOWER -> Bound.LOWER; EngineBound.UPPER -> Bound.UPPER },
            )
        },
    )
}
