package io.miro.shah.core.engine.uci

import io.miro.shah.core.engine.EngineEval
import io.miro.shah.core.engine.EngineException
import io.miro.shah.core.engine.Fen
import io.miro.shah.core.engine.InvalidPositionException
import io.miro.shah.core.engine.Score
import io.miro.shah.core.engine.SearchLimit
import io.miro.shah.core.engine.Side
import io.miro.shah.core.engine.Strength
import io.miro.shah.core.engine.UciEngine
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class UciSessionTest {
    private val sicilian = "rnbqkbnr/pp1ppppp/8/2p5/4P3/8/PPPP1PPP/RNBQKBNR w KQkq c6 0 2"
    private val blackToMove = "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq e3 0 1"

    private fun TestScope.session(
        connector: UciConnector,
        config: EngineConfig = EngineConfig(threads = 1, hashMb = 16),
        evalSetup: EvalSetupProvider = EvalSetupProvider { EvalSetup.CLASSICAL },
    ) = UciSession(connector, config, evalSetup, StandardTestDispatcher(testScheduler))

    private fun multiPvEngine() = FakeUciEngine { _, _ ->
        emit(
            "info string classical evaluation enabled",
            "info depth 1 seldepth 1 multipv 1 score cp 20 nodes 20 time 1 pv g1f3",
            "info depth 10 seldepth 14 multipv 1 score cp 31 wdl 100 850 50 nodes 9000 time 40 pv g1f3 d7d6 d2d4",
            "info depth 10 seldepth 13 multipv 2 score cp 18 nodes 9000 time 40 pv b1c3 b8c6",
            "info depth 10 seldepth 12 multipv 3 score cp -5 nodes 9000 time 40 pv c2c3 g8f6",
            "info depth 10 currmove g1f3 currmovenumber 1",
            "bestmove g1f3 ponder d7d6",
        )
    }

    @Test fun `handshake then MultiPV analysis returns ranked lines`() = runTest {
        val connector = FakeConnector(::multiPvEngine)
        val engine = UciEngine(session(connector))
        val eval = engine.analyse(sicilian, SearchLimit.Depth(10), multiPv = 3)

        val fake = connector.engines.single()
        assertEquals(
            listOf(
                "uci",
                "setoption name Threads value 1",
                "setoption name Hash value 16",
                "setoption name UCI_ShowWDL value true",
                "isready",
                "isready",
                "setoption name MultiPV value 3",
                "position fen $sicilian",
                "go depth 10",
            ),
            fake.sent,
        )
        assertTrue(eval.complete)
        assertFalse(eval.stopped)
        assertEquals(sicilian, eval.fen)
        assertEquals(Side.WHITE, eval.sideToMove)
        assertEquals(listOf(1, 2, 3), eval.lines.map { it.rank })
        assertEquals(listOf(Score.Cp(31), Score.Cp(18), Score.Cp(-5)), eval.lines.map { it.score })
        assertEquals(listOf("g1f3", "d7d6", "d2d4"), eval.best!!.moves)
        assertEquals(10, eval.depth)
        assertEquals("g1f3", eval.bestMove)
        assertEquals("d7d6", eval.ponder)
        assertEquals("FakeFish 1", engine.identity!!.name)
        assertEquals("FakeFish 1;classical;T1;H16", engine.identity!!.key)
    }

    @Test fun `progress snapshots arrive before the final result`() = runTest {
        val engine = UciEngine(session(FakeConnector(::multiPvEngine)))
        val snapshots = mutableListOf<EngineEval>()
        engine.analyse(sicilian, SearchLimit.Depth(10), multiPv = 3) { snapshots += it }
        assertEquals(4, snapshots.size)
        assertTrue(snapshots.none { it.complete })
        assertEquals(1, snapshots.first().depth)
        assertEquals(3, snapshots.last().lines.size)
    }

    @Test fun `analysis flow ends with the complete result`() = runTest {
        val engine = UciEngine(session(FakeConnector(::multiPvEngine)))
        val all = engine.analysis(sicilian, SearchLimit.MoveTime(100), multiPv = 2).toList()
        assertTrue(all.last().complete)
        assertEquals(2, all.last().lines.size) // multipv 3 line is dropped: only 2 requested
        assertTrue(all.dropLast(1).none { it.complete })
    }

    @Test fun `scores are normalised to White when Black is to move`() = runTest {
        val engine = UciEngine(session(FakeConnector {
            FakeUciEngine { _, _ ->
                emit("info depth 14 score cp 40 pv e7e5", "info depth 15 score mate 2 pv d8h4 g2g3 h4g3", "bestmove d8h4")
            }
        }))
        val eval = engine.analyse(blackToMove, SearchLimit.Depth(15))
        assertEquals(Side.BLACK, eval.sideToMove)
        assertEquals(Score.Mate(2, Side.BLACK), eval.score)
        assertEquals(-2, (eval.score as Score.Mate).signedMoves)
    }

    @Test fun `checkmated position has no best move and mate 0`() = runTest {
        // Fool's mate: White to move and mated.
        val mated = "rnb1kbnr/pppp1ppp/8/4p3/6Pq/5P2/PPPPP2P/RNBQKBNR w KQkq - 1 3"
        val engine = UciEngine(session(FakeConnector {
            FakeUciEngine { _, _ -> emit("info depth 0 score mate 0", "bestmove (none)") }
        }))
        val eval = engine.analyse(mated, SearchLimit.Depth(10))
        assertNull(eval.bestMove)
        assertTrue(eval.noLegalMoves)
        assertEquals(Score.Mate(0, Side.BLACK), eval.score)
        assertTrue(eval.best!!.moves.isEmpty())
    }

    @Test fun `options are applied only when they change and strength resets for analysis`() = runTest {
        val connector = FakeConnector { FakeUciEngine() }
        val engine = UciEngine(session(connector))
        val move = engine.bestMove(Fen.START, SearchLimit.MoveTime(50), Strength.Elo(1500))
        assertEquals("e2e4", move.move)
        engine.bestMove(Fen.START, SearchLimit.MoveTime(50), Strength.Elo(1500))
        engine.analyse(Fen.START, SearchLimit.Depth(5))
        engine.bestMove(Fen.START, SearchLimit.MoveTime(50), Strength.Skill(3))
        val options = connector.engines.single().sent.filter { it.startsWith("setoption") }.drop(3)
        assertEquals(
            listOf(
                "setoption name UCI_LimitStrength value true",
                "setoption name UCI_Elo value 1500",
                // second identical request: nothing re-sent; then analysis restores full strength
                "setoption name UCI_LimitStrength value false",
                "setoption name Skill Level value 3",
            ),
            options,
        )
    }

    @Test fun `moves after the FEN are passed and the searched side follows them`() = runTest {
        val connector = FakeConnector { FakeUciEngine { _, _ -> emit("info depth 3 score cp 25 pv g8f6", "bestmove g8f6") } }
        val engine = UciEngine(session(connector))
        val eval = engine.analyse(Fen.START, SearchLimit.Nodes(1000), moves = listOf("e2e4"))
        assertTrue("position fen ${Fen.START} moves e2e4" in connector.engines.single().sent)
        assertTrue("go nodes 1000" in connector.engines.single().sent)
        assertEquals(Side.BLACK, eval.sideToMove)
        assertEquals(Score.Cp(-25), eval.score)
    }

    @Test fun `invalid FEN is rejected before anything is sent`() = runTest {
        val connector = FakeConnector { FakeUciEngine() }
        val engine = UciEngine(session(connector))
        try {
            engine.analyse("not a fen", SearchLimit.Depth(5))
            fail("expected InvalidPositionException")
        } catch (_: InvalidPositionException) {
        }
        try {
            engine.analyse(Fen.START, SearchLimit.Depth(5), moves = listOf("e2e4\nquit"))
            fail("expected InvalidPositionException")
        } catch (_: InvalidPositionException) {
        }
        assertTrue(connector.engines.isEmpty())
    }

    @Test fun `threat pass analyses the null-moved position`() = runTest {
        val connector = FakeConnector {
            FakeUciEngine { _, _ -> emit("info depth 12 score cp 150 pv d8h4", "bestmove d8h4") }
        }
        val engine = UciEngine(session(connector))
        val threat = engine.threat(Fen.START, SearchLimit.Depth(12))!!
        val nullMoved = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR b KQkq - 0 1"
        assertTrue("position fen $nullMoved" in connector.engines.single().sent)
        assertEquals(nullMoved, threat.fen)
        assertEquals(Side.BLACK, threat.sideToMove)
        assertEquals("d8h4", threat.bestMove)
        assertEquals(Score.Cp(-150), threat.score) // Black's threat is good for Black
    }

    @Test fun `no threat pass when in check`() = runTest {
        val connector = FakeConnector { FakeUciEngine() }
        val engine = UciEngine(session(connector))
        assertNull(engine.threat("4k3/8/8/8/8/8/4r3/4K3 w - - 0 1", SearchLimit.Depth(8)))
        assertTrue(connector.engines.isEmpty())
    }

    @Test fun `cancellation sends stop and drains before the next search`() = runTest {
        var goes = 0
        val connector = FakeConnector {
            FakeUciEngine { _, _ ->
                goes++
                if (goes == 1) emit("info depth 5 score cp 10 pv e2e4") // then hang until stop
                else emit("info depth 8 score cp 33 pv d2d4", "bestmove d2d4")
            }.apply { stopReply = "bestmove e2e4" }
        }
        val engine = UciEngine(session(connector))
        val first = launch { engine.analyse(Fen.START, SearchLimit.Depth(30)) }
        runCurrent()
        val fake = connector.engines.single()
        assertTrue(fake.searching)
        first.cancel()
        val second = async { engine.analyse(Fen.START, SearchLimit.Depth(8)) }
        advanceUntilIdle()
        val result = second.await()
        assertTrue(first.isCancelled)
        assertTrue("stop" in fake.sent)
        assertTrue(fake.sent.indexOf("stop") < fake.sent.lastIndexOf("go depth 8"))
        assertEquals("d2d4", result.bestMove) // not the stale e2e4 from the cancelled search
        assertFalse(fake.overlappingGo)
        assertEquals(1, connector.engines.size)
    }

    @Test fun `concurrent callers are serialised`() = runTest {
        val connector = FakeConnector {
            FakeUciEngine { position, _ ->
                val move = if ("moves" in position) position.substringAfterLast(' ') else "e2e4"
                emit("info depth 6 score cp 1 pv $move", "bestmove $move")
            }
        }
        val engine = UciEngine(session(connector))
        val replies = (0 until 6).map { i ->
            val moves = if (i == 0) emptyList() else listOf("e2e4", "e7e5", "g1f3", "b8c6", "f1b5").take(i)
            async { engine.analyse(Fen.START, SearchLimit.Depth(6), moves = moves) to moves }
        }
        advanceUntilIdle()
        for (r in replies) {
            val (eval, moves) = r.await()
            assertEquals(moves.lastOrNull() ?: "e2e4", eval.bestMove)
        }
        val fake = connector.engines.single()
        assertFalse(fake.overlappingGo)
        assertEquals(6, fake.sent.count { it.startsWith("go") })
    }

    @Test fun `deadline sends stop and marks the result stopped`() = runTest {
        val connector = FakeConnector {
            FakeUciEngine { _, _ -> emit("info depth 9 score cp 12 pv c2c4") }.apply { stopReply = "bestmove c2c4" }
        }
        val engine = UciEngine(session(connector, EngineConfig(threads = 1, hashMb = 16, deadlineGraceMs = 500)))
        val eval = async { engine.analyse(Fen.START, SearchLimit.MoveTime(1_000)) }
        advanceTimeBy(1_400)
        assertFalse(eval.isCompleted)
        advanceTimeBy(200)
        val result = eval.await()
        assertTrue(result.stopped)
        assertEquals("c2c4", result.bestMove)
        assertEquals(Score.Cp(12), result.score)
    }

    @Test fun `hung engine is closed and the next call starts a new one`() = runTest {
        var n = 0
        val connector = FakeConnector {
            n++
            if (n == 1) FakeUciEngine { _, _ -> }.apply { stopReply = null } // never answers stop
            else FakeUciEngine()
        }
        val engine = UciEngine(session(connector, EngineConfig(threads = 1, hashMb = 16, maxSearchMs = 1_000, drainTimeoutMs = 1_000)))
        try {
            engine.analyse(Fen.START, SearchLimit.Depth(40))
            fail("expected EngineException")
        } catch (e: EngineException) {
            assertTrue(e.message!!.contains("stop"))
        }
        assertTrue(connector.engines[0].closed)
        assertNull(engine.identity)
        assertEquals("e2e4", engine.analyse(Fen.START, SearchLimit.Depth(4)).bestMove)
        assertEquals(2, connector.engines.size)
    }

    @Test fun `crash mid-search throws and the engine restarts`() = runTest {
        var n = 0
        val connector = FakeConnector {
            n++
            if (n == 1) FakeUciEngine { _, _ -> emit("info depth 2 score cp 5 pv e2e4"); crash() } else FakeUciEngine()
        }
        val engine = UciEngine(session(connector))
        try {
            engine.analyse(Fen.START, SearchLimit.Depth(10))
            fail("expected EngineException")
        } catch (e: EngineException) {
            assertTrue(e.message!!.contains("ended"))
        }
        assertNotNull(engine.analyse(Fen.START, SearchLimit.Depth(3)).bestMove)
        assertEquals(2, connector.engines.size)
    }

    @Test fun `repeated crashes with NNUE fall back to classical`() = runTest {
        val allowed = mutableListOf<Boolean>()
        val nnue = EvalSetup(listOf("setoption name EvalFile value /x/nn.nnue", "setoption name Use NNUE value true"), "nnue:test", true)
        val connector = FakeConnector { FakeUciEngine { _, _ -> crash() } }
        val s = session(connector, evalSetup = EvalSetupProvider { allow -> allowed += allow; if (allow) nnue else EvalSetup.CLASSICAL })
        val engine = UciEngine(s)
        repeat(3) {
            try { engine.analyse(Fen.START, SearchLimit.Depth(3)) } catch (_: EngineException) { }
        }
        assertEquals(listOf(true, true, false), allowed)
        assertTrue("setoption name Use NNUE value true" in connector.engines[0].sent)
        assertFalse(connector.engines[2].sent.any { "NNUE" in it })
    }

    @Test fun `failed start is retried once`() = runTest {
        var n = 0
        val connector = FakeConnector {
            n++
            if (n == 1) FakeUciEngine().apply { crash() } else FakeUciEngine()
        }
        val engine = UciEngine(session(connector))
        engine.start()
        assertEquals(2, connector.engines.size)
        assertEquals("FakeFish 1", engine.identity!!.name)
    }

    @Test fun `stop quits the engine and a later call starts a new one`() = runTest {
        val connector = FakeConnector { FakeUciEngine() }
        val engine = UciEngine(session(connector))
        engine.start()
        engine.stop()
        assertTrue("quit" in connector.engines[0].sent)
        assertTrue(connector.engines[0].closed)
        engine.analyse(Fen.START, SearchLimit.Depth(2))
        assertEquals(2, connector.engines.size)
    }

    @Test fun `go commands`() = runTest {
        val s = session(FakeConnector { FakeUciEngine() })
        assertEquals("go depth 18", s.goCommand(SearchLimit.Depth(18)))
        assertEquals("go depth 22 movetime 5000", s.goCommand(SearchLimit.Depth(22, maxTimeMs = 5_000)))
        assertEquals("go movetime 750", s.goCommand(SearchLimit.MoveTime(750)))
        assertEquals("go nodes 150000", s.goCommand(SearchLimit.Nodes(150_000)))
    }
}
