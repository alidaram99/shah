package io.miro.shah.core.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/** Schema v3 learning tables (see `LearningEntities.kt`). Repositories wrap these; UI code should not call them. */
@Dao
interface LearningDao {
    // ---- review cards ----
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertCard(card: ReviewCardEntity): Long

    @Update
    suspend fun updateCard(card: ReviewCardEntity)

    @Query("SELECT * FROM review_cards WHERE id = :id")
    suspend fun card(id: Long): ReviewCardEntity?

    @Query("SELECT * FROM review_cards WHERE kind = :kind AND refKey = :refKey")
    suspend fun card(kind: String, refKey: String): ReviewCardEntity?

    @Query("SELECT * FROM review_cards ORDER BY id")
    suspend fun cards(): List<ReviewCardEntity>

    @Query("SELECT * FROM review_cards ORDER BY id")
    fun observeCards(): Flow<List<ReviewCardEntity>>

    @Query("SELECT * FROM review_cards WHERE patternKey = :patternKey ORDER BY id")
    suspend fun cardsForPattern(patternKey: String): List<ReviewCardEntity>

    /** Cards due at [now] (not suspended), most overdue first. */
    @Query("SELECT * FROM review_cards WHERE suspended = 0 AND due <= :now ORDER BY due, id LIMIT :limit")
    suspend fun due(now: Long, limit: Int): List<ReviewCardEntity>

    @Query("SELECT * FROM review_cards WHERE suspended = 0 AND due <= :now ORDER BY due, id LIMIT :limit")
    fun observeDue(now: Long, limit: Int): Flow<List<ReviewCardEntity>>

    @Query("SELECT COUNT(*) FROM review_cards WHERE suspended = 0 AND due <= :now")
    fun observeDueCount(now: Long): Flow<Int>

    // ---- review logs ----
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertLog(log: ReviewLogEntity): Long

    /** Removes one answer (the session's "Undo" / "That was a mis-tap"); the unique key is (card, time, source). */
    @Query("DELETE FROM review_logs WHERE cardId = :cardId AND reviewedAt = :reviewedAt AND source = :source")
    suspend fun deleteLog(cardId: Long, reviewedAt: Long, source: String): Int

    @Query("SELECT * FROM review_logs WHERE cardId = :cardId ORDER BY reviewedAt, id")
    suspend fun logs(cardId: Long): List<ReviewLogEntity>

    @Query("SELECT * FROM review_logs ORDER BY reviewedAt, id")
    suspend fun allLogs(): List<ReviewLogEntity>

    @Query("SELECT * FROM review_logs ORDER BY reviewedAt, id")
    fun observeLogs(): Flow<List<ReviewLogEntity>>

    // ---- player model ----
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putPatterns(rows: List<PlayerPatternEntity>)

    @Query("SELECT * FROM player_patterns WHERE patternKey = :key")
    suspend fun pattern(key: String): PlayerPatternEntity?

    @Query("SELECT * FROM player_patterns ORDER BY occurrences DESC, patternKey")
    suspend fun patterns(): List<PlayerPatternEntity>

    @Query("SELECT * FROM player_patterns ORDER BY occurrences DESC, patternKey")
    fun observePatterns(): Flow<List<PlayerPatternEntity>>

    /** Before a rebuild: rows without learning state are recomputed from scratch. */
    @Query("DELETE FROM player_patterns WHERE trainedSince IS NULL")
    suspend fun deleteUntrainedPatterns()

    @Query("DELETE FROM player_facts WHERE provenance = 'MEASURED'")
    suspend fun deleteMeasuredFacts()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putFacts(rows: List<PlayerFactEntity>)

    @Query("SELECT * FROM player_facts WHERE `key` = :key")
    suspend fun fact(key: String): PlayerFactEntity?

    @Query("SELECT * FROM player_facts ORDER BY `key`")
    suspend fun facts(): List<PlayerFactEntity>

    @Query("SELECT * FROM player_facts ORDER BY `key`")
    fun observeFacts(): Flow<List<PlayerFactEntity>>

    @Query("DELETE FROM player_facts WHERE `key` = :key")
    suspend fun deleteFact(key: String)

    // ---- recurrence ----
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putRecurrence(rows: List<RecurrenceEventEntity>)

    @Query("SELECT * FROM recurrence_events WHERE patternKey = :patternKey AND gameKey = :gameKey")
    suspend fun recurrence(patternKey: String, gameKey: String): RecurrenceEventEntity?

    @Query("SELECT * FROM recurrence_events WHERE gameKey = :gameKey ORDER BY patternKey")
    suspend fun recurrenceForGame(gameKey: String): List<RecurrenceEventEntity>

    @Query("SELECT * FROM recurrence_events ORDER BY detectedAt, id")
    suspend fun recurrences(): List<RecurrenceEventEntity>

    @Query("SELECT * FROM recurrence_events ORDER BY detectedAt DESC, id DESC")
    fun observeRecurrences(): Flow<List<RecurrenceEventEntity>>

    // ---- daily sessions ----
    // Never REPLACE a session: SQLite's REPLACE deletes the row first and the foreign-key cascade would drop its steps.
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertSession(session: DailySessionEntity)

    @Update
    suspend fun updateSession(session: DailySessionEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putSteps(steps: List<SessionStepEntity>)

    @Query("SELECT * FROM daily_sessions WHERE date = :date")
    suspend fun session(date: String): DailySessionEntity?

    @Query("SELECT * FROM daily_sessions WHERE date = :date")
    fun observeSession(date: String): Flow<DailySessionEntity?>

    @Query("SELECT * FROM daily_sessions ORDER BY date")
    suspend fun sessions(): List<DailySessionEntity>

    @Query("SELECT * FROM daily_sessions ORDER BY date DESC LIMIT :limit")
    fun observeRecentSessions(limit: Int): Flow<List<DailySessionEntity>>

    @Query("SELECT * FROM session_steps WHERE date = :date ORDER BY position")
    suspend fun steps(date: String): List<SessionStepEntity>

    @Query("SELECT * FROM session_steps WHERE date = :date ORDER BY position")
    fun observeSteps(date: String): Flow<List<SessionStepEntity>>

    @Query("SELECT * FROM session_steps ORDER BY date, position")
    suspend fun allSteps(): List<SessionStepEntity>

    @Query("DELETE FROM session_steps WHERE date = :date")
    suspend fun deleteSteps(date: String)

    // ---- wipe (restore in "replace" mode) ----
    @Query("DELETE FROM review_logs")
    suspend fun deleteAllLogs()

    @Query("DELETE FROM review_cards")
    suspend fun deleteAllCards()

    @Query("DELETE FROM player_patterns")
    suspend fun deleteAllPatterns()

    @Query("DELETE FROM player_facts")
    suspend fun deleteAllFacts()

    @Query("DELETE FROM recurrence_events")
    suspend fun deleteAllRecurrences()

    @Query("DELETE FROM session_steps")
    suspend fun deleteAllSteps()

    @Query("DELETE FROM daily_sessions")
    suspend fun deleteAllSessions()
}
