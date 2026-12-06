package io.miro.shah.feature.today

import android.content.Context
import io.miro.shah.core.data.ShahData
import io.miro.shah.core.data.db.AnalysisSource
import io.miro.shah.core.data.db.AnalysisStatus
import io.miro.shah.core.data.db.JobStatus
import io.miro.shah.core.data.db.MomentAttemptEntity
import io.miro.shah.core.data.db.PuzzleAttemptEntity
import io.miro.shah.core.data.profile.PuzzleRecommendation
import io.miro.shah.core.engine.Engine
import io.miro.shah.core.engine.Score
import io.miro.shah.core.engine.SearchLimit
import io.miro.shah.core.engine.Side as EngineSide
import kotlin.math.exp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

/** [TrainingRepository] over `ShahData` (`:core:data`). */
class ShahTrainingRepository(private val data: ShahData) : TrainingRepository {

    // Games Today can train from: the example, bot games and published imports do not count (StudyFilter).
    override fun observeGameCount(): Flow<Int> = data.games.observeStudiedGames().map { it.size }.distinctUntilChanged()

    override fun observeCandidates(count: Int): Flow<List<TrainingMoment>> =
        combine(data.profile.observeTodayMoments(count), data.games.observeGames()) { moments, games ->
            val byKey = games.associateBy { it.key }
            moments.mapNotNull { TrainingMoment.from(it, byKey[it.gameKey]) }
        }.distinctUntilChanged()

    override fun observeMoments(keys: List<MomentKey>): Flow<List<TrainingMoment>> {
        if (keys.isEmpty()) return flowOf(emptyList())
        val gameKeys = keys.map { it.gameKey }.distinct()
        return combine(gameKeys.map { data.games.observeDetail(it) }) { details ->
            val byGame = details.filterNotNull().associateBy { it.game.key }
            keys.mapNotNull { k ->
                val d = byGame[k.gameKey] ?: return@mapNotNull null
                val ready = d.analyses.filter { it.status == AnalysisStatus.READY }.map { it.id }.toSet()
                val rows = d.momentsBySource.values.flatten().filter { it.ply == k.ply && it.analysisId in ready }
                val row = rows.firstOrNull { it.source == AnalysisSource.SHAH_ENGINE } ?: rows.firstOrNull()
                row?.let { TrainingMoment.from(it, d.game) }
            }
        }.distinctUntilChanged()
    }

    override fun observeMomentAttempts(): Flow<List<MomentAttemptEntity>> = data.profile.observeMomentAttempts()
    override fun observePuzzleAttempts(): Flow<List<PuzzleAttemptEntity>> = data.puzzles.observeAttempts()
    override fun observePuzzleRecommendation(): Flow<PuzzleRecommendation> = data.profile.observePuzzleRecommendation()

    override fun observeAnalysisProgress(): Flow<AnalysisProgress> = data.games.observeGameList().map { list ->
        AnalysisProgress(
            games = list.size,
            analysed = list.count { it.shownAnalysis != null },
            running = list.count { it.job?.status == JobStatus.QUEUED || it.job?.status == JobStatus.RUNNING },
            failed = list.count { it.job?.status == JobStatus.FAILED },
        )
    }.distinctUntilChanged()

    override suspend fun recordMomentAttempt(key: MomentKey, found: Boolean, revealed: Boolean) {
        data.profile.recordMomentAttempt(key.gameKey, key.ply, found, revealed)
    }
}

/** Today's plan in private SharedPreferences (`shah_today`). Small JSON; one plan per day. */
class PrefsTodayPlanStore(context: Context) : TodayPlanStore {
    private val prefs = context.applicationContext.getSharedPreferences("shah_today", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun load(): TodayPlan? = withContext(Dispatchers.IO) {
        prefs.getString(KEY, null)?.let { runCatching { json.decodeFromString(TodayPlan.serializer(), it) }.getOrNull() }
    }

    override suspend fun save(plan: TodayPlan) = withContext(Dispatchers.IO) {
        prefs.edit().putString(KEY, json.encodeToString(TodayPlan.serializer(), plan)).apply()
    }

    private companion object { const val KEY = "plan" }
}

/**
 * [MoveJudge] with Stockfish: one search of the position (best line) and one after the move (the reply), both
 * capped so a judgement stays under ~5 s on the phone. Win chances use the `:core:analysis` curve.
 */
class EngineMoveJudge(
    private val engine: Engine,
    private val depth: Int = 16,
    private val maxMsPerSearch: Long = 2_500,
) : MoveJudge {
    private var cachedFen: String? = null
    private var cachedRoot: io.miro.shah.core.engine.EngineEval? = null

    override suspend fun judge(fen: String, uci: String): MoveVerdict {
        val root = cachedRoot?.takeIf { cachedFen == fen }
            ?: engine.analyse(fen, SearchLimit.Depth(depth, maxMsPerSearch), multiPv = 1).also { cachedFen = fen; cachedRoot = it }
        val stm = root.sideToMove
        val after = engine.analyse(fen, SearchLimit.Depth(depth, maxMsPerSearch), multiPv = 1, moves = listOf(uci))
        return MoveVerdict(
            uci = uci,
            bestUci = root.bestMove,
            winBest = root.score?.let { win(it, stm) } ?: 50.0,
            winPlayed = after.score?.let { win(it, stm) } ?: 50.0,
            reply = after.best?.moves.orEmpty(),
            bestLine = root.best?.moves.orEmpty(),
        )
    }

    companion object {
        /** Win chance (0–100) for [side]; same slope as `io.miro.shah.core.analysis.WinChance`. */
        fun win(score: Score, side: EngineSide): Double {
            val white = when (score) {
                is Score.Mate -> if (score.winner == EngineSide.WHITE) 100.0 else 0.0
                is Score.Cp -> 100 / (1 + exp(-io.miro.shah.core.analysis.WinChance.SLOPE * score.value.coerceIn(-4000, 4000)))
            }
            return if (side == EngineSide.WHITE) white else 100 - white
        }
    }
}
