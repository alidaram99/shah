package io.miro.shah.feature.puzzles

import io.miro.shah.core.analysis.EngineEval
import io.miro.shah.core.analysis.PvLine
import io.miro.shah.core.analysis.Score
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.data.db.PuzzleAttemptEntity
import io.miro.shah.core.data.db.PuzzleEntity
import io.miro.shah.core.data.learning.NemesisMappings
import io.miro.shah.core.data.learning.NemesisSeal
import io.miro.shah.core.data.learning.NemesisState
import io.miro.shah.core.data.db.PatternTrend
import io.miro.shah.feature.MainDispatcherRule
import io.miro.shah.feature.learn.LabEval
import io.miro.shah.feature.learn.LessonLab
import io.miro.shah.feature.learn.lessonExplanation
import io.miro.shah.feature.today.BoardMotion
import io.miro.shah.feature.today.MomentKey
import io.miro.shah.feature.today.TrainingMoment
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

    @Test fun wrongColourMoveIsRejectedAndLegalSiblingBranchesStayKept() = runTest {
        val repo = Repo()
        val vm = PuzzleViewModel(repo)
        runCurrent()
        // After 1. e4 it is Black's turn: White's g1f3 must be strictly rejected.
        vm.move("g1f3")
        assertEquals(PuzzlePhase.PLAY, vm.state.value.phase)
        assertTrue(vm.state.value.exploration!!.moves.isEmpty())
        assertFalse(vm.state.value.wrong)
        assertTrue(repo.saved.isEmpty())

        // A wrong legal Black move enters WRONG; a second consecutive Black move is rejected.
        vm.move("c7c5")
        assertEquals(PuzzlePhase.WRONG, vm.state.value.phase)
        vm.move("d7d6")
        assertEquals(listOf("c7c5"), vm.state.value.exploration!!.moves.map { it.uci })

        // Returning to puzzle and trying another legal Black move preserves sibling branches.
        vm.backToPuzzle()
        vm.move("d7d5")
        val branch = vm.state.value.exploration!!
        assertEquals(setOf("c7c5", "d7d5"), branch.rows().map { it.node.move!!.uci }.toSet())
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

    // After the setup move a2a3 Black has two mates in one: Rd1# and Re1#.
    private val twoRooks = "3rr1k1/8/8/8/8/8/P4PPP/6K1 w - - 0 1"
    private val mateInOne = "a2a3 d8d1"
    private val longer = "a2a3 g8h8 a3a4 d8d1"
    private fun after(fen: String, vararg moves: String) = moves.fold(Position.fromFen(fen)) { p, m -> p.play(m) }

    @Test fun anotherMateInOneSolvesARatedPuzzle() = runTest {
        val start = after(twoRooks, "a2a3")
        assertTrue(start.play("d8d1").isCheckmate)
        assertTrue(start.play("e8e1").isCheckmate)
        val repo = Repo(mateInOne, fen = twoRooks)
        val vm = PuzzleViewModel(repo)
        runCurrent()
        vm.move("e8e1")
        advanceUntilIdle()
        val s = vm.state.value
        assertEquals(PuzzlePhase.RESULT, s.phase)
        assertFalse(s.wrong)
        assertTrue(s.alternativeMate)
        assertEquals(start.play("e8e1").fen, s.board.fen)
        assertEquals("e8e1", s.board.lastMoveUci)
        assertEquals(BoardMotion.USER, s.board.motion)
        assertFalse(s.board.interactive)
        assertEquals(start.play("e8e1").fen, s.exploration!!.fen)
        assertEquals(1, s.solved)
        assertTrue(s.rating > s.previousRating)
        assertEquals(listOf(true to false), repo.saved)
        vm.next()
        runCurrent()
        assertFalse(vm.state.value.alternativeMate)
    }

    @Test fun theStoredMateIsNotReportedAsAnAlternative() = runTest {
        val vm = PuzzleViewModel(Repo(mateInOne, fen = twoRooks))
        runCurrent()
        vm.move("d8d1")
        advanceUntilIdle()
        assertEquals(PuzzlePhase.RESULT, vm.state.value.phase)
        assertFalse(vm.state.value.alternativeMate)
    }

    @Test fun anotherMateOnTheFinalStepOfALongerPuzzleSolvesIt() = runTest {
        val repo = Repo(longer, fen = twoRooks)
        val vm = PuzzleViewModel(repo)
        runCurrent()
        vm.move("g8h8")
        advanceUntilIdle()
        vm.move("e8e1")
        advanceUntilIdle()
        assertEquals(PuzzlePhase.RESULT, vm.state.value.phase)
        assertTrue(vm.state.value.alternativeMate)
        assertEquals(after(twoRooks, "a2a3", "g8h8", "a3a4", "e8e1").fen, vm.state.value.board.fen)
        assertEquals(listOf(true to false), repo.saved)
    }

    @Test fun aMateBeforeTheStoredLineEndsSolvesWithNoReply() = runTest {
        val repo = Repo(longer, fen = twoRooks)
        val vm = PuzzleViewModel(repo)
        runCurrent()
        vm.move("d8d1")
        advanceUntilIdle()
        assertEquals(PuzzlePhase.RESULT, vm.state.value.phase)
        assertEquals("d8d1", vm.state.value.board.lastMoveUci)
        assertEquals(after(twoRooks, "a2a3", "d8d1").fen, vm.state.value.exploration!!.fen)
        assertEquals(listOf(true to false), repo.saved)
    }

    @Test fun aMoveThatDoesNotMateIsStillWrong() = runTest {
        val repo = Repo(mateInOne, fen = twoRooks)
        val vm = PuzzleViewModel(repo)
        runCurrent()
        vm.move("e8e2")
        advanceUntilIdle()
        assertEquals(PuzzlePhase.WRONG, vm.state.value.phase)
        assertTrue(vm.state.value.wrong)
        assertFalse(vm.state.value.alternativeMate)
        assertTrue(repo.saved.isEmpty())
    }

    @Test fun anotherMateAfterAHintOrAMissIsRecordedLikeTheStoredMove() = runTest {
        val hinted = Repo(mateInOne, fen = twoRooks)
        val first = PuzzleViewModel(hinted)
        runCurrent()
        first.hint()
        first.move("e8e1")
        advanceUntilIdle()
        assertEquals(listOf(true to true), hinted.saved)
        assertEquals(0, first.state.value.solved)

        val missed = Repo(mateInOne, fen = twoRooks)
        val second = PuzzleViewModel(missed)
        runCurrent()
        second.move("e8e2")
        advanceUntilIdle()
        second.backToPuzzle()
        second.move("e8e1")
        advanceUntilIdle()
        assertEquals(PuzzlePhase.RESULT, second.state.value.phase)
        assertEquals(listOf(false to false), missed.saved)
    }

    @Test fun anotherMateCountsInSprintSurvivalThemeAndDaily() = runTest {
        for (mode in listOf(PuzzleMode.SPRINT, PuzzleMode.SURVIVAL, PuzzleMode.THEME, PuzzleMode.DAILY)) {
            val clock = object : io.miro.shah.feature.today.TodayClock by io.miro.shah.feature.today.TodayClock.System {
                override fun now() = testScheduler.currentTime
            }
            val repo = Repo(mateInOne, fen = twoRooks)
            val vm = PuzzleViewModel(repo, clock = clock, mode = mode)
            runCurrent()
            vm.move("e8e1")
            runCurrent()
            assertEquals(mode.name, listOf(true to false), repo.saved)
            assertEquals(mode.name, 0, vm.state.value.misses)
            if (mode == PuzzleMode.SPRINT) advanceTimeBy(180_001)
        }
    }

    @Test fun personalAlternativeFromTheGameStillSolvesAndAMateNotListedAlsoDoes() = runTest {
        fun personal(fen: String, solutions: List<String>, move: String): Pair<PuzzleViewModel, Repo> {
            val moment = TrainingMoment(MomentKey("g", 1), "synthetic", fen, null, solutions.first(), solutions, listOf(solutions.first()),
                "MISTAKE", "MISTAKE", 20.0, emptyList(), emptyList(), "Example", 900, "rapid", 100, Position.fromFen(fen).sideToMove)
            val repo = Repo(solutions.first(), fen = fen, personal = PersonalPuzzle(1, moment))
            val vm = PuzzleViewModel(repo, mode = PuzzleMode.PERSONAL)
            runCurrent()
            vm.move(move)
            advanceUntilIdle()
            return vm to repo
        }
        val (listed, first) = personal(Position.START.fen, listOf("e2e4", "d2d4"), "d2d4")
        assertEquals(PuzzlePhase.RESULT, listed.state.value.phase)
        assertEquals(Position.START.play("d2d4").fen, listed.state.value.board.fen)
        assertFalse(listed.state.value.alternativeMate)
        assertEquals(listOf(true to false), first.saved)

        val (mated, second) = personal(after(twoRooks, "a2a3").fen, listOf("d8d1"), "e8e1")
        assertEquals(PuzzlePhase.RESULT, mated.state.value.phase)
        assertTrue(mated.state.value.alternativeMate)
        assertEquals(listOf(true to false), second.saved)
    }

    @Test fun theExplanationOfAnotherMateDoesNotCallItAMistake() = runTest {
        // Like the real engine: it prefers the stored mate, and a finished position has no line to read.
        val lab = object : LessonLab {
            override suspend fun read(fen: String, you: Side, threat: Boolean): LabEval {
                val p = Position.fromFen(fen)
                if (p.legalMoves().isEmpty()) return LabEval(fen)
                val best = if (p.isLegal("d8d1")) "d8d1" else p.legalMoves().first().uci
                return LabEval(fen, record = EngineEval(fen, listOf(PvLine(1, Score.Mate(-1), listOf(best), 20))))
            }
        }
        val vm = PuzzleViewModel(Repo(mateInOne, fen = twoRooks), lab = lab)
        runCurrent()
        vm.move("e8e1")
        advanceUntilIdle()
        val context = requireNotNull(vm.state.value.exploration!!.tried!!.context)
        assertEquals("e8e1", context.uci)
        assertEquals(io.miro.shah.core.coach.coachmode.Verdict.BEST, context.verdict)
        for (arabic in listOf(false, true)) {
            val explanation = lessonExplanation(context, arabic)
            val text = (listOf(explanation.short.text) + explanation.rows.flatMap { r -> r.sentences.map { it.text } }).joinToString("\n")
            assertFalse(text, "Rd1" in text)
        }
    }

    @Test fun cleanPuzzleSolveInvokesNemesisRecordAndSurfacesUpdate() = runTest {
        val updated = NemesisState(
            patternKey = "FORK", power = 2, earnedSeals = setOf(NemesisSeal.PUZZLE), broken = false,
            brokenAt = null, cycle = 1, occurrences = 3, gamesCount = 2, trend = PatternTrend.STEADY,
            puzzleThemes = NemesisMappings.puzzleThemesFor("FORK"),
            steeringMotifs = NemesisMappings.steeringMotifsFor("FORK"),
        )
        val repo = Repo(nemesisResult = listOf(updated))
        val vm = PuzzleViewModel(repo, PuzzleFilter("fork", 800, 1000), replyDelayMs = 0)
        runCurrent()
        vm.move("e7e5")
        runCurrent()
        vm.move("b8c6")
        advanceUntilIdle()

        assertEquals(PuzzlePhase.RESULT, vm.state.value.phase)
        assertEquals(1, repo.nemesisCalls.size)
        assertEquals("demo", repo.nemesisCalls.single().second)
        assertTrue("fork" in repo.nemesisCalls.single().first)
        assertEquals(listOf(updated), vm.state.value.nemesisUpdated)
    }

    @Test fun wrongOrRevealedPuzzleDoesNotInvokeNemesisRecord() = runTest {
        val wrongRepo = Repo()
        val wrongVm = PuzzleViewModel(wrongRepo, PuzzleFilter("fork", 800, 1000), replyDelayMs = 0)
        runCurrent()
        wrongVm.move("a7a6") // wrong first attempt
        assertEquals(PuzzlePhase.WRONG, wrongVm.state.value.phase)
        wrongVm.backToPuzzle()
        wrongVm.move("e7e5")
        runCurrent()
        wrongVm.move("b8c6")
        advanceUntilIdle()
        assertEquals(PuzzlePhase.RESULT, wrongVm.state.value.phase)
        assertTrue("Wrong attempt must not earn Nemesis puzzle seal", wrongRepo.nemesisCalls.isEmpty())

        val revealRepo = Repo()
        val revealVm = PuzzleViewModel(revealRepo, PuzzleFilter("fork", 800, 1000), replyDelayMs = 0)
        runCurrent()
        revealVm.reveal()
        advanceUntilIdle()
        assertEquals(PuzzlePhase.RESULT, revealVm.state.value.phase)
        assertTrue("Revealed puzzle must not earn Nemesis puzzle seal", revealRepo.nemesisCalls.isEmpty())
    }


    @Test fun survivalRecordsNewPersonalBestOnRunEndAndReloadsGhostOnRestart() = runTest {
        val repo = Repo(moves = "e2e4 e7e5", initialPb = 1)
        val vm = PuzzleViewModel(repo, mode = PuzzleMode.SURVIVAL)
        runCurrent()
        assertEquals(1, vm.state.value.personalBest)
        assertFalse(vm.state.value.isNewPersonalBest)

        // Solve 2 puzzles cleanly (beats PB of 1)
        repeat(2) {
            vm.move("e7e5")
            advanceUntilIdle()
            vm.next()
            advanceUntilIdle()
        }
        assertEquals(2, vm.state.value.solved)
        assertFalse("PB persists when run finishes, not mid-run", vm.state.value.isNewPersonalBest)
        assertTrue(repo.savedPersonalBests.isEmpty())

        // 3 misses end the Survival run
        repeat(3) {
            vm.reveal()
            advanceUntilIdle()
            if (it < 2) {
                vm.next()
                advanceUntilIdle()
            }
        }
        assertTrue(vm.state.value.ended)
        assertTrue(vm.state.value.isNewPersonalBest)
        assertEquals(1, vm.state.value.previousPersonalBest)
        assertEquals(2, vm.state.value.personalBest)
        assertEquals(listOf(PuzzleMode.SURVIVAL to 2), repo.savedPersonalBests)

        // Transitioning to SUMMARY preserves the new personal best banner state
        vm.finish()
        advanceUntilIdle()
        assertEquals(PuzzlePhase.SUMMARY, vm.state.value.phase)
        assertTrue(vm.state.value.isNewPersonalBest)
        assertEquals(2, vm.state.value.personalBest)

        // Restarting loads the newly saved PB as the target ghost and clears isNewPersonalBest
        vm.restart()
        advanceUntilIdle()
        assertEquals(2, vm.state.value.personalBest)
        assertFalse(vm.state.value.isNewPersonalBest)
    }

    @Test fun sprintRecordsNewPersonalBestWhenTimerExpiresAndDoesNotRegressWhenNotBeaten() = runTest {
        val clock = object : io.miro.shah.feature.today.TodayClock by io.miro.shah.feature.today.TodayClock.System {
            override fun now() = testScheduler.currentTime
        }
        val repo = Repo(moves = "e2e4 e7e5", initialPb = 2)
        val vm = PuzzleViewModel(repo, clock = clock, mode = PuzzleMode.SPRINT)
        runCurrent()
        assertEquals(2, vm.state.value.personalBest)

        // Solve 3 puzzles cleanly to beat PB of 2
        repeat(3) {
            vm.move("e7e5")
            runCurrent()
            vm.next()
            runCurrent()
        }
        assertEquals(3, vm.state.value.solved)

        // Let the 3-minute sprint clock expire
        advanceTimeBy(180_000)
        runCurrent()
        assertTrue(vm.state.value.ended)
        assertTrue(vm.state.value.isNewPersonalBest)
        assertEquals(2, vm.state.value.previousPersonalBest)
        assertEquals(3, vm.state.value.personalBest)
        assertEquals(listOf(PuzzleMode.SPRINT to 3), repo.savedPersonalBests)

        // Second run: solve only 1 puzzle and let timer expire -> must NOT regress PB or flag new PB
        vm.restart()
        runCurrent()
        assertEquals(3, vm.state.value.personalBest)
        assertFalse(vm.state.value.isNewPersonalBest)
        vm.move("e7e5")
        runCurrent()
        advanceTimeBy(180_000)
        runCurrent()
        assertTrue(vm.state.value.ended)
        assertFalse(vm.state.value.isNewPersonalBest)
        assertEquals(3, vm.state.value.personalBest)
        assertEquals(listOf(PuzzleMode.SPRINT to 3), repo.savedPersonalBests)
    }

    private class Repo(moves: String = "e2e4 e7e5 g1f3 b8c6", private val saveDelay: Long = 0, fen: String = Position.START.fen,
        private val personal: PersonalPuzzle? = null,
        private val nemesisResult: List<NemesisState> = emptyList(),
        initialPb: Int = 0) : PuzzleTrainingRepository {
        private val puzzle = PuzzleEntity("demo", fen, moves, 900, 60, 80, 20, "fork")
        override suspend fun positions(filter: PuzzleFilter, limit: Int) = load(filter, limit).map { PuzzlePosition(it, personal) }
        var filter: PuzzleFilter? = null
        val saved = mutableListOf<Pair<Boolean, Boolean>>()
        val nemesisCalls = mutableListOf<Pair<Collection<String>, String>>()
        val savedPersonalBests = mutableListOf<Pair<PuzzleMode, Int>>()
        private var storedPb: Int = initialPb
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
        override suspend fun recordNemesisPuzzleSolved(themes: Collection<String>, puzzleId: String): List<NemesisState> {
            nemesisCalls += themes to puzzleId
            return nemesisResult
        }
        override suspend fun personalBest(mode: PuzzleMode): Int = storedPb
        override suspend fun savePersonalBest(mode: PuzzleMode, score: Int) {
            storedPb = score
            savedPersonalBests += mode to score
        }
    }
}
