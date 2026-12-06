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
    )

    fun ports(i: Inputs): CoachPorts = CoachPorts(
        engine = i.engine?.let { EngineCoachEngine(it) as CoachEngine },
        games = DataGameRepository(i.games),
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

class ShahDataGameStore(private val data: ShahData) : GameStore {
    override suspend fun games(): List<GameEntity> = data.games.observeGames().first()
    override suspend fun game(key: String): GameEntity? = data.games.game(key)
    override suspend fun shahMoves(key: String): List<MoveEntity> {
        val a = data.db.analyses().get(key, AnalysisSource.SHAH_ENGINE)?.takeIf { it.status == AnalysisStatus.READY }
            ?: return emptyList()
        return data.db.analyses().observeMovesForGame(key).first().filter { it.analysisId == a.id }
    }
}
