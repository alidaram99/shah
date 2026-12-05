package io.miro.shah.core.engine.android

import android.app.ActivityManager
import android.os.Process
import android.util.Log
import io.miro.shah.core.engine.EngineException
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.miro.shah.core.engine.EngineProfile
import io.miro.shah.core.engine.Fen
import io.miro.shah.core.engine.Score
import io.miro.shah.core.engine.SearchLimit
import io.miro.shah.core.engine.Side
import io.miro.shah.core.engine.Strength
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Smoke test of the real Stockfish library in the :stockfish process. */
@RunWith(AndroidJUnit4::class)
class StockfishDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val engine = Stockfish.engine(context)

    @Test fun startsWithNnueAndAnalysesMultiPv() = runBlocking {
        val t0 = System.nanoTime()
        engine.start()
        val startMs = (System.nanoTime() - t0) / 1_000_000
        val id = engine.identity!!
        Log.i(TAG, "identity=${id.key} start=${startMs}ms")
        assertTrue(id.name, id.name.startsWith("Stockfish 15.1"))
        assertEquals(EngineProfile.NNUE_EVALUATION, id.evaluation)

        val t1 = System.nanoTime()
        val eval = engine.analyse(Fen.START, SearchLimit.Depth(14, maxTimeMs = 20_000), multiPv = 3)
        Log.i(TAG, "start position d${eval.depth} in ${(System.nanoTime() - t1) / 1_000_000}ms: " +
            eval.lines.joinToString { "${it.rank}:${it.score} ${it.moves.take(3)}" })
        assertEquals(3, eval.lines.size)
        assertNotNull(eval.bestMove)
        val cp = (eval.score as Score.Cp).value
        assertTrue("start position eval $cp", cp in -80..120)
    }

    @Test fun mateScoreIsNormalisedToWhite() = runBlocking {
        // Black to move mates in one with Qh4# (fool's mate).
        val fen = "rnbqkbnr/pppp1ppp/8/4p3/6P1/5P2/PPPPP2P/RNBQKBNR b KQkq g3 0 2"
        val eval = engine.analyse(fen, SearchLimit.Depth(8))
        assertEquals(Side.BLACK, eval.sideToMove)
        assertEquals("d8h4", eval.bestMove)
        assertEquals(Score.Mate(1, Side.BLACK), eval.score)
    }

    @Test fun checkmatedPositionHasNoMove() = runBlocking {
        val eval = engine.analyse("rnb1kbnr/pppp1ppp/8/4p3/6Pq/5P2/PPPPP2P/RNBQKBNR w KQkq - 1 3", SearchLimit.Depth(5))
        assertNull(eval.bestMove)
        assertEquals(Score.Mate(0, Side.BLACK), eval.score)
    }

    @Test fun threatPassFindsTheMateThreat() = runBlocking {
        // 1.e4 e5 2.Qh5 Nc6 3.Bc4, Black to move: White threatens Qxf7#.
        val fen = "r1bqkbnr/pppp1ppp/2n5/4p2Q/2B1P3/8/PPPP1PPP/RNB1K1NR b KQkq - 3 3"
        val threat = engine.threat(fen, SearchLimit.Depth(8))!!
        assertEquals("h5f7", threat.bestMove)
        assertEquals(Score.Mate(1, Side.WHITE), threat.score)
        assertNull(engine.threat("4k3/8/8/8/8/8/4r3/4K3 w - - 0 1", SearchLimit.Depth(4)))
    }

    @Test fun cancellationStopsTheSearchAndTheSessionStaysUsable() = runBlocking {
        val long = async { engine.analyse(Fen.START, SearchLimit.Depth(60)) }
        delay(500)
        val t0 = System.nanoTime()
        long.cancel()
        val quick = engine.analyse(Fen.START, SearchLimit.Depth(6))
        Log.i(TAG, "cancel-to-next-result ${(System.nanoTime() - t0) / 1_000_000}ms")
        assertTrue(long.isCancelled)
        assertNotNull(quick.bestMove)
    }

    @Test fun limitedStrengthStillPlaysLegalMoves() = runBlocking {
        val weak = engine.bestMove(Fen.START, SearchLimit.MoveTime(200), Strength.Skill(0))
        assertNotNull(weak.move)
        val elo = engine.bestMove(Fen.START, SearchLimit.MoveTime(200), Strength.Elo(1400))
        assertNotNull(elo.move)
        // Analysis is back at full strength afterwards.
        assertNotNull(engine.analyse(Fen.START, SearchLimit.Depth(8)).bestMove)
    }

    @Test fun killedEngineProcessFailsTheSearchAndRestarts() = runBlocking {
        engine.start()
        val pid = stockfishPid()!!
        assertTrue(pid != Process.myPid())
        val long = async { runCatching { engine.analyse(Fen.START, SearchLimit.Depth(60)) } }
        delay(300)
        Process.killProcess(pid)
        val failed = long.await()
        assertTrue("expected EngineException, got $failed", failed.exceptionOrNull() is EngineException)
        val again = engine.analyse(Fen.START, SearchLimit.Depth(8))
        assertNotNull(again.bestMove)
        val newPid = stockfishPid()
        Log.i(TAG, "engine process $pid killed; restarted as $newPid")
        assertTrue(newPid != null && newPid != pid)
    }

    @Test fun stopThenUseAgain() = runBlocking {
        engine.start()
        engine.stop()
        assertNull(engine.identity)
        repeat(3) {
            assertNotNull(engine.analyse(Fen.START, SearchLimit.Depth(6)).bestMove)
            engine.stop()
        }
    }

    private fun stockfishPid(): Int? = context.getSystemService(ActivityManager::class.java)
        .runningAppProcesses.orEmpty().firstOrNull { it.processName.endsWith(":stockfish") }?.pid

    private companion object { const val TAG = "ShahEngineTest" }
}
