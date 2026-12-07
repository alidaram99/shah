package io.miro.shah.feature.review

import io.miro.shah.core.analysis.EngineFact
import io.miro.shah.core.analysis.Fact
import io.miro.shah.core.analysis.HangingPieceFact
import io.miro.shah.core.analysis.PieceOn
import io.miro.shah.core.analysis.Role
import io.miro.shah.core.analysis.VerifiedLine
import io.miro.shah.core.chess.Game
import io.miro.shah.core.chess.GameResult
import io.miro.shah.core.chess.PieceKind
import io.miro.shah.core.chess.Pgn
import io.miro.shah.core.chess.Position
import io.miro.shah.core.coach.coachmode.DialogStep
import io.miro.shah.core.coach.config.CoachLanguage
import io.miro.shah.core.coach.config.Dialect
import io.miro.shah.core.coach.template.TemplateCoach
import io.miro.shah.core.data.GameDetail
import io.miro.shah.core.data.analysis.GameAnalysisOutcome
import io.miro.shah.core.data.db.AnalysisEntity
import io.miro.shah.core.data.db.AnalysisSource
import io.miro.shah.core.data.db.AnalysisStatus
import io.miro.shah.core.data.db.GameEntity
import io.miro.shah.core.data.db.MoveEntity
import io.miro.shah.core.designsystem.components.Evaluation
import io.miro.shah.core.engine.Bound
import io.miro.shah.core.engine.Engine
import io.miro.shah.core.engine.EngineEval
import io.miro.shah.core.engine.PvLine
import io.miro.shah.core.engine.Score
import io.miro.shah.core.engine.SearchLimit
import io.miro.shah.core.engine.Side
import io.miro.shah.feature.anyColourMove
import io.miro.shah.feature.anyColourMoves
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import io.miro.shah.core.chess.Side as ChessSide

/**
 * R15 free exploration, R16 perspective in it and R17 opponent arrows on the Review board. The game is 1. e4 e5;
 * the engine is scripted so that, from 1. e4, the line 1... Nf6 2. Qg4?? hangs White's queen.
 */
class ReviewExploreTest {

    // ------------------------------------------------------------------ R15: the board is always free

    @Test fun anyMoveForEitherSideStartsAVariationThatIsJudgedLive() = withReview { vm ->
        vm.goTo(1)                                                                    // after 1. e4: Black (the opponent) to move
        assertTrue("browse board is free", vm.state.value.board()!!.free)
        vm.onBoardMove("g8f6")                                                        // Ali plays his opponent's side
        val m = vm.state.value.mode as ReviewMode.Explore
        assertEquals(listOf("g8f6"), m.v.moves.map { it.uci })
        assertEquals(1, vm.state.value.index)                                         // the game line is untouched
        assertEquals(2, vm.state.value.game!!.plyCount)
        assertEquals(MoveLabel.BEST, m.v.current?.label)                              // the same classifier as the game
        assertEquals(MoveLabel.BEST, vm.state.value.board()?.badge?.second)
        assertEquals(Evaluation.Cp(30), vm.state.value.exploreEvaluation())          // the live eval bar
        // The engine's best now is Ali's own move: a BEST arrow (his colour).
        assertEquals(ArrowSpec.of("b1c3", ArrowRole.BEST), vm.state.value.board()!!.arrows.first())
        vm.onBoardMove("d1g4")                                                        // and now his own side: a blunder
        val v = (vm.state.value.mode as ReviewMode.Explore).v
        assertEquals(MoveLabel.BLUNDER, v.current?.label)
        assertEquals(Evaluation.Cp(-900), vm.state.value.exploreEvaluation())
        // R17: the opponent's best reply has its own arrow kind.
        assertEquals(ArrowSpec.of("f6g4", ArrowRole.OPPONENT_BEST), vm.state.value.board()!!.arrows.first())
        val text = v.current!!.explanation!!.allSentences.joinToString(" ") { it.text }
        assertTrue(text, text.contains("your queen on g4"))
        assertFalse(text, text.contains("your opponent's queen"))
        // The move played for the opponent is "your opponent's", never "you".
        val oppText = v.moves[0].explanation?.allSentences?.joinToString(" ") { it.text }.orEmpty()
        assertFalse(oppText, oppText.contains("You played") || oppText.contains("your move left"))
    }

    @Test fun stepBackForwardBranchAndReturnToTheGame() = withReview { vm ->
        vm.goTo(1)
        vm.onBoardMove("g8f6"); vm.onBoardMove("d1g4")
        vm.prev()
        assertEquals(1, (vm.state.value.mode as ReviewMode.Explore).v.cursor)
        vm.next()
        assertEquals(2, (vm.state.value.mode as ReviewMode.Explore).v.cursor)
        vm.first()
        assertEquals(0, (vm.state.value.mode as ReviewMode.Explore).v.cursor)
        vm.onBoardMove("g8f6")                                                        // same move = step into it
        assertEquals(2, (vm.state.value.mode as ReviewMode.Explore).v.moves.size)
        vm.onBoardMove("b1c3")                                                        // another move = a new branch from here
        val v = (vm.state.value.mode as ReviewMode.Explore).v
        assertEquals(listOf("g8f6", "b1c3"), v.moves.map { it.uci })
        vm.backToGame()                                                               // one control back to the game line
        assertEquals(ReviewMode.Browse, vm.state.value.mode)
        assertEquals(1, vm.state.value.index)
        assertEquals("e2e4", vm.state.value.board()?.lastMove?.uci)
    }

    @Test fun aNewMoveAtAnExistingPositionAddsASiblingAndKeepsItsLabel() = withReview { vm ->
        vm.goTo(1)
        vm.onBoardMove("g8f6")
        vm.onBoardMove("d1g4")
        vm.prev() // back to the position after 1...Nf6
        vm.onBoardMove("b1c3") // a sibling of Qg4, not a replacement

        val v = (vm.state.value.mode as ReviewMode.Explore).v
        assertEquals(listOf("g8f6", "b1c3"), v.moves.map { it.uci })
        assertEquals(setOf("d1g4", "b1c3"), v.rows().drop(1).mapNotNull { it.node.move?.uci }.toSet())
        val old = v.rows().first { it.node.move?.uci == "d1g4" }.node.move!!
        val sibling = v.rows().first { it.node.move?.uci == "b1c3" }.node.move!!
        assertNotNull("the original branch keeps its class", old.label)
        assertNotNull("the new sibling gets its own class", sibling.label)
        vm.exploreGoToNode(v.rows().first { it.node.move?.uci == "d1g4" }.node.id)
        assertEquals("d1g4", (vm.state.value.mode as ReviewMode.Explore).v.current?.uci)
    }

    @Test fun aLateJudgementKeepsTheMoveAndTheNodeChosenMeanwhile() {
        val asked = Variation.start(0, Position.START_FEN, "e2e4")!!
        val judged = asked.mapMoves { it.copy(passed = true) }          // any change marks "the judge's answer"
        val meanwhile = asked.play("e7e5")!!

        val merged = meanwhile.withJudgements(judged)

        assertEquals(listOf("e2e4", "e7e5"), merged.moves.map { it.uci })
        assertEquals("e7e5", merged.current?.uci)
        assertTrue(merged.moves.first().passed)
    }

    @Test fun returningToGameKeepsGradedSiblingBranchesAtTheirAnchor() = withReview { vm ->
        vm.goTo(1)
        vm.onBoardMove("d7d5")
        val first = vm.state.value.branches.values.single()
        val label = first.current!!.label
        assertNotNull(label)
        vm.backToGame()
        assertEquals(ReviewMode.Browse, vm.state.value.mode)
        assertEquals(1, vm.state.value.index)
        vm.goTo(2)
        assertEquals(first, vm.state.value.branches.values.single())
        vm.goTo(1)
        vm.onBoardMove("c7c5")
        vm.backToGame()
        val branch = vm.state.value.branches.values.single()
        assertEquals(setOf("d7d5", "c7c5"), branch.rows().mapNotNull { it.node.move?.uci }.toSet())
        val old = branch.rows().single { it.node.move?.uci == "d7d5" }.node
        vm.reopenBranch(branch, old.id)
        val reopened = (vm.state.value.mode as ReviewMode.Explore).v
        assertEquals(old.move!!.fenAfter, reopened.fen)
        assertEquals(label, reopened.current!!.label)
    }

    @Test fun theGamesOwnNextMoveJustFollowsTheGame() = withReview { vm ->
        vm.goTo(1)
        vm.onBoardMove("e7e5")
        assertEquals(ReviewMode.Browse, vm.state.value.mode)
        assertEquals(2, vm.state.value.index)
    }

    @Test fun aQuestionTakesTheMoveAsItsAnswerThenTheBoardIsFree() = withReview { vm ->
        vm.openAt(1)                                                                  // key moment: "find a better move"
        val turn = vm.state.value.dialog!!
        assertEquals(DialogStep.TRY, turn.step)
        vm.onBoardMove("d2d4")                                                        // the move answers the question
        assertEquals(DialogStep.EXPLAIN, vm.state.value.dialog?.step)
        assertTrue("free after the answer", vm.state.value.board()!!.free)
        vm.onBoardMove("d7d5")                                                        // the opponent's side, after the answer
        val v = (vm.state.value.mode as ReviewMode.Explore).v
        assertEquals(listOf("d2d4", "d7d5"), v.moves.map { it.uci })
    }

    @Test fun afterATryTheBoardPlaysOn() = withReview { vm ->
        vm.goTo(1)
        vm.tryBestMove()
        vm.onBoardMove("e2e4")                                                        // judged as before
        val retry = vm.state.value.mode as ReviewMode.Retry
        assertNotNull(retry.feedback)
        assertTrue(vm.state.value.board()!!.free)
        vm.onBoardMove("g8f6")
        assertEquals(listOf("e2e4", "g8f6"), (vm.state.value.mode as ReviewMode.Explore).v.moves.map { it.uci })
    }

    // ------------------------------------------------------------------ R15: the side NOT to move can be moved too

    @Test fun thePieceOfTheSideNotToMoveCanBePlayedAndTheLineGoesOnForBothColours() = withReview { vm ->
        vm.goTo(1)                                                                    // after 1. e4 it is Black's turn
        vm.onBoardMove("d1h5")                                                        // he plays White's own idea first
        var v = (vm.state.value.mode as ReviewMode.Explore).v
        assertTrue("the turn was passed", v.current!!.passed)
        assertEquals(ChessSide.WHITE, v.current!!.side)
        assertNotNull("class badge", v.current!!.label)
        assertNotNull("explanation", v.current!!.explanation)
        assertEquals(v.current!!.label, vm.state.value.board()!!.badge?.second)
        assertNotNull("eval bar", vm.state.value.exploreEvaluation())
        assertTrue("arrows", vm.state.value.board()!!.arrows.isNotEmpty())
        vm.onBoardMove("g8f6")                                                        // Black, in turn
        vm.onBoardMove("g1f3")                                                        // White, in turn
        vm.onBoardMove("d2d4")                                                        // White again: another passed turn
        v = (vm.state.value.mode as ReviewMode.Explore).v
        assertEquals(listOf(true, false, false, true), v.moves.map { it.passed })
        assertTrue("every move is judged and explained", v.moves.all { it.label != null && it.explanation != null })
        assertEquals(listOf(3, 1), VariationJudge.legalSegments(v.moves).map { it.size })
        val plies = v.moves.map { plyOf(it.fenBefore) }                               // the strip's keys never repeat
        assertEquals(plies.sorted().distinct(), plies)
        vm.prev(); vm.next()
        assertEquals(4, (vm.state.value.mode as ReviewMode.Explore).v.cursor)
        val note = vm.coachRequest(arabic = false)!!.second                           // Nadeem gets the whole line
        assertTrue(note, note.contains("after a passed turn") && note.contains("Qh5") && note.contains("d4"))
    }

    @Test fun thereIsNoPassWhenInCheck() {
        // 1. e4 f6 2. Qh5+: Black is in check, so White's pieces cannot be moved.
        val check = listOf("e4", "f6", "Qh5").fold(Position.START) { p, san -> p.playSan(san) }
        assertTrue(anyColourMoves(check).all { check[it.from]!!.side == ChessSide.BLACK })
        assertNull(Variation(0, check.fen, emptyList(), 0).play("g1f3"))
        assertNull(anyColourMove(check, "h5e8"))
    }

    @Test fun whileAQuestionWaitsTheOtherColourOpensAFreeTry() = withReview { vm ->
        vm.openAt(1)                                                                  // "find a better move" for White
        assertEquals(DialogStep.TRY, vm.state.value.dialog?.step)
        assertTrue(vm.state.value.board()!!.free)
        vm.onBoardMove("g8f6")                                                        // a Black piece: not an answer
        val v = (vm.state.value.mode as ReviewMode.Explore).v
        assertNull(vm.state.value.dialog)
        assertTrue(v.current!!.passed)
        assertEquals(Position.START.fen, v.startFen)
        assertNotNull(v.current!!.label)
        assertEquals("the line leaves before the asked move", 0, vm.state.value.game!!.branchIndex(v))
        assertEquals("back to the game returns to the move", 1, vm.state.value.index)
    }

    @Test fun whileTheFollowUpWaitsTheOtherColourOpensAFreeTry() {
        // The follow-up ("what is your opponent's strongest answer?") needs a known reply to 1. e4: 1... d5.
        val reply = VerifiedLine.of(Position.START.playSan("e4"), listOf("d7d5"))!!
        val facts: List<Fact> = listOf(EngineFact(60.0, 40.0, 20.0, null, reply, null, null))
        withReview(factsOfFirstMove = Json.encodeToString(ListSerializer(Fact.serializer()), facts)) { vm ->
            vm.openAt(1)
            vm.dialogReveal()
            vm.dialogNext()
            val turn = vm.state.value.dialog!!
            assertEquals(DialogStep.FOLLOW_UP, turn.step)
            vm.onBoardMove("g1f3")                                                    // White, while Black is asked
            val v = (vm.state.value.mode as ReviewMode.Explore).v
            assertTrue(v.current!!.passed)
            assertEquals(turn.fen, v.startFen)
        }
    }

    @Test fun whileRetryWaitsTheOtherColourOpensAFreeTry() = withReview { vm ->
        vm.goTo(1)
        vm.tryBestMove()
        assertEquals(ChessSide.WHITE, vm.state.value.board()!!.movable)
        assertTrue(vm.state.value.board()!!.free)
        vm.onBoardMove("e7e5")
        assertTrue((vm.state.value.mode as ReviewMode.Explore).v.current!!.passed)
    }

    @Test fun whileTapThePieceWaitsATapStillAnswers() = withTapQuestion { vm ->
        assertTrue("a drag is possible", vm.state.value.board()!!.free)
        assertNull("no side is asked for a move", vm.state.value.board()!!.movable)
        vm.onSquareTap("a2")                                                          // wrong square: the question stays
        assertEquals(DialogStep.ASK, vm.state.value.dialog?.step)
        vm.onSquareTap("e4")
        assertEquals(DialogStep.TRY, vm.state.value.dialog?.step)
        assertTrue(vm.state.value.mode is ReviewMode.Dialog)
    }

    @Test fun whileTapThePieceWaitsDraggingEitherColourOpensAFreeTry() {
        for ((uci, passed) in listOf("g8f6" to false, "g1f3" to true)) withTapQuestion { vm ->  // Black is to move
            val asked = vm.state.value.dialog!!.fen
            vm.onBoardMove(uci)
            val v = (vm.state.value.mode as ReviewMode.Explore).v
            assertNull(vm.state.value.dialog)
            assertEquals(asked, v.startFen)
            assertEquals(listOf(uci), v.moves.map { it.uci })
            assertEquals(uci, passed, v.current!!.passed)
            assertNotNull("class badge", v.current!!.label)
            assertNotNull("eval bar", vm.state.value.exploreEvaluation())
            assertEquals("the line leaves after the asked move", 1, vm.state.value.game!!.branchIndex(v))
            vm.backToGame()
            assertEquals(ReviewMode.Browse, vm.state.value.mode)
            assertEquals(1, vm.state.value.index)
        }
    }

    /** The key moment 1. e4 with a fact that makes the coach ask "which piece is in danger? tap it" first. */
    private fun withTapQuestion(test: (ReviewViewModel) -> Unit) {
        val capture = VerifiedLine.of(Position.START.playSan("e4"), listOf("d7d5"))!!
        val facts: List<Fact> = listOf(
            HangingPieceFact(Role.ALLOWED, PieceOn(ChessSide.WHITE, PieceKind.PAWN, "e4"), emptyList(), emptyList(), capture, 1, true),
        )
        withReview(factsOfFirstMove = Json.encodeToString(ListSerializer(Fact.serializer()), facts)) { vm ->
            vm.openAt(1)
            assertEquals(DialogStep.ASK, vm.state.value.dialog?.step)
            test(vm)
        }
    }

    // ------------------------------------------------------------------ R17: the opponent's arrows on the game line

    @Test fun opponentArrowsAreDistinctAndCanBeHidden() = withReview { vm ->
        vm.goTo(1)                                                                    // Ali's 1. e4?! (MISTAKE in the fixture)
        val arrows = vm.state.value.board()!!.arrows
        assertTrue(arrows.toString(), ArrowSpec.of("d2d4", ArrowRole.BEST) in arrows)            // his better move
        assertTrue(arrows.toString(), ArrowSpec.of("c7c5", ArrowRole.OPPONENT_BEST) in arrows)   // his opponent's expected reply
        vm.toggleOpponentArrows()
        assertEquals(listOf(ArrowSpec.of("d2d4", ArrowRole.BEST)), vm.state.value.board()!!.arrows)
        vm.toggleOpponentArrows()
        assertTrue(ArrowSpec.of("c7c5", ArrowRole.OPPONENT_BEST) in vm.state.value.board()!!.arrows)
    }

    @Test fun aliAsBlackSeesWhitesBestAsTheOpponentsArrow() = withReview(myColor = "black") { vm ->
        vm.goTo(0)
        // The start position: White (his opponent) moves first; the stored best is White's.
        assertEquals(listOf(ArrowSpec.of("d2d4", ArrowRole.OPPONENT_BEST)), vm.state.value.board()!!.arrows)
        vm.goTo(1)
        // After White's error, his opponent's better move is not "Best" for him.
        assertTrue(ArrowSpec.of("d2d4", ArrowRole.OPPONENT_BEST) in vm.state.value.board()!!.arrows)
        assertFalse(vm.state.value.board()!!.arrows.any { it.role == ArrowRole.BEST && it.from == ArrowSpec.of("d2d4", ArrowRole.BEST)!!.from })
    }

    @Test fun aliAsBlackExploringWhitesSideHearsYourOpponent() = withReview(myColor = "black", lang = CoachLanguage.AR) { vm ->
        vm.goTo(1)
        vm.onBoardMove("g8f6")                                                        // his own (Black) move
        vm.onBoardMove("d1g4")                                                        // White's blunder, played by him for his opponent
        val e = (vm.state.value.mode as ReviewMode.Explore).v.current!!.explanation!!
        val text = e.allSentences.joinToString(" ") { it.text }
        assertTrue(text, text.contains("وزير خصمك على"))
        assertFalse(text, text.contains("وزيرك على"))
        assertFalse(text, text.contains("الخصم"))
        assertEquals(ChessSide.BLACK, vm.state.value.game!!.header.me)
    }

    @Test fun unknownColourIsWhiteForTheCoachAsForTheStrips() = withReview(myColor = null) { vm ->
        val g = vm.state.value.game!!
        assertNull(g.header.mySide)
        assertEquals(ChessSide.WHITE, g.header.me)
        assertTrue("White's moves are his", g.plies[0].owner)
        assertFalse(g.plies[1].owner)
    }

    // ------------------------------------------------------------------ fixtures

    private fun withReview(myColor: String? = "white", lang: CoachLanguage = CoachLanguage.EN, factsOfFirstMove: String? = null,
        test: (ReviewViewModel) -> Unit) {
        val scope = CoroutineScope(Dispatchers.Unconfined)
        try {
            test(ReviewViewModel("test", Source(myColor, factsOfFirstMove), ScriptedEngine(), TemplateCoach(lang, Dialect.STANDARD), scope = scope,
                compute = Dispatchers.Unconfined, autoAnalyseShahGames = false))
        } finally {
            scope.cancel()
        }
    }

    private class Source(myColor: String?, factsOfFirstMove: String? = null) : ReviewSource {
        private val src = AnalysisSource.CHESSKEY_IMPORT
        private val analysis = AnalysisEntity(id = 1, gameKey = "test", source = src, level = "classification-only",
            status = AnalysisStatus.READY, createdAt = 0)
        private val game = GameEntity(key = "test", origin = src, myColor = myColor, white = "Ali", black = "Rival",
            pgn = Pgn.write(Game.fromUci(listOf("e2e4", "e7e5"), result = GameResult.BLACK_WINS)), createdAt = 0, updatedAt = 0)
        private val moves = listOf(
            MoveEntity(analysisId = 1, ply = 1, gameKey = "test", source = src, side = "white", owner = myColor != "black",
                uci = "e2e4", classification = "MISTAKE", bestUci = "d2d4", pv = "d2d4 d7d5", factsJson = factsOfFirstMove),
            MoveEntity(analysisId = 1, ply = 2, gameKey = "test", source = src, side = "black", owner = myColor == "black",
                uci = "e7e5", classification = "GOOD", bestUci = "c7c5", pv = "c7c5"),
        )
        private val details = MutableStateFlow(GameDetail(game, listOf(analysis), mapOf(src to moves), emptyMap(), null))
        override fun observe(gameId: String) = details
        override suspend fun analyseNow(gameId: String) = GameAnalysisOutcome.FAILED
    }

    /** Scores (White's view) and best moves by position (board, side, castling, en passant). */
    private class ScriptedEngine : Engine {
        private val afterE4 = Position.START.playSan("e4")
        private val afterNf6 = afterE4.playSan("Nf6")
        private val afterQg4 = afterNf6.playSan("Qg4")
        private val script = mapOf(
            key(afterE4.fen) to (30 to "e7e5"),
            key(afterNf6.fen) to (30 to "b1c3"),
            key(afterQg4.fen) to (-900 to "f6g4"),
        )

        private fun key(fen: String) = fen.split(' ').take(4).joinToString(" ")

        override val identity = null
        override suspend fun start() = Unit
        override suspend fun stop() = Unit
        override suspend fun analyse(fen: String, limit: SearchLimit, multiPv: Int, moves: List<String>, onProgress: ((EngineEval) -> Unit)?): EngineEval {
            val pos = Position.fromFen(fen)
            val (cp, best) = script[key(fen)] ?: (0 to pos.legalMoves().first().uci)
            val side = if (pos.sideToMove == ChessSide.WHITE) Side.WHITE else Side.BLACK
            val line = PvLine(1, Score.Cp(cp), Bound.EXACT, 14, 14, 10, 1, listOf(best))
            return EngineEval(fen, side, listOf(line), bestMove = best, complete = true)
        }

        override fun analysis(fen: String, limit: SearchLimit, multiPv: Int, moves: List<String>) = error("Unexpected streaming search")
        override suspend fun bestMove(fen: String, limit: SearchLimit, strength: io.miro.shah.core.engine.Strength, moves: List<String>) =
            error("Unexpected play search")
        override suspend fun threat(fen: String, limit: SearchLimit, multiPv: Int): EngineEval? = null
    }
}
