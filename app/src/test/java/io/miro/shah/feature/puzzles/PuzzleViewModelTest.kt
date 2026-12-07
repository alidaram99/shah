package io.miro.shah.feature.puzzles

import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.data.db.PuzzleAttemptEntity
import io.miro.shah.core.data.db.PuzzleEntity
import io.miro.shah.feature.MainDispatcherRule
import io.miro.shah.feature.today.BoardMotion
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PuzzleViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    @Test fun validatesSetupAndReplaysOpponentThenSavesOneResult() = runTest {
        val repo = Repo()
        val vm = PuzzleViewModel(repo, PuzzleFilter("fork", 800, 1000), replyDelayMs = 25)
        runCurrent()
        assertEquals(Side.BLACK, vm.state.value.side)
        assertEquals(Position.START.play("e2e4").fen, vm.state.value.board.fen)
        vm.move("e7e5")
        assertEquals(PuzzlePhase.REPLY, vm.state.value.phase)
        assertFalse(vm.state.value.board.interactive)
        advanceUntilIdle()
        assertEquals("g1f3", vm.state.value.board.lastMoveUci)
        assertEquals(BoardMotion.OPPONENT, vm.state.value.board.motion)
        vm.move("b8c6")
        vm.move("b8c6")
        advanceUntilIdle()
        assertEquals(listOf(true to false), repo.saved)
        assertTrue(vm.state.value.rating > vm.state.value.previousRating)
        vm.next()
        runCurrent()
        assertEquals(PuzzlePhase.PLAY, vm.state.value.phase)
    }

    @Test fun wrongMoveStaysInBranchAndHintsProgressFromPieceToArrow() = runTest {
        val repo = Repo()
        val vm = PuzzleViewModel(repo, replyDelayMs = 0)
        runCurrent()
        val start = vm.state.value.board.fen
        vm.move("a1a8") // Illegal, so it cannot count as an attempt.
        assertFalse(vm.state.value.wrong)
        vm.move("c7c5")
        assertEquals(PuzzlePhase.WRONG, vm.state.value.phase)
        advanceUntilIdle()
        assertNotEquals(start, vm.state.value.exploration?.fen)
        val wrong = vm.state.value.exploration!!.model.currentId
        vm.backToPuzzle()
        assertEquals(start, vm.state.value.exploration?.fen)
        assertTrue(vm.state.value.exploration!!.model.nodes.containsKey(wrong))
        vm.hint()
        assertNotNull(vm.state.value.board.hintSquare)
        assertTrue(vm.state.value.board.arrows.isEmpty())
        vm.hint()
        assertEquals(1, vm.state.value.board.arrows.size)
        vm.move("e7e5")
        advanceUntilIdle()
        vm.move("b8c6")
        advanceUntilIdle()
        assertEquals(listOf(false to true), repo.saved)
        assertTrue(vm.state.value.rating < vm.state.value.previousRating)
    }

    @Test fun skipsIllegalStoredLinesAndCanChangeFreeFilters() = runTest {
        val repo = Repo(moves = "e2e4 e7e5 g1f3 a1a8")
        val vm = PuzzleViewModel(repo)
        advanceUntilIdle()
        assertEquals(PuzzlePhase.EMPTY, vm.state.value.phase)
        val filter = PuzzleFilter("pin", 1200, 1300)
        vm.browse(filter)
        advanceUntilIdle()
        assertEquals(filter, repo.filter)
        assertTrue(repo.saved.isEmpty())
    }

    @Test fun recordsAfterAStoredFinalOpponentReply() = runTest {
        val repo = Repo(moves = "e2e4 e7e5 g1f3")
        val vm = PuzzleViewModel(repo, replyDelayMs = 25)
        runCurrent()
        vm.move("e7e5")
        advanceUntilIdle()
        assertEquals("g1f3", vm.state.value.board.lastMoveUci)
        assertEquals(PuzzlePhase.RESULT, vm.state.value.phase)
        assertFalse(vm.state.value.board.interactive)
        assertEquals(listOf(true to false), repo.saved)
    }

    @Test fun eitherColourBranchesWithoutAnAttemptAndKeepsSiblingMoves() = runTest {
        val repo = Repo()
        val vm = PuzzleViewModel(repo)
        runCurrent()
        vm.move("g1f3")
        assertEquals(PuzzlePhase.WRONG, vm.state.value.phase)
        assertTrue(vm.state.value.exploration!!.current!!.passed)
        assertFalse(vm.state.value.wrong)
        vm.backToPuzzle()
        vm.move("c7c5")
        val branch = vm.state.value.exploration!!
        assertEquals(setOf("g1f3", "c7c5"), branch.rows().map { it.node.move!!.uci }.toSet())
        assertTrue(repo.saved.isEmpty())
    }

    @Test fun publishesSuccessBeforeTheAttemptIsSaved() = runTest {
        val repo = Repo(moves = "e2e4 e7e5", saveDelay = 500)
        val vm = PuzzleViewModel(repo)
        runCurrent()
        vm.move("e7e5")
        assertEquals(PuzzlePhase.SAVING, vm.state.value.phase)
        assertFalse(vm.state.value.wrong)
        assertTrue(repo.saved.isEmpty())
        advanceUntilIdle()
        assertEquals(PuzzlePhase.RESULT, vm.state.value.phase)
    }

    @Test fun sprintExpiresAndCanRestartWithoutWaiting() = runTest {
        val clock = object : io.miro.shah.feature.today.TodayClock by io.miro.shah.feature.today.TodayClock.System {
            override fun now() = testScheduler.currentTime
        }
        val repo = Repo(moves = "e2e4 e7e5")
        val vm = PuzzleViewModel(repo, clock = clock, mode = PuzzleMode.SPRINT)
        runCurrent()
        assertEquals(180, vm.state.value.secondsLeft)
        advanceTimeBy(180_000)
        runCurrent()
        assertTrue(vm.state.value.ended)
        vm.move("e7e5")
        assertTrue(repo.saved.isEmpty())
        vm.restart()
        runCurrent()
        assertFalse(vm.state.value.ended)
        assertEquals(180, vm.state.value.secondsLeft)
        advanceTimeBy(180_001)
    }

    @Test fun survivalEndsAfterThreeMissesAndAllowsAnotherRun() = runTest {
        val repo = Repo()
        val vm = PuzzleViewModel(repo, mode = PuzzleMode.SURVIVAL)
        runCurrent()
        repeat(3) {
            vm.reveal()
            advanceUntilIdle()
            vm.next()
            advanceUntilIdle()
        }
        assertEquals(3, vm.state.value.misses)
        assertTrue(vm.state.value.ended)
        assertEquals(3, repo.saved.size)
        vm.restart()
        advanceUntilIdle()
        assertEquals(0, vm.state.value.misses)
        assertFalse(vm.state.value.ended)
    }

    @Test fun themePracticeStartsAtThePlayersLevel() = runTest {
        val repo = Repo()
        PuzzleViewModel(repo, PuzzleFilter("fork"))
        advanceUntilIdle()
        assertEquals(PuzzleFilter("fork", 600, 1000), repo.filter)
    }

    private class Repo(moves: String = "e2e4 e7e5 g1f3 b8c6", private val saveDelay: Long = 0) : PuzzleTrainingRepository {
        private val puzzle = PuzzleEntity("demo", Position.START.fen, moves, 900, 60, 80, 20, "fork")
        var filter: PuzzleFilter? = null
        val saved = mutableListOf<Pair<Boolean, Boolean>>()
        override suspend fun themes() = listOf("fork", "pin")
        override suspend fun load(filter: PuzzleFilter, limit: Int): List<PuzzleEntity> {
            this.filter = filter
            return listOf(puzzle)
        }
        override suspend fun attempts() = emptyList<PuzzleAttemptEntity>()
        override suspend fun record(puzzle: PuzzleEntity, theme: String?, solved: Boolean, hintUsed: Boolean, elapsedMs: Long) {
            kotlinx.coroutines.delay(saveDelay)
            saved += solved to hintUsed
        }
    }
}
