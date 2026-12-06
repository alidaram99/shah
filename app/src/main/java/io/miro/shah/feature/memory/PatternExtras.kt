package io.miro.shah.feature.memory

import io.miro.shah.core.data.db.AnalysisEntity
import io.miro.shah.core.data.db.GameEntity
import io.miro.shah.core.data.db.MoveEntity
import io.miro.shah.core.data.learning.PatternKeys
import io.miro.shah.core.data.learning.PlayerModelBuilder

/** "What it looks like": one real move of the player's that shows the pattern, and where to find it. */
data class ExampleMove(
    val gameKey: String,
    val opponent: String?,
    /** 1-based ply of the played move. */
    val ply: Int,
    val san: String?,
    /** Position before the move. */
    val fen: String,
    val playedUci: String,
    val bestUci: String?,
)

/** M2 extras that need the stored moves: the example position and the per-game series for the sparkline. */
data class PatternExtras(
    val example: ExampleMove?,
    /** Occurrences of the pattern per game, oldest → newest, over the last [SERIES_GAMES] pattern games. */
    val series: List<Int>,
) {
    companion object {
        const val SERIES_GAMES = 20
        val NONE = PatternExtras(null, emptyList())
    }
}

object PatternExtrasBuilder {
    /**
     * [games] must already be the studied games. Uses the same one-analysis-per-game rule as the player model, so the
     * counts here are the counts the model reports.
     */
    fun build(pattern: String, games: List<GameEntity>, analyses: List<AnalysisEntity>, ownerMoves: List<MoveEntity>): PatternExtras {
        val pg = PlayerModelBuilder.patternGames(games, analyses) // newest first
        if (pg.isEmpty()) return PatternExtras.NONE
        val analysisToGame = pg.associate { it.second.id to it.first }
        val hits = ownerMoves.filter { it.analysisId in analysisToGame && pattern in PatternKeys.of(it) }
        val perGame = hits.groupBy { analysisToGame.getValue(it.analysisId).key }
        val series = pg.take(PatternExtras.SERIES_GAMES).reversed().map { (g, _) -> perGame[g.key]?.size ?: 0 }
        val example = pg.firstNotNullOfOrNull { (g, _) ->
            perGame[g.key]?.filter { it.fenBefore != null && it.uci != null }?.minByOrNull { it.ply }?.let { m ->
                ExampleMove(g.key, opponentOf(g), m.ply, m.san, m.fenBefore!!, m.uci!!, m.bestUci?.takeIf { it != m.uci })
            }
        }
        return PatternExtras(example, series)
    }

    fun opponentOf(g: GameEntity): String? = if (g.myColor == "white") g.black else if (g.myColor == "black") g.white else null
}
