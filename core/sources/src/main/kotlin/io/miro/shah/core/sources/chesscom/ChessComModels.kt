package io.miro.shah.core.sources.chesscom

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** `GET /pub/player/{username}` (subset of fields; all optional except identity). */
@Serializable
data class ChessComProfile(
    @SerialName("player_id") val playerId: Long,
    val username: String,
    val name: String? = null,
    val title: String? = null,
    val url: String? = null,
    val avatar: String? = null,
    /** API URL of the country, e.g. `https://api.chess.com/pub/country/US`. */
    val country: String? = null,
    val status: String? = null,
    val league: String? = null,
    val followers: Int? = null,
    val joined: Long? = null,
    @SerialName("last_online") val lastOnline: Long? = null,
) {
    /** ISO code at the end of [country], e.g. "US". */
    val countryCode: String? get() = country?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
}

/** Time classes of standard chess as named by Chess.com (`time_class` and `chess_<class>` stat keys). */
enum class TimeClass(val apiName: String) {
    BULLET("bullet"), BLITZ("blitz"), RAPID("rapid"), DAILY("daily");

    companion object {
        fun fromApi(name: String?): TimeClass? = entries.firstOrNull { it.apiName == name }
    }
}

@Serializable
data class RatingPoint(val rating: Int, val date: Long? = null, val rd: Int? = null, val game: String? = null)

@Serializable
data class WinLossRecord(
    val win: Int = 0,
    val loss: Int = 0,
    val draw: Int = 0,
    @SerialName("time_per_move") val timePerMove: Int? = null,
    @SerialName("timeout_percent") val timeoutPercent: Double? = null,
) {
    val games: Int get() = win + loss + draw
}

/** One `chess_*` block of `/stats`. */
@Serializable
data class RatingStats(val last: RatingPoint? = null, val best: RatingPoint? = null, val record: WinLossRecord? = null)

@Serializable
data class HighLow(val highest: RatingPoint? = null, val lowest: RatingPoint? = null)

/** `GET /pub/player/{username}/stats` → ratings per time class. */
data class ChessComStats(
    /** Standard chess per time class (`chess_bullet`, `chess_blitz`, `chess_rapid`, `chess_daily`). */
    val ratings: Map<TimeClass, RatingStats>,
    /** Every block keyed exactly as in the API (also `chess960_daily`, …) for anything not modelled above. */
    val otherRatings: Map<String, RatingStats>,
    val tactics: HighLow? = null,
    val fide: Int? = null,
) {
    fun current(timeClass: TimeClass): Int? = ratings[timeClass]?.last?.rating
}

/** One month in `/games/archives`. */
data class ArchiveMonth(val year: Int, val month: Int, val url: String) : Comparable<ArchiveMonth> {
    /** "YYYY/MM", as used in the API path. */
    val key: String get() = "${year.toString().padStart(4, '0')}/${month.toString().padStart(2, '0')}"
    override fun compareTo(other: ArchiveMonth): Int = compareValuesBy(this, other, { it.year }, { it.month })
}

@Serializable
data class ChessComSide(
    val username: String,
    val rating: Int? = null,
    /** Chess.com result code: win, checkmated, resigned, timeout, agreed, repetition, stalemate, … */
    val result: String? = null,
    val uuid: String? = null,
    @SerialName("@id") val apiUrl: String? = null,
)

@Serializable
data class Accuracies(val white: Double? = null, val black: Double? = null)

/** One row of `GET /pub/player/{username}/games/{YYYY}/{MM}`. Raw PGN is kept intact for `:core:chess`. */
@Serializable
data class ChessComGame(
    val url: String? = null,
    val uuid: String? = null,
    val pgn: String? = null,
    @SerialName("time_control") val timeControl: String? = null,
    @SerialName("time_class") val timeClassRaw: String? = null,
    val rated: Boolean? = null,
    val rules: String = "chess",
    @SerialName("end_time") val endTime: Long? = null,
    @SerialName("start_time") val startTime: Long? = null,
    val white: ChessComSide,
    val black: ChessComSide,
    /** Present only when someone ran Game Review on the game. */
    val accuracies: Accuracies? = null,
    /** Chess.com opening page URL (e.g. …/openings/Italian-Game…). */
    val eco: String? = null,
    @SerialName("initial_setup") val initialSetup: String? = null,
    val fen: String? = null,
    val tournament: String? = null,
    val match: String? = null,
) {
    val timeClass: TimeClass? get() = TimeClass.fromApi(timeClassRaw)

    /** Standard chess from the normal start position (excludes chess960/variants). */
    val isStandard: Boolean get() = rules == "chess"

    /** The game as seen by [username] (case-insensitive), or null if they did not play in it. */
    fun forPlayer(username: String): PlayerGame? {
        val asWhite = white.username.equals(username, ignoreCase = true)
        val asBlack = black.username.equals(username, ignoreCase = true)
        if (asWhite == asBlack) return null
        val me = if (asWhite) white else black
        val opp = if (asWhite) black else white
        return PlayerGame(
            game = this,
            color = if (asWhite) Color.WHITE else Color.BLACK,
            opponent = opp.username,
            opponentRating = opp.rating,
            myRating = me.rating,
            outcome = GameOutcome.of(me.result, opp.result),
            reason = if (GameOutcome.of(me.result, opp.result) == GameOutcome.LOSS) me.result else opp.result,
            myAccuracy = if (asWhite) accuracies?.white else accuracies?.black,
            opponentAccuracy = if (asWhite) accuracies?.black else accuracies?.white,
        )
    }
}

enum class Color { WHITE, BLACK }

enum class GameOutcome {
    WIN, LOSS, DRAW, UNKNOWN;

    companion object {
        /** Chess.com draw result codes (both sides carry one of these on a draw). */
        val DRAW_CODES = setOf("agreed", "repetition", "stalemate", "insufficient", "50move", "timevsinsufficient")

        fun of(mine: String?, theirs: String?): GameOutcome = when {
            mine == "win" -> WIN
            theirs == "win" -> LOSS
            mine in DRAW_CODES || theirs in DRAW_CODES -> DRAW
            else -> UNKNOWN
        }
    }
}

/** A game from one player's perspective (what the coach mostly needs). */
data class PlayerGame(
    val game: ChessComGame,
    val color: Color,
    val opponent: String,
    val opponentRating: Int?,
    val myRating: Int?,
    val outcome: GameOutcome,
    /** Result code explaining the outcome: the loser's code (checkmated/resigned/timeout…) or the draw code. */
    val reason: String?,
    val myAccuracy: Double?,
    val opponentAccuracy: Double?,
)

@Serializable
internal data class ArchivesDto(val archives: List<String> = emptyList())

@Serializable
internal data class GamesDto(val games: List<ChessComGame> = emptyList())
