package io.miro.shah.feature.learn

import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Squares
import io.miro.shah.core.data.db.Rating
import io.miro.shah.core.data.learning.LessonProgress
import io.miro.shah.feature.MainDispatcherRule
import io.miro.shah.feature.today.MoveJudge
import io.miro.shah.feature.today.MoveVerdict
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LessonViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    private open class FakePorts(private val catalog: Catalog = BundledCourses.catalog) : LessonPorts {
        val saved = LinkedHashMap<String, LessonProgress>()
        val graded = ArrayList<Pair<String, Rating>>()
        val trained = ArrayList<String>()
        override suspend fun catalog() = catalog
        override suspend fun progress(lessonId: String) = saved[lessonId]
        override suspend fun allProgress(): Map<String, LessonProgress> = saved
        override suspend fun save(lessonId: String, change: (LessonProgress) -> LessonProgress) {
            saved[lessonId] = change(saved[lessonId] ?: LessonProgress(lessonId))
        }
        override suspend fun grade(ref: String, pattern: String?, rating: Rating) { graded += ref to rating }
        override suspend fun markTrained(pattern: String) { trained += pattern }
    }

    /** Every unlisted move is a clear mistake unless [good] says otherwise. */
    private class FakeJudge(val good: Set<String> = emptySet()) : MoveJudge {
        override suspend fun judge(fen: String, uci: String) =
            MoveVerdict(uci, null, 60.0, if (uci in good) 59.0 else 20.0, emptyList(), emptyList())
    }

    /** Level position, never worse for the learner; replies with the first legal move. */
    private class FakeEngine(val cpForSideToMove: Int = -400) : PlayoutEngine {
        override suspend fun move(fen: String, skill: Int?): String? {
            val p = Position.fromFen(fen)
            return p.legalMoves().firstOrNull { m -> !p.play(m).isCheckmate }?.uci
        }
        override suspend fun evaluate(fen: String) = PlayoutScore(cpForSideToMove, 50.0, null)
    }

    private fun vm(id: String, ports: FakePorts, judge: MoveJudge? = FakeJudge(), engine: PlayoutEngine? = FakeEngine()) =
        LessonViewModel(id, ports, judge, engine, compute = Dispatchers.Main)

    private val LessonViewModel.ui get() = state.value

    private fun LessonViewModel.step(): Step {
        val lesson = BundledCourses.catalog.lesson(ui.lessonId)!!
        return lesson.steps.firstOrNull { it.id == ui.stepKey } ?: OwnSteps.step(own("HANGING_PIECE", 9, 2)) { it }
    }

    /** Gives the right answer to whatever the current step asks. */
    private fun TestScope.solve(vm: LessonViewModel) {
        val step = vm.step()
        var guard = 0
        while (vm.ui.phase == LessonPhase.STEP && vm.ui.status != StepStatus.DONE) {
            assertTrue("stuck in ${vm.ui.lessonId}/${step.id}: ${vm.ui.status} ${vm.ui.messages}", guard++ < 200)
            when (step.type) {
                StepType.FIND_MOVE -> {
                    val start = CourseRules.start(step)
                    val ply = step.solution.indices.filter { it % 2 == 0 }.first { i ->
                        step.solution.take(i).fold(start) { p, m -> p.play(m) }.key == Position.fromFen(vm.ui.board.fen).key
                    }
                    vm.onMove(step.solution[ply])
                }
                StepType.SELECT_MOVES -> step.answer!!.moves.forEach { vm.onMove(it); advanceUntilIdle() }
                StepType.TAP_SQUARES -> { step.answer!!.squares.forEach { vm.onTap(Squares.sq(it)) }; vm.checkSquares() }
                StepType.VISUALISE -> {
                    vm.hide()
                    step.question!!.answer.squares.forEach { vm.onTap(Squares.sq(it)) }
                    vm.checkSquares()
                }
                StepType.CHOOSE -> vm.choose(step.options.first { it.correct }.id)
                StepType.FIND_PLAN -> {
                    val right = step.options.first { it.correct }
                    if (vm.ui.input != BoardInput.MOVE) vm.choose(right.id) else vm.onMove(right.firstMoves.first())
                }
                StepType.SAFE_OR_NOT -> {
                    val safe = vm.ui.safe!!
                    if (safe.answered) vm.continueItem() else vm.answerSafe(step.items[safe.index].answer == "safe")
                }
                StepType.GUESS_MOVE -> {
                    val game = io.miro.shah.core.chess.Pgn.readGame(step.game!!.pgn, allowUnfinished = true)
                    if (vm.ui.guess!!.waiting) vm.continueItem() else vm.onMove(game.uciMoves[step.askPlies[vm.ui.guess!!.asked - 1]])
                }
                StepType.PLAYOUT -> playoutMove(vm, step)
                else -> error("unexpected ${step.type}")
            }
            advanceUntilIdle()
        }
    }

    private fun playoutMove(vm: LessonViewModel, step: Step) {
        val p = Position.fromFen(vm.ui.board.fen)
        val move = when {
            step.opponent!!.tablebase == null -> p.legalMoves().first { m -> !p.play(m).isStalemate && !p.play(m).isCheckmate }
            else -> Tablebase.bestMove(p) ?: ladderMate(p)
        }
        vm.onMove(move.uci)
    }

    /** Two rooks against the king: mate if possible, else cut the king off without hanging a rook or stalemating. */
    private fun ladderMate(p: Position): io.miro.shah.core.chess.Move {
        fun mates(from: Position, depth: Int): io.miro.shah.core.chess.Move? = from.legalMoves().firstOrNull { m ->
            val child = from.play(m)
            if (depth == 1) child.isCheckmate
            else child.isCheckmate || (child.legalMoves().isNotEmpty() && child.legalMoves().all { r -> mates(child.play(r), depth - 1) != null })
        }
        for (depth in 1..3) mates(p, depth)?.let { return it }
        // Otherwise leave the lone king as few squares as possible, keeping both rooks safe.
        return p.legalMoves().filter { m ->
            val child = p.play(m)
            child.legalMoves().isNotEmpty() && child.legalMoves().none { child[it.to] != null }
        }.minByOrNull { m -> p.play(m).legalMoves().size }!!
    }

    private fun TestScope.playThrough(vm: LessonViewModel) {
        advanceUntilIdle()
        var guard = 0
        while (vm.ui.phase == LessonPhase.STEP) {
            assertTrue(vm.ui.lessonId, guard++ < 60)
            if (vm.ui.guidedLine.isEmpty()) solve(vm)
            else vm.ui.guidedLine.forEach(vm::onMove)
            vm.next()
            advanceUntilIdle()
        }
    }

    @Test fun everyBundledLessonCanBeFinishedWithItsOwnAnswers() = runTest {
        for (lesson in BundledCourses.catalog.courses.values.flatMap { it.lessons }) {
            val ports = FakePorts()
            val vm = vm(lesson.id, ports)
            playThrough(vm)
            assertEquals(lesson.id, LessonPhase.SUMMARY, vm.ui.phase)
            val summary = vm.ui.summary!!
            assertTrue(lesson.id, summary.passed)
            assertEquals(lesson.id, summary.graded, summary.clean)
            assertNotNull(lesson.id, ports.saved[lesson.id]!!.completedAt)
            assertEquals(lesson.id, 0, ports.saved[lesson.id]!!.step)
        }
    }

    @Test fun progressResumesAtTheNextStepAndAFinishedLessonReplaysFromTheStart() = runTest {
        val ports = FakePorts()
        val first = vm("S1.T1.L01", ports)
        advanceUntilIdle()
        assertEquals(StepType.CONCEPT, first.ui.stepType)
        first.next(); advanceUntilIdle()
        val afterConcept = vm("S1.T1.L01", ports)
        advanceUntilIdle()
        assertEquals(1, afterConcept.ui.stepIndex)
        solve(first)
        assertEquals(2, ports.saved["S1.T1.L01"]!!.step)

        val again = vm("S1.T1.L01", ports)
        advanceUntilIdle()
        assertEquals(2, again.ui.stepIndex)
        playThrough(again)
        assertTrue(ports.saved["S1.T1.L01"]!!.done)
        val positions = BundledCourses.catalog.lesson("S1.T1.L01")!!.steps.count { it.drill?.fsrsCard == true }
        assertEquals("positions answered before the resume count too", positions, again.ui.summary!!.cards)

        val replay = vm("S1.T1.L01", ports)
        advanceUntilIdle()
        assertEquals("finished lessons open again, at once, from the start", 0, replay.ui.stepIndex)
    }

    @Test fun aHintAndAWrongTryLowerTheCreditAndTheCardGrade() = runTest {
        val ports = FakePorts()
        ports.saved["S1.T1.L01"] = LessonProgress("S1.T1.L01", step = 2)
        val vm = vm("S1.T1.L01", ports)
        advanceUntilIdle()
        assertEquals("m1", vm.ui.stepKey)
        vm.hint()
        assertEquals(Squares.sq("f3"), vm.ui.board.hintSquare)
        vm.onMove("a2a3"); advanceUntilIdle()
        assertEquals(StepStatus.RETRY, vm.ui.status)
        assertEquals(Tone.BAD, vm.ui.messages.first().tone)
        vm.retry()
        vm.onMove("f3e5"); advanceUntilIdle()
        assertEquals(StepStatus.DONE, vm.ui.status)
        assertEquals(0.5, ports.saved["S1.T1.L01"]!!.credits.getValue("m1"), 0.0)
        assertEquals("S1.T1.L01/m1" to Rating.HARD, ports.graded.single())
        assertTrue("explanation names the verified move", vm.ui.messages.any { it is LessonMessage.Authored && it.sol.first() == "Nxe5" })
    }

    @Test fun showTheAnswerIsAlwaysThereOutsideTestsAndGradesAgain() = runTest {
        val ports = FakePorts()
        ports.saved["S1.T1.L01"] = LessonProgress("S1.T1.L01", step = 2)
        val vm = vm("S1.T1.L01", ports)
        advanceUntilIdle()
        vm.reveal(); advanceUntilIdle()
        assertEquals(StepStatus.DONE, vm.ui.status)
        assertEquals(Rating.AGAIN, ports.graded.single().second)
    }

    @Test fun anEngineFailureDoesNotCountAgainstHim() = runTest {
        val ports = FakePorts()
        ports.saved["S1.T1.L01"] = LessonProgress("S1.T1.L01", step = 2)
        val vm = vm("S1.T1.L01", ports, judge = null)
        advanceUntilIdle()
        vm.onMove("a2a3"); advanceUntilIdle()
        assertTrue(vm.ui.engineError)
        assertEquals(StepStatus.ASKING, vm.ui.status)
        vm.onMove("f3e5"); advanceUntilIdle()
        assertEquals(1.0, ports.saved["S1.T1.L01"]!!.credits.getValue("m1"), 0.0)
    }

    @Test fun aTestHasNoHintsCountsFirstTriesAndCanBeRetakenAtOnce() = runTest {
        val ports = FakePorts()
        val vm = vm("S1.T1.L09", ports)
        advanceUntilIdle()
        assertEquals(0, vm.ui.hintsTotal)
        assertTrue(!vm.ui.canReveal)
        // Miss three of the ten.
        var missed = 0
        while (vm.ui.phase == LessonPhase.STEP) {
            val step = vm.step()
            if (missed < 3) {
                val start = CourseRules.start(step)
                val good = step.accept?.moves.orEmpty() + step.accept?.okNotIdea.orEmpty() + step.solution.first()
                vm.onMove(start.legalMoves().first { it.uci !in good && !start.play(it).isCheckmate }.uci)
                missed++
                advanceUntilIdle()
                assertEquals("no second try in a test", StepStatus.DONE, vm.ui.status)
            } else solve(vm)
            vm.next(); advanceUntilIdle()
        }
        val summary = vm.ui.summary!!
        assertEquals(10, summary.graded)
        assertEquals(7, summary.clean)
        assertTrue(!summary.passed)
        assertNull(ports.saved["S1.T1.L09"]!!.completedAt)
        assertEquals(0.7, ports.saved["S1.T1.L09"]!!.bestScore!!, 1e-9)
        assertTrue(ports.trained.isEmpty())

        vm.restartLesson(); advanceUntilIdle()
        assertEquals(LessonPhase.STEP, vm.ui.phase)
        playThrough(vm)
        assertTrue(vm.ui.summary!!.passed)
        assertEquals(1.0, ports.saved["S1.T1.L09"]!!.bestScore!!, 0.0)
        assertEquals("HANGING_PIECE", ports.trained.first())
    }

    @Test fun finishingTheWholeCourseStartsItsProof() = runTest {
        val ports = FakePorts()
        for (n in 1..8) ports.saved["S1.E1.L0$n"] = LessonProgress("S1.E1.L0$n", completedAt = 1)
        // S1.E1 has no game detector; S1.T1 does.
        for (n in 1..9) ports.saved["S1.T1.L0$n"] = LessonProgress("S1.T1.L0$n", completedAt = 1)
        val vm = vm("S1.T1.L10", ports)
        playThrough(vm)
        assertTrue(vm.ui.summary!!.passed)
        assertTrue("HANGING_PIECE" in ports.trained)
    }

    @Test fun aSkippedPlayoutLeavesTheLessonUnfinished() = runTest {
        val ports = FakePorts()
        val vm = vm("S1.T1.L10", ports)
        advanceUntilIdle()
        vm.skip(); advanceUntilIdle()
        assertEquals(LessonPhase.SUMMARY, vm.ui.phase)
        assertTrue(!vm.ui.summary!!.passed)
        assertNull(ports.saved["S1.T1.L10"]!!.completedAt)
    }

    @Test fun aPlayoutStopsAtTheMoveThatGivesTheWinAwayAndAllowsATakeback() = runTest {
        val ports = FakePorts()
        ports.saved["S1.E1.L02"] = LessonProgress("S1.E1.L02", step = 1)
        val vm = vm("S1.E1.L02", ports)
        advanceUntilIdle()
        assertEquals(StepType.PLAYOUT, vm.ui.stepType)
        // Qd5+?? gives the queen to the king on e5.
        vm.onMove("d1d5"); advanceUntilIdle()
        assertEquals(StepStatus.RETRY, vm.ui.status)
        assertEquals(NoteKind.PLAY_LOST_RESULT, (vm.ui.messages.single() as LessonMessage.Note).kind)
        assertEquals(2, vm.ui.playout!!.takebacksLeft)
        vm.takeback(); advanceUntilIdle()
        assertEquals(StepStatus.ASKING, vm.ui.status)
        assertEquals("8/8/8/4k3/8/8/8/3QK3", vm.ui.board.fen.substringBefore(' '))
        solve(vm)
        vm.next(); advanceUntilIdle()
        assertEquals("a takeback counts as help", 0.5, ports.saved["S1.E1.L02"]!!.credits.getValue("p1"), 0.0)
    }

    @Test fun aFailedPlayoutInATestCannotBeReplayedForTheScore() = runTest {
        val ports = FakePorts()
        val vm = vm("S1.E1.L09", ports)
        advanceUntilIdle()
        vm.onMove("d1d5"); advanceUntilIdle()
        assertEquals(StepStatus.DONE, vm.ui.status)
        vm.restartPlayout(); vm.takeback(); advanceUntilIdle()
        assertEquals(StepStatus.DONE, vm.ui.status)
        assertEquals(1, ports.saved["S1.E1.L09"]!!.step)
        assertEquals(0.0, ports.saved["S1.E1.L09"]!!.credits.getValue("t1"), 0.0)
    }

    @Test fun anEvalPlayoutFailsWhenTheAdvantageGoes() = runTest {
        val ports = FakePorts()
        val vm = vm("S3.S2.L06", ports, engine = FakeEngine(cpForSideToMove = 200))
        advanceUntilIdle()
        vm.onMove("d1d2"); advanceUntilIdle()
        assertEquals(StepStatus.RETRY, vm.ui.status)
        assertEquals(NoteKind.PLAY_EVAL, (vm.ui.messages.single() as LessonMessage.Note).kind)
        vm.restartPlayout(); advanceUntilIdle()
        assertEquals(0, vm.ui.playout!!.moves)
        assertEquals(StepStatus.ASKING, vm.ui.status)
    }

    @Test fun lookingAgainIsAlwaysAllowedAndCountsAsHelp() = runTest {
        val ports = FakePorts()
        ports.saved["S1.C1.L07"] = LessonProgress("S1.C1.L07", step = 1)
        val vm = vm("S1.C1.L07", ports)
        runCurrent()
        assertTrue(vm.ui.looking)
        advanceUntilIdle()
        assertTrue(vm.ui.hidden)
        assertEquals(3, vm.ui.spoken.size)
        repeat(3) { vm.lookAgain(); advanceUntilIdle() }
        vm.onTap(Squares.sq("f7")); vm.checkSquares(); advanceUntilIdle()
        assertEquals(StepStatus.DONE, vm.ui.status)
        assertEquals(0.5, ports.saved["S1.C1.L07"]!!.credits.getValue("v1"), 0.0)
    }

    @Test fun aDrillStepRepeatsTheNamedPositions() = runTest {
        val base = BundledCourses.catalog
        val course = base.courses.getValue("S1.T1")
        val first = course.lessons.first()
        val drilled = first.copy(steps = listOf(Step(StepType.DRILL, "d1", fromSteps = listOf("S1.T1.L01/m1", "S1.T1.L01/m2"))))
        // The drill refers to the course's own steps, so keep the originals reachable under another lesson id.
        val source = first.copy(id = "S1.T1.L99")
        val lesson = drilled.copy(steps = listOf(Step(StepType.DRILL, "d1", fromSteps = listOf("S1.T1.L99/m1", "S1.T1.L99/m2"))))
        val catalog = Catalog(base.map, mapOf("S1.T1" to course.copy(lessons = listOf(lesson, source))))
        assertEquals(emptyList<String>(), CourseRules.problems(catalog.courses.getValue("S1.T1"), lesson))
        val ports = FakePorts(catalog)
        val vm = vm("S1.T1.L01", ports)
        advanceUntilIdle()
        assertEquals(2, vm.ui.stepCount)
        assertEquals(StepType.FIND_MOVE, vm.ui.stepType)
        vm.onMove(source.steps.first { it.id == "m1" }.solution.first()); advanceUntilIdle()
        assertEquals(StepStatus.DONE, vm.ui.status)
        assertEquals("S1.T1.L99/m1", ports.graded.single().first)
    }

    @Test fun askingNadeemAttachesTheBoardAndCountsAsHelpWithoutBlocking() = runTest {
        val ports = FakePorts()
        ports.saved["S1.T1.L01"] = LessonProgress("S1.T1.L01", step = 2)
        val vm = vm("S1.T1.L01", ports)
        advanceUntilIdle()
        val step = vm.step()
        assertEquals(CourseRules.start(step).fen, vm.askAboutPosition())
        vm.onMove(step.solution.first())
        advanceUntilIdle()
        assertEquals(0.5, ports.saved["S1.T1.L01"]!!.credits.getValue(step.id), 0.0)
        assertEquals("S1.T1.L01/${step.id}" to Rating.HARD, ports.graded.single())
    }

    @Test fun readingNotationAcceptsOnlyTheWrittenMove() = runTest {
        val ports = FakePorts()
        val vm = vm("S1.C1.L02", ports)
        advanceUntilIdle()
        vm.next()
        advanceUntilIdle()
        assertEquals("m1", vm.step().id)
        // d4 is as good as e4, and the engine would accept it anywhere else.
        vm.onMove("d2d4")
        advanceUntilIdle()
        assertEquals(StepStatus.RETRY, vm.ui.status)
        vm.retry()
        vm.onMove("e2e4")
        advanceUntilIdle()
        assertEquals(StepStatus.DONE, vm.ui.status)
    }

    /** One made-up step in place of a bundled lesson; Black can mate with Qh4# while the step asks for Nc6. */
    private fun TestScope.oneStep(step: Step): Pair<LessonViewModel, FakePorts> {
        val base = BundledCourses.catalog
        val course = base.courses.getValue("S1.T1")
        val lesson = course.lessons.first().copy(steps = listOf(step))
        assertEquals(emptyList<String>(), CourseRules.problems(course, lesson))
        val ports = FakePorts(Catalog(base.map, mapOf("S1.T1" to course.copy(lessons = listOf(lesson)))))
        val vm = vm(lesson.id, ports, judge = null)
        advanceUntilIdle()
        return vm to ports
    }

    private val mateOpen = "rnbqkbnr/pppp1ppp/8/4p3/6P1/5P2/PPPPP2P/RNBQKBNR b KQkq - 0 2"
    private val words = LText(ar = "نص", en = "Text")

    @Test fun aMatingMoveSolvesAFindMoveStepEvenWhenOnlyTheWrittenMoveCounts() = runTest {
        val (vm, ports) = oneStep(Step(StepType.FIND_MOVE, "x", fen = mateOpen, orientation = "black", prompt = words,
            solution = listOf("b8c6"), accept = Accept(rule = AcceptRule(judge = "exact"))))
        vm.onMove("d8h4"); advanceUntilIdle()
        assertEquals(StepStatus.DONE, vm.ui.status)
        assertEquals(NoteKind.ALSO_GOOD, (vm.ui.messages.first() as LessonMessage.Note).kind)
        assertEquals(1, vm.ui.stepCount)
        assertEquals("d8h4", vm.ui.board.lastMoveUci)
    }

    @Test fun aMatingMoveSolvesAPlanStep() = runTest {
        val (vm, _) = oneStep(Step(StepType.FIND_PLAN, "x", fen = mateOpen, orientation = "black", prompt = words,
            options = listOf(ChoiceOption("a", words, true, listOf("b8c6")), ChoiceOption("b", words, false))))
        vm.choose("a")
        vm.onMove("d8h4"); advanceUntilIdle()
        assertEquals(StepStatus.DONE, vm.ui.status)
        assertEquals(NoteKind.ALSO_GOOD, (vm.ui.messages.first() as LessonMessage.Note).kind)
        assertEquals(Tone.GOOD, vm.ui.messages.first().tone)
    }

    @Test fun aMatingGuessScoresInFullWithoutAnEngine() = runTest {
        val (vm, _) = oneStep(Step(StepType.GUESS_MOVE, "x", orientation = "black", prompt = words,
            game = ModelGame("A", "B", pgn = "1. f3 e5 2. g4 Nc6 *"), askPlies = listOf(3)))
        vm.onMove("d8h4"); advanceUntilIdle()
        assertEquals(StepStatus.DONE, vm.ui.status)
        assertEquals(NoteKind.GUESS_AS_GOOD, (vm.ui.messages.first() as LessonMessage.Note).kind)
    }

    /** "Select every capture" is a set question: no bundled one may leave a mate in one outside the set. */
    @Test fun noSelectMovesStepLeavesAMateOutsideItsAnswers() {
        for (lesson in BundledCourses.catalog.courses.values.flatMap { it.lessons }) {
            for (step in lesson.steps.filter { it.type == StepType.SELECT_MOVES }) {
                val start = CourseRules.start(step)
                val mates = start.legalMoves().filter { start.play(it).isCheckmate }.map { it.uci }
                assertTrue("${lesson.id}/${step.id}: $mates", step.answer!!.moves.containsAll(mates))
            }
        }
    }

    private fun own(pattern: String, ply: Int, end: Long) = OwnPosition(
        "g$ply", ply, "r1bqkb1r/pppp1ppp/5n2/4n3/2B1P3/5N2/PPPP1PPP/RNBQK2R w KQkq - 0 5", io.miro.shah.core.chess.Side.WHITE,
        "Qe2", listOf("f3e5"), "Rival", 5, setOf(pattern), end,
    )

    @Test fun hisOwnMistakeEndsALessonThatTrainsItAndNeverATest() = runTest {
        val catalog = BundledCourses.catalog
        val lesson = catalog.lesson("S1.T1.L01")!!
        val mine = listOf(own("HANGING_PIECE", 9, 2), own("HANGING_PIECE", 11, 1), own("FORK", 13, 3))
        assertEquals("g9", OwnSteps.pick(lesson, mine, 1)!!.gameKey)
        assertEquals("the next lesson gets the next one", "g11", OwnSteps.pick(lesson, mine, 2)!!.gameKey)
        assertNull(OwnSteps.pick(lesson, listOf(own("FORK", 13, 3)), 1))
        assertNull(OwnSteps.pick(catalog.lesson("S1.T1.L09")!!, mine, 9))
        assertNull(OwnSteps.pick(catalog.lesson("S1.C1.L02")!!, listOf(own("MISSED_FREE_PIECE", 9, 1)), 2))

        val ports = object : FakePorts() {
            override suspend fun ownPositions() = mine
        }
        val vm = vm("S1.T1.L01", ports)
        advanceUntilIdle()
        assertEquals(lesson.steps.size + 1, vm.ui.stepCount)
        playThrough(vm)
        assertEquals(1.0, ports.saved["S1.T1.L01"]!!.credits.getValue("own:g9:9"), 0.0)
        assertTrue("no duplicate review card for a game position", ports.graded.none { "own:" in it.first })
    }

    @Test fun unwrittenAndBrokenLessonsSayWhichTheyAre() = runTest {
        val missing = vm("S1.T2.L01", FakePorts(Catalog(BundledCourses.catalog.map, BundledCourses.catalog.courses - "S1.T2")))
        advanceUntilIdle()
        assertEquals(LessonPhase.MISSING, missing.ui.phase)
        assertEquals("Knight forks", missing.ui.title.en)
        val base = BundledCourses.catalog
        val broken = vm("S1.T1.L01", FakePorts(Catalog(base.map, base.courses - "S1.T1", broken = listOf("S1.T1.json"))))
        advanceUntilIdle()
        assertEquals(LessonPhase.BROKEN, broken.ui.phase)
    }
}
