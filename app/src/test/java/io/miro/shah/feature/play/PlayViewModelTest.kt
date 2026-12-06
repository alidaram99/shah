package io.miro.shah.feature.play

import io.miro.shah.core.chess.Pgn
import io.miro.shah.core.chess.PgnReadResult
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.chess.TimeControl
import io.miro.shah.core.data.db.GameEntity
import io.miro.shah.core.engine.BestMove
import io.miro.shah.core.engine.Engine
import io.miro.shah.core.engine.EngineEval
import io.miro.shah.core.engine.SearchLimit
import io.miro.shah.core.engine.Strength
import io.miro.shah.core.engine.Side as EngineSide
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.junit.Assert.*
import org.junit.Test

class PlayViewModelTest {
    @Test
    fun playsTakesBackAndSavesAResignation() = withPlay(listOf("e7e5", "d7d5")) { vm, games ->
        vm.configure(PlaySettings(color = Side.WHITE))
        vm.start()
        vm.move("e2e5")
        assertTrue(vm.state.value.session!!.moves.isEmpty())
        vm.move("e2e4")
        assertEquals(listOf("e2e4", "e7e5"), vm.state.value.session!!.moves.map { it.uci })
        vm.takeback()
        assertTrue(vm.state.value.session!!.moves.isEmpty())
        vm.move("d2d4")
        vm.resign()
        vm.resign()
        val game = games.single()
        assertEquals(game.key, vm.state.value.session?.result?.savedId)
        assertEquals("shah-play", game.origin)
        assertEquals("LOSS", game.myOutcome)
        val parsed = (Pgn.read(requireNotNull(game.pgn)).single() as PgnReadResult.Ok).game
        assertEquals(listOf("d2d4", "d7d5"), parsed.uciMoves)
    }

    @Test
    fun blackCanPlayFromEngineOpeningToCheckmate() = withPlay(listOf("f2f3", "g2g4")) { vm, games ->
        vm.configure(PlaySettings(color = Side.BLACK))
        vm.start()
        assertEquals(listOf("f2f3"), vm.state.value.session!!.moves.map { it.uci })
        vm.move("e7e5")
        vm.move("d8h4")
        assertEquals(FinishReason.CHECKMATE, vm.state.value.session?.result?.reason)
        assertEquals("0-1", games.single().result)
        assertEquals("WIN", games.single().myOutcome)
    }

    @Test
    fun clockExpiresBeforeAcceptingALateMove() {
        var time = 0L
        withPlay(emptyList(), { time }) { vm, games ->
            vm.configure(PlaySettings(color = Side.WHITE, time = TimeControl(1, 0)))
            vm.start()
            time = 1_001
            vm.move("e2e4")
            assertEquals(FinishReason.TIMEOUT, vm.state.value.session?.result?.reason)
            assertEquals(0, games.single().plies)
        }
    }

    private fun withPlay(
        moves: List<String>,
        monotonicMs: () -> Long = { 0L },
        test: (PlayViewModel, List<GameEntity>) -> Unit,
    ) {
        val games = mutableListOf<GameEntity>()
        val scope = CoroutineScope(Dispatchers.Unconfined)
        val engine = FakePlayEngine(ArrayDeque(moves))
        try {
            test(PlayViewModel(engine, PlayGameStore { games += it }, monotonicMs = monotonicMs, scope = scope), games)
        } finally {
            scope.cancel()
        }
    }

    private class FakePlayEngine(private val replies: ArrayDeque<String>) : Engine {
        override val identity = null
        override suspend fun start() = Unit
        override suspend fun stop() = Unit
        override suspend fun bestMove(fen: String, limit: SearchLimit, strength: Strength, moves: List<String>): BestMove {
            val position = moves.fold(Position.fromFen(fen)) { before, uci -> before.play(uci) }
            val side = if (position.sideToMove == Side.WHITE) EngineSide.WHITE else EngineSide.BLACK
            val move = replies.removeFirst()
            check(position.isLegal(move))
            check(strength is Strength.Skill)
            return BestMove(move, null, EngineEval(position.fen, side, emptyList(), bestMove = move, complete = true))
        }

        override suspend fun analyse(fen: String, limit: SearchLimit, multiPv: Int, moves: List<String>, onProgress: ((EngineEval) -> Unit)?): EngineEval =
            throw AssertionError("Live play must never request analysis")
        override fun analysis(fen: String, limit: SearchLimit, multiPv: Int, moves: List<String>) =
            throw AssertionError("Live play must never request analysis")
        override suspend fun threat(fen: String, limit: SearchLimit, multiPv: Int): EngineEval? =
            throw AssertionError("Live play must never request a threat search")
    }
}
