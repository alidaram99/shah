package io.miro.shah.core.data

import io.miro.shah.core.data.analysis.EvidenceRank
import io.miro.shah.core.data.db.AnalysisEntity
import io.miro.shah.core.data.db.AnalysisJobEntity
import io.miro.shah.core.data.db.AnalysisSource
import io.miro.shah.core.data.db.AnalysisStatus
import io.miro.shah.core.data.db.GameEntity
import io.miro.shah.core.data.db.GameOrigin
import io.miro.shah.core.data.db.transaction
import io.miro.shah.core.data.library.StudyFilter
import io.miro.shah.core.data.library.TimeClasses
import io.miro.shah.core.data.profile.OpeningStatsCache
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
import io.miro.shah.core.data.learning.LessonProgressRepository
import io.miro.shah.core.data.profile.SkillEvidence
import io.miro.shah.core.data.profile.SkillLesson
import io.miro.shah.core.data.profile.SkillProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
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
    /**
     * The analysis whose move labels are shown: the strongest READY evidence (E8, [EvidenceRank]) — a deeper
     * imported chesskey review keeps its labels even after Shah adds its own phone analysis; equal evidence keeps
     * the earlier row. Pending/rejected analyses are never shown (FORMAT §7.3).
     */
    val shown: AnalysisEntity? get() = EvidenceRank.strongest(analyses)

    /** The strongest READY analysis with evals and lines (eval graph, best lines, facts); may differ from [shown]. */
    val evalSource: AnalysisEntity? get() = EvidenceRank.strongest(analyses.filter { it.level == "full" })

    /** Shah's own analysis when READY. */
    val shah: AnalysisEntity? get() = analyses.firstOrNull { it.source == AnalysisSource.SHAH_ENGINE && it.status == AnalysisStatus.READY }
}

class GameRepository internal constructor(private val db: ShahDatabase) {
    fun observeGames(): Flow<List<GameEntity>> = db.games().observeAll()
    fun observeCount(): Flow<Int> = db.games().observeCount()

    /**
     * Games that feed the profile, Me and Today ([StudyFilter]: no bot games, no example, no imported games the
     * user declared as not theirs, only the Chess.com time classes being studied). All games stay in My games.
     */
    fun observeStudiedGames(): Flow<List<GameEntity>> = combine(
        db.games().observeAll(), db.sync().observe(Keys.KV_TIME_CLASSES),
    ) { games, classes -> StudyFilter(TimeClasses.parse(classes)).let { f -> games.filter(f::studied) } }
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
    /** Studied games only (see [GameRepository.observeStudiedGames]); their analyses and moves follow. */
    private fun observeStudiedGames(): Flow<List<GameEntity>> = GameRepository(db).observeStudiedGames()

    fun observeSummary(): Flow<ProfileSummary> = combine(
        observeStudiedGames(), db.analyses().observeAll(), db.analyses().observeOwnerMoves(),
    ) { games, analyses, moves ->
        val keys = games.mapTo(HashSet()) { it.key }
        ProfileAggregates.summary(games, analyses.filter { it.gameKey in keys }, moves.filter { it.gameKey in keys })
    }.conflate()

    /** Shared skill projection for the coach and the academy screens. One consistent Room read per update. */
    fun observeSkills(catalog: Map<String, SkillLesson>): Flow<SkillProfile> = db.invalidationTracker.createFlow(
        "games", "analyses", "moves", "puzzles", "puzzle_attempts", "review_cards", "review_logs", "recurrence_events", "kv",
    ).conflate().map {
        db.transaction {
            SkillEvidence.derive(
                db.games().all(), db.analyses().all(), db.analyses().ownerMoves(),
                db.puzzles().attempts(), db.puzzles().attemptedPuzzles().associate { it.id to it.themes },
                db.learning().cards(), db.learning().allLogs(), db.learning().recurrences(),
                LessonProgressRepository.decode(db.sync().get(LessonProgressRepository.KEY)).values,
                catalog, StudyFilter(TimeClasses.parse(db.sync().get(Keys.KV_TIME_CLASSES))), clock(),
                io.miro.shah.core.data.learning.RepertoireRepository.decode(
                    db.sync().get(io.miro.shah.core.data.learning.RepertoireRepository.KEY),
                ),
            )
        }
    }.distinctUntilChanged().flowOn(Dispatchers.Default)

    /** The "3 key moments to train today" (recomputed when moments, games or attempts change). */
    fun observeTodayMoments(count: Int = 3): Flow<List<MomentEntity>> = combine(
        db.analyses().observeAllMoments(), observeStudiedGames(), db.analyses().observeAll(), db.training().observeAll(),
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
                db.sync().put(KvEntity(Keys.KV_PLAYER_ID, r.value.playerId.toString()))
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
    suspend fun unlink() = disconnect(keepGames = true)

    /**
     * D8: forgets the link (username, player id, archive validators and month bookkeeping, so a later re-link
     * starts clean). With [keepGames] every game stays (default); otherwise the games that came only from
     * Chess.com sync are deleted with their analyses. Imported chesskey games, PGN imports and practice games are
     * never deleted here. Returns the number of games removed. The caller cancels scheduled sync work.
     */
    suspend fun disconnect(keepGames: Boolean): Int {
        val user = db.sync().get(Keys.KV_USERNAME)
        val removed = db.transaction {
            listOf(Keys.KV_USERNAME, Keys.KV_PLAYER_ID, Keys.KV_LAST_SYNC_AT, Keys.KV_LAST_SYNC_ATTEMPT).forEach { db.sync().remove(it) }
            if (user != null) {
                db.sync().remove(Keys.archivesEtag(user))
                db.sync().remove("chesscom.archives.list.$user")
                db.sync().deleteMonths(user)
            }
            if (keepGames) 0 else db.games().deleteByOrigin(GameOrigin.CHESSCOM_SYNC)
        }
        if (removed > 0) OpeningStatsCache.rebuild(db, System.currentTimeMillis())
        return removed
    }

    /** Whether Shah adds its evals beside classification-only chesskey imports (default on). */
    suspend fun setUpgradeImported(enabled: Boolean) = db.sync().put(KvEntity(Keys.KV_UPGRADE_IMPORTED, enabled.toString()))

    /** D3: hourly background sync while linked (default on). */
    fun observeAutoSync(): Flow<Boolean> = db.sync().observe(Keys.KV_AUTO_SYNC).map { it?.toBooleanStrictOrNull() ?: true }
    suspend fun autoSync(): Boolean = db.sync().get(Keys.KV_AUTO_SYNC)?.toBooleanStrictOrNull() ?: true
    suspend fun setAutoSync(enabled: Boolean) = db.sync().put(KvEntity(Keys.KV_AUTO_SYNC, enabled.toString()))

    /**
     * S1 "pause Chess.com": the app mirrors its setting here so that the worker and every other entry point see it.
     * [ChessComSync] checks it before anything else, so no sync path can bypass the pause.
     */
    suspend fun setSyncPaused(paused: Boolean) = db.sync().put(KvEntity(Keys.KV_SYNC_PAUSED, paused.toString()))
    suspend fun syncPaused(): Boolean = db.sync().get(Keys.KV_SYNC_PAUSED)?.toBooleanStrictOrNull() ?: false

    /** D4: the Chess.com time classes that feed the profile and the background analysis queue. */
    fun observeTimeClasses(): Flow<Set<String>> = db.sync().observe(Keys.KV_TIME_CLASSES).map(TimeClasses::parse)
    suspend fun timeClasses(): Set<String> = TimeClasses.parse(db.sync().get(Keys.KV_TIME_CLASSES))

    /** At least one class stays selected (an empty choice would silently hide every game). */
    suspend fun setTimeClasses(classes: Set<String>) {
        val valid = classes.filter { it in TimeClasses.all }.toSet()
        require(valid.isNotEmpty()) { "choose at least one time class" }
        db.sync().put(KvEntity(Keys.KV_TIME_CLASSES, TimeClasses.format(valid)))
        OpeningStatsCache.rebuild(db, System.currentTimeMillis())
    }

    /** Mirror of the app's background-analysis consent for workers (E7). */
    suspend fun setBackgroundAnalysisAllowed(allowed: Boolean) = db.sync().put(KvEntity(Keys.KV_BACKGROUND_ANALYSIS, allowed.toString()))
    suspend fun backgroundAnalysisAllowed(): Boolean = db.sync().get(Keys.KV_BACKGROUND_ANALYSIS)?.toBooleanStrictOrNull() ?: false

    /** Last successful sync (epoch ms), for "synced 5 min ago". */
    fun observeLastSync(): Flow<Long?> = db.sync().observe(Keys.KV_LAST_SYNC_AT).map { it?.toLongOrNull() }
}

class ImportHistory internal constructor(private val db: ShahDatabase) {
    fun observeBatches(): Flow<List<ImportBatchEntity>> = db.imports().observeBatches()
    suspend fun issues(batchId: Long): List<ImportIssueEntity> = db.imports().issues(batchId)
}
