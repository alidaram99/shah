package io.miro.shah.core.coach.voice

import io.miro.shah.core.analysis.AnalysisOptions
import io.miro.shah.core.analysis.Detectors
import io.miro.shah.core.analysis.EngineEval
import io.miro.shah.core.analysis.EngineFact
import io.miro.shah.core.analysis.GameAnalysis
import io.miro.shah.core.analysis.GameAnalyzer
import io.miro.shah.core.analysis.KeyMoment
import io.miro.shah.core.analysis.MomentKind
import io.miro.shah.core.analysis.MoveAnalysis
import io.miro.shah.core.analysis.MoveClass
import io.miro.shah.core.analysis.Phase
import io.miro.shah.core.analysis.PvLine
import io.miro.shah.core.analysis.PieceOn
import io.miro.shah.core.analysis.SacrificeFact
import io.miro.shah.core.analysis.Score
import io.miro.shah.core.analysis.Theme
import io.miro.shah.core.analysis.VerifiedLine
import io.miro.shah.core.chess.Game
import io.miro.shah.core.chess.GameResult
import io.miro.shah.core.chess.PieceKind
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.coach.ports.GameRef
import io.miro.shah.core.coach.ports.StoredGame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GameStoryNarratorTest {

    private val forbiddenBidi = listOf("\u2066", "\u2067", "\u2068", "\u2069", "\u200E", "\u200F")
    private val forbiddenMarkdown = listOf("**", "__", "`", "->")
    private val forbiddenR22R8R20 = listOf(
        "lichess", "daily cap", "daily limit", "streak", "come back tomorrow",
        "ask nadeem", "اسأل نديم", "سلسلة يومية", "ليتشس",
    )
    private val forbiddenArabicBroken = listOf("الخصم", "لـأنت", "چان", "شنو", "هواية", "عفية")

    private fun assertStoryInvariants(story: GameStory, game: Game) {
        assertTrue("Story must have at least INTRO and TAKEAWAY", story.beats.size >= 2)
        assertEquals(StoryBeatKind.INTRO, story.beats.first().kind)
        assertEquals(0, story.beats.first().ply)
        assertEquals(StoryBeatKind.TAKEAWAY, story.beats.last().kind)
        assertEquals(game.plyCount, story.beats.last().ply)
        assertTrue("Estimated seconds must be positive", story.estimatedSeconds > 0)

        var prevPly = -1
        for (beat in story.beats) {
            assertTrue("Beat ${beat.id} ply=${beat.ply} out of 0..${game.plyCount}", beat.ply in 0..game.plyCount)
            assertTrue("Story plies must be monotonic: prev=$prevPly, cur=${beat.ply}", beat.ply >= prevPly)
            prevPly = beat.ply

            assertTrue("Headline blank for ${beat.id}", beat.headline.isNotBlank())
            assertTrue("Display text blank for ${beat.id}", beat.displayText.isNotBlank())
            assertTrue("Speech text blank for ${beat.id}", beat.speechText.isNotBlank())

            for (mark in forbiddenBidi) {
                assertFalse("Bidi mark leaked into speechText: ${beat.speechText}", beat.speechText.contains(mark))
            }
            for (md in forbiddenMarkdown) {
                assertFalse("Markdown '$md' leaked into speechText: ${beat.speechText}", beat.speechText.contains(md))
            }
            assertFalse("Unexpanded O-O-O in speechText: ${beat.speechText}", beat.speechText.contains("O-O-O"))
            assertFalse("Unexpanded O-O in speechText: ${beat.speechText}", Regex("\\bO-O\\b").containsMatchIn(beat.speechText))

            val lowerAll = "${beat.headline} ${beat.displayText} ${beat.speechText}".lowercase()
            for (banned in forbiddenR22R8R20) {
                assertFalse("Forbidden phrase '$banned' found in beat ${beat.id}: $lowerAll", lowerAll.contains(banned))
            }
            if (story.language == SpeechLanguage.AR) {
                val arAll = "${beat.headline} ${beat.displayText} ${beat.speechText}"
                for (bad in forbiddenArabicBroken) {
                    assertFalse("Broken/dialect Arabic '$bad' found in beat ${beat.id}: $arAll", arAll.contains(bad))
                }
            }
        }
    }

    /**
     * White game with castling, a White blunder (Qg4?? hanging the queen to Nxg4), a White mistake,
     * and a White brilliant move fixture — verified in both EN and AR.
     */
    @Test
    fun whiteGameWithBlunderAndHighlightProducesRichStoryInEnAndAr() {
        val game = Game.fromSan(
            listOf(
                "e4", "e5", "Nc3", "Nc6", "Bc4", "Nf6", "Nh3", "Bc5",
                "O-O", "O-O", "d3", "d6", "Qg4", "Nxg4", "Bg5", "Qe8",
            ),
            result = GameResult.BLACK_WINS,
        )
        val positions = game.positions()

        // Ply 13: White plays Qg4?? (d1g4) hanging the queen to Nxg4 (f6g4).
        val blunderPos = positions[12]
        val blunderMove = game.moves[12].move
        val hangFact = requireNotNull(Detectors.hangingAllowed(blunderPos, blunderMove))
        val blunderEngine = EngineFact(
            winBest = 54.0,
            winPlayed = 8.0,
            loss = 46.0,
            best = VerifiedLine.of(blunderPos, listOf("c1g5")),
            reply = VerifiedLine.of(positions[13], listOf("f6g4")),
            bestScore = Score.Cp(35),
            playedScore = Score.Cp(-650),
        )

        // Ply 9: White plays O-O (e1g1) tagged as GREAT highlight to test O-O speech expansion + HIGHLIGHT beat.
        val castlePos = positions[8]
        val castleEngine = EngineFact(
            winBest = 58.0,
            winPlayed = 58.0,
            loss = 0.0,
            best = VerifiedLine.of(castlePos, listOf("e1g1")),
            reply = VerifiedLine.of(positions[9], listOf("e8g8")),
            bestScore = Score.Cp(45),
            playedScore = Score.Cp(45),
        )

        val moves = game.moves.mapIndexed { idx, gm ->
            val ply = idx + 1
            val side = if (idx % 2 == 0) Side.WHITE else Side.BLACK
            val phase = if (ply <= 10) Phase.OPENING else Phase.MIDDLEGAME
            when (ply) {
                9 -> MoveAnalysis(
                    ply = ply, side = side, uci = gm.uci, san = gm.san, fenBefore = positions[idx].fen,
                    phase = phase, moveClass = MoveClass.GREAT, forced = false,
                    winBest = 58.0, winPlayed = 58.0, loss = 0.0, accuracy = 100.0,
                    engine = castleEngine, facts = emptyList(), themes = emptySet(), clockMs = null, spentMs = null,
                )
                13 -> MoveAnalysis(
                    ply = ply, side = side, uci = gm.uci, san = gm.san, fenBefore = positions[idx].fen,
                    phase = phase, moveClass = MoveClass.BLUNDER, forced = false,
                    winBest = 54.0, winPlayed = 8.0, loss = 46.0, accuracy = 0.0,
                    engine = blunderEngine, facts = listOf(hangFact), themes = setOf(Theme.HANGING_PIECE),
                    clockMs = null, spentMs = null,
                )
                else -> MoveAnalysis(
                    ply = ply, side = side, uci = gm.uci, san = gm.san, fenBefore = positions[idx].fen,
                    phase = phase, moveClass = MoveClass.BEST, forced = false,
                    winBest = 52.0, winPlayed = 52.0, loss = 0.0, accuracy = 98.0,
                    engine = null, facts = emptyList(), themes = emptySet(), clockMs = null, spentMs = null,
                )
            }
        }
        val winGraph = List(game.plyCount + 1) { i -> if (i >= 13) 8.0 else 53.0 }
        val keyMoments = listOf(
            KeyMoment(13, Side.WHITE, MomentKind.BLUNDER, MoveClass.BLUNDER, 46.0, listOf(hangFact, blunderEngine), true, 80.0),
        )
        val analysis = GameAnalysis(
            moves = moves,
            accuracy = mapOf(Side.WHITE to 68.0, Side.BLACK to 89.0),
            phaseAccuracy = mapOf(
                Side.WHITE to mapOf(Phase.OPENING to 88.0, Phase.MIDDLEGAME to 45.0, Phase.ENDGAME to null),
                Side.BLACK to mapOf(Phase.OPENING to 90.0, Phase.MIDDLEGAME to 88.0, Phase.ENDGAME to null),
            ),
            counts = mapOf(
                Side.WHITE to mapOf(MoveClass.BLUNDER to 1, MoveClass.GREAT to 1),
                Side.BLACK to mapOf(MoveClass.BEST to 7),
            ),
            winGraph = winGraph,
            keyMoments = keyMoments,
            complete = true,
        )
        val ref = GameRef(
            id = "g-white-1",
            white = "alidaram9",
            black = "Kareem77",
            userSide = Side.WHITE,
            result = "0-1",
            opening = "Italian Game",
            userAccuracy = 68.0,
            analysed = true,
        )
        val stored = StoredGame(ref, game, analysis)

        for (lang in SpeechLanguage.entries) {
            val story = GameStoryNarrator.narrate(stored, lang)
            assertStoryInvariants(story, game)
            assertEquals("g-white-1", story.gameId)
            assertEquals(lang, story.language)
            assertTrue("Must contain a TURNING_POINT beat", story.beats.any { it.kind == StoryBeatKind.TURNING_POINT && it.ply == 13 })
            assertTrue("Must contain a HIGHLIGHT beat", story.beats.any { it.kind == StoryBeatKind.HIGHLIGHT && it.ply == 9 })

            val blunderBeat = story.beats.first { it.ply == 13 }
            val highlightBeat = story.beats.first { it.ply == 9 }
            val takeawayBeat = story.beats.last()

            if (lang == SpeechLanguage.EN) {
                assertTrue(story.beats.first().displayText.contains("White"))
                assertTrue(story.beats.first().displayText.contains("lost"))
                assertTrue("Blunder headline must address Ali as Your", blunderBeat.headline.contains("Your blunder"))
                assertFalse("Must never call Ali's blunder opponent's", blunderBeat.headline.contains("opponent"))
                assertTrue("Blunder speech should expand Qg4", blunderBeat.speechText.contains("queen to g4"))
                assertTrue("Castling highlight speech should expand O-O", highlightBeat.speechText.contains("castles kingside"))
                assertTrue("Takeaway should reference undefended piece habit", takeawayBeat.displayText.contains("undefended"))
            } else {
                assertTrue(story.beats.first().displayText.contains("بالأبيض"))
                assertTrue(story.beats.first().displayText.contains("خسرت"))
                assertTrue("Arabic blunder headline must address Ali", blunderBeat.headline.contains("خطأ فادح منك"))
                assertFalse("Must never call Ali's blunder opponent's", blunderBeat.headline.contains("خصمك"))
                assertTrue("Arabic blunder speech should expand Qg4", blunderBeat.speechText.contains("وزير إلى g4"))
                assertTrue("Arabic castling highlight should expand O-O", highlightBeat.speechText.contains("تبييت قصير"))
                assertTrue("Arabic takeaway should give hanging-piece habit", takeawayBeat.displayText.contains("حماية"))
            }
        }
    }

    /**
     * R16 critical symmetry test: Ali plays BLACK.
     * - Black blunders (Qh4?? hanging the queen to Nxh4) -> must address Ali ("you" / "أنت", "Your blunder" / "خطأ فادح منك").
     * - White blunders (Qg4?? hanging the queen) -> must address White as "your opponent" / "خصمك" and NEVER call Ali the opponent.
     */
    @Test
    fun blackGameStrictlyEnforcesR16PerspectiveForBothSidesInEnAndAr() {
        val game = Game.fromSan(
            listOf("e4", "e5", "Nf3", "Nc6", "Bc4", "Qh4", "Nxh4", "Nf6", "Qg4", "Nxg4"),
            result = GameResult.BLACK_WINS,
        )
        val positions = game.positions()

        // Ply 6: Black (Ali) plays Qh4?? hanging queen to Nxh4.
        val blackBlunderFact = requireNotNull(Detectors.hangingAllowed(positions[5], game.moves[5].move))
        val blackBlunderEngine = EngineFact(
            winBest = 48.0, winPlayed = 6.0, loss = 42.0,
            best = VerifiedLine.of(positions[5], listOf("g8f6")),
            reply = VerifiedLine.of(positions[6], listOf("f3h4")),
            bestScore = Score.Cp(20), playedScore = Score.Cp(-700),
        )

        // Ply 9: White (opponent) plays Qg4?? hanging queen to Nxg4.
        val whiteBlunderFact = requireNotNull(Detectors.hangingAllowed(positions[8], game.moves[8].move))
        val whiteBlunderEngine = EngineFact(
            winBest = 88.0, winPlayed = 45.0, loss = 43.0,
            best = VerifiedLine.of(positions[8], listOf("e1g1")),
            reply = VerifiedLine.of(positions[9], listOf("f6g4")),
            bestScore = Score.Cp(500), playedScore = Score.Cp(-50),
        )

        val moves = game.moves.mapIndexed { idx, gm ->
            val ply = idx + 1
            val side = if (idx % 2 == 0) Side.WHITE else Side.BLACK
            when (ply) {
                6 -> MoveAnalysis(
                    ply, side, gm.uci, gm.san, positions[idx].fen, Phase.OPENING, MoveClass.BLUNDER, false,
                    48.0, 6.0, 42.0, 0.0, blackBlunderEngine, listOf(blackBlunderFact), setOf(Theme.HANGING_PIECE), null, null,
                )
                9 -> MoveAnalysis(
                    ply, side, gm.uci, gm.san, positions[idx].fen, Phase.MIDDLEGAME, MoveClass.BLUNDER, false,
                    88.0, 45.0, 43.0, 0.0, whiteBlunderEngine, listOf(whiteBlunderFact), setOf(Theme.HANGING_PIECE), null, null,
                )
                else -> MoveAnalysis(
                    ply, side, gm.uci, gm.san, positions[idx].fen, if (ply <= 6) Phase.OPENING else Phase.MIDDLEGAME,
                    MoveClass.BEST, false, 50.0, 50.0, 0.0, 96.0, null, emptyList(), emptySet(), null, null,
                )
            }
        }
        val winGraph = listOf(50.0, 50.0, 50.0, 52.0, 52.0, 52.0, 94.0, 94.0, 88.0, 45.0, 45.0)
        val analysis = GameAnalysis(
            moves = moves,
            accuracy = mapOf(Side.WHITE to 70.0, Side.BLACK to 74.0),
            phaseAccuracy = mapOf(Side.WHITE to emptyMap(), Side.BLACK to emptyMap()),
            counts = mapOf(Side.WHITE to mapOf(MoveClass.BLUNDER to 1), Side.BLACK to mapOf(MoveClass.BLUNDER to 1)),
            winGraph = winGraph,
            keyMoments = listOf(
                KeyMoment(6, Side.BLACK, MomentKind.BLUNDER, MoveClass.BLUNDER, 42.0, listOf(blackBlunderFact, blackBlunderEngine), true, 80.0),
                KeyMoment(9, Side.WHITE, MomentKind.BLUNDER, MoveClass.BLUNDER, 43.0, listOf(whiteBlunderFact, whiteBlunderEngine), true, 81.0),
            ),
            complete = true,
        )
        val ref = GameRef(
            id = "g-black-1",
            white = "Samer_IQ",
            black = "alidaram9",
            userSide = Side.BLACK,
            result = "0-1",
            opening = "Italian Game",
            analysed = true,
        )

        for (lang in SpeechLanguage.entries) {
            val story = GameStoryNarrator.narrate(ref, game, analysis, lang)
            assertStoryInvariants(story, game)

            val intro = story.beats.first()
            val aliBlunder = story.beats.first { it.ply == 6 }
            val oppBlunder = story.beats.first { it.ply == 9 }

            if (lang == SpeechLanguage.EN) {
                assertTrue("Ali plays Black and 0-1 is a win", intro.displayText.contains("Black") && intro.displayText.contains("won"))
                assertTrue("Intro must name opponent Samer_IQ", intro.displayText.contains("Samer_IQ"))
                assertTrue("Ali's blunder must say Your blunder", aliBlunder.headline.contains("Your blunder"))
                assertTrue("Ali's blunder body must say you played", aliBlunder.displayText.contains("you played Qh4"))
                assertFalse("Ali's blunder must NEVER say Your opponent's blunder", aliBlunder.headline.contains("opponent"))

                assertTrue("White's blunder must say Your opponent's blunder", oppBlunder.headline.contains("Your opponent's blunder"))
                assertTrue("White's blunder body must say your opponent played", oppBlunder.displayText.contains("your opponent played Qg4"))
                assertFalse("White's blunder must NEVER say you played Qg4", oppBlunder.displayText.contains("you played Qg4"))
            } else {
                assertTrue("Arabic intro must say بالأسود and فزت", intro.displayText.contains("بالأسود") && intro.displayText.contains("فزت"))
                assertTrue("Ali's blunder must say منك", aliBlunder.headline.contains("خطأ فادح منك"))
                assertTrue("Ali's blunder must say لعبت Qh4", aliBlunder.displayText.contains("لعبت Qh4"))
                assertFalse("Ali's blunder must NEVER say من خصمك", aliBlunder.headline.contains("من خصمك"))

                assertTrue("White's blunder must say من خصمك", oppBlunder.headline.contains("خطأ فادح من خصمك"))
                assertTrue("White's blunder must say لعب خصمك Qg4", oppBlunder.displayText.contains("لعب خصمك Qg4"))
                assertFalse("White's blunder must NEVER say لعبت Qg4", oppBlunder.displayText.contains("لعبت Qg4"))
            }
        }
    }

    @Test
    fun quietDrawnGameProducesCleanBalancedStory() {
        val game = Game.fromSan(
            listOf("e4", "e5", "Nf3", "Nc6", "Bb5", "a6", "Ba4", "Nf6", "O-O", "Be7", "Re1", "b5", "Bb3", "O-O"),
            result = GameResult.DRAW,
        )
        val positions = game.positions()
        val moves = game.moves.mapIndexed { idx, gm ->
            val ply = idx + 1
            val side = if (idx % 2 == 0) Side.WHITE else Side.BLACK
            MoveAnalysis(
                ply = ply, side = side, uci = gm.uci, san = gm.san, fenBefore = positions[idx].fen,
                phase = if (ply <= 10) Phase.OPENING else Phase.MIDDLEGAME,
                moveClass = if (ply % 2 == 0) MoveClass.EXCELLENT else MoveClass.BEST,
                forced = false, winBest = 51.0, winPlayed = 50.5, loss = 0.5, accuracy = 96.0,
                engine = null, facts = emptyList(), themes = emptySet(), clockMs = null, spentMs = null,
            )
        }
        val analysis = GameAnalysis(
            moves = moves,
            accuracy = mapOf(Side.WHITE to 95.0, Side.BLACK to 94.0),
            phaseAccuracy = mapOf(Side.WHITE to mapOf(Phase.OPENING to 95.0), Side.BLACK to mapOf(Phase.OPENING to 94.0)),
            counts = mapOf(Side.WHITE to mapOf(MoveClass.BEST to 7), Side.BLACK to mapOf(MoveClass.EXCELLENT to 7)),
            winGraph = List(game.plyCount + 1) { 50.0 },
            keyMoments = emptyList(),
            complete = true,
        )
        val ref = GameRef(id = "g-draw", white = "alidaram9", black = "Rami", userSide = Side.WHITE, result = "1/2-1/2", opening = "Ruy Lopez", analysed = true)

        for (lang in SpeechLanguage.entries) {
            val story = GameStoryNarrator.narrate(ref, game, analysis, lang)
            assertStoryInvariants(story, game)
            assertTrue("Quiet draw should still highlight a strong move", story.beats.any { it.kind == StoryBeatKind.HIGHLIGHT })
            assertTrue("Quiet draw should include opening beat", story.beats.any { it.kind == StoryBeatKind.OPENING })
            assertEquals(4, story.beats.size) // INTRO, OPENING, HIGHLIGHT, TAKEAWAY
        }
    }

    @Test
    fun unanalysedGameFallsBackGracefullyWithoutInventingEngineClaims() {
        // Fool's mate as Black winning (unanalysed)
        val game = Game.fromSan(listOf("f3", "e5", "g4", "Qh4#"), result = GameResult.BLACK_WINS)
        val ref = GameRef(
            id = "g-unanalysed",
            white = "Opponent",
            black = "alidaram9",
            userSide = Side.BLACK,
            result = "0-1",
            analysed = false,
        )

        for (lang in SpeechLanguage.entries) {
            val story = GameStoryNarrator.narrate(ref, game, analysis = null, language = lang)
            assertStoryInvariants(story, game)
            assertTrue("Should note checkmate finish from board rules", story.beats.any { it.kind == StoryBeatKind.HIGHLIGHT && it.ply == 4 })
            val allText = story.beats.joinToString(" ") { "${it.displayText} ${it.speechText}" }.lowercase()
            assertFalse("Must not invent centipawns or blunder claims when unanalysed", allText.contains("blunder") || allText.contains("خطأ فادح"))
            if (lang == SpeechLanguage.EN) {
                assertTrue(story.beats.first().displayText.contains("not been run"))
                assertTrue(story.beats.first { it.kind == StoryBeatKind.HIGHLIGHT }.displayText.contains("You finished"))
            } else {
                assertTrue(story.beats.first().displayText.contains("لم يُجرَ تحليل المحرك"))
                assertTrue(story.beats.first { it.kind == StoryBeatKind.HIGHLIGHT }.displayText.contains("حسمت المباراة"))
            }
        }
    }

    @Test
    fun emptyGameProducesSafeMinimalStory() {
        val emptyGame = Game.fromSan(emptyList(), result = GameResult.UNFINISHED)
        val ref = GameRef(id = "g-empty", white = "alidaram9", black = "Bot", userSide = Side.WHITE, result = "*", analysed = false)

        for (lang in SpeechLanguage.entries) {
            val story = GameStoryNarrator.narrate(ref, emptyGame, null, lang)
            assertStoryInvariants(story, emptyGame)
            assertEquals(2, story.beats.size)
            assertEquals(0, story.beats[0].ply)
            assertEquals(0, story.beats[1].ply)
        }
    }

    @Test
    fun endToEndWithRealGameAnalyzerOutput() {
        val game = Game.fromSan(
            listOf("e4", "e5", "Nf3", "Nc6", "Bc4", "Nd4", "Nxe5", "Qg5", "Nxf7", "Qxg2"),
            result = GameResult.BLACK_WINS,
        )
        val positions = game.positions()
        val evals = positions.indices.map { i ->
            val bestUci = game.moves.getOrNull(i)?.uci ?: return@map null
            val fen = positions[i].fen
            when (i) {
                // Before ply 6 (Nd4??): Black's best was Nf6 (+15), played Nd4 loses e5 (+260).
                5 -> EngineEval(
                    fen = fen,
                    lines = listOf(
                        PvLine(1, Score.Cp(15), listOf("g8f6"), depth = 14),
                        PvLine(2, Score.Cp(260), listOf("c6d4", "f3e5"), depth = 14),
                    ),
                )
                // Before ply 9 (Nxf7?): White's best was Bxf7+ (+350), played Nxf7 allows Qxg2 (-450).
                8 -> EngineEval(
                    fen = fen,
                    lines = listOf(
                        PvLine(1, Score.Cp(350), listOf("c4f7", "e8d8"), depth = 14),
                        PvLine(2, Score.Cp(-450), listOf("e5f7", "g5g2"), depth = 14),
                    ),
                )
                else -> EngineEval(
                    fen = fen,
                    lines = listOf(PvLine(1, Score.Cp(if (i >= 9) -450 else 20), listOf(bestUci), depth = 14)),
                )
            }
        }
        val analysis = GameAnalyzer.analyze(game, evals, AnalysisOptions(momentLimit = 3))
        val ref = GameRef(id = "g-real-e2e", white = "alidaram9", black = "Tariq", userSide = Side.WHITE, result = "0-1", opening = "Italian Game", analysed = true)

        val enStory = GameStoryNarrator.narrate(StoredGame(ref, game, analysis), SpeechLanguage.EN)
        val arStory = GameStoryNarrator.narrate(StoredGame(ref, game, analysis), SpeechLanguage.AR)

        assertStoryInvariants(enStory, game)
        assertStoryInvariants(arStory, game)
        assertTrue("End-to-end story should detect White's ply 9 turning point", enStory.beats.any { it.ply == 9 && it.kind == StoryBeatKind.TURNING_POINT })
        assertTrue("End-to-end Arabic story should detect ply 9 turning point", arStory.beats.any { it.ply == 9 && it.kind == StoryBeatKind.TURNING_POINT })
    }

    @Test
    fun brilliantSacrificeAndQueensideCastleAreNarratedCleanlyInEnAndAr() {
        val game = Game.fromSan(
            listOf(
                "e4", "d5", "exd5", "Qxd5", "Nc3", "Qa5", "d4", "Nc6",
                "Bd2", "Bg4", "Qe2", "O-O-O", "Qxg4+", "e6", "O-O-O", "Nf6",
            ),
            result = GameResult.WHITE_WINS,
        )
        val positions = game.positions()

        // Ply 13: White plays Qxg4+ (tagged BRILLIANT with SacrificeFact for test coverage)
        val sacLine = requireNotNull(VerifiedLine.of(positions[12], listOf("e2g4", "e7e6")))
        val sacFact = SacrificeFact(
            piece = PieceOn(Side.WHITE, PieceKind.QUEEN, "g4"),
            invested = 3,
            line = sacLine,
        )
        val brilliantEngine = EngineFact(
            winBest = 78.0, winPlayed = 78.0, loss = 0.0,
            best = sacLine, reply = VerifiedLine.of(positions[13], listOf("e7e6")),
            bestScore = Score.Cp(320), playedScore = Score.Cp(320),
        )

        // Ply 15: White plays O-O-O (tagged MISTAKE to verify O-O-O expansion inside a turning point beat)
        val castleEngine = EngineFact(
            winBest = 82.0, winPlayed = 66.0, loss = 16.0,
            best = VerifiedLine.of(positions[14], listOf("g1f3")),
            reply = VerifiedLine.of(positions[15], listOf("g8f6")),
            bestScore = Score.Cp(350), playedScore = Score.Cp(160),
        )

        val moves = game.moves.mapIndexed { idx, gm ->
            val ply = idx + 1
            val side = if (idx % 2 == 0) Side.WHITE else Side.BLACK
            when (ply) {
                13 -> MoveAnalysis(
                    ply, side, gm.uci, gm.san, positions[idx].fen, Phase.MIDDLEGAME, MoveClass.BRILLIANT, false,
                    78.0, 78.0, 0.0, 100.0, brilliantEngine, listOf(sacFact), setOf(Theme.SACRIFICE), null, null,
                )
                15 -> MoveAnalysis(
                    ply, side, gm.uci, gm.san, positions[idx].fen, Phase.MIDDLEGAME, MoveClass.MISTAKE, false,
                    82.0, 66.0, 16.0, 45.0, castleEngine, emptyList(), setOf(Theme.MISSED_THREAT), null, null,
                )
                else -> MoveAnalysis(
                    ply, side, gm.uci, gm.san, positions[idx].fen, if (ply <= 10) Phase.OPENING else Phase.MIDDLEGAME,
                    MoveClass.BEST, false, 60.0, 60.0, 0.0, 95.0, null, emptyList(), emptySet(), null, null,
                )
            }
        }
        val analysis = GameAnalysis(
            moves = moves,
            accuracy = mapOf(Side.WHITE to 84.0, Side.BLACK to 71.0),
            phaseAccuracy = mapOf(Side.WHITE to emptyMap(), Side.BLACK to emptyMap()),
            counts = mapOf(
                Side.WHITE to mapOf(MoveClass.BRILLIANT to 1, MoveClass.MISTAKE to 1),
                Side.BLACK to mapOf(MoveClass.BEST to 8),
            ),
            winGraph = List(game.plyCount + 1) { i -> if (i >= 13) 76.0 else 55.0 },
            keyMoments = listOf(
                KeyMoment(13, Side.WHITE, MomentKind.BRILLIANT, MoveClass.BRILLIANT, 0.0, listOf(sacFact, brilliantEngine), true, 85.0),
                KeyMoment(15, Side.WHITE, MomentKind.MISTAKE, MoveClass.MISTAKE, 16.0, listOf(castleEngine), false, 30.0),
            ),
            complete = true,
        )
        val ref = GameRef(
            id = "g-brilliant-ooo",
            white = "alidaram9",
            black = "Nabil",
            userSide = Side.WHITE,
            result = "1-0",
            opening = "Scandinavian Defense",
            analysed = true,
        )

        for (lang in SpeechLanguage.entries) {
            val story = GameStoryNarrator.narrate(ref, game, analysis, lang)
            assertStoryInvariants(story, game)
            val brilliantBeat = story.beats.first { it.ply == 13 }
            val castleBeat = story.beats.first { it.ply == 15 }
            assertEquals(StoryBeatKind.HIGHLIGHT, brilliantBeat.kind)
            assertEquals(StoryBeatKind.TURNING_POINT, castleBeat.kind)
            if (lang == SpeechLanguage.EN) {
                assertTrue(brilliantBeat.headline.contains("Your brilliant move"))
                assertTrue(castleBeat.speechText.contains("castles queenside"))
            } else {
                assertTrue(brilliantBeat.headline.contains("نقلة رائعة منك"))
                assertTrue(castleBeat.speechText.contains("تبييت طويل"))
            }
        }
    }

    @Test
    fun unknownUserSideDefaultsToWhiteViaPerspectiveRule() {
        val game = Game.fromSan(listOf("e4", "e5", "Nf3", "Nc6"), result = GameResult.WHITE_WINS)
        val ref = GameRef(id = "g-null-side", white = "PlayerA", black = "PlayerB", userSide = null, result = "1-0", analysed = false)
        val enStory = GameStoryNarrator.narrate(ref, game, null, SpeechLanguage.EN)
        val arStory = GameStoryNarrator.narrate(ref, game, null, SpeechLanguage.AR)
        assertStoryInvariants(enStory, game)
        assertStoryInvariants(arStory, game)
        assertTrue(enStory.beats.first().displayText.contains("White") && enStory.beats.first().displayText.contains("won"))
        assertTrue(arStory.beats.first().displayText.contains("بالأبيض") && arStory.beats.first().displayText.contains("فزت"))
    }
}