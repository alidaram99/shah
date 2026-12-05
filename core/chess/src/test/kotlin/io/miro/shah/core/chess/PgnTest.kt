package io.miro.shah.core.chess

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Samples are written for these tests in Chess.com's export style; the players are invented. */
class PgnTest {
    private val chessComMate = """
        [Event "Live Chess"]
        [Site "Chess.com"]
        [Date "2026.11.30"]
        [Round "-"]
        [White "SampleWhite"]
        [Black "SampleBlack"]
        [Result "0-1"]
        [CurrentPosition "r1b1kbnr/pppp1Npp/8/8/2B1q3/5n2/PPPPBP1P/RNBQKR2 w Qkq -"]
        [Timezone "UTC"]
        [ECO "C50"]
        [UTCDate "2026.11.30"]
        [UTCTime "18:02:11"]
        [WhiteElo "655"]
        [BlackElo "642"]
        [TimeControl "600"]
        [Termination "SampleBlack won by checkmate"]
        [StartTime "18:02:11"]
        [EndDate "2026.11.30"]
        [EndTime "18:06:40"]
        [Link "https://www.chess.com/game/live/100000000001"]

        1. e4 {[%clk 0:09:58.5]} 1... e5 {[%clk 0:09:57.2]} 2. Nf3 {[%clk 0:09:55]} 2... Nc6
        {[%clk 0:09:55.9]} 3. Bc4 {[%clk 0:09:51.3]} 3... Nd4 {[%clk 0:09:50]} 4. Nxe5
        {[%clk 0:09:40.1]} 4... Qg5 {[%clk 0:09:41.7]} 5. Nxf7 {[%clk 0:09:30]} 5... Qxg2
        {[%clk 0:09:36.4]} 6. Rf1 {[%clk 0:09:20.8]} 6... Qxe4+ {[%clk 0:09:30.1]} 7. Be2
        {[%clk 0:09:12]} 7... Nf3# {[%clk 0:09:28.6]} 0-1
    """.trimIndent()

    private val chessComResign = """
        [Event "Live Chess"]
        [Site "Chess.com"]
        [Date "2026.12.01"]
        [Round "-"]
        [White "SampleWhite"]
        [Black "OtherSample"]
        [Result "1-0"]
        [WhiteElo "661"]
        [BlackElo "700"]
        [TimeControl "180+2"]
        [Termination "SampleWhite won by resignation"]
        [Link "https://www.chess.com/game/live/100000000002"]

        1. e4 {[%clk 0:03:01.1]} 1... e5 {[%clk 0:03:01.4]} 2. Nf3 {[%clk 0:03:02]} 2... Nc6 {[%clk 0:03:02.6]}
        3. Bc4 {[%clk 0:03:01.9]} 3... Bc5 {[%clk 0:03:01]} 4. c3 {[%clk 0:03:00.2]} 4... Nf6 {[%clk 0:02:58.9]}
        5. d4 {[%clk 0:02:55]} 5... exd4 {[%clk 0:02:57.7]} 6. cxd4 {[%clk 0:02:55.3]} 6... Bb4+ {[%clk 0:02:50.1]}
        7. Bd2 {[%clk 0:02:52.8]} 7... Bxd2+ {[%clk 0:02:49]} 8. Nbxd2 {[%clk 0:02:51.6]} 8... d5 {[%clk 0:02:45.5]}
        9. exd5 {[%clk 0:02:47]} 9... Nxd5 {[%clk 0:02:44.1]} 10. Qb3 {[%clk 0:02:40]} 10... Nce7 {[%clk 0:02:30.2]}
        11. O-O {[%clk 0:02:38.4]} 11... O-O {[%clk 0:02:29.7]} 12. Rfe1 {[%clk 0:02:35]} 12... c6 {[%clk 0:02:20]}
        1-0
    """.trimIndent()

    private val annotated = """
        [Event "Study"]
        [Site "?"]
        [Date "????.??.??"]
        [Round "?"]
        [White "?"]
        [Black "?"]
        [Result "1/2-1/2"]

        {A queen's gambit sample} 1. d4 d5 2. c4 e6 (2... c6 {The Slav} 3. Nf3 (3. Nc3 Nf6) 3... Nf6) 3. Nc3 ${'$'}1
        {Main line} Nf6 ! 4. Bg5 Be7 5. e3 O-O 1/2-1/2
    """.trimIndent()

    private val fromPosition = """
        [Event "Endgame drill"]
        [Site "?"]
        [Date "2026.12.02"]
        [Round "1"]
        [White "Sample"]
        [Black "Sample"]
        [Result "1-0"]
        [SetUp "1"]
        [FEN "6k1/5ppp/8/8/8/8/5PPP/3R2K1 w - - 0 1"]

        1. Rd8# 1-0
    """.trimIndent()

    @Test fun readsChessComHeadersClocksAndResult() {
        val g = Pgn.readGame(chessComMate)
        assertEquals("SampleWhite", g.white)
        assertEquals(642, g.blackElo)
        assertEquals(TimeControl(600, 0), g.timeControl)
        assertEquals(GameResult.BLACK_WINS, g.result)
        assertEquals("https://www.chess.com/game/live/100000000001", g.link)
        assertEquals(14, g.plyCount)
        assertEquals(598_500L, g.clocksMs.first())
        assertEquals(568_600L, g.clocksMs.last())
        assertEquals(Outcome.CHECKMATE, g.boardOutcome())
        assertEquals("Nf3#", g.moves.last().san)
        assertTrue(g.moves.all { it.comments.isEmpty() && it.commands.isEmpty() })
    }

    @Test fun readsMultiGameFileAndKeepsGoodRecordsAroundABrokenOne() {
        val broken = "[Event \"Broken\"]\n[Result \"1-0\"]\n\n1. e4 e5 2. Ke3 Nf6 1-0"
        val text = listOf(chessComMate, broken, chessComResign, annotated).joinToString("\n\n")
        val all = Pgn.read(text)
        assertEquals(4, all.size)
        assertTrue(all[0] is PgnReadResult.Ok)
        val failed = all[1] as PgnReadResult.Failed
        assertEquals(PgnRejectCode.ILLEGAL_MAINLINE, failed.code)
        assertTrue(failed.detail, failed.detail.contains("Ke3"))
        assertTrue(all[2] is PgnReadResult.Ok)
        assertTrue(all[3] is PgnReadResult.Ok)
        assertEquals(3, Pgn.readGames(text).size)
    }

    @Test fun unfinishedGamesAreRefusedUnlessAllowed() {
        val live = "[Event \"Live Chess\"]\n[Result \"*\"]\n\n1. e4 e5 *"
        assertEquals(PgnRejectCode.UNFINISHED, (Pgn.read(live).single() as PgnReadResult.Failed).code)
        assertEquals(GameResult.UNFINISHED, Pgn.readGame(live, allowUnfinished = true).result)
        val mismatch = "[Result \"1-0\"]\n\n1. e4 e5 0-1"
        assertEquals(PgnRejectCode.RESULT_MISMATCH, (Pgn.read(mismatch).single() as PgnReadResult.Failed).code)
    }

    @Test fun commentsNagsAndVariationsAreKept() {
        val g = Pgn.readGame(annotated)
        assertEquals(listOf("A queen's gambit sample"), g.gameComments)
        val e6 = g.moves[3]
        assertEquals("e6", e6.san)
        assertEquals(1, e6.variations.size)
        val slav = e6.variations.single()
        assertEquals(listOf("c6", "Nf3", "Nf6"), slav.map { it.san })
        assertEquals(listOf("The Slav"), slav[0].comments)
        assertEquals(listOf("Nc3", "Nf6"), slav[1].variations.single().map { it.san })
        assertEquals(listOf(1), g.moves[4].nags)
        assertEquals(listOf("Main line"), g.moves[4].comments)
        assertEquals(listOf(1), g.moves[5].nags) // "!" suffix token becomes NAG 1
        assertEquals(GameResult.DRAW, g.result)
    }

    @Test fun illegalVariationIsDroppedWithWarningButGameKept() {
        val text = "[Result \"1-0\"]\n\n1. e4 e5 (1... Ke7 2. Ke3) 2. Nf3 1-0"
        val r = Pgn.read(text).single() as PgnReadResult.Ok
        assertEquals(1, r.warnings.size)
        assertTrue(r.game.moves[1].variations.isEmpty())
    }

    @Test fun setUpFenGame() {
        val g = Pgn.readGame(fromPosition)
        assertEquals("6k1/5ppp/8/8/8/8/5PPP/3R2K1 w - - 0 1", g.startFen)
        assertEquals(Outcome.CHECKMATE, g.boardOutcome())
        assertTrue(Pgn.write(g).contains("[FEN \"6k1/5ppp/8/8/8/8/5PPP/3R2K1 w - - 0 1\"]"))
    }

    @Test fun roundTripPreservesEverything() {
        for (text in listOf(chessComMate, chessComResign, annotated, fromPosition)) {
            val g = Pgn.readGame(text)
            val written = Pgn.write(g)
            val again = Pgn.readGame(written)
            assertEquals(written, g.moves, again.moves)
            assertEquals(g.result, again.result)
            assertEquals(g.startFen, again.startFen)
            assertEquals(g.gameComments, again.gameComments)
            // Every original tag survives with its value (the writer only adds SetUp/FEN when needed).
            for (t in g.tags) assertEquals(t.name, t.value, again.tag(t.name))
            // Writing is stable.
            assertEquals(written, Pgn.write(again))
            assertTrue(written.lines().all { it.length <= 80 })
        }
    }

    @Test fun writerUsesChessComClockFormat() {
        val g = Pgn.readGame(chessComMate)
        val text = Pgn.write(g)
        assertTrue(text, text.contains("1. e4 {[%clk 0:09:58.5]} 1... e5 {[%clk 0:09:57.2]}"))
        assertTrue(text.startsWith("[Event \"Live Chess\"]\n[Site \"Chess.com\"]"))
        val multi = Pgn.write(listOf(g, Pgn.readGame(chessComResign)))
        assertEquals(2, Pgn.readGames(multi).size)
    }

    @Test fun clockParsingAndOtherCommands() {
        assertEquals(598_500L, PgnCommands.parseClock("0:09:58.5"))
        assertEquals(3_723_000L, PgnCommands.parseClock("1:02:03"))
        assertEquals(598_000L, PgnCommands.parseClock("09:58"))
        assertEquals(598_050L, PgnCommands.parseClock("0:09:58.05"))
        assertNull(PgnCommands.parseClock("0:61:00"))
        assertEquals("0:09:58.5", PgnCommands.formatClock(598_500))
        assertEquals("1:02:03", PgnCommands.formatClock(3_723_000))
        val g = Pgn.readGame("[Result \"1-0\"]\n\n1. e4 {[%eval 0.3] [%clk 0:01:00] good move} 1-0")
        val m = g.moves.single()
        assertEquals(60_000L, m.clockMs)
        assertEquals(listOf(PgnCommand("eval", "0.3")), m.commands)
        assertEquals(listOf("good move"), m.comments)
        assertEquals(m, Pgn.readGame(Pgn.write(g)).moves.single())
    }

    @Test fun malformedTextIsReportedNotThrown() {
        val r = Pgn.read("[Event \"x\"\n1. e4 *")
        assertTrue(r.single() is PgnReadResult.Failed)
        assertTrue(Pgn.read("   ").isEmpty())
    }
}
