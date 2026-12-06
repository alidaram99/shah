package io.miro.shah.feature.today

import io.miro.shah.core.data.db.MomentAttemptEntity
import io.miro.shah.core.data.db.PuzzleAttemptEntity
import io.miro.shah.core.data.profile.PuzzleRecommendation
import kotlinx.coroutines.flow.Flow

/*
 * Ports of the training screens. The ViewModels only see these interfaces, so unit tests use fakes;
 * [ShahTrainingRepository] / [EngineMoveJudge] / [PrefsTodayPlanStore] implement them over :core:data and :core:engine.
 */

/** Ali's moments, attempts and analysis state (backed by `ShahData`). */
interface TrainingRepository {
    fun observeGameCount(): Flow<Int>

    /** The selector's current picks (recent, repeated themes, never trained): `ProfileRepository.observeTodayMoments`. */
    fun observeCandidates(count: Int): Flow<List<TrainingMoment>>

    /** The given positions (missing ones are left out), in the order of [keys]. */
    fun observeMoments(keys: List<MomentKey>): Flow<List<TrainingMoment>>

    fun observeMomentAttempts(): Flow<List<MomentAttemptEntity>>
    fun observePuzzleAttempts(): Flow<List<PuzzleAttemptEntity>>
    fun observePuzzleRecommendation(): Flow<PuzzleRecommendation>
    fun observeAnalysisProgress(): Flow<AnalysisProgress>

    suspend fun recordMomentAttempt(key: MomentKey, found: Boolean, revealed: Boolean)
}

/** Stores today's pinned plan (one per day). */
interface TodayPlanStore {
    suspend fun load(): TodayPlan?
    suspend fun save(plan: TodayPlan)
}

/**
 * Judges a move in a training position with the engine. Scores are win chances (0–100) for the side to move in
 * [fen]; [loss] = best − played (≥ 0). [reply] is the opponent's best answer to the move (the refutation line).
 */
interface MoveJudge {
    suspend fun judge(fen: String, uci: String): MoveVerdict
}

data class MoveVerdict(
    val uci: String,
    val bestUci: String?,
    val winBest: Double,
    val winPlayed: Double,
    /** Engine line after the judged move, opponent first (UCI). */
    val reply: List<String>,
    /** Engine best line from the position (UCI). */
    val bestLine: List<String>,
) {
    val loss: Double get() = (winBest - winPlayed).coerceAtLeast(0.0)
}

/** Clock + time zone, injectable for tests. */
interface TodayClock {
    fun now(): Long
    /** Local date "YYYY-MM-DD" of [ms]. */
    fun day(ms: Long): String
    /** 0–23 local hour of [ms]. */
    fun hour(ms: Long): Int

    companion object {
        val System: TodayClock = object : TodayClock {
            override fun now() = java.lang.System.currentTimeMillis()
            override fun day(ms: Long) = java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toString()
            override fun hour(ms: Long) = java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault()).hour
        }
    }
}
