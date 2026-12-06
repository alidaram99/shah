package io.miro.shah.feature.today

import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.coach.config.CoachSettings
import io.miro.shah.core.data.db.MomentAttemptEntity
import io.miro.shah.core.data.db.PuzzleAttemptEntity
import io.miro.shah.core.data.profile.PuzzleRecommendation
import io.miro.shah.feature.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TrainingViewModelsTest {
    @get:Rule val main = MainDispatcherRule()
    private val clock = object : TodayClock {
        override fun now() = 100L
        override fun day(ms: Long) = "2026-01-01"
        override fun hour(ms: Long) = 12
    }
    private val first = moment("sample-1")
    private val second = moment("sample-2")

    @Test fun todayPinsPlanAndUpdatesProgressWhenAttemptsArrive() = runTest {
        val repo = Repo(listOf(first, second))
        val store = Store()
        val vm = TodayViewModel(repo, store, clock)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect() }
        runCurrent()
        val initial = vm.state.value as TodayUiState.Session
        assertEquals(listOf(first.key, second.key), initial.moments.map { it.key })
        assertEquals(listOf(first.key, second.key), store.plan?.moments)
        repo.recordMomentAttempt(first.key, true, false)
        repo.candidates.value = listOf(moment("sample-3"))
        repo.puzzleAttempts.value = listOf(PuzzleAttemptEntity(puzzleId = "p1", theme = "fork", puzzleRating = 900,
            solved = true, hintUsed = false, attemptedAt = 100))
        runCurrent()
        val updated = vm.state.value as TodayUiState.Session
        assertEquals(initial.moments.map { it.key }, updated.moments.map { it.key })
        assertEquals(MomentStatus.FOUND, updated.moments.first().status)
        assertNotEquals(initial.puzzles, updated.puzzles)
    }

    @Test fun trainerJudgesAndReplaysRefutationThenRecordsRetry() = runTest {
        val repo = Repo(listOf(first))
        val judge = object : MoveJudge {
            override suspend fun judge(fen: String, uci: String) =
                MoveVerdict(uci, "e2e4", 80.0, 20.0, listOf("d7d5", "c2c4"), emptyList())
        }
        val vm = MomentTrainerViewModel(repo, Store(), judge, { CoachSettings() }, first.key, clock = clock, undoDelayMs = 20)
        runCurrent()
        vm.onMove("d2d4")
        advanceUntilIdle()
        assertEquals(TrainerPhase.WRONG, vm.state.value.phase)
        assertEquals(listOf("d5", "c4"), (vm.state.value.feedback as MomentFeedback.Wrong).line)
        assertEquals(first.fen, vm.state.value.board.fen)
        vm.showWhy()
        assertEquals("d2d4", vm.state.value.board.lastMoveUci)
        assertTrue(vm.stepReplay())
        assertEquals("d7d5", vm.state.value.board.lastMoveUci)
        assertFalse(vm.stepReplay())
        vm.endReplay()
        vm.onMove("e2e4")
        vm.next()
        advanceUntilIdle()
        assertFalse(repo.attempts.value.single().found)
        assertEquals(MomentStatus.REVISIT, vm.state.value.summary.single().status)
    }

    @Test fun trainerAcceptsEngineJudgedAlternativeAndAdvancesPinnedSession() = runTest {
        val repo = Repo(listOf(first, second))
        val store = Store(TodayPlan(clock.day(100), 100, listOf(first.key, second.key), "fork", 700, 1100))
        val judge = object : MoveJudge {
            override suspend fun judge(fen: String, uci: String) =
                MoveVerdict(uci, "e2e4", 60.0, 60.0, emptyList(), emptyList())
        }
        val vm = MomentTrainerViewModel(repo, store, judge, { CoachSettings() }, first.key, clock = clock)
        runCurrent()
        vm.onMove("d2d4")
        advanceUntilIdle()
        assertFalse((vm.state.value.feedback as MomentFeedback.Correct).best)
        vm.next()
        runCurrent()
        assertEquals(second.key, vm.state.value.moment?.key)
        vm.reveal()
        vm.next()
        advanceUntilIdle()
        assertEquals(listOf(true, false), repo.attempts.value.map { it.found })
        assertTrue(repo.attempts.value.last().revealed)
    }

    private fun moment(id: String) = TrainingMoment(MomentKey(id, 1), "synthetic", Position.START.fen, "d2d4", "e2e4",
        listOf("e2e4"), listOf("e2e4"), "MISTAKE", "MISTAKE", 20.0, emptyList(), emptyList(), "Example",
        900, "rapid", 100, Side.WHITE)

    private class Store(var plan: TodayPlan? = null) : TodayPlanStore {
        override suspend fun load() = plan
        override suspend fun save(plan: TodayPlan) { this.plan = plan }
    }

    private class Repo(private val moments: List<TrainingMoment>) : TrainingRepository {
        val candidates = MutableStateFlow(moments)
        val attempts = MutableStateFlow(emptyList<MomentAttemptEntity>())
        val puzzleAttempts = MutableStateFlow(emptyList<PuzzleAttemptEntity>())
        override fun observeGameCount() = flowOf(moments.size)
        override fun observeCandidates(count: Int) = candidates.map { it.take(count) }
        override fun observeMoments(keys: List<MomentKey>) = flowOf(keys.mapNotNull { key -> moments.find { it.key == key } })
        override fun observeMomentAttempts() = attempts
        override fun observePuzzleAttempts() = puzzleAttempts
        override fun observePuzzleRecommendation() = flowOf(PuzzleRecommendation("fork", null, 900, 700, 1100, "default"))
        override fun observeAnalysisProgress() = flowOf(AnalysisProgress(moments.size, moments.size, 0, 0))
        override suspend fun recordMomentAttempt(key: MomentKey, found: Boolean, revealed: Boolean) {
            attempts.value += MomentAttemptEntity(gameKey = key.gameKey, ply = key.ply, found = found, revealed = revealed, attemptedAt = 100)
        }
    }
}
