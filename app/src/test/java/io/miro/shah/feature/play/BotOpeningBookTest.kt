package io.miro.shah.feature.play

import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.engine.BestMove
import io.miro.shah.core.engine.Engine
import io.miro.shah.core.engine.EngineEval
import io.miro.shah.core.engine.SearchLimit
import io.miro.shah.core.engine.Strength
import io.miro.shah.core.engine.Side as EngineSide
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class BotOpeningBookTest {

    @Test
    fun everyPersonaHasLegalWhiteAndBlackOpeningLinesFromStartPosition() {
        assertEquals(7, BotCatalog.all.size)
        for (persona in BotCatalog.all) {
            val book = persona.openingBook
            assertTrue("${persona.id} must have White book lines", book.whiteLines.isNotEmpty())
            assertTrue("${persona.id} must have Black book lines", book.blackLines.isNotEmpty())

            for ((idx, line) in book.allLines.withIndex()) {
                assertTrue(
                    "${persona.id} line #$idx should be at least 4 plies (was ${line.size})",
                    line.size >= 4,
                )
                var pos = Position.START
                for ((ply, uci) in line.withIndex()) {
                    val move = Move.parse(uci)
                    assertNotNull("${persona.id} line #$idx ply $ply: unparseable UCI '$uci'", move)
                    assertTrue(
                        "${persona.id} line #$idx ply $ply: illegal move '$uci' in ${pos.fen}",
                        pos.isLegal(move!!),
                    )
                    pos = pos.play(move)
                }
            }
        }
    }

    @Test
    fun contrastingPersonasPlayDistinctOpenings() {
        val salma = BotCatalog.byId("salma")!! // Positional: 1.d4/1.c4 as White; Caro-Kann 1...c6 as Black vs 1.e4
        val zaid = BotCatalog.byId("zaid")!!   // Tactical: 1.e4 gambits as White; Sicilian 1...c5 as Black vs 1.e4
        val omar = BotCatalog.byId("omar")!!   // Endgame: Berlin/Petroff 1...e5 as Black vs 1.e4
        val layla = BotCatalog.byId("layla")!! // Beginner: simple classical 1...e5 as Black vs 1.e4

        // White move 1: Salma plays positional 1.d4/1.c4, whereas Zaid plays sharp 1.e4
        val salmaWhiteFirstMoves = (1..20).map {
            salma.openingBook.pickMove(Side.WHITE, emptyList(), Position.START, Random(it))
        }.toSet()
        val zaidWhiteFirstMoves = (1..20).map {
            zaid.openingBook.pickMove(Side.WHITE, emptyList(), Position.START, Random(it))
        }.toSet()
        assertTrue("Salma as White should play d4/c4, got $salmaWhiteFirstMoves", salmaWhiteFirstMoves.all { it in setOf("d2d4", "c2c4") })
        assertEquals(setOf("e2e4"), zaidWhiteFirstMoves)
        assertTrue(salmaWhiteFirstMoves.intersect(zaidWhiteFirstMoves).isEmpty())

        // Black reply to 1.e4: Salma plays Caro-Kann (c7c6), Zaid plays Sicilian (c7c5), Omar & Layla play e7e5
        val afterE4 = Position.START.play("e2e4")
        val pathE4 = listOf("e2e4")
        assertEquals("c7c6", salma.openingBook.pickMove(Side.BLACK, pathE4, afterE4, Random(1)))
        assertEquals("c7c5", zaid.openingBook.pickMove(Side.BLACK, pathE4, afterE4, Random(1)))
        assertEquals("e7e5", omar.openingBook.pickMove(Side.BLACK, pathE4, afterE4, Random(1)))
        assertEquals("e7e5", layla.openingBook.pickMove(Side.BLACK, pathE4, afterE4, Random(1)))

        // After 1.e4 e5 2.Nf3 Nc6 3.Bb5: Omar plays Berlin (g8f6), Tariq plays active Bc5 (f8c5)
        val ruyPath = listOf("e2e4", "e7e5", "g1f3", "b8c6", "f1b5")
        val ruyPos = ruyPath.fold(Position.START) { p, u -> p.play(u) }
        val tariq = BotCatalog.byId("tareq")!!
        val omarRuy = omar.openingBook.pickMove(Side.BLACK, ruyPath, ruyPos, Random(1))
        val tariqRuy = tariq.openingBook.pickMove(Side.BLACK, ruyPath, ruyPos, Random(1))
        assertEquals("g8f6", omarRuy)
        assertEquals("f8c5", tariqRuy)
        assertNotEquals(omarRuy, tariqRuy)

        // Off-book move returns null so PlayViewModel falls back to Stockfish
        val offBook = Position.START.play("a2a3")
        assertNull(salma.openingBook.pickMove(Side.BLACK, listOf("a2a3"), offBook, Random(1)))
    }

    @Test
    fun playViewModelUsesBotOpeningBookThenFallsBackToEngine() {
        var engineCalls = 0
        val fakeEngine = object : Engine {
            override val identity = null
            override suspend fun start() = Unit
            override suspend fun stop() = Unit
            override suspend fun bestMove(
                fen: String,
                limit: SearchLimit,
                strength: Strength,
                moves: List<String>,
            ): BestMove {
                engineCalls++
                val pos = moves.fold(Position.fromFen(fen)) { p, u -> p.play(u) }
                val reply = pos.legalMoves().first().uci
                return BestMove(reply, null, EngineEval(pos.fen, EngineSide.BLACK, emptyList(), bestMove = reply, complete = true))
            }

            override suspend fun analyse(
                fen: String, limit: SearchLimit, multiPv: Int, moves: List<String>, onProgress: ((EngineEval) -> Unit)?,
            ): EngineEval = throw AssertionError()

            override fun analysis(fen: String, limit: SearchLimit, multiPv: Int, moves: List<String>) =
                throw AssertionError()

            override suspend fun threat(fen: String, limit: SearchLimit, multiPv: Int): EngineEval? =
                throw AssertionError()
        }

        val scope = CoroutineScope(Dispatchers.Unconfined)
        try {
            val vm = PlayViewModel(
                engine = fakeEngine,
                store = PlayGameStore {},
                monotonicMs = { 0L },
                bookRandom = Random(1),
                scope = scope,
            )
            // Select Salma (Black) -> plays 1...c6 (Caro-Kann) from her opening book without calling Stockfish!
            vm.selectPersona(BotCatalog.byId("salma")!!)
            vm.configure(vm.state.value.settings.copy(color = Side.WHITE, mode = PlayMode.STANDARD))
            vm.start()

            vm.move("e2e4")
            assertEquals(listOf("e2e4", "c7c6"), vm.state.value.session!!.moves.map { it.uci })
            assertEquals("Salma should reply from her opening book without calling Stockfish", 0, engineCalls)

            // Now deviate completely off-book with 2.h4 -> Salma falls back to Stockfish
            vm.move("h2h4")
            assertEquals(1, engineCalls)
            assertEquals(4, vm.state.value.session!!.moves.size)
        } finally {
            scope.cancel()
        }
    }
}
