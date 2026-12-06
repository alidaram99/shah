package io.miro.shah.core.data

import io.miro.shah.core.data.db.AnalysisEntity
import io.miro.shah.core.data.db.AnalysisJobEntity
import io.miro.shah.core.data.db.AnalysisSource
import io.miro.shah.core.data.db.AnalysisStatus
import io.miro.shah.core.data.db.GameEntity
import io.miro.shah.core.data.db.ImportBatchEntity
import io.miro.shah.core.data.db.ImportIssueEntity
import io.miro.shah.core.data.db.KvEntity
import io.miro.shah.core.data.db.MomentAttemptEntity
import io.miro.shah.core.data.db.MomentEntity
import io.miro.shah.core.data.db.MoveEntity
import io.miro.shah.core.data.db.OpeningStatEntity
import io.miro.shah.core.data.db.ProfileSnapshotEntity
import io.miro.shah.core.data.db.ShahDatabase
import io.miro.shah.core.data.db.SnapshotKind
import io.miro.shah.core.data.profile.ErrorType
import io.miro.shah.core.data.profile.ProfileAggregates
import io.miro.shah.core.data.profile.ProfileSummary
import io.miro.shah.core.data.profile.PuzzleRecommendation
import io.miro.shah.core.sources.chesscom.ChessComClient
import io.miro.shah.core.sources.chesscom.ChessComProfile
import io.miro.shah.core.sources.chesscom.ChessComStats
import io.miro.shah.core.sources.http.SourceResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** One row of "My games". */
data class GameListItem(
    val game: GameEntity,
    /** Analysis whose numbers are shown (Shah first, else chesskey), READY only. */
    val shownAnalysis: AnalysisEntity?,
    /** Owner error counts from [shownAnalysis]. */
    val errors: Map<ErrorType, Int>,
    /** Present while Shah is analysing (or has queued) this game. */
    val job: AnalysisJobEntity?,
    /** The chesskey analysis waits for this game's PGN from Chess.com. */
    val pendingImport: Boolean,
)

/** Everything the Review screen needs for one game. Moves and moments are grouped by source; nothing is merged. */
data class GameDetail(
    val game: GameEntity,
    val analyses: List<AnalysisEntity>,
    val movesBySource: Map<String, List<MoveEntity>>,
    val momentsBySource: Map<String, List<MomentEntity>>,
    val job: AnalysisJobEntity?,
) {
    /** Shah's analysis if READY, else the imported one if READY (FORMAT §7.3: pending/rejected are never shown). */
    val shown: AnalysisEntity? get() = analyses.firstOrNull { it.source == AnalysisSource.SHAH_ENGINE && it.status == AnalysisStatus.READY }
        ?: analyses.firstOrNull { it.status == AnalysisStatus.READY }
}

class GameRepository internal constructor(private val db: ShahDatabase) {
    fun observeGames(): Flow<List<GameEntity>> = db.games().observeAll()
    fun observeCount(): Flow<Int> = db.games().observeCount()
    suspend fun game(key: String): GameEntity? = db.games().get(key)

    fun observeGameList(): Flow<List<GameListItem>> = combine(
        db.games().observeAll(), db.analyses().observeAll(), db.analyses().observeOwnerMoves(), db.jobs().observeAll(),
    ) { games, analyses, ownerMoves, jobs ->
        val shown = ProfileAggregates.statsAnalyses(analyses)
        val shownIds = shown.values.map { it.id }.toHashSet()
        val errors = ownerMoves.filter { it.analysisId in shownIds && it.state != "UNSETTLED" }
            .mapNotNull { m -> ErrorType.of(m.classification)?.let { m.gameKey to it } }
            .groupBy({ it.first }, { it.second }).mapValues { (_, t) -> t.groupingBy { it }.eachCount() }
        val pending = analyses.filter { it.status == AnalysisStatus.PENDING_PGN }.map { it.gameKey }.toHashSet()
        val jobByKey = jobs.associateBy { it.gameKey }
        games.map { g -> GameListItem(g, shown[g.key], errors[g.key].orEmpty(), jobByKey[g.key], g.key in pending) }
    }.conflate()

    fun observeDetail(key: String): Flow<GameDetail?> = combine(
        db.games().observe(key), db.analyses().observeForGame(key), db.analyses().observeMovesForGame(key),
        db.analyses().observeMomentsForGame(key), db.jobs().observe(key),
    ) { game, analyses, moves, moments, job ->
        game?.let { GameDetail(it, analyses, moves.groupBy { m -> m.source }, moments.groupBy { m -> m.source }, job) }
    }
}

class ProfileRepository internal constructor(
    private val db: ShahDatabase,
    private val clock: () -> Long,
) {
    fun observeSummary(): Flow<ProfileSummary> = combine(
        db.games().observeAll(), db.analyses().observeAll(), db.analyses().observeOwnerMoves(),
    ) { games, analyses, moves -> ProfileAggregates.summary(games, analyses, moves) }.conflate()

    /** The "3 key moments to train today" (recomputed when moments, games or attempts change). */
    fun observeTodayMoments(count: Int = 3): Flow<List<MomentEntity>> = combine(
        db.analyses().observeAllMoments(), db.games().observeAll(), db.analyses().observeAll(), db.training().observeAll(),
    ) { moments, games, analyses, attempts ->
        ProfileAggregates.selectTodayMoments(moments, games, analyses, attempts, clock(), count).map { it.moment }
    }.distinctUntilChanged()

    suspend fun recordMomentAttempt(gameKey: String, ply: Int, found: Boolean, revealed: Boolean = false): Long =
        db.training().insert(MomentAttemptEntity(gameKey = gameKey, ply = ply, found = found, revealed = revealed, attemptedAt = clock()))

    fun observeMomentAttempts(): Flow<List<MomentAttemptEntity>> = db.training().observeAll()

    /** Theme + rating band for the next puzzles, from the owner's patterns, puzzle results and rapid rating. */
    fun observePuzzleRecommendation(timeClass: String = "rapid"): Flow<PuzzleRecommendation> = combine(
        observeSummary(), db.puzzles().observeAttempts(), db.profile().observe(SnapshotKind.CHESSCOM_RATING),
    ) { summary, attempts, ratings ->
        val rating = ratings.lastOrNull { it.timeClass == timeClass }?.rating
        ProfileAggregates.recommendPuzzles(summary.patterns, attempts, rating)
    }

    /** Rating history for the sparkline (oldest first). */
    fun observeRatings(timeClass: String): Flow<List<ProfileSnapshotEntity>> =
        db.profile().observe(SnapshotKind.CHESSCOM_RATING).map { list -> list.filter { it.timeClass == timeClass } }

    fun observeOpenings(): Flow<List<OpeningStatEntity>> = db.profile().observeOpenings()

    /** chesskey's own statistics from the last import (JSON), shown as historical reference. */
    fun observeChesskeyStatistics(): Flow<ProfileSnapshotEntity?> =
        db.profile().observe(SnapshotKind.CHESSKEY_STATISTICS).map { it.lastOrNull() }
}

sealed interface LinkResult {
    data class Linked(val profile: ChessComProfile, val stats: ChessComStats?) : LinkResult
    data object InvalidName : LinkResult
    data object NotFound : LinkResult
    data class Failed(val message: String) : LinkResult
}

/** The Chess.com account link (O2): no password, only the public username. */
class AccountRepository internal constructor(private val db: ShahDatabase, private val client: ChessComClient) {
    fun observeUsername(): Flow<String?> = db.sync().observe(Keys.KV_USERNAME)
    suspend fun username(): String? = db.sync().get(Keys.KV_USERNAME)

    /** Verifies the user exists (profile + stats) and stores the handle. */
    suspend fun link(username: String): LinkResult {
        val handle = ChessComClient.normalizeUsername(username) ?: return LinkResult.InvalidName
        return when (val r = client.profile(handle)) {
            is SourceResult.Success -> {
                db.sync().put(KvEntity(Keys.KV_USERNAME, handle))
                LinkResult.Linked(r.value, (client.stats(handle) as? SourceResult.Success)?.value)
            }
            is SourceResult.NotFound -> LinkResult.NotFound
            is SourceResult.RateLimited -> LinkResult.Failed("rate limited")
            is SourceResult.Unauthorized -> LinkResult.Failed("HTTP ${r.status}")
            is SourceResult.Failure -> LinkResult.Failed(r.message)
            is SourceResult.NotModified -> LinkResult.Failed("unexpected 304")
        }
    }

    /** Stops syncing; games stay. */
    suspend fun unlink() = db.sync().remove(Keys.KV_USERNAME)

    /** Whether Shah adds its evals beside classification-only chesskey imports (default on). */
    suspend fun setUpgradeImported(enabled: Boolean) = db.sync().put(KvEntity(Keys.KV_UPGRADE_IMPORTED, enabled.toString()))
}

class ImportHistory internal constructor(private val db: ShahDatabase) {
    fun observeBatches(): Flow<List<ImportBatchEntity>> = db.imports().observeBatches()
    suspend fun issues(batchId: Long): List<ImportIssueEntity> = db.imports().issues(batchId)
}
