package io.miro.shah.feature.session

import io.miro.shah.core.data.db.StepStatus
import io.miro.shah.feature.MainDispatcherRule
import io.miro.shah.feature.session.FakeSessionPorts.Companion.at
import io.miro.shah.feature.today.AnalysisProgress
import io.miro.shah.feature.today.MomentKey
import java.time.LocalDate
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** The session state machine: hub states, resume, day boundary, rest day, partial session, step order. */
@OptIn(ExperimentalCoroutinesApi::class)
class SessionLogicTest {
    @get:Rule val main = MainDispatcherRule()
    private val zone = FakeSessionPorts.ZONE
    private val day = LocalDate.of(2027, 3, 10)

    private fun hub(ports: FakeSessionPorts, progress: DayProgress = DayProgress(day.toString()), games: Int = 12, analysing: Boolean = false, cards: Int = 5) =
        SessionLogic.hub(HubInput(ports.sessions.value.getValue(day), progress, games, analysing, cards))

    @Test fun dayBoundaryIs0400() {
        assertEquals(LocalDate.of(2027, 3, 9), SessionDay.date(at(2027, 3, 10, 1, 30), zone))
        assertEquals(LocalDate.of(2027, 3, 9), SessionDay.date(at(2027, 3, 10, 3, 59), zone))
        assertEquals(day, SessionDay.date(at(2027, 3, 10, 4, 0), zone))
        // A session opened at 01:30 is the evening before's session.
        val ports = FakeSessionPorts(nowMs = at(2027, 3, 11, 1, 30))
        assertEquals(day, ports.today())
    }

    @Test fun readyHasOneStartButtonToTheFirstStep() {
        val ports = FakeSessionPorts().apply { plan(review = listOf(1, 2, 3)) }
        val m = hub(ports)
        assertEquals(HubKind.READY, m.kind)
        assertEquals(HubPrimary.Start, m.primary)
        assertEquals(StepKind.FIX, m.target)
        assertEquals(listOf(NodeState.CURRENT, NodeState.UPCOMING, NodeState.UPCOMING, NodeState.UPCOMING), m.steps.map { it.state })
        assertEquals(3, m.step(StepKind.REVIEW).dueCount)
        assertEquals(10, m.goalMinutes)
    }

    @Test fun resumeContinuesAtTheExactStepWithItsInnerProgress() {
        val ports = FakeSessionPorts().apply { plan(fix = StepStatus.DONE, review = listOf(1, 2, 3)) }
        val progress = DayProgress(day.toString(), setOf("fix", "learn"),
            learn = LearnRecord("FORK", "fork", listOf("a", "b", "c"), mapOf("a" to PuzzleOutcome.SOLVED), ideaSeen = true))
        val m = hub(ports, progress)
        assertEquals(HubKind.IN_PROGRESS, m.kind)
        assertEquals(HubPrimary.Continue(StepKind.LEARN, 2, 3), m.primary) // "Continue: Learn (2 of 3)"
        assertEquals(NodeState.DONE, m.step(StepKind.FIX).state)
        assertEquals(NodeState.IN_PROGRESS, m.step(StepKind.LEARN).state)
        assertEquals(1 to 3, m.step(StepKind.LEARN).inner)
        // about 2 puzzles + 3 positions left
        assertEquals(2 + 3, m.minutesLeft)
    }

    @Test fun trainingDoneThenAllDoneHasNoFilledButton() {
        val ports = FakeSessionPorts().apply { plan(fix = StepStatus.DONE, learn = StepStatus.DONE, review = listOf(1)) }
        ports.sessions.value = ports.sessions.value.mapValues { (_, s) -> s.copy(steps = s.steps.map { if (it.kind.name == "REVIEW") it.copy(status = StepStatus.DONE) else it }) }
        val done = hub(ports)
        assertEquals(HubKind.TRAINING_DONE, done.kind)
        assertEquals(HubPrimary.PlayRapid, done.primary)
        ports.sessions.value = ports.sessions.value.mapValues { (_, s) -> s.copy(steps = s.steps.map { if (it.kind.name == "PLAY") it.copy(status = StepStatus.SKIPPED) else it }) }
        val all = hub(ports)
        assertEquals(HubKind.ALL_DONE, all.kind)
        assertNull(all.primary)
        assertNull(all.target)
    }

    @Test fun firstDayNothingDueNoGamesAndPreparing() {
        val ports = FakeSessionPorts().apply { plan(review = emptyList()) }
        val first = hub(ports, cards = 0)
        assertTrue(first.firstDay)
        assertEquals(RestReason.STARTS_TOMORROW, first.step(StepKind.REVIEW).rest)
        assertEquals(RestReason.NOTHING_DUE, hub(ports, cards = 4).step(StepKind.REVIEW).rest)

        val none = FakeSessionPorts().apply { plan(review = emptyList(), fixMoment = null) }
        val noGames = SessionLogic.hub(HubInput(none.sessions.value.getValue(day), DayProgress(day.toString()), 0, false, 0))
        assertTrue(noGames.noGames)
        assertEquals(RestReason.NEEDS_GAMES, noGames.step(StepKind.FIX).rest)
        assertEquals(HubPrimary.StartWithLearn, noGames.primary)
        assertEquals(StepKind.LEARN, noGames.target)

        val preparing = SessionLogic.hub(HubInput(none.sessions.value.getValue(day), DayProgress(day.toString()), 10, true, 3))
        assertEquals(HubKind.PREPARING, preparing.kind)
        assertEquals(NodeState.PREPARING, preparing.step(StepKind.FIX).state)
        assertEquals(HubPrimary.StartWithLearn, preparing.primary)

        val noMistake = SessionLogic.hub(HubInput(none.sessions.value.getValue(day), DayProgress(day.toString()), 10, false, 3))
        assertEquals(RestReason.NO_NEW_MISTAKES, noMistake.step(StepKind.FIX).rest)
        assertEquals(HubKind.READY, noMistake.kind)
    }

    @Test fun nextStepSkipsRestStepsAndEndsWithRecap() {
        val ports = FakeSessionPorts().apply { plan(review = emptyList()) } // Review has nothing due
        val s = ports.sessions.value.getValue(day)
        assertEquals(NextTarget.Step(StepKind.LEARN), StepFlow.next(s, StepKind.FIX))
        // After Learn, Review is `rest`: "Finish session" → Recap (Play never blocks).
        val afterFix = s.copy(steps = s.steps.map { if (it.kind.name == "FIX") it.copy(status = StepStatus.DONE) else it })
        assertEquals(NextTarget.Recap, StepFlow.next(afterFix, StepKind.LEARN))
        // Out of order: Learn first, then the earlier Fix is next.
        assertEquals(NextTarget.Step(StepKind.FIX), StepFlow.next(s, StepKind.LEARN))
        assertEquals(NextTarget.Today, StepFlow.next(s, StepKind.PLAY))
        assertEquals(StepKind.LEARN, SessionLogic.lastTrainingStep(s))
    }

    @Test fun partialSessionWhenATrainingStepWasSkipped() {
        val ports = FakeSessionPorts().apply { plan(fix = StepStatus.SKIPPED, learn = StepStatus.DONE, review = emptyList()) }
        val s = ports.sessions.value.getValue(day)
        assertTrue(SessionLogic.trainingDone(s))
        assertTrue(SessionLogic.partial(s))
        assertFalse(SessionLogic.allDone(s))
        assertFalse(SessionLogic.partial(FakeSessionPorts().plan(fix = StepStatus.DONE, learn = StepStatus.DONE)))
    }

    @Test fun streakWithOneRestDayPerRollingWeek() {
        fun d(n: Int) = day.minusDays(n.toLong())
        // Trained 3 days ago and 2 days ago, missed yesterday: still alive this morning (yesterday = rest day).
        val morning = SessionStreak.compute(setOf(d(3), d(2)), day)
        assertEquals(2, morning.days)
        assertFalse(morning.countedToday)
        assertEquals(setOf(d(1)), morning.restDays)
        // Trains today: 3 days, the rest day doesn't add.
        assertEquals(3, SessionStreak.compute(setOf(d(3), d(2), day), day).days)
        // Two missed days in a row end it.
        assertEquals(0, SessionStreak.compute(setOf(d(4), d(3)), day).days)
        // A second rest day inside 7 days is not covered: d(2) is a rest day, d(5) can't be one → today, d1, d3, d4.
        val twoGaps = setOf(d(6), d(4), d(3), d(1), day)
        assertEquals(4, SessionStreak.compute(twoGaps, day).days)
        assertEquals(setOf(d(2)), SessionStreak.compute(twoGaps, day).restDays)
        // 7+ days apart: both covered.
        val spaced = setOf(d(9), d(7), d(6), d(5), d(4), d(3), d(2), d(0)).toSet() // gaps at d(8) and d(1)
        assertEquals(8, SessionStreak.compute(spaced, day).days)
        assertEquals(8, SessionStreak.compute(spaced, day).longest)
    }

    @Test fun recapStreakLine() {
        fun d(n: Int) = day.minusDays(n.toLong())
        assertEquals(StreakLine.STARTED, RecapViewModel.streakLine(setOf(day), day, SessionStreak.compute(setOf(day), day)))
        val kept = setOf(d(10), d(9), d(8), d(7), d(2), d(1), day) // longest before = 4
        assertEquals(StreakLine.KEPT, RecapViewModel.streakLine(kept, day, SessionStreak.compute(kept, day)))
        val record = setOf(d(3), d(2), d(1), day)
        assertEquals(StreakLine.RECORD, RecapViewModel.streakLine(record, day, SessionStreak.compute(record, day)))
        val week = (0..6).map { d(it) }.toSet()
        assertEquals(StreakLine.MILESTONE, RecapViewModel.streakLine(week, day, SessionStreak.compute(week, day)))
    }

    @Test fun hubViewModelFollowsTheStoredSessionAndReplansWhenAnalysisEnds() = runTest {
        val ports = FakeSessionPorts().apply { plan(review = listOf(1, 2), fixMoment = null); analysis.value = AnalysisProgress(10, 3, 7, 0) }
        val store = MemoryProgressStore()
        val vm = SessionHubViewModel(ports, store)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect() }
        runCurrent()
        val preparing = vm.state.value as HubUi.Ready
        assertEquals(HubKind.PREPARING, preparing.model.kind)
        assertEquals(0, ports.replans)
        ports.analysis.value = AnalysisProgress(10, 10, 0, 0)
        runCurrent()
        assertEquals(1, ports.replans)
        // Opening a step marks it started (the hub then says "Continue").
        ports.plan(review = listOf(1, 2), fixMoment = MomentKey("g1", 18))
        vm.onOpenStep(StepKind.FIX)
        runCurrent()
        val resumed = vm.state.value as HubUi.Ready
        assertEquals(HubKind.IN_PROGRESS, resumed.model.kind)
        assertEquals(HubPrimary.Continue(StepKind.FIX, null, null), resumed.model.primary)
    }
}
