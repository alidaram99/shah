package io.miro.shah.core.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface GameDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(game: GameEntity)

    @Update
    suspend fun update(game: GameEntity)

    @Query("SELECT * FROM games WHERE `key` = :key")
    suspend fun get(key: String): GameEntity?

    @Query("SELECT * FROM games WHERE chesscomUuid = :uuid")
    suspend fun getByUuid(uuid: String): GameEntity?

    @Query("SELECT * FROM games WHERE `key` = :key")
    fun observe(key: String): Flow<GameEntity?>

    /** Newest first; games without an end time last. */
    @Query("SELECT * FROM games ORDER BY endTimeMs IS NULL, endTimeMs DESC")
    fun observeAll(): Flow<List<GameEntity>>

    @Query("SELECT * FROM games ORDER BY endTimeMs IS NULL, endTimeMs DESC")
    suspend fun all(): List<GameEntity>

    @Query("SELECT COUNT(*) FROM games")
    suspend fun count(): Int

    @Query("SELECT COUNT(*) FROM games")
    fun observeCount(): Flow<Int>

    /**
     * Finished games with a PGN that Shah has not analysed yet. Imported games with a usable chesskey analysis
     * that already has evals (`full`) are never re-analysed; classification-only imports are included only when
     * [includeImported] (they gain evals and moments beside the kept chesskey labels). Games whose job failed
     * [maxAttempts] times are left out. Synced games first, newest first.
     *
     * Studied games and completed Shah practice games with moves are queued. No external bot games or examples, imported
     * files only when declared as the user's own (F18), Chess.com games only of [timeClasses] (D4). Every other
     * game can still be analysed on request from Review.
     */
    @Query(
        """
        SELECT g.* FROM games g
        WHERE g.pgn IS NOT NULL AND g.result IN ('1-0', '0-1', '1/2-1/2')
          AND g.origin != 'example'
          AND ((g.origin = 'shah-play' AND g.plies > 0) OR (g.origin != 'shah-play' AND (g.human IS NULL OR g.human = 1)))
          AND (g.origin NOT IN ('pgn-file', 'pgn-paste') OR g.declaredSource = 'own')
          AND (g.origin NOT IN ('chesscom-sync', 'chesskey-import') OR g.timeClass IS NULL OR g.timeClass IN (:timeClasses))
          AND NOT EXISTS (SELECT 1 FROM analyses a WHERE a.gameKey = g.`key` AND a.source = 'shah-engine')
          AND NOT EXISTS (SELECT 1 FROM analyses a WHERE a.gameKey = g.`key` AND a.source = 'chesskey-import'
                          AND a.level = 'full' AND a.status = 'ready')
          AND (:includeImported OR NOT EXISTS (SELECT 1 FROM analyses a WHERE a.gameKey = g.`key`
                          AND a.source = 'chesskey-import' AND a.status != 'rejected'))
          AND NOT EXISTS (SELECT 1 FROM analysis_jobs j WHERE j.gameKey = g.`key`
                          AND ((j.status = 'failed' AND j.attempts >= :maxAttempts) OR j.status = 'skipped'))
        ORDER BY (g.origin = 'chesskey-import'), g.endTimeMs IS NULL, g.endTimeMs DESC
        LIMIT :limit
        """
    )
    suspend fun needingAnalysis(includeImported: Boolean, maxAttempts: Int, limit: Int, timeClasses: List<String>): List<GameEntity>

    @Query("SELECT * FROM games WHERE chesscomId = :id LIMIT 1")
    suspend fun byChesscomId(id: String): GameEntity?

    @Query("SELECT COUNT(*) FROM games WHERE origin = :origin")
    suspend fun countByOrigin(origin: String): Int

    /** D8 "remove synced games": analyses, moves and moments go with them (foreign-key cascade). */
    @Query("DELETE FROM games WHERE origin = :origin")
    suspend fun deleteByOrigin(origin: String): Int

    @Query("UPDATE games SET human = :human WHERE `key` = :key")
    suspend fun setHuman(key: String, human: Boolean)

    @Query("SELECT * FROM games WHERE human IS NULL")
    suspend fun withoutHumanFlag(): List<GameEntity>
}

@Dao
interface AnalysisDao {
    @Insert
    suspend fun insert(analysis: AnalysisEntity): Long

    @Update
    suspend fun update(analysis: AnalysisEntity)

    @Query("DELETE FROM analyses WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("SELECT * FROM analyses WHERE gameKey = :gameKey AND source = :source")
    suspend fun get(gameKey: String, source: String): AnalysisEntity?

    @Query("SELECT * FROM analyses WHERE gameKey = :gameKey ORDER BY source")
    suspend fun forGame(gameKey: String): List<AnalysisEntity>

    @Query("SELECT * FROM analyses WHERE gameKey = :gameKey ORDER BY source")
    fun observeForGame(gameKey: String): Flow<List<AnalysisEntity>>

    @Query("SELECT * FROM analyses")
    fun observeAll(): Flow<List<AnalysisEntity>>

    @Query("SELECT * FROM analyses")
    suspend fun all(): List<AnalysisEntity>

    @Query("SELECT * FROM analyses WHERE status = :status")
    suspend fun withStatus(status: String): List<AnalysisEntity>

    @Query("SELECT * FROM analyses WHERE status = :status ORDER BY createdAt DESC, id DESC LIMIT 1")
    suspend fun latestWithStatus(status: String): AnalysisEntity?

    @Insert
    suspend fun insertMoves(moves: List<MoveEntity>)

    @Insert
    suspend fun insertMoments(moments: List<MomentEntity>)

    @Query("SELECT * FROM moves WHERE analysisId = :analysisId ORDER BY ply")
    suspend fun moves(analysisId: Long): List<MoveEntity>

    @Query("SELECT * FROM moves WHERE gameKey = :gameKey ORDER BY ply, source")
    fun observeMovesForGame(gameKey: String): Flow<List<MoveEntity>>

    @Query("SELECT * FROM moves WHERE owner = 1")
    fun observeOwnerMoves(): Flow<List<MoveEntity>>

    @Query("SELECT * FROM moves WHERE owner = 1")
    suspend fun ownerMoves(): List<MoveEntity>

    @Query("SELECT * FROM moments WHERE analysisId = :analysisId ORDER BY ply")
    suspend fun moments(analysisId: Long): List<MomentEntity>

    @Query("SELECT * FROM moments WHERE gameKey = :gameKey ORDER BY ply, source")
    fun observeMomentsForGame(gameKey: String): Flow<List<MomentEntity>>

    @Query("SELECT * FROM moments")
    fun observeAllMoments(): Flow<List<MomentEntity>>

    @Query("SELECT * FROM moments")
    suspend fun allMoments(): List<MomentEntity>

    @Query("SELECT * FROM moments WHERE id = :id")
    suspend fun moment(id: Long): MomentEntity?

    @Query("SELECT COUNT(*) FROM moves")
    suspend fun moveCount(): Int

    @Query("SELECT COUNT(*) FROM moments")
    suspend fun momentCount(): Int
}

@Dao
interface TrainingDao {
    @Insert
    suspend fun insert(attempt: MomentAttemptEntity): Long

    @Query("SELECT * FROM moment_attempts ORDER BY attemptedAt")
    fun observeAll(): Flow<List<MomentAttemptEntity>>

    @Query("SELECT * FROM moment_attempts ORDER BY attemptedAt")
    suspend fun all(): List<MomentAttemptEntity>
}

@Dao
interface JobDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(job: AnalysisJobEntity)

    @Query("SELECT * FROM analysis_jobs WHERE gameKey = :gameKey")
    suspend fun get(gameKey: String): AnalysisJobEntity?

    @Query("SELECT * FROM analysis_jobs WHERE gameKey = :gameKey")
    fun observe(gameKey: String): Flow<AnalysisJobEntity?>

    @Query("SELECT * FROM analysis_jobs")
    fun observeAll(): Flow<List<AnalysisJobEntity>>

    /** Jobs left RUNNING by a killed process become QUEUED again. */
    @Query("UPDATE analysis_jobs SET status = 'queued' WHERE status = 'running'")
    suspend fun requeueRunning(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putEval(eval: PositionEvalEntity)

    @Query("SELECT * FROM position_evals WHERE gameKey = :gameKey AND engineKey = :engineKey ORDER BY idx")
    suspend fun evals(gameKey: String, engineKey: String): List<PositionEvalEntity>

    @Query("DELETE FROM position_evals WHERE gameKey = :gameKey")
    suspend fun deleteEvals(gameKey: String)

    @Query("DELETE FROM position_evals")
    suspend fun clearEvals()

    @Query("SELECT COUNT(*) FROM position_evals WHERE gameKey = :gameKey")
    suspend fun evalCount(gameKey: String): Int
}

@Dao
interface ProfileDao {
    @Insert
    suspend fun insert(snapshot: ProfileSnapshotEntity): Long

    @Query("SELECT * FROM profile_snapshots WHERE kind = :kind ORDER BY takenAt")
    fun observe(kind: String): Flow<List<ProfileSnapshotEntity>>

    @Query("SELECT * FROM profile_snapshots WHERE kind = :kind ORDER BY takenAt, id")
    suspend fun history(kind: String): List<ProfileSnapshotEntity>

    @Query("SELECT * FROM profile_snapshots WHERE kind = :kind ORDER BY takenAt DESC LIMIT 1")
    suspend fun latest(kind: String): ProfileSnapshotEntity?

    @Query("SELECT * FROM profile_snapshots WHERE kind = :kind AND timeClass = :timeClass ORDER BY takenAt DESC LIMIT 1")
    suspend fun latestRating(kind: String, timeClass: String): ProfileSnapshotEntity?

    @Query("SELECT * FROM opening_stats ORDER BY games DESC")
    fun observeOpenings(): Flow<List<OpeningStatEntity>>

    @Query("DELETE FROM opening_stats")
    suspend fun clearOpenings()

    @Insert
    suspend fun insertOpenings(rows: List<OpeningStatEntity>)
}

@Dao
interface PuzzleDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPuzzles(rows: List<PuzzleEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertThemes(rows: List<PuzzleThemeEntity>)

    @Query("SELECT COUNT(*) FROM puzzles")
    suspend fun count(): Int

    @Query("SELECT * FROM puzzles WHERE id = :id")
    suspend fun get(id: String): PuzzleEntity?

    @Query("SELECT * FROM puzzles WHERE id IN (:ids)")
    fun observeByIds(ids: List<String>): Flow<List<PuzzleEntity>>

    /**
     * Puzzles of [theme] rated in [minRating]..[maxRating] that were never solved, unseen ones first, then the
     * most popular. Attempted-but-failed puzzles come back after the unseen ones (spaced retry lives in v0.2).
     */
    @Query(
        """
        SELECT p.* FROM puzzle_themes t JOIN puzzles p ON p.id = t.puzzleId
        WHERE t.theme = :theme AND t.rating BETWEEN :minRating AND :maxRating
          AND p.id NOT IN (SELECT puzzleId FROM puzzle_attempts WHERE solved = 1)
        ORDER BY EXISTS (SELECT 1 FROM puzzle_attempts a WHERE a.puzzleId = p.id), p.popularity DESC, p.nbPlays DESC
        LIMIT :limit
        """
    )
    suspend fun byTheme(theme: String, minRating: Int, maxRating: Int, limit: Int): List<PuzzleEntity>

    @Query(
        """
        SELECT * FROM puzzles WHERE rating BETWEEN :minRating AND :maxRating
          AND id NOT IN (SELECT puzzleId FROM puzzle_attempts WHERE solved = 1)
        ORDER BY EXISTS (SELECT 1 FROM puzzle_attempts a WHERE a.puzzleId = puzzles.id), popularity DESC, nbPlays DESC
        LIMIT :limit
        """
    )
    suspend fun byRating(minRating: Int, maxRating: Int, limit: Int): List<PuzzleEntity>

    @Query(
        """
        SELECT p.* FROM puzzles p
        WHERE p.rating BETWEEN :minRating AND :maxRating
          AND (:theme IS NULL OR EXISTS (SELECT 1 FROM puzzle_themes t WHERE t.puzzleId = p.id AND t.theme = :theme))
        ORDER BY (SELECT MAX(a.attemptedAt) FROM puzzle_attempts a WHERE a.puzzleId = p.id),
            ABS(p.rating - :target), p.popularity DESC, p.nbPlays DESC, p.id
        LIMIT :limit
        """
    )
    suspend fun training(theme: String?, minRating: Int, maxRating: Int, target: Int, limit: Int): List<PuzzleEntity>

    @Query("SELECT * FROM puzzles WHERE id IN (SELECT DISTINCT puzzleId FROM puzzle_attempts)")
    suspend fun attemptedPuzzles(): List<PuzzleEntity>

    @Query("SELECT * FROM puzzles ORDER BY id LIMIT 1 OFFSET :offset")
    suspend fun puzzleAt(offset: Int): PuzzleEntity?

    @Query("SELECT DISTINCT theme FROM puzzle_themes ORDER BY theme")
    suspend fun themes(): List<String>

    @Insert
    suspend fun insertAttempt(attempt: PuzzleAttemptEntity): Long

    @Query("SELECT * FROM puzzle_attempts ORDER BY attemptedAt")
    fun observeAttempts(): Flow<List<PuzzleAttemptEntity>>

    @Query("SELECT * FROM puzzle_attempts ORDER BY attemptedAt")
    suspend fun attempts(): List<PuzzleAttemptEntity>
}

@Dao
interface SyncDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putMonth(month: SyncMonthEntity)

    @Query("SELECT * FROM sync_months WHERE username = :username")
    suspend fun months(username: String): List<SyncMonthEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(kv: KvEntity)

    @Query("SELECT value FROM kv WHERE `key` = :key")
    suspend fun get(key: String): String?

    @Query("SELECT value FROM kv WHERE `key` = :key")
    fun observe(key: String): Flow<String?>

    @Query("DELETE FROM kv WHERE `key` = :key")
    suspend fun remove(key: String)

    @Query("DELETE FROM sync_months WHERE username = :username")
    suspend fun deleteMonths(username: String)
}

@Dao
interface ImportDao {
    @Insert
    suspend fun insertBatch(batch: ImportBatchEntity): Long

    @Update
    suspend fun updateBatch(batch: ImportBatchEntity)

    @Insert
    suspend fun insertIssues(issues: List<ImportIssueEntity>)

    @Query("SELECT * FROM import_batches ORDER BY startedAt DESC")
    fun observeBatches(): Flow<List<ImportBatchEntity>>

    @Query("SELECT * FROM import_issues WHERE batchId = :batchId")
    suspend fun issues(batchId: Long): List<ImportIssueEntity>

    @Query("SELECT * FROM import_batches WHERE id = :id")
    suspend fun batch(id: Long): ImportBatchEntity?
}
