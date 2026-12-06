package io.miro.shah.feature.today

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.miro.shah.core.chess.Side
import io.miro.shah.core.data.ShahData
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.stateIn

/** One moment on the Today screen. */
data class MomentCardUi(
    val key: MomentKey,
    val index: Int,
    val fen: String,
    val mySide: Side,
    val opponent: String?,
    val opponentRating: Int?,
    val timeClass: String?,
    val endTimeMs: Long?,
    val moveNumber: Int,
    val hook: MomentHook,
    val status: MomentStatus,
)

data class PuzzleStepUi(val theme: String, val minRating: Int, val maxRating: Int, val done: Int, val target: Int) {
    val complete: Boolean get() = done >= target
}

sealed interface TodayUiState {
    data object Loading : TodayUiState

    /** Nothing could be read (database error). Games are safe; "Try again". */
    data object Failed : TodayUiState

    /** No games yet: "Your moments come from your games" + import (callback). */
    data class NoGames(val greeting: Greeting) : TodayUiState

    data class Session(
        val greeting: Greeting,
        val moments: List<MomentCardUi>,
        val puzzles: PuzzleStepUi,
        /** Analysis is still running and no moment is ready yet. */
        val preparing: AnalysisProgress?,
        /** Games are analysed but nothing suitable was found. */
        val noMoments: Boolean,
        /** Analysis failed for every game it tried and no moment is ready. */
        val analysisFailed: Boolean,
    ) : TodayUiState {
        val current: MomentCardUi? get() = moments.firstOrNull { it.status == MomentStatus.TODO }
        val momentsDone: Boolean get() = moments.isNotEmpty() && current == null
        val found: Int get() = moments.count { it.status == MomentStatus.FOUND }
        val stepsTotal: Int get() = moments.size + puzzles.target
        val stepsDone: Int get() = moments.count { it.status != MomentStatus.TODO } + puzzles.done.coerceAtMost(puzzles.target)
        val doneForToday: Boolean get() = (moments.isEmpty() || momentsDone) && puzzles.complete && !(moments.isEmpty() && preparing != null)
    }
}

data class Greeting(val partOfDay: PartOfDay, val name: String?, val streakDays: Int, val trainedToday: Boolean)

/**
 * Today: a ≈10-minute session — up to 3 key moments from his own games (pinned for the day), then a themed puzzle
 * set for his weakest pattern at his level. Progress comes from the attempts in `:core:data`, so it survives restarts.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TodayViewModel(
    private val repo: TrainingRepository,
    private val store: TodayPlanStore,
    private val clock: TodayClock = TodayClock.System,
    private val playerName: () -> String? = { null },
) : ViewModel() {

    private val retry = MutableStateFlow(0)

    val state: StateFlow<TodayUiState> = retry.flatMapLatest { session() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TodayUiState.Loading)

    fun retry() { retry.value++ }

    private fun session() = flow {
        var plan: TodayPlan? = store.load()
        val planFlow = combine(
            repo.observeCandidates(TodayPlan.MOMENTS_PER_DAY), repo.observePuzzleRecommendation(), repo.observeMomentAttempts(),
        ) { candidates, rec, attempts ->
            val now = clock.now()
            TodayLogic.plan(plan, clock.day(now), now, candidates, rec, attempts).also { p ->
                if (p != plan) { plan = p; store.save(p) }
            }
        }
        val withMoments = planFlow.flatMapLatest { p -> repo.observeMoments(p.moments).map { p to it } }
        emitAll(
            combine(
                withMoments, repo.observeGameCount(), repo.observeMomentAttempts(), repo.observePuzzleAttempts(), repo.observeAnalysisProgress(),
            ) { (p, moments), games, momentAttempts, puzzleAttempts, progress ->
                build(p, moments, games, momentAttempts, puzzleAttempts, progress)
            },
        )
    }.catch { emit(TodayUiState.Failed) }

    private fun build(
        plan: TodayPlan,
        moments: List<TrainingMoment>,
        games: Int,
        momentAttempts: List<io.miro.shah.core.data.db.MomentAttemptEntity>,
        puzzleAttempts: List<io.miro.shah.core.data.db.PuzzleAttemptEntity>,
        progress: AnalysisProgress,
    ): TodayUiState {
        val now = clock.now()
        val today = clock.day(now)
        val days = (momentAttempts.map { clock.day(it.attemptedAt) } + puzzleAttempts.map { clock.day(it.attemptedAt) }).toSet()
        val greeting = Greeting(TodayLogic.partOfDay(clock.hour(now)), playerName()?.takeIf { it.isNotBlank() },
            TodayLogic.streak(days, today), today in days)
        if (games == 0) return TodayUiState.NoGames(greeting)
        val cards = moments.mapIndexed { i, m ->
            MomentCardUi(m.key, i, m.fen, m.mySide, m.opponent, m.opponentRating, m.timeClass, m.endTimeMs, m.moveNumber, m.hook,
                TodayLogic.status(m.key, momentAttempts, plan.createdAt))
        }
        val puzzlesDone = puzzleAttempts.filter { it.attemptedAt >= plan.createdAt }.map { it.puzzleId }.distinct().size
        val empty = cards.isEmpty()
        val preparing = progress.takeIf { empty && it.running > 0 }
        return TodayUiState.Session(
            greeting = greeting,
            moments = cards,
            puzzles = PuzzleStepUi(plan.puzzleTheme, plan.puzzleMin, plan.puzzleMax, puzzlesDone, plan.puzzleTarget),
            preparing = preparing,
            noMoments = empty && preparing == null && progress.analysed > 0,
            analysisFailed = empty && preparing == null && progress.analysed == 0 && progress.failed > 0,
        )
    }

    companion object {
        /** Factory over `:core:data`. [playerName] is how the greeting addresses him (null = no name). */
        fun factory(data: ShahData, context: Context, playerName: () -> String? = { null }): ViewModelProvider.Factory = viewModelFactory {
            initializer { TodayViewModel(ShahTrainingRepository(data), PrefsTodayPlanStore(context), TodayClock.System, playerName) }
        }
    }
}
