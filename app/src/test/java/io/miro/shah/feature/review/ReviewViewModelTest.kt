package io.miro.shah.feature.review

import io.miro.shah.core.chess.Game
import io.miro.shah.core.chess.GameResult
import io.miro.shah.core.chess.Pgn
import io.miro.shah.core.chess.Position
import io.miro.shah.core.coach.config.CoachLanguage
import io.miro.shah.core.coach.template.TemplateCoach
import io.miro.shah.core.data.GameDetail
import io.miro.shah.core.data.analysis.GameAnalysisOutcome
import io.miro.shah.core.data.db.AnalysisEntity
import io.miro.shah.core.data.db.AnalysisJobEntity
import io.miro.shah.core.data.db.AnalysisSource
import io.miro.shah.core.data.db.AnalysisStatus
import io.miro.shah.core.data.db.GameEntity
import io.miro.shah.core.data.db.MoveEntity
import io.miro.shah.core.data.db.JobStatus
import io.miro.shah.core.engine.Bound
import io.miro.shah.core.engine.Engine
import io.miro.shah.core.engine.EngineEval
import io.miro.shah.core.engine.PvLine
import io.miro.shah.core.engine.Score
import io.miro.shah.core.engine.SearchLimit
import io.miro.shah.core.engine.Side
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.*
import org.junit.Test

class ReviewViewModelTest {
    @Test
    fun navigatesMainLineAndStepsStoredBestLine() = withReview { vm, _ ->
        vm.startReview()
        assertEquals(ReviewTab.MOVES, vm.state.value.tab)
        assertEquals(1, vm.state.value.index)
        vm.last()
        assertEquals(2, vm.state.value.index)
        vm.prev()
        vm.showBestLine()
        assertEquals(0, (vm.state.value.mode as ReviewMode.BestLine).index)
        vm.next()
        assertEquals("d2d4", vm.state.value.board()?.lastMove?.uci)
        vm.next()
        vm.next()
        assertEquals("d7d5", vm.state.value.board()?.lastMove?.uci)
        vm.backToGame()
        assertEquals("e2e4", vm.state.value.board()?.lastMove?.uci)
        vm.first()
        assertNull(vm.state.value.board()?.lastMove)
    }

    @Test
    fun initialPlyOpensMovesOnceAndClampsToTheGame() = withReview(initialPly = 99) { vm, source ->
        assertEquals(ReviewTab.MOVES, vm.state.value.tab)
        assertEquals(2, vm.state.value.index)
        vm.first()
        source.finishAnalysis()
        assertEquals(0, vm.state.value.index)
    }

    @Test
    fun judgesStoredBestAndKeepsUnverifiedTriesHonest() = withReview { vm, _ ->
        vm.openAt(1)
        vm.tryBestMove()
        vm.onBoardMove("e2e5")
        assertTrue((vm.state.value.mode as ReviewMode.Retry).awaitingMove)
        vm.onBoardMove("e2e4")
        assertTrue((vm.state.value.mode as ReviewMode.Retry).feedback is RetryFeedback.NotBest)
        vm.retryAgain()
        vm.onBoardMove("d2d4")
        assertEquals(RetryFeedback.Found("d4"), (vm.state.value.mode as ReviewMode.Retry).feedback)
        assertEquals(MoveLabel.BEST, vm.state.value.board()?.badge?.second)
    }

    @Test
    fun sanChipJumpsToThatMoveOfTheGameAndIgnoresMovesOutsideIt() = withReview { vm, _ ->
        val plies = vm.state.value.game!!.plies
        assertEquals(2, plyForSan(plies, "e5", near = 1))
        assertEquals(1, plyForSan(plies, "e4+", near = 2)) // check/annotation marks are ignored
        assertNull(plyForSan(plies, "Nf3", near = 1))
        vm.showSan("e5")
        assertEquals(ReviewTab.MOVES, vm.state.value.tab)
        assertEquals(2, vm.state.value.index)
        vm.showSan("Nf3") // not in the game: nothing happens
        assertEquals(2, vm.state.value.index)
    }

    @Test
    fun reviewSoundsPlayOnSingleForwardStepsOnly() = withReview { vm, _ ->
        val tracker = io.miro.shah.sound.ReviewSoundTracker()
        assertNull(tracker.onState(vm.state.value))                                  // game opens: silent
        vm.next(); assertEquals(io.miro.shah.sound.BoardSound.MOVE, tracker.onState(vm.state.value))   // 1. e4
        vm.next(); assertEquals(io.miro.shah.sound.BoardSound.MOVE, tracker.onState(vm.state.value))   // 1... e5
        assertNull(tracker.onState(vm.state.value))                                  // same state again
        vm.prev(); assertNull(tracker.onState(vm.state.value))                       // stepping back is silent
        vm.first(); assertNull(tracker.onState(vm.state.value))
        vm.last(); assertNull(tracker.onState(vm.state.value))                       // a jump is silent
        vm.openAt(1); assertNull(tracker.onState(vm.state.value))
        vm.showBestLine(); assertNull(tracker.onState(vm.state.value))              // entering a best line: silent
        vm.next(); assertEquals(io.miro.shah.sound.BoardSound.MOVE, tracker.onState(vm.state.value))   // 1. d4
        vm.backToGame(); assertNull(tracker.onState(vm.state.value))
    }

    @Test
    fun reviewSoundsPlayWhenTheTriedMoveIsJudged() = withReview { vm, _ ->
        val tracker = io.miro.shah.sound.ReviewSoundTracker()
        vm.openAt(1); tracker.onState(vm.state.value)
        vm.tryBestMove(); assertNull(tracker.onState(vm.state.value))
        vm.onBoardMove("e2e4")                                                       // NotBest(e4)
        assertEquals(io.miro.shah.sound.BoardSound.MOVE, tracker.onState(vm.state.value))
        assertNull(tracker.onState(vm.state.value))
    }

    @Test
    fun importedLabelsSurviveAbsentEvaluations() = withReview { vm, _ ->
        val game = requireNotNull(vm.state.value.game)
        assertFalse(game.hasEvals())
        assertEquals(LabelSource.CHESSKEY, game.labelSource)
        assertEquals(AnalysisUi.NotStarted, vm.state.value.analysis)
        vm.openAt(1)
        assertEquals(MoveLabel.MISTAKE, vm.state.value.explanation?.label)
    }

    @Test
    fun wrongTryShowsLegalRefutation() = withReview(FakeReviewEngine()) { vm, _ ->
        vm.openAt(1)
        vm.tryBestMove()
        vm.onBoardMove("e2e4")
        val retry = vm.state.value.mode as ReviewMode.Retry
        assertEquals("e5", (retry.feedback as RetryFeedback.Wrong).replySan)
        assertEquals(ArrowSpec.of("e7e5", ArrowRole.THREAT), vm.state.value.board()?.arrows?.single())
    }

    @Test
    fun foregroundAnalysisShowsStoredProgressThenEnablesGraph() = runBlocking {
        withReview(FakeReviewEngine()) { vm, source ->
            vm.analyseNow()
            assertEquals(AnalysisUi.Running(0.5f, foreground = true), vm.state.value.analysis)
            source.finishAnalysis()
            assertEquals(AnalysisUi.Ready, vm.state.value.analysis)
            assertTrue(vm.state.value.game!!.hasEvals())
        }
    }

    // ------------------------------------------------------------------ coach mode

    @Test
    fun keyMomentOpensTheDialogSolvingItExplainsAndFinishes() = withReview { vm, _ ->
        vm.openAt(1)
        val s = vm.state.value
        assertTrue("dialog mode", s.mode is ReviewMode.Dialog)
        val turn = requireNotNull(s.dialog)
        assertEquals(io.miro.shah.core.coach.coachmode.DialogStep.TRY, turn.step)
        assertEquals(io.miro.shah.core.coach.coachmode.Expect.MOVE, turn.expect)
        assertEquals(io.miro.shah.core.chess.Side.WHITE, s.board()?.movable)
        vm.onBoardMove("d2d4")                                                       // the stored best move
        val explained = vm.state.value
        assertEquals(io.miro.shah.core.coach.coachmode.DialogStep.EXPLAIN, explained.dialog?.step)
        assertTrue(explained.dialog?.feedback?.good == true)
        assertNotNull(explained.dialog?.explanation)
        assertEquals(MoveLabel.BEST, explained.board()?.badge?.second)              // the found move wears its badge
        var guard = 0
        while (vm.state.value.mode is ReviewMode.Dialog && guard++ < 5) vm.dialogNext()
        assertEquals(ReviewMode.Browse, vm.state.value.mode)
        assertTrue("full explanation open after the dialog", vm.state.value.fullDepth)
        vm.goTo(2); vm.openAt(1)
        assertEquals("not asked twice", ReviewMode.Browse, vm.state.value.mode)
        vm.quizMe()
        assertTrue("quiz me asks again", vm.state.value.mode is ReviewMode.Dialog)
    }

    @Test
    fun hintLadderEndsInTheRevealAndJustExplainIsAlwaysThere() = withReview { vm, _ ->
        vm.openAt(1)
        for (level in 1..4) {
            vm.dialogHint()
            assertEquals(level, vm.state.value.dialog?.hintLevel)
        }
        assertEquals("H4 marks the piece to move", "d2", vm.state.value.board()?.hint)
        vm.dialogHint()                                                               // H5 = reveal
        assertEquals(io.miro.shah.core.coach.coachmode.DialogStep.EXPLAIN, vm.state.value.dialog?.step)
        vm.backToGame()
        vm.quizMe()
        vm.dialogSkip()
        assertEquals(io.miro.shah.core.coach.coachmode.DialogStep.EXPLAIN, vm.state.value.dialog?.step)
    }

    @Test
    fun everyMoveHasAThreeDepthExplanationAndLinesWearBadges() = withReview { vm, _ ->
        vm.goTo(1)
        val e = requireNotNull(vm.state.value.coachMode)
        assertTrue(e.short.text.isNotBlank())
        assertTrue(e.rows.any { it.kind == io.miro.shah.core.coach.coachmode.RowKind.BETTER })
        assertTrue(e.rows.any { it.kind == io.miro.shah.core.coach.coachmode.RowKind.THINK })
        assertTrue(io.miro.shah.core.coach.coachmode.ClaimVerifier.check(e, io.miro.shah.core.chess.Side.WHITE).isEmpty())
        vm.toggleDepth(); assertTrue(vm.state.value.fullDepth)
        vm.playLine(io.miro.shah.core.coach.coachmode.LineKind.BEST)
        vm.lineStep(1)
        val line = vm.state.value.mode as ReviewMode.Line
        assertEquals(1, line.play.index)
        assertEquals("d2d4", vm.state.value.board()?.lastMove?.uci)
        assertEquals(MoveLabel.BEST, vm.state.value.board()?.badge?.second)
        vm.backToGame()
        vm.goTo(2)                                                                     // the opponent's move: no label, no invented text
        assertNull(vm.state.value.coachMode)
    }

    private fun withReview(
        engine: Engine? = null,
        initialPly: Int? = null,
        test: (ReviewViewModel, FakeReviewSource) -> Unit,
    ) {
        val scope = CoroutineScope(Dispatchers.Unconfined)
        val source = FakeReviewSource()
        try {
            test(ReviewViewModel("test", source, engine, TemplateCoach(CoachLanguage.EN), scope = scope, initialPly = initialPly,
                compute = Dispatchers.Unconfined), source)
        } finally {
            scope.cancel()
        }
    }

    private class FakeReviewSource : ReviewSource {
        private val source = AnalysisSource.CHESSKEY_IMPORT
        private val analysis = AnalysisEntity(id = 1, gameKey = "test", source = source,
            level = "classification-only", status = AnalysisStatus.READY, createdAt = 0)
        private val game = GameEntity(key = "test", origin = source, myColor = "white",
            pgn = Pgn.write(Game.fromUci(listOf("e2e4", "e7e5"), result = GameResult.BLACK_WINS)),
            createdAt = 0, updatedAt = 0)
        private val move = MoveEntity(analysisId = 1, ply = 1, gameKey = "test", source = source,
            side = "white", owner = true, uci = "e2e4", classification = "MISTAKE",
            bestUci = "d2d4", pv = "d2d4 d7d5")
        private val details = MutableStateFlow(GameDetail(game, listOf(analysis),
            mapOf(source to listOf(move)), emptyMap(), null))
        private val complete = CompletableDeferred<GameAnalysisOutcome>()

        override fun observe(gameId: String) = details

        override suspend fun analyseNow(gameId: String): GameAnalysisOutcome {
            details.value = details.value.copy(job = AnalysisJobEntity(gameKey = gameId,
                status = JobStatus.RUNNING, positionsDone = 1, positionsTotal = 2, attempts = 1, updatedAt = 0))
            return complete.await()
        }

        fun finishAnalysis() {
            val analysed = analysis.copy(id = 2, source = AnalysisSource.SHAH_ENGINE, level = "full")
            details.value = details.value.copy(
                analyses = listOf(analysis, analysed),
                movesBySource = mapOf(analysed.source to listOf(move.copy(analysisId = 2, source = analysed.source, evalAfterCp = 25))),
                job = null,
            )
            complete.complete(GameAnalysisOutcome.ANALYSED)
        }
    }

    private class FakeReviewEngine : Engine {
        override val identity = null
        override suspend fun start() = Unit
        override suspend fun stop() = Unit
        override suspend fun analyse(fen: String, limit: SearchLimit, multiPv: Int, moves: List<String>, onProgress: ((EngineEval) -> Unit)?): EngineEval {
            val white = Position.fromFen(fen).sideToMove == io.miro.shah.core.chess.Side.WHITE
            val side = if (white) Side.WHITE else Side.BLACK
            val line = PvLine(1, Score.Cp(if (white) 300 else -300), Bound.EXACT, 14, 14, 10, 1,
                listOf(if (white) "d2d4" else "e7e5"))
            return EngineEval(fen, side, listOf(line), bestMove = line.firstMove, complete = true)
        }

        override fun analysis(fen: String, limit: SearchLimit, multiPv: Int, moves: List<String>) = error("Unexpected streaming search")
        override suspend fun bestMove(fen: String, limit: SearchLimit, strength: io.miro.shah.core.engine.Strength, moves: List<String>) =
            error("Unexpected play search")
        override suspend fun threat(fen: String, limit: SearchLimit, multiPv: Int) = error("Unexpected threat search")
    }
}
