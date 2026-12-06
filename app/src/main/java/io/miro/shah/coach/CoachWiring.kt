package io.miro.shah.coach

import io.miro.shah.core.coach.ports.CoachEngine
import io.miro.shah.core.coach.ports.CoachPorts
import io.miro.shah.core.coach.ports.ExplorerOpeningStats
import io.miro.shah.core.coach.ports.LiveGameCheck
import io.miro.shah.core.coach.ports.OpeningResult
import io.miro.shah.core.coach.ports.OpeningStatsProvider
import io.miro.shah.core.data.ShahData
import io.miro.shah.core.data.db.AnalysisSource
import io.miro.shah.core.data.db.AnalysisStatus
import io.miro.shah.core.data.db.GameEntity
import io.miro.shah.core.data.db.MoveEntity
import io.miro.shah.core.data.db.PuzzleEntity
import io.miro.shah.core.data.library.StudyFilter
import io.miro.shah.core.data.profile.ProfileSummary
import io.miro.shah.core.engine.Engine
import io.miro.shah.core.sources.lichess.OpeningExplorerClient
import kotlinx.coroutines.flow.first

/** Builds the coach's [CoachPorts] from app parts. Pure wiring: every input can be a fake (see CoachWiringTest). */
object CoachWiring {
    class Inputs(
        val engine: Engine?,
        val games: GameStore,
        val summary: suspend () -> ProfileSummary?,
        val rapidRating: suspend () -> Int?,
        val puzzles: suspend (theme: String, min: Int, max: Int, limit: Int) -> List<PuzzleEntity>,
        val openings: OpeningStatsProvider?,
        val username: suspend () -> String?,
        val dailyGames: suspend (String) -> List<ChessComLiveGameCheck.OngoingGame>?,
        /** S1: the user paused the Lichess opening explorer. */
        val explorerPaused: () -> Boolean = { false },
        /** Which stored games the coach may see (the Today/Me "studied games" rule). */
        val studyFilter: suspend () -> StudyFilter = { StudyFilter() },
    )

    fun ports(i: Inputs): CoachPorts = CoachPorts(
        engine = i.engine?.let { EngineCoachEngine(it) as CoachEngine },
        games = DataGameRepository(StudiedGames(i.games, i.studyFilter)),
        profile = DataProfileProvider(i.summary, i.rapidRating),
        openings = i.openings?.let { PausableOpenings(it, i.explorerPaused) },
        puzzles = DataPuzzleFinder(i.puzzles),
        liveGame = ChessComLiveGameCheck(i.username, { id -> i.games.game(id) != null }, i.dailyGames) as LiveGameCheck,
        ownNames = { listOfNotNull(i.username()) },
    )

    /** The production inputs over `:core:data`, the engine singleton and `:core:sources`. */
    fun inputs(
        data: ShahData,
        engine: Engine,
        explorer: OpeningExplorerClient,
        hasLichessToken: () -> Boolean,
        daily: ChessComDailyGames,
        explorerPaused: () -> Boolean = { false },
    ) = Inputs(
        engine = engine,
        games = ShahDataGameStore(data),
        studyFilter = { StudyFilter(data.account.timeClasses()) },
        summary = { data.profile.observeSummary().first() },
        rapidRating = { data.profile.observeRatings("rapid").first().lastOrNull()?.rating },
        puzzles = { theme, min, max, limit -> data.puzzles.byTheme(theme, min, max, limit) },
        openings = ExplorerOpeningStats(explorer, hasLichessToken),
        username = { data.account.username() },
        dailyGames = { u -> daily.ongoing(u) },
        explorerPaused = explorerPaused,
    )
}

/** S1: while the explorer is paused, no position is sent to Lichess and the coach is told why. */
class PausableOpenings(private val inner: OpeningStatsProvider, private val paused: () -> Boolean) : OpeningStatsProvider {
    override suspend fun stats(fen: String, lichessRating: Int?): OpeningResult =
        if (paused()) OpeningResult.Unavailable("the student paused the Lichess opening explorer in Settings") else inner.stats(fen, lichessRating)
}

/**
 * The games the coach and its tools can see: the same "studied games" rule as Today, Me and the profile
 * ([StudyFilter]): no practice games against the engine, no bot games, no bundled example, no imports declared as
 * someone else's, and only the Chess.com time classes the user studies. Excluded games stay reviewable in the app,
 * but the coach cannot list or open them (a game the coach cannot see is "not found").
 */
class StudiedGames(private val inner: GameStore, private val filter: suspend () -> StudyFilter) : GameStore {
    override suspend fun games(): List<GameEntity> = filter().let { f -> inner.games().filter(f::studied) }
    override suspend fun game(key: String): GameEntity? = inner.game(key)?.takeIf { filter().studied(it) }
    override suspend fun shahMoves(key: String): List<MoveEntity> = inner.shahMoves(key)
}

class ShahDataGameStore(private val data: ShahData) : GameStore {
    override suspend fun games(): List<GameEntity> = data.games.observeGames().first()
    override suspend fun game(key: String): GameEntity? = data.games.game(key)
    override suspend fun shahMoves(key: String): List<MoveEntity> {
        val a = data.db.analyses().get(key, AnalysisSource.SHAH_ENGINE)?.takeIf { it.status == AnalysisStatus.READY }
            ?: return emptyList()
        return data.db.analyses().observeMovesForGame(key).first().filter { it.analysisId == a.id }
    }
}
