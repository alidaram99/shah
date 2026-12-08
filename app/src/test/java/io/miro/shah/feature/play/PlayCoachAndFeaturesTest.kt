package io.miro.shah.feature.play

import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.PieceKind
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.chess.Squares
import io.miro.shah.core.data.db.GameEntity
import io.miro.shah.core.engine.BestMove
import io.miro.shah.core.engine.Bound
import io.miro.shah.core.engine.Engine
import io.miro.shah.core.engine.EngineEval
import io.miro.shah.core.engine.PvLine
import io.miro.shah.core.engine.Score
import io.miro.shah.core.engine.SearchLimit
import io.miro.shah.core.engine.Strength
import io.miro.shah.core.engine.Side as EngineSide
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

class PlayCoachAndFeaturesTest {

    // ------------------------------------------------------------------ Bot catalog & strength mapping

    @Test
    fun botCatalogSpansBeginnerToMasterWithValidStrengths() {
        val bots = BotCatalog.all
        assertTrue("Expected 6..8 bot personas, got ${bots.size}", bots.size in 6..8)
        assertEquals(bots.size, bots.map { it.id }.distinct().size)
        assertTrue(bots.first().rating in 400..550)
        assertTrue(bots.last().rating >= 2200)
        assertEquals(bots.map { it.rating }.sorted(), bots.map { it.rating })

        bots.forEach { bot ->
            when (val s = bot.strength) {
                is Strength.Skill -> assertTrue(s.level in 0..20)
                is Strength.Elo -> assertTrue(s.elo in Strength.MIN_ELO..Strength.MAX_ELO)
                Strength.Full -> Unit
            }
            assertTrue(bot.level in 1..10)
            assertEquals(bot, BotCatalog.byId(bot.id))
        }
    }

    @Test
    fun customLevelsCoverFull400To2400RangeAndPersonaSwitchingWorks() {
        val ratings = (1..10).map { PlaySettings().withCustomLevel(it).approximateRating }
        assertEquals(400, ratings.first())
        assertEquals(2400, ratings.last())
        assertEquals(ratings.sorted(), ratings)

        val reem = BotCatalog.byId("reem")!!
        val withReem = PlaySettings().withPersona(reem)
        assertEquals(reem, withReem.persona)
        assertEquals(reem.rating, withReem.approximateRating)
        assertEquals(reem.strength, withReem.strength)

        val custom = withReem.withCustomLevel(10)
        assertNull(custom.persona)
        assertEquals(2400, custom.approximateRating)
        assertEquals(Strength.Elo(2400), custom.strength)
    }

    // ------------------------------------------------------------------ D4 Blunder-check gate (pure detector)

    @Test
    fun blunderGateTriggersWhenMoveHangsQueenOrRook() {
        // After 1. e4 e5, 2. Qh5? is fine (not immediately captured by pawn), but 2. Qg4? into 2...d6 or
        // directly placing Queen onto a square attacked by a pawn: 1. e4 d5 -> 2. Qe2? safe; 2. Qh5? safe;
        // Position: White Q on d1, Black pawn on e5 & knight on f6; 2. Qd4?? (attacked by e5 pawn) hangs Queen.
        val afterE4D5 = Position.START.play("e2e4").play("d7d5")
        val qHang = PlayCoach.checkBlunderGate(afterE4D5, "d1g4") // attacked by c8 bishop!
        assertNotNull("Qg4 hangs the queen to Bc8xg4", qHang)
        assertEquals(BlunderGateKind.HANGS_PIECE, qHang!!.kind)

        // Hanging a rook: White rook on a1 moves to a6 where b7 pawn captures it.
        val rookPos = Position.fromFen("4k3/1p6/8/8/8/8/8/R3K3 w - - 0 1")
        val rHang = PlayCoach.checkBlunderGate(rookPos, "a1a6")
        assertNotNull("Ra6 hangs the rook to bxa6", rHang)
        assertEquals(BlunderGateKind.HANGS_PIECE, rHang!!.kind)
    }

    @Test
    fun blunderGateTriggersWhenMoveAllowsMateInOne() {
        // Fool's mate setup: 1. f3 e5, now 2. g4?? allows 2...Qh4#
        val pos = Position.START.play("f2f3").play("e7e5")
        val warning = PlayCoach.checkBlunderGate(pos, "g2g4")
        assertNotNull("g4 allows Qh4# mate in 1", warning)
        assertEquals(BlunderGateKind.ALLOWS_MATE, warning!!.kind)
    }

    @Test
    fun blunderGateTriggersWhenMoveAllowsMateInTwo() {
        // White plays Kf1?? allowing ...Ra1+ followed by ...Rxd1# (or back-rank mate in 2).
        // Position: Black Ra8, Qb6, Kg8; White Kg1, pawns f2,g2,h2; Black has mate in 2 if White moves rook off back rank.
        val pos = Position.fromFen("6k1/5ppp/8/8/8/8/5PPP/2r1R1K1 w - - 0 1")
        // Actually here Ra1 isn't legal; simpler mate-in-2:
        // White king h1, pawns g2,h2; Black queen f3, rook e8, king g8; if White plays Rf1?? -> Qxg2# (mate in 1).
        // Pure mate-in-2: White Kg1, pawns f2,g2,h2, Rd1; Black Kg8, Re8, Re2. If White plays Kf1 -> ...Rxf2+ Kg1 ...Re1#? No, Rxd1.
        // Classic mate-in-2 allowed: White Kg1, Bf1, pawns g2,h2, Ra1; Black Kg8, Re8, Qb6+.
        // Let's use an unmistakable mate-in-2 position where White's Re1 defends e8/back rank:
        val m2Pos = Position.fromFen("6k1/5ppp/8/8/8/8/4rPPP/3rR1K1 w - - 0 1")
        // Here 1. Kf1?? allows 1...Rexe1# (mate-in-1). Let's test White playing a non-mate-allowing vs mate-in-2:
        // White Kh1, pawns g2, h2, Qf1; Black Kg8, Re8, Rd8. If White plays Qa1?? -> 1...Rd1+ 2. Qxd1 Re1+ 3. Qxe1 (mate in 3).
        // Mate in 2: White Kg1, pawns g2, h2, Ra1, Bf1; Black Kg8, Rd2, Re1.
        val m2Clean = Position.fromFen("6k1/5ppp/8/8/8/8/5PPP/R3rBK1 w - - 0 1")
        // If White plays Ra2?? -> 1...Rxf1+ 2. Kxf1 (no mate).
        // Better: White Kh1, pawns g2,h2, Rf1; Black Kg8, Rb2, Ra1. If White plays Kg1?? -> 1...Rxg2+ 2. Kh1 Rxh2+ (not mate).
        // Pure forced mate in 2: White Kh1, g2, h2, Qa8; Black Kg7, Re1, Rf2. Wait:
        // White Kg1, pawns f2,g2,h2, Re1; Black Kg8, Rd8, Re2. If White plays Ra1?? -> 1...Rd1+ 2. Rxd1 Re1+ (that's mate in 2 after Rxd1? No, Rxe1).
        // Simplest forced mate in 2: White King on h1, pawn on h2, Rook on a1; Black King on h3, Queen on g2? No, legal pos:
        // White Kg1, pawn f2, g2, h2, Rook d1; Black Kg8, Queen b6, Rook e8 -> if White plays Rd2?? then 1...Re1# (mate in 1).
        // Two-move smothered/back-rank: White Kg1, Bf1, Rd1, pawns f2,g2,h2; Black Kg8, Re1, Re8.
        // If White plays Ra1?? -> 1...Rxd1 2. Rxd1 Re1#? No, White has Bf1.
        // Remove f2 pawn: White Kh1, Rg1, pawn h2; Black Kg8, Qf2, Re1.
        // If White plays h3?? -> 1...Qxg1# (mate in 1).
        // Guaranteed mate-in-2 (non-mate-in-1): White Kh1, pawn g2, h2, Bishop c1; Black Kg8, Qf3, Rd1!
        // If White plays Kg1?? -> 1...Rd1#? Already on d1. Put Black rook on d8:
        // White Kg1, pawn g2, h2, Bishop c1; Black Kg8, Qf3, Rd8.
        // If White plays Ba3?? -> 1...Rd1+ 2. Rxd1? (no rook) -> 1...Rd1# (mate in 1). Add White rook on e1:
        // White Kg1, Re1, Bc1, pawns g2, h2; Black Kg8, Qf3, Rd8.
        // If White plays Ba3?? -> 1...Rd1! (threatens Qxg2# and Rxe1#) — actually let's test direct forced mate in 2:
        // White Kg1, pawns f2,g3,h2, Rook a1; Black Kg8, Queen h3, Rook e8. White plays Re1?? -> 1...Rxe1# (mate in 1).
        // White Kh1, pawns g2, h2, Rook c1; Black Kf3, Rook a2, King? Wait: Kf3 is Black king, Ra2 is Black rook:
        // White Kh1, pawn h2, Rook c1; Black Kf2, Rook a2 -> if White plays Rb1?? -> 1...Ra1! 2. Rxa1 (no).
        // White Kh1, pawn g2, h2, Rook e1; Black Kf2, Rook a1!
        // If White plays Rb1?? -> 1...Rxb1# (mate in 1).
        // Put White bishop on d2 to interpose once: White Kh1, Bd2, pawn g2, h2; Black Kf2, Ra1.
        // Move: White plays h3?? -> 1...Rxe1? No, Ra1->a1: 1...Ra1+? Already on a1. Put rook on b1:
        // White Kh1, Bd2, pawns g2, h2; Black Kf2, Rb8. If White plays h3?? -> 1...Rb1+ 2. Be1+ Rxe1# (forced mate in 2)!
        val forcedM2 = Position.fromFen("1r6/8/8/8/8/8/3B1kPP/7K w - - 0 1")
        val warning = PlayCoach.checkBlunderGate(forcedM2, "d2a5")
        assertNotNull("Ba5 allows forced mate in 2 (1...Rb1+ 2. Be1 Rxe1#)", warning)
        assertEquals(BlunderGateKind.ALLOWS_MATE, warning!!.kind)
    }

    @Test
    fun blunderGateDoesNotTriggerOnSafeMovesOrEvenTrades() {
        assertNull(PlayCoach.checkBlunderGate(Position.START, "e2e4"))
        val afterE4E5 = Position.START.play("e2e4").play("e7e5")
        assertNull(PlayCoach.checkBlunderGate(afterE4E5, "g1f3"))

        // Even Queen trade Qxd8 Rxd8 must NOT trigger the gate.
        val queenTrade = Position.fromFen("3qr1k1/5ppp/8/8/8/8/5PPP/3QR1K1 w - - 0 1")
        assertNull("Even queen trade should not trigger blunder gate", PlayCoach.checkBlunderGate(queenTrade, "d1d8"))
    }

    // ------------------------------------------------------------------ D4 Blunder-check gate in PlayViewModel

    @Test
    fun coachedGameBlunderGatePausesTakeBackAndPlayAnywayAndCountersPersist() {
        val startPos = Position.START.play("e2e4").play("d7d5")
        withPlay(
            replies = listOf("c8g4"),
            startSettings = PlaySettings(
                color = Side.WHITE,
                startFen = startPos.fen,
                mode = PlayMode.COACHED,
                talkLevel = CoachTalkLevel.AT_DANGER,
                personaId = "reem",
                level = 4,
            ),
        ) { vm, games ->
            vm.start()

            // Play Qg4?? (hangs Queen to Bc8xg4)
            vm.move("d1g4")
            val paused = vm.state.value.session!!
            assertNotNull("Blunder gate should pause Qg4", paused.pendingBlunderGate)
            assertEquals("d1g4", paused.pendingBlunderGate!!.uci)
            assertEquals("Qg4", paused.pendingBlunderGate!!.san)
            assertTrue("Should still be human's turn", paused.humanTurn)
            assertTrue("Move should not be committed yet", paused.moves.isEmpty())
            assertEquals(1, paused.blunderGateTriggers)
            assertEquals(0, paused.blunderGateTakebacks)

            // Take back & rethink
            vm.blunderGateTakeBack()
            val afterTakeBack = vm.state.value.session!!
            assertNull(afterTakeBack.pendingBlunderGate)
            assertTrue(afterTakeBack.humanTurn)
            assertTrue(afterTakeBack.moves.isEmpty())
            assertEquals(1, afterTakeBack.blunderGateTriggers)
            assertEquals(1, afterTakeBack.blunderGateTakebacks)

            // Try Qg4?? again, this time choose "Play anyway"
            vm.move("d1g4")
            assertEquals(2, vm.state.value.session!!.blunderGateTriggers)
            vm.blunderGatePlayAnyway()

            val afterCommit = vm.state.value.session!!
            assertNull(afterCommit.pendingBlunderGate)
            assertEquals(listOf("d1g4", "c8g4"), afterCommit.moves.map { it.uci })

            // Resign and verify post-game summary counters + bot persona PGN name
            vm.resign()
            val finished = vm.state.value.session!!
            assertNotNull(finished.result)
            assertEquals(2, finished.blunderGateTriggers)
            assertEquals(1, finished.blunderGateTakebacks)
            assertEquals("Reem", games.single().black)
        }
    }

    @Test
    fun silentTalkLevelAndStandardModeBypassBlunderGate() {
        val startPos = Position.START.play("e2e4").play("d7d5")

        // SILENT coached game bypasses gate
        withPlay(
            replies = listOf("c8g4"),
            startSettings = PlaySettings(
                color = Side.WHITE,
                startFen = startPos.fen,
                mode = PlayMode.COACHED,
                talkLevel = CoachTalkLevel.SILENT,
            ),
        ) { vm, _ ->
            vm.start()
            vm.move("d1g4")
            val s = vm.state.value.session!!
            assertNull(s.pendingBlunderGate)
            assertEquals(0, s.blunderGateTriggers)
            assertEquals(listOf("d1g4", "c8g4"), s.moves.map { it.uci })
        }

        // STANDARD mode bypasses gate
        withPlay(
            replies = listOf("c8g4"),
            startSettings = PlaySettings(
                color = Side.WHITE,
                startFen = startPos.fen,
                mode = PlayMode.STANDARD,
                talkLevel = CoachTalkLevel.AT_DANGER,
            ),
        ) { vm, _ ->
            vm.start()
            vm.move("d1g4")
            val s = vm.state.value.session!!
            assertNull(s.pendingBlunderGate)
            assertEquals(0, s.blunderGateTriggers)
            assertEquals(listOf("d1g4", "c8g4"), s.moves.map { it.uci })
        }
    }

    // ------------------------------------------------------------------ EXPLAINS talk level

    @Test
    fun explainsTalkLevelProducesGroundedBoardFactNotesAndCanToggleMidGame() {
        withPlay(
            replies = listOf("e7e5", "d7d5"),
            startSettings = PlaySettings(
                color = Side.WHITE,
                mode = PlayMode.COACHED,
                talkLevel = CoachTalkLevel.EXPLAINS,
            ),
        ) { vm, _ ->
            vm.start()
            vm.move("e2e4")
            // Opponent replied e7e5 -> note reflects opponent's move
            val note1 = vm.state.value.session!!.coachNote
            assertTrue("Expected OpponentMoved note, got $note1", note1 is CoachNote.OpponentMoved)
            // Your own move's note stays visible above the reply's note
            val previous = vm.state.value.session!!.previousCoachNote
            assertTrue("Expected PlayerQuiet note kept, got $previous", previous is CoachNote.PlayerQuiet)

            // Switch to SILENT mid-game clears note
            vm.setTalkLevel(CoachTalkLevel.SILENT)
            assertNull(vm.state.value.session!!.coachNote)
            assertNull(vm.state.value.session!!.previousCoachNote)
            assertEquals(CoachTalkLevel.SILENT, vm.state.value.session!!.talkLevel)

            // Switch back to EXPLAINS and play exd5? -> capture note verified directly via PlayCoach
            val posBefore = Position.START.play("e2e4").play("d7d5")
            val capMove = Move.parse("e4d5")!!
            val capNote = PlayCoach.explainMove(posBefore, posBefore.play(capMove), capMove, "exd5", Side.WHITE)
            assertEquals(CoachNote.PlayerCaptured("exd5", PieceKind.PAWN), capNote)
        }
    }

    // ------------------------------------------------------------------ Hint, Threat Eye, Counted Takeback, Move Confirmation

    @Test
    fun hintArrowThreatEyeCountedTakebackAndMoveConfirmWork() {
        // Position where White's knight on e5 is hanging to Black's bishop on d6, and hint returns e5f3
        val fen = "r1bqk2r/pppp1ppp/3b1n2/4N3/4P3/8/PPPP1PPP/RNBQKB1R w KQkq - 0 5"
        withPlay(
            replies = listOf("e5f3", "e8g8"),
            startSettings = PlaySettings(
                color = Side.WHITE,
                startFen = fen,
                mode = PlayMode.STANDARD,
                hintsEnabled = true,
                takebacks = true,
                moveConfirmation = true,
                threatEye = false,
            ),
        ) { vm, _ ->
            vm.start()

            // Toggle Threat Eye on -> detects hanging knight on e5 attacked by d6 bishop
            vm.toggleThreatEye()
            val withThreat = vm.state.value.session!!
            assertTrue(withThreat.threatEye)
            assertEquals(Squares.sq("e5"), withThreat.threatOverlay.pulseSquare)
            assertTrue(withThreat.threatOverlay.arrows.any { it.to == Squares.sq("e5") && it.from == Squares.sq("d6") })

            // Request Hint -> engine returns e5f3
            vm.requestHint()
            val withHint = vm.state.value.session!!
            assertEquals(Move.parse("e5f3"), withHint.hintMove)
            assertEquals(1, withHint.hintsUsed)

            // Move confirmation pauses e5f3 until confirmed
            vm.move("e5f3")
            assertEquals("e5f3", vm.state.value.session!!.pendingConfirmMove?.uci)
            assertTrue(vm.state.value.session!!.moves.isEmpty())

            vm.cancelPendingMove()
            assertNull(vm.state.value.session!!.pendingConfirmMove)

            vm.move("e5f3")
            vm.confirmPendingMove()
            val afterMove = vm.state.value.session!!
            assertNull(afterMove.hintMove)
            assertEquals(listOf("e5f3", "e8g8"), afterMove.moves.map { it.uci })

            // Counted takeback increments takebacksUsed and restores turn
            vm.takeback()
            val afterUndo = vm.state.value.session!!
            assertTrue(afterUndo.moves.isEmpty())
            assertEquals(1, afterUndo.takebacksUsed)
            assertEquals(1, afterUndo.hintsUsed)
        }
    }

    // ------------------------------------------------------------------ Draw offer logic

    @Test
    fun drawOfferDeclinedBeforeMove15AndDependsOnEvalAfterMove15() {
        // Before move 15 -> not available (no state change, not reported as declined)
        withPlay(
            replies = emptyList(),
            startSettings = PlaySettings(color = Side.WHITE, mode = PlayMode.STANDARD),
        ) { vm, _ ->
            vm.start()
            vm.offerDraw()
            val s = vm.state.value.session!!
            assertNull(s.result)
            assertEquals(DrawOfferStatus.NONE, s.drawOfferStatus)
        }

        // At move 16 with equal eval (+15 cp) -> accepted as DRAW_AGREED
        val move16Fen = "4k3/ppp2ppp/8/8/8/8/PPP2PPP/4K3 w - - 0 16"
        withPlay(
            replies = listOf("e1e2"),
            evalScore = Score.Cp(15),
            startSettings = PlaySettings(color = Side.WHITE, startFen = move16Fen, mode = PlayMode.STANDARD),
        ) { vm, games ->
            vm.start()
            vm.offerDraw()
            val s = vm.state.value.session!!
            assertNotNull(s.result)
            assertNull(s.result!!.winner)
            assertEquals(FinishReason.DRAW_AGREED, s.result!!.reason)
            assertEquals("DRAW", games.single().myOutcome)
            assertEquals("1/2-1/2", games.single().result)
        }

        // At move 16 with Black (engine) winning (-350 cp from White's POV = +350 for Black) -> declined
        withPlay(
            replies = listOf("e1e2"),
            evalScore = Score.Cp(-350),
            startSettings = PlaySettings(color = Side.WHITE, startFen = move16Fen, mode = PlayMode.STANDARD),
        ) { vm, games ->
            vm.start()
            vm.offerDraw()
            val s = vm.state.value.session!!
            assertNull(s.result)
            assertEquals(DrawOfferStatus.DECLINED, s.drawOfferStatus)
            assertTrue(games.isEmpty())
        }
    }

    // ------------------------------------------------------------------ AR/EN Play string parity & D4 prompt verification

    @Test
    fun playStringsHaveFullArEnParityAndExactBlunderGateCopy() {
        val appRes = File(listOf("src/main/res", "app/src/main/res").first { File(it).isDirectory })
        fun loadStrings(folder: String): Map<String, String> {
            val file = File(appRes, "$folder/strings.xml")
            val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
            val nodes = doc.documentElement.childNodes
            val map = mutableMapOf<String, String>()
            for (i in 0 until nodes.length) {
                val e = nodes.item(i) as? Element ?: continue
                if (e.tagName == "string") map[e.getAttribute("name")] = e.textContent
            }
            return map
        }

        val en = loadStrings("values").filterKeys { it.startsWith("play_") }
        val ar = loadStrings("values-ar").filterKeys { it.startsWith("play_") }
        assertEquals("Every play_* string must exist in both EN and AR", en.keys, ar.keys)
        assertEquals("Sure? Check what your opponent can do next.", en["play_blunder_gate_body"])
        assertEquals("متأكد؟ شوف شنو يگدر الخصم يسوي بعدها", ar["play_blunder_gate_body"])
        assertEquals("مباراة مع نديم", ar["play_mode_coached"])
        assertEquals("مباراة عادية", ar["play_mode_standard"])
        assertEquals("تراجع وفكّر", ar["play_blunder_gate_takeback"])
        assertEquals("العبها", ar["play_blunder_gate_play"])
    }

    // ------------------------------------------------------------------ Test harness

    private fun withPlay(
        replies: List<String>,
        evalScore: Score? = null,
        startSettings: PlaySettings = PlaySettings(color = Side.WHITE),
        test: (PlayViewModel, List<GameEntity>) -> Unit,
    ) {
        val games = mutableListOf<GameEntity>()
        val scope = CoroutineScope(Dispatchers.Unconfined)
        val engine = FlexibleFakeEngine(ArrayDeque(replies), evalScore)
        try {
            val vm = PlayViewModel(engine, PlayGameStore { games += it }, monotonicMs = { 0L }, scope = scope)
            vm.configure(startSettings)
            test(vm, games)
        } finally {
            scope.cancel()
        }
    }

    private class FlexibleFakeEngine(
        private val replies: ArrayDeque<String>,
        private val evalScore: Score?,
    ) : Engine {
        override val identity = null
        override suspend fun start() = Unit
        override suspend fun stop() = Unit

        override suspend fun bestMove(
            fen: String,
            limit: SearchLimit,
            strength: Strength,
            moves: List<String>,
        ): BestMove {
            val position = moves.fold(Position.fromFen(fen)) { before, uci -> before.play(uci) }
            val side = if (position.sideToMove == Side.WHITE) EngineSide.WHITE else EngineSide.BLACK
            val move = replies.removeFirstOrNull() ?: position.legalMoves().firstOrNull()?.uci
            val lines = if (evalScore != null && move != null) {
                listOf(PvLine(1, evalScore, Bound.EXACT, 10, 10, 1000, 10, listOf(move)))
            } else {
                emptyList()
            }
            return BestMove(move, null, EngineEval(position.fen, side, lines, bestMove = move, complete = true))
        }

        override suspend fun analyse(
            fen: String,
            limit: SearchLimit,
            multiPv: Int,
            moves: List<String>,
            onProgress: ((EngineEval) -> Unit)?,
        ): EngineEval = throw AssertionError("Live play must never call analyse()")

        override fun analysis(fen: String, limit: SearchLimit, multiPv: Int, moves: List<String>) =
            throw AssertionError("Live play must never call analysis()")

        override suspend fun threat(fen: String, limit: SearchLimit, multiPv: Int): EngineEval? =
            throw AssertionError("Live play must never call threat()")
    }
}
