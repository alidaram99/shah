package io.miro.shah.feature.learn

import io.miro.shah.core.chess.Rules
import io.miro.shah.core.analysis.Bound
import io.miro.shah.core.analysis.EngineEval
import io.miro.shah.core.analysis.PvLine
import io.miro.shah.core.analysis.Score
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.chess.Squares
import io.miro.shah.core.data.db.Rating
import io.miro.shah.core.data.learning.LessonProgress
import io.miro.shah.core.designsystem.MoveQuality
import io.miro.shah.core.designsystem.components.Evaluation
import io.miro.shah.feature.MainDispatcherRule
import io.miro.shah.feature.today.ArrowType
import io.miro.shah.feature.today.MoveJudge
import io.miro.shah.feature.today.MoveVerdict
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** R15–R17 in lessons: free moves of either colour, one explanation per wrong try, opponent arrows, "you". */
@OptIn(ExperimentalCoroutinesApi::class)
class LessonExploreTest {
    @get:Rule val main = MainDispatcherRule()

    private class Ports : LessonPorts {
        val saved = LinkedHashMap<String, LessonProgress>()
        val graded = ArrayList<Pair<String, Rating>>()
        var saves = 0
        override suspend fun catalog() = BundledCourses.catalog
        override suspend fun progress(lessonId: String) = saved[lessonId]
        override suspend fun allProgress(): Map<String, LessonProgress> = saved
        override suspend fun save(lessonId: String, change: (LessonProgress) -> LessonProgress) {
            saves++
            saved[lessonId] = change(saved[lessonId] ?: LessonProgress(lessonId))
        }
        override suspend fun grade(ref: String, pattern: String?, rating: Rating) { graded += ref to rating }
        override suspend fun markTrained(pattern: String) = Unit
    }

    /** The best move is a capture when there is one, else the first legal move; the position is level. */
    private class FakeLab(private val white: (String) -> Int = { 0 }) : LessonLab {
        override suspend fun read(fen: String, you: Side, threat: Boolean): LabEval {
            val p = Position.fromFen(fen)
            val best = p.legalMoves().firstOrNull { p[it.to] != null } ?: p.legalMoves().firstOrNull() ?: return LabEval(fen)
            return lab(fen, best.uci, white(fen), threat = if (threat && p.sideToMove == you) (Rules.nullMove(p)?.legalMoves() ?: p.legalMoves()).lastOrNull()?.uci else null)
        }
    }

    private val judge = object : MoveJudge {
        override suspend fun judge(fen: String, uci: String): MoveVerdict {
            val child = Position.fromFen(fen).play(uci)
            return MoveVerdict(uci, null, 60.0, 20.0, listOf(child.legalMoves().first().uci), emptyList())
        }
    }

    /** S1.T1.L01 step m1: White to move, the answer is f3e5. */
    private fun TestScope.atFirstMove(ports: Ports = Ports(), lab: LessonLab = FakeLab()): LessonViewModel {
        ports.saved["S1.T1.L01"] = LessonProgress("S1.T1.L01", step = 2)
        val vm = LessonViewModel("S1.T1.L01", ports, judge, null, compute = Dispatchers.Main, lab = lab)
        advanceUntilIdle()
        assertEquals("m1", vm.ui.stepKey)
        return vm
    }

    private val LessonViewModel.ui get() = state.value
    private val LessonViewModel.free get() = state.value.explore!!

    @Test fun exploringNeverSolvesTheStepOrTouchesProgress() = runTest {
        val ports = Ports()
        val vm = atFirstMove(ports)
        val board = vm.ui.board
        vm.explore()
        advanceUntilIdle()
        vm.onMove("f3e5") // the answer itself, on the free board
        advanceUntilIdle()
        assertTrue(vm.free.moves.size >= 2)
        assertEquals(StepStatus.ASKING, vm.ui.status)
        assertEquals(0, ports.saves)
        assertTrue(ports.graded.isEmpty())
        vm.backToLesson()
        assertNull(vm.ui.explore)
        assertEquals(board, vm.ui.board)

        vm.onMove("f3e5")
        advanceUntilIdle()
        assertEquals(StepStatus.DONE, vm.ui.status)
        assertEquals("exploring is not help", 1.0, ports.saved["S1.T1.L01"]!!.credits.getValue("m1"), 0.0)
    }

    @Test fun wrongColourAndConsecutiveSameColourMovesAreRejectedInLessons() = runTest {
        val vm = atFirstMove()
        val position = Position.fromFen(vm.ui.board.fen)
        val theirs = Rules.nullMove(position)!!.legalMoves().first()

        // Guided step: opponent's piece cannot be moved on player's turn.
        vm.onMove(theirs.uci)
        advanceUntilIdle()
        assertNull(vm.ui.explore)
        assertNull(vm.ui.tried)
        assertEquals(StepStatus.ASKING, vm.ui.status)
        assertEquals(position.fen, vm.ui.board.fen)

        // Lesson explore mode: out-of-turn and consecutive same-colour moves are rejected.
        vm.explore()
        advanceUntilIdle()
        vm.toggleAutoReply()
        vm.onMove(theirs.uci)
        advanceUntilIdle()
        assertTrue(vm.free.moves.isEmpty())

        vm.onMove("a2a3")
        advanceUntilIdle()
        assertEquals(listOf("a2a3"), vm.free.moves.map { it.uci })
        assertEquals(Side.BLACK, Position.fromFen(vm.free.fen).sideToMove)

        // Second consecutive White move must be rejected.
        vm.onMove("b2b3")
        advanceUntilIdle()
        assertEquals(listOf("a2a3"), vm.free.moves.map { it.uci })

        // Legal Black move alternates cleanly.
        val blackMove = Position.fromFen(vm.free.fen).legalMoves().first().uci
        vm.onMove(blackMove)
        advanceUntilIdle()
        assertEquals(listOf("a2a3", blackMove), vm.free.moves.map { it.uci })
        assertTrue(vm.free.moves.none { it.passed })
    }

    @Test fun leavingAnUnevaluatedBranchStillJudgesItsMove() = runTest {
        val vm = atFirstMove()
        vm.explore()
        advanceUntilIdle()
        vm.toggleAutoReply()
        vm.onMove("a2a3")
        val firstId = vm.free.model.currentId
        assertNull(vm.free.current?.quality)
        vm.exploreStart()
        vm.onMove("a2a4")
        val secondId = vm.free.model.currentId

        advanceUntilIdle()

        assertEquals(secondId, vm.free.model.currentId)
        for (id in listOf(firstId, secondId)) {
            val move = vm.free.model.nodes.getValue(id).move!!
            assertTrue(move.judged)
            assertNotNull(move.quality)
            assertNotNull(move.evaluation)
        }
    }

    @Test fun theEngineAnswersAndTheArrowsFollowEveryPly() = runTest {
        val vm = atFirstMove()
        vm.explore()
        advanceUntilIdle()
        vm.onMove("a2a3")
        advanceUntilIdle()
        assertEquals(2, vm.free.moves.size)
        assertTrue(vm.free.moves[1].byEngine)
        assertNotNull(vm.free.moves[0].quality)
        assertNotNull("the badge stays on his move after the answer", vm.free.badge)
        assertTrue(vm.free.arrows.any { it.type == ArrowType.OPPONENT })
        assertTrue(vm.free.arrows.any { it.type == ArrowType.THREAT })
        assertTrue(vm.free.arrows.any { it.type == ArrowType.BEST })

        vm.exploreBack() // their turn
        advanceUntilIdle()
        assertEquals(listOf(ArrowType.OPPONENT), vm.free.arrows.map { it.type })

        vm.toggleAutoReply()
        vm.exploreStart()
        vm.onMove("h2h3")
        advanceUntilIdle()
        assertEquals("he plays the other side himself", 1, vm.free.moves.size)
        assertEquals(listOf(ArrowType.OPPONENT), vm.free.arrows.map { it.type })
        vm.explorePlayBest()
        advanceUntilIdle()
        assertEquals(2, vm.free.moves.size)
    }

    @Test fun hisBestMoveStaysHiddenAtTheQuestionUntilHeAsksAndThenCountsAsHelp() = runTest {
        val ports = Ports()
        val vm = atFirstMove(ports)
        vm.explore()
        advanceUntilIdle()
        assertTrue(vm.free.bestHidden)
        assertFalse(vm.free.arrows.any { it.type == ArrowType.BEST })
        vm.showMyBest()
        advanceUntilIdle()
        assertTrue(vm.free.arrows.any { it.type == ArrowType.BEST })
        vm.backToLesson()
        vm.onMove("f3e5")
        advanceUntilIdle()
        assertEquals(0.5, ports.saved["S1.T1.L01"]!!.credits.getValue("m1"), 0.0)
    }

    @Test fun aWrongTryShowsOneRefutationAndNeverAList() = runTest {
        val vm = atFirstMove(lab = FakeLab { fen -> if (fen.split(' ')[1] == "b") -400 else 0 })
        vm.onMove("a2a3")
        advanceUntilIdle()
        assertEquals(StepStatus.RETRY, vm.ui.status)
        assertEquals(1, vm.ui.messages.size)
        assertEquals(MoveQuality.Blunder, vm.ui.tried!!.quality)
        assertEquals(Squares.sq("a3"), vm.ui.badge!!.first)
        assertEquals(listOf(ArrowType.OPPONENT), vm.ui.board.arrows.map { it.type })
        assertFalse("his best move is not drawn by a wrong try", vm.ui.opponent.any { it.type == ArrowType.BEST })

        // Explore from the refutation and step back to before the wrong move.
        vm.explore()
        advanceUntilIdle()
        assertEquals(2, vm.free.moves.size)
        vm.exploreStart()
        assertTrue(Position.fromFen(vm.free.fen).isLegal("f3e5"))
        vm.backToLesson()

        vm.retry()
        assertNull(vm.ui.tried)
        assertNull(vm.ui.badge)
        vm.onMove("h2h3")
        advanceUntilIdle()
        assertEquals(1, vm.ui.messages.size)
        assertEquals("h2h3", vm.ui.tried!!.uci)
    }

    @Test fun theOpponentArrowsCanBeSwitchedOnBeforeAnswering() = runTest {
        val vm = atFirstMove()
        assertTrue(vm.ui.opponent.isEmpty())
        vm.toggleThreat()
        advanceUntilIdle()
        assertEquals(listOf(ArrowType.THREAT), vm.ui.opponent.map { it.type })
        vm.toggleThreat()
        assertTrue(vm.ui.opponent.isEmpty())
    }

    @Test fun everyBoardStepOfTheCoursesOpensAFreeBoardWithoutChangingTheStep() = runTest {
        for (id in listOf("S1.T1.L01", "S1.C1.L04", "S1.C1.L07", "S1.M1.L02", "S1.T2.L03", "S1.E1.L02")) {
            val ports = Ports()
            val vm = LessonViewModel(id, ports, judge, null, compute = Dispatchers.Main, lab = FakeLab())
            advanceUntilIdle()
            if (!vm.ui.hasBoard) continue
            val before = vm.ui
            vm.explore()
            advanceUntilIdle()
            val legal = Position.fromFen(vm.free.fen).legalMoves()
            vm.onMove(legal.first().uci)
            advanceUntilIdle()
            assertEquals(id, before.stepKey, vm.ui.stepKey)
            assertEquals(id, before.status, vm.ui.status)
            assertEquals(id, 0, ports.saves)
        }
    }

    // ------------------------------------------------------------------------------------------------ perspective

    private fun why(fen: String, move: String, reply: String, whiteBefore: Int, whiteAfter: Int, you: Side, arabic: Boolean): String {
        val child = Position.fromFen(fen).play(move)
        val quiet = Position.fromFen(fen).legalMoves().first { it.uci != move }.uci
        val read = LessonJudge.judge(fen, move, lab(fen, quiet, whiteBefore), lab(child.fen, reply, whiteAfter), you)
        return lessonExplanation(read.context!!, arabic).let { explanation ->
            (listOf(explanation.short) + explanation.rows.flatMap { it.sentences }).joinToString(" ") { it.text }
        }
    }

    private val whiteHangs = "4k3/8/3p4/8/8/5N2/8/4K3 w - - 0 1"
    private val blackHangs = "4k3/8/5n2/8/8/3P4/8/4K3 b - - 0 1"

    @Test fun aWrongMoveIsExplainedToHimAsYouWithEitherColour() {
        for ((fen, move, reply, you) in listOf(
            Case(whiteHangs, "f3e5", "d6e5", Side.WHITE), Case(blackHangs, "f6e4", "d3e4", Side.BLACK),
        )) {
            val sign = if (you == Side.WHITE) 1 else -1
            val en = why(fen, move, reply, 200 * sign, -150 * sign, you, arabic = false)
            assertTrue(en, Regex("(?i)\\byour\\b").containsMatchIn(en))
            assertTrue(en, "opponent" in en.lowercase() || "your knight" in en.lowercase())
            assertFalse(en, Regex("\\b(White|Black)\\b").containsMatchIn(en))
            assertFalse(en, Regex("(?i)you(r)? opponent'?s? knight").containsMatchIn(en))
            val ar = why(fen, move, reply, 200 * sign, -150 * sign, you, arabic = true)
            assertTrue(ar, ar.isNotBlank())
            assertFalse(ar, "الأبيض" in ar || "الأسود" in ar)
        }
    }

    @Test fun aMoveForTheOtherColourIsCalledTheOpponentsWithEitherColour() {
        for ((fen, move, reply, you) in listOf(
            Case(whiteHangs, "f3e5", "d6e5", Side.BLACK), Case(blackHangs, "f6e4", "d3e4", Side.WHITE),
        )) {
            val mover = if (you == Side.WHITE) -1 else 1
            val en = why(fen, move, reply, 200 * mover, -150 * mover, you, arabic = false)
            assertTrue(en, "your opponent" in en)
            assertTrue(why(fen, move, reply, 200 * mover, -150 * mover, you, arabic = true).contains("خصمك"))
        }
    }

    @Test fun arrowsAreHisBestAndTheThreatOnHisTurnAndTheOpponentsBestOnTheirs() {
        val p = Position.fromFen(whiteHangs)
        val read = lab(p.fen, "f3e5", 0, threat = "d6d5")
        assertEquals(listOf(ArrowType.BEST, ArrowType.THREAT), labArrows(p.fen, read, Side.WHITE).map { it.type })
        assertEquals(listOf(ArrowType.THREAT), labArrows(p.fen, read, Side.WHITE, hideMine = true).map { it.type })
        assertEquals(listOf(ArrowType.OPPONENT), labArrows(p.fen, read, Side.BLACK).map { it.type })
        val q = Position.fromFen(blackHangs)
        val black = lab(q.fen, "f6e4", 0, threat = "d3d4")
        assertEquals(listOf(ArrowType.BEST, ArrowType.THREAT), labArrows(q.fen, black, Side.BLACK).map { it.type })
        assertEquals(listOf(ArrowType.OPPONENT), labArrows(q.fen, black, Side.WHITE).map { it.type })
    }

    private data class Case(val fen: String, val move: String, val reply: String, val you: Side)

    private companion object {
        fun lab(fen: String, best: String, white: Int, threat: String? = null) = LabEval(
            fen, Evaluation.Cp(white), EngineEval(fen, listOf(PvLine(1, Score.Cp(white), listOf(best), 10, Bound.EXACT))), threat,
        )
    }
}
