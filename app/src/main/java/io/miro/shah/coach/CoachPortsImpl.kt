package io.miro.shah.coach

import io.miro.shah.core.analysis.AnalysisOptions
import io.miro.shah.core.analysis.EngineEval
import io.miro.shah.core.analysis.EvalRequest
import io.miro.shah.core.analysis.GameAnalysis
import io.miro.shah.core.analysis.GameAnalyzer
import io.miro.shah.core.analysis.PvLine
import io.miro.shah.core.analysis.Score
import io.miro.shah.core.analysis.Theme
import io.miro.shah.core.chess.Game
import io.miro.shah.core.chess.Pgn
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.coach.ports.CoachEngine
import io.miro.shah.core.coach.ports.GameRef
import io.miro.shah.core.coach.ports.GameRepository
import io.miro.shah.core.coach.ports.LiveGameCheck
import io.miro.shah.core.coach.ports.OpeningStat
import io.miro.shah.core.coach.ports.PlayerProfile
import io.miro.shah.core.coach.ports.PlayerProfileProvider
import io.miro.shah.core.coach.ports.PuzzleFinder
import io.miro.shah.core.coach.ports.PuzzleRef
import io.miro.shah.core.coach.ports.StoredGame
import io.miro.shah.core.coach.ports.ThemeCount
import io.miro.shah.core.data.db.GameEntity
import io.miro.shah.core.data.db.MoveEntity
import io.miro.shah.core.data.db.PuzzleEntity
import io.miro.shah.core.data.profile.ProfileSummary
import io.miro.shah.core.data.puzzles.toLichessPuzzle
import io.miro.shah.core.engine.Engine
import io.miro.shah.core.engine.SearchLimit
import io.miro.shah.core.data.analysis.EngineEvalMapper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneOffset

/*
 * The coach's ports (`:core:coach` ports/Ports.kt) implemented over `:core:engine`, `:core:data` and
 * `:core:sources`. Each takes small function/interface seams so JVM tests can drive them with fakes.
 */

/** [CoachEngine] over the app's single Stockfish. Scores stay White's point of view (both modules agree). */
class EngineCoachEngine(
    private val engine: Engine,
    /** Safety cap for depth searches the coach asks for. */
    private val maxTimeMs: Long = 8_000,
) : CoachEngine {
    override suspend fun evaluate(fen: String, request: EvalRequest): EngineEval {
        val limit = request.moveTimeMs?.let { SearchLimit.MoveTime(it) } ?: SearchLimit.Depth(request.depth ?: 16, maxTimeMs)
        if (request.searchMoves.isEmpty()) {
            return EngineEvalMapper.toAnalysis(engine.analyse(fen, limit, request.multiPv.coerceIn(1, 5)))
        }
        // Restricted search: Stockfish's `searchmoves` is not exposed by :core:engine, so search each candidate's
        // child position (scores are White's view either way) and rank them for the side to move.
        val pos = Position.fromFen(fen)
        val mover = pos.sideToMove
        val lines = request.searchMoves.mapNotNull { uci ->
            if (!pos.isLegal(uci)) return@mapNotNull null
            val child = pos.play(uci)
            when {
                child.isCheckmate -> PvLine(0, Score.Mate(if (mover == Side.WHITE) 1 else -1), listOf(uci), 1)
                child.isStalemate -> PvLine(0, Score.Cp(0), listOf(uci), 1)
                else -> EngineEvalMapper.toAnalysis(engine.analyse(fen, limit, 1, moves = listOf(uci))).best
                    ?.let { PvLine(0, it.score, listOf(uci) + it.pv, it.depth + 1, it.bound) }
            }
        }.sortedByDescending { it.score.forSide(mover) }
            .mapIndexed { i, l -> l.copy(multiPv = i + 1) }
        return EngineEval(fen, lines)
    }
}

/** What the coach's game port needs from `:core:data` (fake in tests). */
interface GameStore {
    /** All stored games (any order). */
    suspend fun games(): List<GameEntity>
    suspend fun game(key: String): GameEntity?
    /** Moves of Shah's own READY analysis of the game, or empty when Shah has not analysed it. */
    suspend fun shahMoves(key: String): List<MoveEntity>
}

/** [GameRepository] over the database. Only finished games with a PGN reach the coach (hard rule 2). */
class DataGameRepository(private val store: GameStore) : GameRepository {
    override suspend fun recent(limit: Int): List<GameRef> =
        store.games().filter { it.pgn != null && it.result in FINISHED }
            .sortedByDescending { it.endTimeMs ?: it.createdAt }
            .take(limit.coerceIn(1, MAX_RECENT))
            .map { it.toRef(analysed = it.myAccuracy != null) }

    override suspend fun game(id: String): StoredGame? {
        val entity = store.game(id)?.takeIf { it.pgn != null && it.result in FINISHED } ?: return null
        val game = runCatching { Pgn.readGame(entity.pgn!!) }.getOrNull() ?: return null
        val moves = store.shahMoves(id)
        val analysis = withContext(Dispatchers.Default) { StoredAnalysis.rebuild(game, moves, entity.side()) }
        return StoredGame(entity.toRef(analysed = analysis != null), game, analysis)
    }

    private fun GameEntity.toRef(analysed: Boolean) = GameRef(
        id = key, white = white, black = black, userSide = side(), result = result ?: "*",
        date = endTimeMs?.let { Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toString() },
        timeControl = listOfNotNull(timeClass, timeControl).joinToString(" ").ifEmpty { null },
        whiteRating = whiteRating, blackRating = blackRating, opening = openingName,
        userAccuracy = myAccuracy, analysed = analysed,
    )

    private fun GameEntity.side(): Side? = when (myColor) { "white" -> Side.WHITE; "black" -> Side.BLACK; else -> null }

    private companion object {
        val FINISHED = setOf("1-0", "0-1", "1/2-1/2")
        /** The AI tool asks for at most 20; the offline opening answer scans a few hundred for one opening. */
        const val MAX_RECENT = 300
    }
}

/**
 * Rebuilds a [GameAnalysis] from Shah's stored per-move rows: the engine record of position i is the best score +
 * PV stored on move i+1, and the final position's is the last move's "after" score. [GameAnalyzer] then recomputes
 * classes, facts and key moments deterministically (pure CPU, no engine). Returns null when Shah has no analysis.
 */
object StoredAnalysis {
    fun rebuild(game: Game, moves: List<MoveEntity>, userSide: Side?): GameAnalysis? {
        if (moves.isEmpty()) return null
        val byPly = moves.associateBy { it.ply }
        val positions = game.positions()
        val evals = positions.indices.map { i ->
            val before = byPly[i + 1]
            val score = before?.let { score(it.evalBeforeCp, it.evalBeforeMate) }
                ?: byPly[i]?.let { score(it.evalAfterCp, it.evalAfterMate) }
            val pv = before?.pv?.split(' ')?.filter { it.isNotBlank() }.orEmpty()
                .ifEmpty { listOfNotNull(before?.bestUci) }
            if (score == null || (pv.isEmpty() && i < positions.size - 1)) null
            else EngineEval(positions[i].fen, listOf(PvLine(1, score, pv.ifEmpty { listOf("0000") }, before?.depth ?: 0)))
        }
        if (evals.all { it == null }) return null
        return GameAnalyzer.analyze(game, evals, AnalysisOptions(momentsFor = userSide))
    }

    private fun score(cp: Int?, mate: Int?): Score? = when {
        mate != null && mate != 0 -> Score.Mate(mate)
        cp != null -> Score.Cp(cp)
        else -> null
    }
}

/** [PlayerProfileProvider] over the profile aggregates and the stored Chess.com ratings. */
class DataProfileProvider(
    private val summary: suspend () -> ProfileSummary?,
    private val rapidRating: suspend () -> Int?,
    private val progress: suspend () -> io.miro.shah.core.coach.ports.PlayerProgress? = { null },
) : PlayerProfileProvider {
    override suspend fun profile(): PlayerProfile? {
        val s = summary()
        val rapid = rapidRating()
        val skill = progress()
        if (s == null && rapid == null && skill == null) return null
        val results = s?.resultsByColor?.values.orEmpty()
        fun count(outcome: String) = results.sumOf { it[outcome] ?: 0 }
        return PlayerProfile(
            progress = skill,
            name = null, // the coach does not need (or send) a personal name
            chessComRapid = rapid,
            lichessEquivalent = rapid?.let(RatingBridge::lichessFromChessComRapid),
            gamesAnalysed = s?.analysedGames ?: 0,
            wins = count("WIN"), losses = count("LOSS"), draws = count("DRAW"),
            averageAccuracy = s?.meanAccuracy,
            themes = s?.patterns.orEmpty().mapNotNull { p ->
                runCatching { Theme.valueOf(p.pattern) }.getOrNull()?.let { ThemeCount(it, p.games) }
            }.take(8),
            favouriteOpenings = (s?.openingsWhite.orEmpty() + s?.openingsBlack.orEmpty())
                .sortedByDescending { it.games }.map { it.name }.distinct().take(5),
            openings = (s?.openingsWhite.orEmpty() + s?.openingsBlack.orEmpty()).sortedByDescending { it.games }
                .map { OpeningStat(it.color, it.name, it.games, it.wins, it.draws, it.losses) },
        )
    }
}

/**
 * Chess.com rapid → Lichess rapid, ONLY to pick the explorer's "players at your level" bands. A rough, documented
 * offset (Lichess ratings run several hundred points higher at club level); never shown to the user as a rating.
 */
object RatingBridge {
    fun lichessFromChessComRapid(r: Int): Int = when {
        r < 1000 -> r + 450
        r < 1500 -> r + 350
        r < 2000 -> r + 250
        else -> r + 150
    }.coerceIn(600, 3000)
}

/** [PuzzleFinder] over the bundled CC0 Lichess subset in Room. */
class DataPuzzleFinder(
    private val byTheme: suspend (theme: String, min: Int, max: Int, limit: Int) -> List<PuzzleEntity>,
) : PuzzleFinder {
    override suspend fun find(theme: String, rating: Int, count: Int): List<PuzzleRef> {
        val n = count.coerceIn(1, 10)
        val found = byTheme(theme, rating - 150, rating + 150, n).ifEmpty { byTheme(theme, rating - 400, rating + 400, n) }
        return found.mapNotNull { e ->
            val p = e.toLichessPuzzle()
            val setup = p.moves.firstOrNull() ?: return@mapNotNull null
            val shown = runCatching { Position.fromFen(p.fen).play(setup).fen }.getOrNull() ?: return@mapNotNull null
            PuzzleRef(p.id, shown, p.rating, p.themes, p.solution)
        }
    }
}

/**
 * Hard rule 2, position side. A game Shah has stored is finished (unfinished games are never stored). Otherwise the
 * only in-progress games the public Chess.com API exposes are Daily games: if the attached position or game id
 * matches one of the user's ongoing Daily games, it is live. Live (real-time) games are not visible to the public
 * API; the word check (`LiveGameGuard`) and the system prompt cover those.
 */
class ChessComLiveGameCheck(
    private val username: suspend () -> String?,
    private val isStoredGame: suspend (String) -> Boolean,
    private val dailyGames: suspend (String) -> List<OngoingGame>?,
) : LiveGameCheck {
    data class OngoingGame(val url: String?, val fen: String?)

    override suspend fun isLive(fen: String?, gameId: String?): Boolean {
        if (gameId != null && isStoredGame(gameId)) return false
        if (fen == null && gameId == null) return false
        val user = username() ?: return false
        val ongoing = dailyGames(user) ?: return false
        val placement = fen?.let(::placementOf)
        return ongoing.any { g ->
            (placement != null && g.fen != null && placementOf(g.fen) == placement) ||
                (gameId != null && g.url != null && g.url.trimEnd('/').substringAfterLast('/') == gameId.substringAfterLast(':').substringAfterLast('/'))
        }
    }

    private fun placementOf(fen: String) = fen.trim().split(' ').take(2).joinToString(" ")
}
