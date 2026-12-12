package io.miro.shah.feature.share

import io.miro.shah.core.chess.GameResult
import io.miro.shah.core.chess.Pgn
import io.miro.shah.core.chess.PgnReadResult
import io.miro.shah.core.chess.PieceKind
import io.miro.shah.core.chess.Side
import io.miro.shah.core.chess.Squares
import io.miro.shah.core.data.GameDetail
import io.miro.shah.core.data.db.GameEntity
import io.miro.shah.core.data.db.GameOrigin
import io.miro.shah.core.data.learning.MasterGameCatalog
import io.miro.shah.feature.mastergames.MasterGameStudyUi
import io.miro.shah.R
import io.miro.shah.feature.review.MomentReason
import io.miro.shah.feature.review.MoveLabel
import io.miro.shah.feature.review.ReviewBuild
import io.miro.shah.feature.review.ReviewBuilder
import io.miro.shah.feature.review.ReviewMoment
import io.miro.shah.navigation.ShellRoutes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class ShareMomentTest {
    private val imported = """
        [White "private-handle"]
        [Link "https://example.invalid/private-link"]
        [Custom "private-tag"]
        [Result "1-0"]

        1. e4 {private-note [%custom private-command]} (1. d4 {private-variation}) e5 2. Nf3 1-0
    """.trimIndent()
    private val review = reviewOf(imported)

    @Test fun exportsCleanLegalFullAndPartialMainLines() {
        val moment = review.shareMoment(2, Side.WHITE)
        val full = moment.pgn(upToMoment = false)
        val partial = moment.pgn(upToMoment = true)
        assertFalse(full.contains("private-"))
        assertFalse(partial.contains("private-"))
        assertEquals(0, parse(full).moves[0].variations.size)
        assertEquals(listOf("e4", "e5", "Nf3"), parse(full).sanMoves)
        assertEquals(GameResult.WHITE_WINS, parse(full).result)
        assertEquals(listOf("e4", "e5"), parse(partial).sanMoves)
        assertEquals(GameResult.UNFINISHED, parse(partial).result)
        assertEquals(moment.frame.fen, parse(partial).finalPosition.fen)
    }

    @Test fun partialExportKeepsCanonicalBlackToMoveSetup() {
        val setup = reviewOf("""
            [SetUp "1"]
            [FEN "4k3/7p/8/8/8/8/P7/4K3 b - - 0 24"]
            [Result "*"]

            24... h5 25. a4 *
        """.trimIndent())
        val moment = setup.shareMoment(1, Side.BLACK)
        val partial = parse(moment.pgn(upToMoment = true))
        assertEquals(Side.BLACK, partial.start.sideToMove)
        assertEquals(24, partial.start.fullmoveNumber)
        assertEquals(listOf("h7h5"), partial.uciMoves)
        assertEquals(moment.frame.fen, partial.finalPosition.fen)
    }

    @Test fun boardRotatesWithoutMovingTheHighlightsToDifferentSquares() {
        val white = review.shareMoment(1, Side.WHITE).frame.squares()
        val black = review.shareMoment(1, Side.BLACK).frame.squares()
        val e2 = Squares.sq("e2")
        val e4 = Squares.sq("e4")
        assertEquals(Squares.sq("a8"), white.first().square)
        assertEquals(Squares.sq("h1"), black.first().square)
        assertEquals(white.reversed(), black)
        assertEquals(setOf(e2, e4), black.filter { it.highlighted }.map { it.square }.toSet())
        assertEquals(PieceKind.PAWN, white.single { it.square == e4 }.piece?.kind)
    }

    @Test fun decisiveMoveMatchesReviewOwnerErrorBeforeOtherMoments() {
        val reason = MomentReason.entries.first()
        val moments = listOf(
            ReviewMoment(1, 1, Side.WHITE, MoveLabel.BEST, reason, mine = true),
            ReviewMoment(2, 2, Side.BLACK, MoveLabel.BLUNDER, reason, mine = false),
            ReviewMoment(3, 3, Side.WHITE, MoveLabel.MISTAKE, reason, mine = true),
        )
        assertEquals(3, decisivePly(review.copy(moments = moments)))
        assertEquals(1, decisivePly(review.copy(moments = moments.take(2))))
        assertEquals(3, decisivePly(review))
    }

    @Test fun masterExportUsesTheCuratedBoardAndPublicPlayerNames() {
        val master = MasterGameCatalog.ALL.first()
        val game = io.miro.shah.core.chess.Game.fromUci(master.movesUci)
        val ply = master.keyMoments.first().ply
        val state = MasterGameStudyUi.Ready(master, game.positions(), game.sanMoves, ply, Side.WHITE)
        val share = state.shareMoment()
        assertEquals(R.string.share_master_key_move, share.frame.verdictRes)
        assertEquals(game.moves[ply - 1].move, share.frame.lastMove)
        val partial = parse(share.pgn(upToMoment = true))
        assertEquals(master.white, partial.white)
        assertEquals(share.frame.fen, partial.finalPosition.fen)
        assertEquals(GameResult.WHITE_WINS, parse(share.pgn(upToMoment = false)).result)
    }

    @Test fun widgetGameLinkOpensReviewAtItsPly() {
        assertEquals(
            ShellRoutes.review("archive:game/42", 2),
            ShellRoutes.externalRoute("shah://game/archive%3Agame%2F42?ply=2"),
        )
    }

    private fun parse(text: String) = (Pgn.read(text, allowUnfinished = true).single() as PgnReadResult.Ok).game

    private fun reviewOf(text: String) = (ReviewBuilder.build(GameDetail(
        GameEntity(key = "fixture", origin = GameOrigin.CHESSCOM_SYNC, pgn = text, myColor = "white",
            createdAt = 0, updatedAt = 0),
        emptyList(), emptyMap(), emptyMap(), null,
    )) as ReviewBuild.Ok).game
}
