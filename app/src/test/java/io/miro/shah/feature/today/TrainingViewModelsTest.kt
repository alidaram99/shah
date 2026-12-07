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
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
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

    @Test fun trainerHasNoDailyCapAndKeepsServingUntriedMoments() = runTest {
        // Wave 9: no MOMENTS_PER_DAY. Five moments (more than the old cap of 3) are all served, one after another.
        val all = (1..5).map { moment("sample-$it") }
        val repo = Repo(all)
        val judge = object : MoveJudge {
            override suspend fun judge(fen: String, uci: String) = MoveVerdict(uci, "e2e4", 60.0, 60.0, emptyList(), emptyList())
        }
        val vm = MomentTrainerViewModel(repo, judge, { CoachSettings() }, all.first().key, clock = clock)
        runCurrent()
        val seen = mutableListOf<MomentKey>()
        repeat(all.size) { i ->
            assertEquals(TrainerPhase.SOLVING, vm.state.value.phase)
            assertEquals(i, vm.state.value.index)
            seen += vm.state.value.moment!!.key
            vm.onMove("e2e4")
            vm.next()
            advanceUntilIdle()
        }
        assertEquals(all.map { it.key }, seen)
        assertEquals("the summary only comes when no untried moment is left", TrainerPhase.SUMMARY, vm.state.value.phase)
        assertEquals(5, repo.attempts.value.size)
        // New untried moments (a new game) keep the run going from the summary screen's next visit.
        repo.extra.value = listOf(moment("sample-6"))
        val again = MomentTrainerViewModel(repo, judge, { CoachSettings() }, MomentKey("sample-6", 1), clock = clock)
        runCurrent()
        assertEquals(MomentKey("sample-6", 1), again.state.value.moment?.key)
    }

    @Test fun trainerJudgesAndReplaysRefutationThenRecordsRetry() = runTest {
        val repo = Repo(listOf(first))
        val judge = object : MoveJudge {
            override suspend fun judge(fen: String, uci: String) =
                MoveVerdict(uci, "e2e4", 80.0, 20.0, listOf("d7d5", "c2c4"), emptyList())
        }
        val vm = MomentTrainerViewModel(repo, judge, { CoachSettings() }, first.key, clock = clock, undoDelayMs = 20)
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

    @Test fun trainerAcceptsEngineJudgedAlternativeAndAdvancesToTheNextMoment() = runTest {
        val repo = Repo(listOf(first, second))
        val judge = object : MoveJudge {
            override suspend fun judge(fen: String, uci: String) =
                MoveVerdict(uci, "e2e4", 60.0, 60.0, emptyList(), emptyList())
        }
        val vm = MomentTrainerViewModel(repo, judge, { CoachSettings() }, first.key, clock = clock)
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

    @Test fun trainerAcceptsAnyMateAtOnceEvenWhenTheEngineCannotCheck() = runTest {
        // Black to move with two mates in one: Rd1# (stored) and Re1#.
        val mate = TrainingMoment(MomentKey("mate", 1), "synthetic", "3rr1k1/8/8/8/8/P7/5PPP/6K1 b - - 0 1", "g8h8", "d8d1",
            listOf("d8d1"), listOf("d8d1"), "MISS", "MISS", 20.0, emptyList(), emptyList(), "Example", 900, "rapid", 100, Side.BLACK)
        val repo = Repo(listOf(mate))
        val judge = object : MoveJudge {
            override suspend fun judge(fen: String, uci: String): MoveVerdict = error("no engine")
        }
        val vm = MomentTrainerViewModel(repo, judge, { CoachSettings() }, mate.key, clock = clock)
        runCurrent()
        vm.onMove("e8e1")
        advanceUntilIdle()
        assertEquals(TrainerPhase.SOLVED, vm.state.value.phase)
        assertEquals(MomentFeedback.Correct("Re1#", true, null), vm.state.value.feedback)
        assertEquals("e8e1", vm.state.value.board.lastMoveUci)
        assertTrue(repo.attempts.value.single().found)
    }

    private fun moment(id: String) = TrainingMoment(MomentKey(id, 1), "synthetic", Position.START.fen, "d2d4", "e2e4",
        listOf("e2e4"), listOf("e2e4"), "MISTAKE", "MISTAKE", 20.0, emptyList(), emptyList(), "Example",
        900, "rapid", 100, Side.WHITE)

    private class Repo(private val moments: List<TrainingMoment>) : TrainingRepository {
        val extra = MutableStateFlow(emptyList<TrainingMoment>())
        val attempts = MutableStateFlow(emptyList<MomentAttemptEntity>())
        val puzzleAttempts = MutableStateFlow(emptyList<PuzzleAttemptEntity>())
        override fun observeGameCount() = flowOf(moments.size)
        // Like the real selector: untried moments only.
        override fun observeCandidates(count: Int) = combine(extra, attempts) { more, tried ->
            (moments + more).filter { m -> tried.none { it.gameKey == m.key.gameKey && it.ply == m.key.ply } }.take(count)
        }
        override fun observeMoments(keys: List<MomentKey>) = extra.map { more -> keys.mapNotNull { key -> (moments + more).find { it.key == key } } }
        override fun observeMomentAttempts() = attempts
        override fun observePuzzleAttempts() = puzzleAttempts
        override fun observePuzzleRecommendation() = flowOf(PuzzleRecommendation("fork", null, 900, 700, 1100, "default"))
        override fun observeAnalysisProgress() = flowOf(AnalysisProgress(moments.size, moments.size, 0, 0))
        override suspend fun recordMomentAttempt(key: MomentKey, found: Boolean, revealed: Boolean) {
            attempts.value += MomentAttemptEntity(gameKey = key.gameKey, ply = key.ply, found = found, revealed = revealed, attemptedAt = 100)
        }
    }
}
