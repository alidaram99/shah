package io.miro.shah.feature.prep

import io.miro.shah.core.chess.Pgn
import io.miro.shah.core.chess.Side
import io.miro.shah.core.chess.Position
import io.miro.shah.feature.review.MoveLabel
import io.miro.shah.feature.review.Variation
import io.miro.shah.core.data.learning.RepertoireLine
import io.miro.shah.core.sources.chesscom.ChessComGame
import io.miro.shah.core.sources.chesscom.ChessComSide
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue

class PrepArchiveTest {
    private val entries = Pgn.readGames(checkNotNull(javaClass.getResource("/prep/archive.pgn")).readText()).map { game ->
        ChessComGame(pgn = Pgn.write(game), rated = true, timeClassRaw = "blitz",
            white = ChessComSide(requireNotNull(game.white), game.whiteElo),
            black = ChessComSide(requireNotNull(game.black), game.blackElo))
    }
    private val games = entries.map { requireNotNull(prepGame("shahtester", it)) }

    @Test fun recordedGamesKeepSideAndClockPerspective() {
        val (asWhite, asBlack) = games
        assertEquals(Side.WHITE, asWhite.side)
        assertEquals(Side.BLACK, asBlack.side)
        assertEquals(3455, asWhite.rating)
        assertEquals(2929, asBlack.otherRating)
        assertEquals("1-0", asBlack.result)
        assertEquals(1300L, asWhite.clock[1].spentMs)
        assertEquals(700L, asBlack.clock[1].spentMs)
        assertEquals(10, clockHabit(listOf(asBlack), 1..10)?.count)
        assertTrue(requireNotNull(clockHabit(listOf(asWhite), 11..60)).medianSeconds > 0)
    }

    @Test fun repliesUseOnlyGamesContinuingTheExactMoveOrder() {
        val d4Nf6 = listOf("d2d4", "g8f6")
        assertEquals(listOf(PrepReply("d2d4", 2, 2)), replies(games, emptyList()))
        assertEquals(listOf(PrepReply("c2c4", 1, 2), PrepReply("c1g5", 1, 2)).toSet(),
            replies(games, d4Nf6).toSet())
        assertEquals(50, replies(games, d4Nf6).first().percent)
        assertEquals(listOf(PrepReply("c1g5", 1, 1)), replies(games.filter { it.side == Side.WHITE }, d4Nf6))
        assertTrue(replies(games, listOf("g8f6", "d2d4")).isEmpty())
        assertTrue(replies(games, games.first().moves).isEmpty())
    }

    @Test fun repertoireGuidesYourTurnsAndArchiveGuidesYourOpponent() {
        val common = listOf("d2d4", "g8f6")
        val desired = common + "c2c4"
        val moreBg5 = listOf(games.first()) + games
        assertEquals("c1g5", expectedLine(moreBg5, common, Side.WHITE, emptyList())[2])
        assertEquals("c2c4", expectedLine(moreBg5, common, Side.WHITE,
            listOf(RepertoireLine(moves = desired, side = Side.WHITE)))[2])
        assertEquals("c1g5", expectedLine(moreBg5, common, Side.BLACK,
            listOf(RepertoireLine(moves = desired, side = Side.WHITE)))[2])
    }

    @Test fun excludesInvalidUnratedAndVariantGamesAndToleratesMissingClock() {
        val entry = entries.first()
        assertNull(prepGame("shahtester", entry.copy(rated = false)))
        assertNull(prepGame("shahtester", entry.copy(rules = "chess960")))
        assertNull(prepGame("shahtester", entry.copy(pgn = "invalid")))
        assertNull(prepGame("somebody-else", entry))
        val noClock = requireNotNull(prepGame("shahtester", entry.copy(
            pgn = entry.pgn?.replace(Regex("\\{\\[%clk [^}]+}"), ""),
        )))
        assertNull(clockHabit(listOf(noClock), 1..10))
    }

    @Test fun requiresJudgementAndDistinguishesYourErrorsFromYourOpponents() {
        val base = Variation(0, Position.START_FEN, emptyList(), 0)
        val line = games.first().moves.take(2).fold(base) { state, move -> requireNotNull(state.play(move)) }
        val moves = line.model.pathMoves()
        assertNull(firstOpponentError(moves, Side.WHITE))
        assertNull(firstOpponentError(moves, Side.BLACK))
        val graded = moves.map { it.copy(label = MoveLabel.MISTAKE) }
        assertEquals("g8f6", firstOpponentError(graded, Side.WHITE)?.value?.uci)
        assertEquals("d2d4", firstOpponentError(graded, Side.BLACK)?.value?.uci)
    }

    @Test fun savedNamesDecodeDeduplicatesAndSkipsInvalidLines() {
        assertEquals(listOf("hikaru", "annacramling"),
            decodeSavedOpponents("  HIKARU\r\n??\nHikaru\n\nannacramling"))
        assertTrue(decodeSavedOpponents(null).isEmpty())
    }

    @Test fun prepVariationRejectsWrongColourAndConsecutiveSameColourMoves() {
        val root = Variation(0, Position.START_FEN, emptyList(), 0)
        // White to move: Black's move is rejected.
        assertNull(root.play("e7e5"))

        val afterD4 = requireNotNull(root.play("d2d4"))
        // Black to move: second consecutive White move is rejected.
        assertNull(afterD4.play("c2c4"))

        val afterNf6 = requireNotNull(afterD4.play("g8f6"))
        // White to move: second consecutive Black move is rejected.
        assertNull(afterNf6.play("d7d5"))
        assertTrue(afterNf6.moves.none { it.passed })
    }
}
