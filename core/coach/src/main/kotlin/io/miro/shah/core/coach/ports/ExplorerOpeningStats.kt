package io.miro.shah.core.coach.ports

import io.miro.shah.core.sources.http.SourceResult
import io.miro.shah.core.sources.lichess.ExplorerPosition
import io.miro.shah.core.sources.lichess.ExplorerResult
import io.miro.shah.core.sources.lichess.LichessDbFilter
import io.miro.shah.core.sources.lichess.LichessRatingBand
import io.miro.shah.core.sources.lichess.LichessSpeed
import io.miro.shah.core.sources.lichess.OpeningExplorerClient

/**
 * [OpeningStatsProvider] over the Lichess opening explorer (`:core:sources`). With a Lichess token it asks the
 * Lichess database for players around the given rating (rapid + blitz); without a token, or when that endpoint
 * answers 401, it falls back to the masters database (anonymous today, NOTES-sources.md) and says so.
 */
class ExplorerOpeningStats(
    private val client: OpeningExplorerClient,
    private val hasLichessToken: () -> Boolean,
    private val speeds: Set<LichessSpeed> = setOf(LichessSpeed.RAPID, LichessSpeed.BLITZ),
) : OpeningStatsProvider {
    override suspend fun stats(fen: String, lichessRating: Int?): OpeningResult {
        val position = ExplorerPosition(fen = fen)
        if (lichessRating != null && hasLichessToken()) {
            val bands = LichessRatingBand.around(lichessRating)
            when (val r = client.lichess(position, LichessDbFilter(speeds = speeds, ratings = bands.toSet()))) {
                is SourceResult.Success -> return OpeningResult.Ok(convert(r.value, OpeningSource.LICHESS_PLAYERS, range(bands)))
                is SourceResult.Unauthorized -> Unit // token rejected: masters below
                is SourceResult.RateLimited -> return OpeningResult.Unavailable("explorer busy, try again in a minute")
                else -> Unit
            }
        }
        return when (val m = client.masters(position)) {
            is SourceResult.Success -> OpeningResult.Ok(convert(m.value, OpeningSource.MASTERS, null))
            is SourceResult.RateLimited -> OpeningResult.Unavailable("explorer busy, try again in a minute")
            is SourceResult.Failure -> OpeningResult.Unavailable("explorer unreachable")
            else -> OpeningResult.Unavailable("no explorer data")
        }
    }

    private fun range(bands: List<LichessRatingBand>): String {
        val lo = bands.minOf { it.lowerBound }
        val hi = bands.maxBy { it.lowerBound }.upperBound
        return if (hi == null) "$lo+" else "$lo-${hi - 1}"
    }

    private fun convert(r: ExplorerResult, source: OpeningSource, range: String?) = OpeningStats(
        source = source,
        ratingRange = range,
        totalGames = r.total,
        openingName = r.opening?.name,
        moves = r.moveStats().map {
            OpeningMoveStat(it.uci, it.san, it.games, it.playedPercent, it.whitePercent, it.drawPercent, it.blackPercent)
        },
    )
}
