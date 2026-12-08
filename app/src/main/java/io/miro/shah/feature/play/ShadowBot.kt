package io.miro.shah.feature.play

import android.content.Context
import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.engine.SearchLimit
import io.miro.shah.core.engine.Strength
import io.miro.shah.feature.explorer.PopulationCell
import io.miro.shah.feature.explorer.PopulationExplorer
import io.miro.shah.feature.explorer.PopulationPosition
import io.miro.shah.feature.explorer.PopulationReply
import io.miro.shah.feature.explorer.PopulationSpeed
import io.miro.shah.feature.explorer.populationBands
import io.miro.shah.feature.prep.PrepGame
import io.miro.shah.feature.prep.replies
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * Configuration for playing an opponent's Shadow (BUILD-LIST P2 #19).
 *
 * The shadow plays [opponentSide] using three transparent tiers:
 * 1. Observed replies in the opponent's cached [games] (weighted by count).
 * 2. Offline Lichess [PopulationExplorer] band prior at [bandIndex] + [speed].
 * 3. Stockfish calibrated to [estimatedRating].
 */
data class ShadowOpponent(
    val username: String,
    val opponentSide: Side,
    val games: List<PrepGame>,
    val estimatedRating: Int,
    val bandIndex: Int = ratingToBandIndex(estimatedRating),
    val speed: PopulationSpeed = inferSpeed(games),
) {
    /** Standard ASCII PGN player tag ? localized to Arabic/English in UI via GameLabels.opponentName. */
    val pgnName: String get() = "$PGN_PREFIX$username"

    /** Number of cached games where this opponent actually played [opponentSide]. */
    val gamesForSide: Int get() = games.count { it.side == opponentSide }

    /** Human-readable Lichess rating band label for the band-prior tier (e.g. "1000-1200"). */
    val bandLabel: String get() = populationBands.getOrElse(bandIndex) { populationBands[3] }

    /** Calibrated Stockfish strength used for the engine fallback tier. */
    val strength: Strength get() = strengthForRating(estimatedRating)

    val searchLimit: SearchLimit get() = SearchLimit.MoveTime(350)

    fun forSide(side: Side): ShadowOpponent =
        if (side == opponentSide) this else copy(opponentSide = side)

    companion object {
        const val PGN_PREFIX = "Shadow: "
        const val DEFAULT_RATING = 1000

        fun fromCached(
            username: String,
            opponentSide: Side,
            games: List<PrepGame>,
            explicitRating: Int? = null,
        ): ShadowOpponent {
            val rating = medianRating(games) ?: explicitRating ?: DEFAULT_RATING
            return ShadowOpponent(
                username = username,
                opponentSide = opponentSide,
                games = games,
                estimatedRating = rating,
                bandIndex = ratingToBandIndex(rating),
                speed = inferSpeed(games),
            )
        }

        fun medianRating(games: List<PrepGame>): Int? {
            val ratings = games.mapNotNull { it.rating }.filter { it > 0 }.sorted()
            if (ratings.isEmpty()) return null
            val mid = ratings.size / 2
            return if (ratings.size % 2 == 0) {
                ((ratings[mid - 1] + ratings[mid]) / 2.0).roundToInt()
            } else {
                ratings[mid]
            }
        }

        /** Maps an estimated rating to its index in [populationBands]. */
        fun ratingToBandIndex(rating: Int): Int = when {
            rating < 400 -> 0
            rating < 600 -> 1
            rating < 800 -> 2
            rating < 1000 -> 3
            rating < 1200 -> 4
            rating < 1400 -> 5
            rating < 1600 -> 6
            rating < 1800 -> 7
            rating < 2000 -> 8
            else -> 9
        }.coerceIn(populationBands.indices)

        fun inferSpeed(games: List<PrepGame>): PopulationSpeed {
            val counts = games.mapNotNull { g ->
                when (g.speed?.lowercase()) {
                    "bullet" -> PopulationSpeed.BULLET
                    "blitz" -> PopulationSpeed.BLITZ
                    "rapid" -> PopulationSpeed.RAPID
                    else -> null
                }
            }.groupingBy { it }.eachCount()
            return counts.maxWithOrNull(
                compareBy<Map.Entry<PopulationSpeed, Int>> { it.value }.thenBy { it.key.ordinal },
            )?.key ?: PopulationSpeed.RAPID
        }

        fun strengthForRating(rating: Int): Strength = when {
            rating < 500 -> Strength.Skill(0)
            rating < 700 -> Strength.Skill(1)
            rating < 900 -> Strength.Skill(2)
            rating < 1050 -> Strength.Skill(4)
            rating < 1200 -> Strength.Skill(6)
            rating < Strength.MIN_ELO -> Strength.Skill(8)
            else -> Strength.Elo(rating.coerceIn(Strength.MIN_ELO, Strength.MAX_ELO))
        }
    }
}

/** Grounded, transparent provenance for each Shadow Bot move (R18/R20). */
sealed interface ShadowMoveSource {
    data class OpponentArchive(
        val username: String,
        val count: Int,
        val total: Int,
        val percent: Int,
    ) : ShadowMoveSource

    data class BandPrior(
        val bandLabel: String,
        val percent: Int,
        val games: Int,
    ) : ShadowMoveSource

    data class Engine(
        val estimatedRating: Int,
    ) : ShadowMoveSource
}

data class ShadowPickResult(
    val uci: String?,
    val source: ShadowMoveSource,
)

fun interface ShadowBandLookup {
    suspend fun lookup(cell: PopulationCell, position: Position): PopulationPosition?
}

/**
 * Pure, testable move picker for Shadow Bot (BUILD-LIST P2 #19).
 *
 * Priority:
 * 1. Opponent's observed replies in [ShadowOpponent.games] matching [ShadowOpponent.opponentSide]
 *    along [uciPath], weighted by observed game count.
 * 2. Offline Lichess [PopulationExplorer] band prior at [ShadowOpponent.bandIndex] + [ShadowOpponent.speed],
 *    weighted across the top legal replies.
 * 3. Engine fallback (`uci == null`), letting [PlayViewModel] call Stockfish calibrated to
 *    [ShadowOpponent.estimatedRating].
 */
class ShadowMovePicker(
    private val bandLookup: ShadowBandLookup? = null,
    private val random: Random = Random.Default,
) {
    suspend fun pick(
        opponent: ShadowOpponent,
        position: Position,
        uciPath: List<String>,
    ): ShadowPickResult {
        // 1. Opponent's observed archive (filtered to opponent's side & legal moves)
        val sideGames = opponent.games.filter { it.side == opponent.opponentSide }
        val observed = replies(sideGames, uciPath).filter { reply ->
            reply.count > 0 && Move.parse(reply.uci)?.let { position.isLegal(it) } == true
        }
        if (observed.isNotEmpty()) {
            val total = observed.sumOf { it.count }
            val chosen = weightedPick(observed, total.toLong()) { it.count.toLong() }
            val percent = (100.0 * chosen.count / total).roundToInt()
            return ShadowPickResult(
                uci = chosen.uci,
                source = ShadowMoveSource.OpponentArchive(
                    username = opponent.username,
                    count = chosen.count,
                    total = total,
                    percent = percent,
                ),
            )
        }

        // 2. Band prior (offline Lichess slice)
        val cell = PopulationCell(
            band = opponent.bandIndex.coerceIn(populationBands.indices),
            speed = opponent.speed,
        )
        val prior = bandLookup?.lookup(cell, position)
        if (prior != null && prior.games > 0) {
            val legalReplies = prior.replies
                .filter { it.games > 0 && position.isLegal(it.move) }
                .sortedWith(compareByDescending<PopulationReply> { it.games }.thenBy { it.move.uci })
                .take(TOP_BAND_REPLIES)
            if (legalReplies.isNotEmpty()) {
                val sampleWeight = legalReplies.sumOf { it.games.toLong() }
                val chosen = weightedPick(legalReplies, sampleWeight) { it.games.toLong() }
                val totalPosGames = prior.games.coerceAtLeast(sampleWeight.toInt())
                val percent = (100.0 * chosen.games / totalPosGames).roundToInt()
                return ShadowPickResult(
                    uci = chosen.move.uci,
                    source = ShadowMoveSource.BandPrior(
                        bandLabel = populationBands[cell.band],
                        percent = percent,
                        games = totalPosGames,
                    ),
                )
            }
        }

        // 3. Engine fallback
        return ShadowPickResult(
            uci = null,
            source = ShadowMoveSource.Engine(opponent.estimatedRating),
        )
    }

    private fun <T> weightedPick(items: List<T>, totalWeight: Long, weight: (T) -> Long): T {
        var ticket = random.nextLong(totalWeight)
        for (item in items) {
            ticket -= weight(item)
            if (ticket < 0L) return item
        }
        return items.last()
    }

    companion object {
        const val TOP_BAND_REPLIES = 5

        fun androidBandLookup(context: Context): ShadowBandLookup {
            val appContext = context.applicationContext
            return ShadowBandLookup { cell, position ->
                withContext(Dispatchers.IO) {
                    runCatching { PopulationExplorer.lookup(appContext, cell, position).position }.getOrNull()
                }
            }
        }
    }
}
