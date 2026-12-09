package io.miro.shah.feature.play

import io.miro.shah.core.chess.Pgn
import io.miro.shah.core.chess.PgnReadResult
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.chess.TimeControl
import io.miro.shah.core.data.db.GameEntity
import io.miro.shah.core.data.learning.NemesisMappings
import io.miro.shah.core.data.learning.NemesisSeal
import io.miro.shah.core.data.learning.NemesisState
import io.miro.shah.core.data.db.PatternTrend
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

    @Test
    fun nemesisCleanLongGameAwardsBotGameSealWithoutCallingAnalysis() {
        val port = FakeNemesisPort(initial = nemesisState("HANGING_PIECE", earned = emptySet()))
        val games = mutableListOf<GameEntity>()
        val scope = CoroutineScope(Dispatchers.Unconfined)
        val engine = LegalFallbackPlayEngine(ArrayDeque(listOf("e7e6", "d7d6", "g8f6", "f8e7", "b8d7", "e8g8")))
        try {
            val vm = PlayViewModel(
                engine = engine,
                store = PlayGameStore { games += it },
                nemesisPort = port,
                scope = scope,
            )
            vm.selectNemesis("HANGING_PIECE")
            vm.configure(vm.state.value.settings.copy(color = Side.WHITE, mode = PlayMode.STANDARD))
            vm.start()
            // 6 guaranteed-safe quiet pawn moves on rank 3 regardless of how the bot steers.
            listOf("a2a3", "c2c3", "d2d3", "e2e3", "h2h3", "g1f3").forEach { vm.move(it) }
            vm.resign()

            val session = vm.state.value.session!!
            assertTrue(session.moves.size >= 12)
            assertEquals(0, session.nemesisPatternRepeats)
            assertEquals(NemesisGameOutcome.SEAL_EARNED, session.result?.nemesisOutcome)
            assertEquals(2, session.result?.nemesisPowerAfter)
            assertEquals(listOf("HANGING_PIECE"), port.recorded.map { it.first })
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun nemesisCleanShortWinAwardsBotGameSealAndCanBreakNemesis() {
        val port = FakeNemesisPort(initial = nemesisState("FORK", earned = setOf(NemesisSeal.PUZZLE, NemesisSeal.REAL_GAME)))
        withPlay(listOf("f2f3", "g2g4"), nemesisPort = port) { vm, _ ->
            vm.selectNemesis("FORK")
            vm.configure(vm.state.value.settings.copy(color = Side.BLACK))
            vm.start()
            vm.move("e7e5")
            vm.move("d8h4")

            val result = vm.state.value.session!!.result!!
            assertEquals(FinishReason.CHECKMATE, result.reason)
            assertEquals(NemesisGameOutcome.NEMESIS_BROKEN, result.nemesisOutcome)
            assertEquals(0, result.nemesisPowerAfter)
            assertEquals(1, port.recorded.size)
        }
    }

    @Test
    fun nemesisInstantResignIsRejectedAsTooShort() {
        val port = FakeNemesisPort(initial = nemesisState("PIN", earned = emptySet()))
        withPlay(listOf("e7e5"), nemesisPort = port) { vm, _ ->
            vm.selectNemesis("PIN")
            vm.configure(vm.state.value.settings.copy(color = Side.WHITE))
            vm.start()
            vm.move("e2e4")
            vm.resign()

            val result = vm.state.value.session!!.result!!
            assertEquals(NemesisGameOutcome.TOO_SHORT, result.nemesisOutcome)
            assertTrue(port.recorded.isEmpty())
        }
    }

    @Test
    fun nemesisRepeatedPatternRejectsBotGameSeal() {
        val port = FakeNemesisPort(initial = nemesisState("HANGING_PIECE", earned = emptySet()))
        // Start from a position where White's Ra1->a4 clearly hangs the rook to Bc6xa4, then White resigns after >= 6 moves
        // or even checkmate/win: repeating the target pattern must reject the seal.
        val startFen = "4k3/8/2b5/8/8/8/8/R3K3 w - - 0 1"
        withPlay(listOf("c6a4"), nemesisPort = port) { vm, _ ->
            vm.selectNemesis("HANGING_PIECE")
            vm.configure(vm.state.value.settings.copy(color = Side.WHITE, startFen = startFen, mode = PlayMode.STANDARD))
            vm.start()
            vm.move("a1a4")
            vm.resign()

            val session = vm.state.value.session!!
            assertTrue("Expected repeated pattern count > 0", session.nemesisPatternRepeats > 0)
            assertEquals(NemesisGameOutcome.PATTERN_REPEATED, session.result?.nemesisOutcome)
            assertTrue(port.recorded.isEmpty())
        }
    }

    @Test
    fun nemesisAlreadyEarnedReportsHonestlyWithoutOverclaiming() {
        val port = FakeNemesisPort(initial = nemesisState("HANGING_PIECE", earned = setOf(NemesisSeal.BOT_GAME)))
        withPlay(listOf("f2f3", "g2g4"), nemesisPort = port) { vm, _ ->
            vm.selectNemesis("HANGING_PIECE")
            vm.configure(vm.state.value.settings.copy(color = Side.BLACK))
            vm.start()
            vm.move("e7e5")
            vm.move("d8h4")

            val result = vm.state.value.session!!.result!!
            assertEquals(NemesisGameOutcome.ALREADY_EARNED, result.nemesisOutcome)
            assertEquals(2, result.nemesisPowerAfter)
        }
    }

    private fun nemesisState(key: String, earned: Set<NemesisSeal>) = NemesisState(
        patternKey = key,
        power = (3 - earned.size).coerceAtLeast(0),
        earnedSeals = earned,
        broken = earned.size >= 3,
        brokenAt = if (earned.size >= 3) 1_000L else null,
        cycle = 1,
        occurrences = 3,
        gamesCount = 3,
        trend = PatternTrend.STEADY,
        puzzleThemes = NemesisMappings.puzzleThemesFor(key),
        steeringMotifs = NemesisMappings.steeringMotifsFor(key),
    )

    private class FakeNemesisPort(initial: NemesisState?) : PlayNemesisPort {
        private var current: NemesisState? = initial
        val recorded = mutableListOf<Pair<String, String>>()

        override suspend fun get(patternKey: String): NemesisState? =
            current?.takeIf { it.patternKey == patternKey }

        override suspend fun recordBotGameClean(patternKey: String, gameKey: String): NemesisState? {
            recorded += patternKey to gameKey
            val state = current?.takeIf { it.patternKey == patternKey } ?: return null
            val nextSeals = state.earnedSeals + NemesisSeal.BOT_GAME
            val broken = nextSeals.size >= 3
            val updated = state.copy(
                earnedSeals = nextSeals,
                power = (3 - nextSeals.size).coerceAtLeast(0),
                broken = broken,
                brokenAt = if (broken) 2_000L else state.brokenAt,
            )
            current = updated
            return updated
        }
    }

    private fun withPlay(
        moves: List<String>,
        monotonicMs: () -> Long = { 0L },
        nemesisPort: PlayNemesisPort = object : PlayNemesisPort {},
        test: (PlayViewModel, List<GameEntity>) -> Unit,
    ) {
        val games = mutableListOf<GameEntity>()
        val scope = CoroutineScope(Dispatchers.Unconfined)
        val engine = FakePlayEngine(ArrayDeque(moves))
        try {
            test(
                PlayViewModel(
                    engine = engine,
                    store = PlayGameStore { games += it },
                    monotonicMs = monotonicMs,
                    nemesisPort = nemesisPort,
                    scope = scope,
                ),
                games,
            )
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

    private class LegalFallbackPlayEngine(private val preferred: ArrayDeque<String>) : Engine {
        override val identity = null
        override suspend fun start() = Unit
        override suspend fun stop() = Unit
        override suspend fun bestMove(fen: String, limit: SearchLimit, strength: Strength, moves: List<String>): BestMove {
            val position = moves.fold(Position.fromFen(fen)) { before, uci -> before.play(uci) }
            val side = if (position.sideToMove == Side.WHITE) EngineSide.WHITE else EngineSide.BLACK
            val next = preferred.removeFirstOrNull()?.takeIf { position.isLegal(it) }
                ?: position.legalMoves().sortedBy { it.uci }.first().uci
            return BestMove(next, null, EngineEval(position.fen, side, emptyList(), bestMove = next, complete = true))
        }

        override suspend fun analyse(fen: String, limit: SearchLimit, multiPv: Int, moves: List<String>, onProgress: ((EngineEval) -> Unit)?): EngineEval =
            throw AssertionError("Live play must never request analysis")
        override fun analysis(fen: String, limit: SearchLimit, multiPv: Int, moves: List<String>) =
            throw AssertionError("Live play must never request analysis")
        override suspend fun threat(fen: String, limit: SearchLimit, multiPv: Int): EngineEval? =
            throw AssertionError("Live play must never request a threat search")
    }
}
