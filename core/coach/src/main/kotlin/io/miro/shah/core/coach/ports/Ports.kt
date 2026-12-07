package io.miro.shah.core.coach.ports

import io.miro.shah.core.analysis.EngineEval
import io.miro.shah.core.analysis.EngineEvaluator
import io.miro.shah.core.analysis.EvalRequest
import io.miro.shah.core.analysis.GameAnalysis
import io.miro.shah.core.analysis.Theme
import io.miro.shah.core.chess.Game
import io.miro.shah.core.chess.Side
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

/*
 * Ports: what the coach needs from the rest of the app. `:app` implements them (with `:core:engine`,
 * `:core:data`, `:core:sources`); tests use fakes. Every port may return null / empty when the data is not there;
 * the coach then says so instead of guessing.
 */

/** The engine on demand. Scores in the result are White's point of view (the `:core:analysis` contract). */
fun interface CoachEngine {
    suspend fun evaluate(fen: String, request: EvalRequest): EngineEval
}

/** Adapts the blocking `:core:analysis` [EngineEvaluator] (what `:core:engine` provides to the analyzer). */
fun EngineEvaluator.asCoachEngine(dispatcher: CoroutineDispatcher = Dispatchers.Default): CoachEngine =
    CoachEngine { fen, request -> withContext(dispatcher) { evaluate(fen, request) } }

enum class GameOutcome { WIN, LOSS, DRAW }

/** One game in a list (no moves). [userSide] is Ali's colour (null if neither player is him). */
@Serializable
data class GameRef(
    val id: String,
    val white: String?,
    val black: String?,
    val userSide: Side?,
    /** "1-0", "0-1", "1/2-1/2". */
    val result: String,
    val date: String? = null,
    val timeControl: String? = null,
    val whiteRating: Int? = null,
    val blackRating: Int? = null,
    val opening: String? = null,
    /** Ali's accuracy (from Shah's own analysis), null when not analysed. */
    val userAccuracy: Double? = null,
    val analysed: Boolean = false,
) {
    val outcomeForUser: GameOutcome? get() = when {
        userSide == null -> null
        result == "1/2-1/2" -> GameOutcome.DRAW
        result == "1-0" -> if (userSide == Side.WHITE) GameOutcome.WIN else GameOutcome.LOSS
        result == "0-1" -> if (userSide == Side.BLACK) GameOutcome.WIN else GameOutcome.LOSS
        else -> null
    }
    val opponent: String? get() = when (userSide) { Side.WHITE -> black; Side.BLACK -> white; null -> null }
}

/** A finished game with Shah's analysis when available. Live games never reach the coach (hard rule 2). */
data class StoredGame(val ref: GameRef, val game: Game, val analysis: GameAnalysis?)

interface GameRepository {
    /** Newest first. */
    suspend fun recent(limit: Int): List<GameRef>
    suspend fun game(id: String): StoredGame?
}

@Serializable
data class ThemeCount(val theme: Theme, val games: Int, val lostGames: Int = 0)

/** His own record in one opening with one colour (from his studied games; [color] is "white" or "black"). */
@Serializable
data class OpeningStat(val color: String, val name: String, val games: Int, val wins: Int, val draws: Int, val losses: Int) {
    /** Win = 1, draw = ½. */
    val score: Double get() = if (games == 0) 0.0 else (wins + 0.5 * draws) / games
}

/** What the coach knows about the player (FEATURE-PARITY M25 "student evidence"). */
@Serializable
data class PlayerProgress(val facts: String, val reply: String, val next: io.miro.shah.core.coach.agent.CoachAction)

data class PlayerProfile(
    /** How the coach addresses him (e.g. "Ali"); null = no name. */
    val name: String? = null,
    val chessComRapid: Int? = null,
    /** Rating on the Lichess scale for the explorer's "players at your level" (computed by `:app`/`:core:data`). */
    val lichessEquivalent: Int? = null,
    val gamesAnalysed: Int = 0,
    val wins: Int = 0,
    val losses: Int = 0,
    val draws: Int = 0,
    val averageAccuracy: Double? = null,
    /** Most frequent problems first. */
    val themes: List<ThemeCount> = emptyList(),
    val favouriteOpenings: List<String> = emptyList(),
    /** His record per opening and colour, most played first. */
    val openings: List<OpeningStat> = emptyList(),
    val goals: List<String> = emptyList(),
    val progress: PlayerProgress? = null,
)

fun interface PlayerProfileProvider {
    suspend fun profile(): PlayerProfile?
}

enum class OpeningSource { LICHESS_PLAYERS, MASTERS }

data class OpeningMoveStat(
    val uci: String,
    val san: String,
    val games: Long,
    val playedPercent: Double,
    val whitePercent: Double,
    val drawPercent: Double,
    val blackPercent: Double,
)

data class OpeningStats(
    val source: OpeningSource,
    /** e.g. "1000-1600" for Lichess bands; null for masters. */
    val ratingRange: String?,
    val totalGames: Long,
    val openingName: String?,
    val moves: List<OpeningMoveStat>,
)

sealed interface OpeningResult {
    data class Ok(val stats: OpeningStats) : OpeningResult
    data class Unavailable(val reason: String) : OpeningResult
}

fun interface OpeningStatsProvider {
    /** [lichessRating] selects the "players at your level" bands; null = use the masters database. */
    suspend fun stats(fen: String, lichessRating: Int?): OpeningResult
}

/** A training puzzle. [fen] is the position the solver sees (after the setup move); [solution] is UCI. */
data class PuzzleRef(val id: String, val fen: String, val rating: Int, val themes: List<String>, val solution: List<String>)

fun interface PuzzleFinder {
    /** [theme] is a Lichess puzzle theme key (e.g. "fork", "hangingPiece"). */
    suspend fun find(theme: String, rating: Int, count: Int): List<PuzzleRef>
}

/**
 * Hard rule 2: no help during a live game. `:app` answers true when the position or game is from a Chess.com game
 * still in progress (when it can tell). The coach also checks the user's words ([io.miro.shah.core.coach.agent.LiveGameGuard]).
 */
fun interface LiveGameCheck {
    suspend fun isLive(fen: String?, gameId: String?): Boolean

    companion object {
        val NEVER = LiveGameCheck { _, _ -> false }
    }
}

/** One pattern of the player model (v0.2 learning memory), as the coach may see it. */
data class LearnedPattern(
    /** Analysis theme name, e.g. HANGING_PIECE, MISSED_THREAT, FORK, OPENING_PHASE. */
    val key: String,
    val occurrences: Int,
    val games: Int,
    /** NEW / RISING / STEADY / FALLING / GONE. */
    val trend: String,
    val trained: Boolean,
    val mastered: Boolean,
    /** Pattern games in a row without it since training (or since its last repeat). */
    val cleanGames: Int,
    /** Last "did it repeat?" verdict: REPEATED / AVOIDED / NOT_SEEN, null if never checked. */
    val lastOutcome: String? = null,
)

/** A fact about the player with how it is known (MEASURED / SELF_REPORTED / INFERRED) and a 0..1 confidence. */
data class LearnedFact(val key: String, val value: String, val provenance: String, val confidence: Double)

data class PlayerModelView(
    val studiedGames: Int,
    val patternGames: Int,
    /** Worst first. */
    val weaknesses: List<LearnedPattern>,
    val mastered: List<LearnedPattern>,
    val facts: List<LearnedFact>,
    val dueReviews: Int,
)

/** A spaced-repetition card that is due. No game id: only whether it comes from the student's own game. */
data class DueReview(
    /** MOMENT / PUZZLE / PATTERN / LESSON. */
    val kind: String,
    val pattern: String?,
    /** Lichess puzzle id (public data) for PUZZLE cards. */
    val puzzleId: String? = null,
    val fromOwnGame: Boolean,
    val overdueDays: Int,
    val reps: Int,
    val lapses: Int,
)

/** Read-only view of the learning memory (`:core:data` player model + reviews). */
interface LearningMemory {
    suspend fun playerModel(): PlayerModelView?
    suspend fun dueReviews(limit: Int): List<DueReview>
}

/** All ports in one bundle. Missing ports make the matching tools answer "not available". */
data class CoachPorts(
    val engine: CoachEngine? = null,
    val games: GameRepository? = null,
    val profile: PlayerProfileProvider? = null,
    val openings: OpeningStatsProvider? = null,
    val puzzles: PuzzleFinder? = null,
    /** v0.2 learning memory (player model, due reviews); null = tools answer "not available". */
    val learning: LearningMemory? = null,
    val liveGame: LiveGameCheck = LiveGameCheck.NEVER,
    /** The player's own usernames (Chess.com, imports): replaced by "the-student" toward the provider (M21). */
    val ownNames: suspend () -> List<String> = { emptyList() },
)
