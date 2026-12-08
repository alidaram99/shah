package io.miro.shah.feature.play

import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.Pgn
import io.miro.shah.core.chess.PgnReadResult
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.data.db.GameEntity
import io.miro.shah.core.engine.BestMove
import io.miro.shah.core.engine.Engine
import io.miro.shah.core.engine.EngineEval
import io.miro.shah.core.engine.SearchLimit
import io.miro.shah.core.engine.Strength
import io.miro.shah.core.engine.Side as EngineSide
import io.miro.shah.feature.explorer.PopulationCell
import io.miro.shah.feature.explorer.PopulationPosition
import io.miro.shah.feature.explorer.PopulationReply
import io.miro.shah.feature.explorer.PopulationSpeed
import io.miro.shah.feature.explorer.populationBands
import io.miro.shah.feature.prep.PrepGame
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class ShadowBotTest {

    private fun prepGame(
        side: Side,
        moves: List<String>,
        rating: Int? = 920,
        speed: String? = "rapid",
    ) = PrepGame(
        side = side,
        moves = moves,
        otherRating = 900,
        rating = rating,
        result = "1-0",
        speed = speed,
        endTime = 1_700_000_000L,
        clock = emptyList(),
    )

    @Test
    fun whiteSideShadowPlaysFirstMoveFromArchive() = runBlocking {
        val games = listOf(
            prepGame(Side.WHITE, listOf("d2d4", "d7d5", "c2c4"), rating = 1120),
            prepGame(Side.WHITE, listOf("d2d4", "g8f6", "c2c4"), rating = 1140),
            // Black games must be ignored when shadow is White
            prepGame(Side.BLACK, listOf("e2e4", "c7c5"), rating = 1130),
        )
        val shadow = ShadowOpponent.fromCached("WhiteOpp", Side.WHITE, games)
        assertEquals(2, shadow.gamesForSide)
        val picker = ShadowMovePicker(random = Random(99))
        val first = picker.pick(shadow, Position.START, emptyList())
        assertEquals("d2d4", first.uci)
        assertEquals(
            ShadowMoveSource.OpponentArchive("WhiteOpp", count = 2, total = 2, percent = 100),
            first.source,
        )
    }

    @Test
    fun medianRatingBandIndexSpeedAndStrengthCalibration() {
        val games = listOf(
            prepGame(Side.BLACK, listOf("e2e4", "c7c5"), rating = 880, speed = "blitz"),
            prepGame(Side.BLACK, listOf("e2e4", "c7c5"), rating = 910, speed = "blitz"),
            prepGame(Side.BLACK, listOf("e2e4", "e7e5"), rating = 950, speed = "rapid"),
            prepGame(Side.WHITE, listOf("d2d4", "d7d5"), rating = 900, speed = "blitz"),
        )
        val shadow = ShadowOpponent.fromCached("Samer_IQ", Side.BLACK, games)
        // Sorted ratings: 880, 900, 910, 950 -> median = (900 + 910)/2 = 905
        assertEquals(905, shadow.estimatedRating)
        assertEquals(3, shadow.bandIndex) // "800–999"
        assertEquals("800–999", populationBands[shadow.bandIndex])
        assertEquals(PopulationSpeed.BLITZ, shadow.speed)
        assertEquals(3, shadow.gamesForSide)
        assertEquals("Shadow: Samer_IQ", shadow.pgnName)
        assertTrue(shadow.strength is Strength.Skill)

        // Fallback to explicitRating then DEFAULT_RATING when games have no ratings
        val noRating = ShadowOpponent.fromCached("NoRating", Side.WHITE, emptyList(), explicitRating = 1650)
        assertEquals(1650, noRating.estimatedRating)
        assertEquals(7, noRating.bandIndex) // "1600–1799"
        assertEquals(Strength.Elo(1650), noRating.strength)

        val fallback = ShadowOpponent.fromCached("DefaultOnly", Side.WHITE, emptyList())
        assertEquals(ShadowOpponent.DEFAULT_RATING, fallback.estimatedRating)
        assertEquals(4, fallback.bandIndex) // "1000–1199"
        assertEquals(PopulationSpeed.RAPID, fallback.speed)

        // Extreme ratings clamp safely inside Stockfish Elo limits
        assertEquals(Strength.Skill(0), ShadowOpponent.strengthForRating(300))
        assertEquals(Strength.Elo(Strength.MAX_ELO), ShadowOpponent.strengthForRating(3500))
    }

    @Test
    fun pickerPrioritizesArchiveThenBandPriorThenEngineAndRespectsSide() = runBlocking {
        val games = listOf(
            prepGame(Side.BLACK, listOf("e2e4", "c7c5", "g1f3", "d7d6"), rating = 920),
            prepGame(Side.BLACK, listOf("e2e4", "c7c5", "g1f3", "d7d6"), rating = 940),
            prepGame(Side.BLACK, listOf("e2e4", "c7c5", "g1f3", "d7d6"), rating = 900),
            // Opponent's White game has 1.d4 g8f6, should NOT be used when shadow is Black!
            prepGame(Side.WHITE, listOf("d2d4", "g8f6"), rating = 920),
        )
        val shadow = ShadowOpponent.fromCached("Samer_IQ", Side.BLACK, games)

        val d4Pos = Position.START.play("d2d4")
        val h3Pos = Position.START.play("h2h3")
        val observedCells = mutableListOf<PopulationCell>()
        val lookup = ShadowBandLookup { cell, pos ->
            observedCells += cell
            if (pos.key == d4Pos.key) {
                PopulationPosition(
                    games = 1000,
                    replies = listOf(
                        PopulationReply(Move.parse("d7d5")!!, 600),
                        PopulationReply(Move.parse("g8f6")!!, 400),
                    ),
                )
            } else {
                null
            }
        }
        val picker = ShadowMovePicker(bandLookup = lookup, random = Random(42))

        // Tier 1: Archive hit on 1.e4 -> 1...c5 (3/3 = 100%)
        val afterE4 = Position.START.play("e2e4")
        val tier1 = picker.pick(shadow, afterE4, listOf("e2e4"))
        assertEquals("c7c5", tier1.uci)
        assertEquals(
            ShadowMoveSource.OpponentArchive("Samer_IQ", count = 3, total = 3, percent = 100),
            tier1.source,
        )
        assertTrue("Band lookup must not be queried when archive has a reply", observedCells.isEmpty())

        // Tier 2: On 1.d4, opponent has NO Black games (only a White game) -> falls through to BandPrior
        val tier2 = picker.pick(shadow, d4Pos, listOf("d2d4"))
        assertTrue(tier2.uci in setOf("d7d5", "g8f6"))
        val bandSource = tier2.source as? ShadowMoveSource.BandPrior
        assertNotNull("Expected BandPrior fallback on 1.d4", bandSource)
        assertEquals("800–999", bandSource!!.bandLabel)
        assertEquals(1000, bandSource.games)
        assertTrue(bandSource.percent == 60 || bandSource.percent == 40)
        assertEquals(listOf(PopulationCell(band = 3, speed = PopulationSpeed.RAPID)), observedCells)

        // Tier 3: On 1.h3, neither archive nor band prior has data -> Engine fallback
        val tier3 = picker.pick(shadow, h3Pos, listOf("h2h3"))
        assertNull(tier3.uci)
        assertEquals(ShadowMoveSource.Engine(920), tier3.source)
    }

    @Test
    fun weightedSelectionIsDeterministicWithSeededRandomAndMatchesDistribution() = runBlocking {
        // 3x c7c5 (75%) and 1x e7e5 (25%)
        val games = listOf(
            prepGame(Side.BLACK, listOf("e2e4", "c7c5")),
            prepGame(Side.BLACK, listOf("e2e4", "c7c5")),
            prepGame(Side.BLACK, listOf("e2e4", "c7c5")),
            prepGame(Side.BLACK, listOf("e2e4", "e7e5")),
        )
        val shadow = ShadowOpponent.fromCached("WeightedOpp", Side.BLACK, games)
        val afterE4 = Position.START.play("e2e4")

        val pickerA = ShadowMovePicker(random = Random(12345))
        val pickerB = ShadowMovePicker(random = Random(12345))
        val seqA = (1..40).map { pickerA.pick(shadow, afterE4, listOf("e2e4")).uci }
        val seqB = (1..40).map { pickerB.pick(shadow, afterE4, listOf("e2e4")).uci }
        assertEquals("Same RNG seed must yield identical move sequence", seqA, seqB)

        val c5Count = seqA.count { it == "c7c5" }
        val e5Count = seqA.count { it == "e7e5" }
        assertTrue("Expected both replies sampled across 40 trials (c5=$c5Count, e5=$e5Count)", c5Count > e5Count && e5Count > 0)

        // Verify metadata percentages match exact counts
        val samplePick = ShadowMovePicker(random = Random(1)).pick(shadow, afterE4, listOf("e2e4"))
        val src = samplePick.source as ShadowMoveSource.OpponentArchive
        assertEquals(4, src.total)
        if (samplePick.uci == "c7c5") {
            assertEquals(3, src.count)
            assertEquals(75, src.percent)
        } else {
            assertEquals(1, src.count)
            assertEquals(25, src.percent)
        }
    }

    @Test
    fun playViewModelShadowSessionUsesArchiveThenBandThenEngineAndPreservesPrepPrefix() {
        // Opponent plays Black with observed line: 1.e4 c5 2.Nf3 d6
        val games = listOf(
            prepGame(Side.BLACK, listOf("e2e4", "c7c5", "g1f3", "d7d6"), rating = 1450),
            prepGame(Side.BLACK, listOf("e2e4", "c7c5", "g1f3", "d7d6"), rating = 1450),
        )
        val shadow = ShadowOpponent.fromCached("Samer_IQ", Side.BLACK, games)

        // Band prior knows the position after 1.e4 c5 2.Nf3 d6 3.d4 -> 3...cxd4
        val afterD4 = Position.START.play("e2e4").play("c7c5").play("g1f3").play("d7d6").play("d2d4")
        val bandLookup = ShadowBandLookup { _, pos ->
            if (pos.key == afterD4.key) {
                PopulationPosition(
                    games = 500,
                    replies = listOf(PopulationReply(Move.parse("c5d4")!!, 450)),
                )
            } else {
                null
            }
        }

        val engineCalls = mutableListOf<Pair<Strength, List<String>>>()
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
                engineCalls += strength to moves
                val pos = moves.fold(Position.fromFen(fen)) { p, u -> p.play(u) }
                val reply = "g8f6".takeIf { pos.isLegal(it) } ?: pos.legalMoves().first().uci
                return BestMove(reply, null, EngineEval(pos.fen, EngineSide.BLACK, emptyList(), bestMove = reply, complete = true))
            }

            override suspend fun analyse(
                fen: String, limit: SearchLimit, multiPv: Int, moves: List<String>, onProgress: ((EngineEval) -> Unit)?,
            ): EngineEval = throw AssertionError("Live play must not call analyse()")

            override fun analysis(fen: String, limit: SearchLimit, multiPv: Int, moves: List<String>) =
                throw AssertionError("Live play must not call analysis()")

            override suspend fun threat(fen: String, limit: SearchLimit, multiPv: Int): EngineEval? =
                throw AssertionError("Live play must not call threat()")
        }

        val savedGames = mutableListOf<GameEntity>()
        val scope = CoroutineScope(Dispatchers.Unconfined)
        try {
            val vm = PlayViewModel(
                engine = fakeEngine,
                store = PlayGameStore { savedGames += it },
                monotonicMs = { 0L },
                shadowPicker = ShadowMovePicker(bandLookup = bandLookup, random = Random(7)),
                scope = scope,
            )
            // Start from Prep studied prefix: 1.e4 c5 2.Nf3 (Black's turn -> shadow replies immediately from archive!)
            vm.selectShadow(shadow, yourSide = Side.WHITE, lineUci = listOf("e2e4", "c7c5", "g1f3"))
            vm.start()

            val afterPrefix = vm.state.value.session!!
            assertEquals(listOf("e2e4", "c7c5", "g1f3", "d7d6"), afterPrefix.moves.map { it.uci })
            assertEquals("d6", afterPrefix.lastShadowMoveSan)
            assertEquals(
                ShadowMoveSource.OpponentArchive("Samer_IQ", count = 2, total = 2, percent = 100),
                afterPrefix.lastShadowSource,
            )
            assertTrue("Engine should not be called for archive reply", engineCalls.isEmpty())

            // Takeback must NOT undo past the studied Prep prefix
            vm.takeback()
            assertEquals(4, vm.state.value.session!!.moves.size)

            // Play 3.d4 -> shadow leaves archive and uses BandPrior (3...cxd4)
            vm.move("d2d4")
            val afterBand = vm.state.value.session!!
            assertEquals("c5d4", afterBand.moves.last().uci)
            assertEquals("cxd4", afterBand.lastShadowMoveSan)
            assertEquals(
                ShadowMoveSource.BandPrior("1400–1599", percent = 90, games = 500),
                afterBand.lastShadowSource,
            )
            assertTrue("Engine should not be called for band prior reply", engineCalls.isEmpty())

            // Play 4.Nxd4 -> neither archive nor band prior has it -> Stockfish fallback calibrated to 1450
            vm.move("f3d4")
            val afterEngine = vm.state.value.session!!
            assertEquals("g8f6", afterEngine.moves.last().uci)
            assertEquals("Nf6", afterEngine.lastShadowMoveSan)
            assertEquals(ShadowMoveSource.Engine(1450), afterEngine.lastShadowSource)
            assertEquals(1, engineCalls.size)
            assertEquals(Strength.Elo(1450), engineCalls.single().first)

            // Resign and verify standard PGN tag & full game from START_FEN
            vm.resign()
            val saved = savedGames.single()
            assertEquals("Shadow: Samer_IQ", saved.black)
            val parsed = (Pgn.read(requireNotNull(saved.pgn)).single() as PgnReadResult.Ok).game
            assertEquals(listOf("e2e4", "c7c5", "g1f3", "d7d6", "d2d4", "c5d4", "f3d4", "g8f6"), parsed.uciMoves)
        } finally {
            scope.cancel()
        }
    }
}
