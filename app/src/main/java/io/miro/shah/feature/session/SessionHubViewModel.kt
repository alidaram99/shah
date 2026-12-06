package io.miro.shah.feature.session

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.miro.shah.core.data.db.SessionStepKind
import io.miro.shah.core.data.db.StepStatus
import io.miro.shah.core.data.learning.DailySession
import io.miro.shah.core.data.learning.StepPayload
import io.miro.shah.feature.today.AnalysisProgress
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** The coach's reason for today's focus (H1 "Reason" line). */
data class FocusUi(
    val pattern: String?,
    val theme: String,
    /** Games in which the pattern came up (null = no evidence: default pattern / no games). */
    val games: Int?,
    val reason: String,
)

sealed interface HubUi {
    data object Loading : HubUi
    data object Failed : HubUi
    data class Ready(
        val date: LocalDate,
        val model: HubModel,
        val focus: FocusUi,
        val streak: StreakInfo,
        val week: Map<LocalDate, DayMark>,
        val analysis: AnalysisProgress,
        val offline: Boolean,
        /** Next due date after today (the "Next one: Tuesday" line), if any. */
        val nextDue: Long?,
        val progress: DayProgress,
        val playGameOpponent: String? = null,
    ) : HubUi
}

/**
 * H1 Today session hub. Reads (or makes) today's stored plan, follows its step statuses and the day's progress, and
 * derives the hub state with [SessionLogic.hub]. Re-plans the steps not started yet when Shah's analysis of new games
 * finishes (so "Preparing" turns into a Fix), never after he started.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SessionHubViewModel(
    private val port: HubPort,
    private val store: SessionProgressStore,
) : ViewModel() {
    private val reload = MutableStateFlow(0)
    private var replannedFor: Int = -1

    val state: StateFlow<HubUi> = reload.flatMapLatest { observe() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HubUi.Loading)

    fun retry() { reload.value++ }

    /** Back on screen: a new session day (04:00) or a returned step re-reads everything. */
    fun refresh() {
        val ready = state.value as? HubUi.Ready
        if (ready == null || ready.date != port.today()) reload.value++
    }

    private fun observe() = flow {
        val first = port.todaySession()
        val date = first.date
        store.load(date.toString())
        emitAll(
            combine(
                port.observeSession(date).filterNotNull(), store.progress.filterNotNull(), port.observeStudiedGames(),
                port.observeAnalysis(), port.observeCardCount(),
            ) { session, progress, games, analysis, cards ->
                maybeReplan(session, progress, games, analysis)
                build(session, progress.takeIf { it.date == date.toString() } ?: DayProgress(date.toString()), games, analysis, cards)
            },
        )
    }.catch { e -> if (e is CancellationException) throw e; emit(HubUi.Failed) }

    private suspend fun build(session: DailySession, progress: DayProgress, games: Int, analysis: AnalysisProgress, cards: Int): HubUi {
        val model = SessionLogic.hub(HubInput(session, progress, games, analysis.running > 0, cards, port.fixFromEarlierGame(session)))
        val days = runCatching { port.trainingDays() }.getOrDefault(TrainingDays(emptySet(), emptySet()))
        val today = session.date
        val streak = SessionStreak.compute(days.active, today)
        val week = (0..6).map { today.minusDays(6L - it) }
        return HubUi.Ready(
            date = today, model = model, focus = focus(session, games), streak = streak,
            week = SessionStreak.marks(week, days.full, days.active, streak.restDays),
            analysis = analysis, offline = port.isOffline(),
            nextDue = if (session.step(SessionStepKind.REVIEW).status == StepStatus.EMPTY) runCatching { port.nextDueAfterToday() }.getOrNull() else null,
            progress = progress, playGameOpponent = progress.play.foundOpponent,
        )
    }

    private suspend fun focus(session: DailySession, games: Int): FocusUi {
        val learn = session.step(SessionStepKind.LEARN).payload as? StepPayload.Learn
        val pattern = learn?.pattern
        val status = pattern?.let { runCatching { port.pattern(it) }.getOrNull() }
        return FocusUi(
            pattern = pattern, theme = learn?.puzzleTheme ?: "hangingPiece",
            games = status?.games?.takeIf { it > 0 && games > 0 && learn?.reason != "default" },
            reason = if (games == 0) "no-games" else learn?.reason ?: "default",
        )
    }

    /** One re-plan per change of analysed games while nothing has started (H1 Preparing → Ready). */
    private fun maybeReplan(session: DailySession, progress: DayProgress, games: Int, analysis: AnalysisProgress) {
        val started = progress.started.isNotEmpty() || session.steps.any { it.status == StepStatus.DONE || it.status == StepStatus.SKIPPED }
        if (started || games == 0 || analysis.running > 0) return
        val fixEmpty = session.step(SessionStepKind.FIX).status == StepStatus.EMPTY
        if (!fixEmpty || analysis.analysed == replannedFor) return
        replannedFor = analysis.analysed
        viewModelScope.launch { runCatching { port.replan() } }
    }

    /** Opening a step from the hub (Start / Continue / step sheet) marks it started. */
    fun onOpenStep(step: StepKind) {
        val ready = state.value as? HubUi.Ready ?: return
        viewModelScope.launch { runCatching { store.update(ready.date.toString()) { it.start(step) } } }
    }
}
