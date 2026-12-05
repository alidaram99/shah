package io.miro.shah.core.sources.lichess

import kotlinx.serialization.Serializable

/** Lichess rating groups of the `/lichess` explorer DB. Each value is the group's lower bound. */
enum class LichessRatingBand(val lowerBound: Int) {
    R0(0), R1000(1000), R1200(1200), R1400(1400), R1600(1600), R1800(1800), R2000(2000), R2200(2200), R2500(2500);

    /** Exclusive upper bound (null for the open-ended top band). */
    val upperBound: Int? get() = entries.getOrNull(ordinal + 1)?.lowerBound

    companion object {
        fun containing(rating: Int): LichessRatingBand = entries.last { rating >= it.lowerBound }

        /**
         * The band holding [lichessRating] plus [spread] neighbours each side — a "players at your level" sample.
         * Note: these are *Lichess* ratings; converting a Chess.com rating is the caller's (coach's) decision.
         */
        fun around(lichessRating: Int, spread: Int = 1): List<LichessRatingBand> {
            val i = containing(lichessRating).ordinal
            return entries.subList((i - spread).coerceAtLeast(0), (i + spread + 1).coerceAtMost(entries.size))
        }
    }
}

enum class LichessSpeed(val apiName: String) {
    ULTRA_BULLET("ultraBullet"), BULLET("bullet"), BLITZ("blitz"), RAPID("rapid"), CLASSICAL("classical"),
    CORRESPONDENCE("correspondence"),
}

/** Position to explore: a FEN and/or UCI moves played from it (or from the start position if [fen] is null). */
data class ExplorerPosition(val fen: String? = null, val playUci: List<String> = emptyList()) {
    companion object {
        val START = ExplorerPosition()
    }
}

@Serializable
data class ExplorerOpening(val eco: String, val name: String)

@Serializable
data class ExplorerPlayer(val name: String? = null, val rating: Int? = null)

@Serializable
data class ExplorerGame(
    val id: String,
    val uci: String? = null,
    /** "white", "black" or null for a draw. */
    val winner: String? = null,
    val speed: String? = null,
    val mode: String? = null,
    val white: ExplorerPlayer? = null,
    val black: ExplorerPlayer? = null,
    val year: Int? = null,
    val month: String? = null,
)

@Serializable
data class ExplorerMove(
    val uci: String,
    val san: String,
    val white: Long = 0,
    val draws: Long = 0,
    val black: Long = 0,
    /** Average rating of the players who played this move (absent in `/player`). */
    val averageRating: Int? = null,
    val opening: ExplorerOpening? = null,
    val game: ExplorerGame? = null,
) {
    val total: Long get() = white + draws + black
}

/** Response of `/masters` and `/lichess` (topGames/recentGames are empty when not requested). */
@Serializable
data class ExplorerResult(
    val white: Long = 0,
    val draws: Long = 0,
    val black: Long = 0,
    val moves: List<ExplorerMove> = emptyList(),
    val opening: ExplorerOpening? = null,
    val topGames: List<ExplorerGame> = emptyList(),
    val recentGames: List<ExplorerGame> = emptyList(),
    val history: List<ExplorerHistoryMonth> = emptyList(),
) {
    val total: Long get() = white + draws + black

    /** Per-move statistics with percentages — powers "how players at your level respond". */
    fun moveStats(): List<MoveStat> {
        val sumMoves = moves.sumOf { it.total }
        return moves.map { m ->
            MoveStat(
                uci = m.uci,
                san = m.san,
                games = m.total,
                playedPercent = pct(m.total, total.takeIf { it > 0 } ?: sumMoves),
                whitePercent = pct(m.white, m.total),
                drawPercent = pct(m.draws, m.total),
                blackPercent = pct(m.black, m.total),
                averageRating = m.averageRating,
                opening = m.opening,
            )
        }
    }
}

@Serializable
data class ExplorerHistoryMonth(val month: String, val white: Long = 0, val draws: Long = 0, val black: Long = 0)

/**
 * A move with shares in percent (0–100, one decimal is enough for UI). [playedPercent] is the share of games at
 * this position that continued with the move; the W/D/B shares are among games with the move.
 */
data class MoveStat(
    val uci: String,
    val san: String,
    val games: Long,
    val playedPercent: Double,
    val whitePercent: Double,
    val drawPercent: Double,
    val blackPercent: Double,
    val averageRating: Int?,
    val opening: ExplorerOpening?,
)

internal fun pct(part: Long, whole: Long): Double = if (whole <= 0) 0.0 else part * 100.0 / whole

/** Filters for the `/lichess` database. Null/empty = Lichess defaults (all speeds/ratings). */
data class LichessDbFilter(
    val speeds: Set<LichessSpeed> = emptySet(),
    val ratings: Set<LichessRatingBand> = emptySet(),
    /** "YYYY-MM" or "YYYY". */
    val since: String? = null,
    val until: String? = null,
    val moves: Int? = null,
    val topGames: Int? = 0,
    val recentGames: Int? = 0,
    val history: Boolean = false,
)

/** Filters for `/masters`. */
data class MastersFilter(
    val since: String? = null,
    val until: String? = null,
    val moves: Int? = null,
    val topGames: Int? = 0,
)
