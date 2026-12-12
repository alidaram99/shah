package io.miro.shah.core.designsystem.board

import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.Piece
import io.miro.shah.core.chess.PieceKind
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import org.junit.Assert.*
import org.junit.Test

class BoardSpeechTest {
    @Test fun allCoordinatesKeepCanonicalFileAndRankInBothLanguages() {
        val expected = ('1'..'8').flatMap { rank -> ('a'..'h').map { file -> "$file$rank" } }
        for ((index, square) in expected.withIndex()) {
            assertEquals(square, BoardSpeechNames.coordinate(index, arabic = false))
            assertEquals("\u2066$square\u2069", BoardSpeechNames.coordinate(index, arabic = true))
        }
    }

    @Test fun flippedVisualTraversalStillNamesTheActualSquares() {
        for (side in Side.entries) {
            val geometry = BoardGeometry(321f, side)
            val traversal = (0..7).flatMap { row ->
                (0..7).map { column -> BoardSpeechNames.coordinate(geometry.squareAtCell(column, row), true) }
            }
            val whiteOrder = ('8' downTo '1').flatMap { rank -> ('a'..'h').map { file -> "\u2066$file$rank\u2069" } }
            assertEquals(if (side == Side.WHITE) whiteOrder else whiteOrder.reversed(), traversal)
        }
    }

    @Test fun aCaptureIsSpokenWithMotionDisabled() {
        val before = Position.START.play("e2e4").play("d7d5")
        val move = requireNotNull(Move.parse("e4d5"))
        val state = ChessBoardState(requireNotNull(BoardPosition.fromFen(before.fen)))
        state.setPosition(before)
        state.reduceMotion = true
        state.setPosition(before.play(move), move)
        assertTrue(requireNotNull(state.spokenMove).capture)
        state.setPosition(before, lastMove = move)
        assertNull(state.spokenMove)
    }

    @Test fun allColoredPiecesHaveNamesInBothLanguages() {
        val names = mapOf(
            PieceKind.KING to ("king" to "ملك"),
            PieceKind.QUEEN to ("queen" to "وزير"),
            PieceKind.ROOK to ("rook" to "رخ"),
            PieceKind.BISHOP to ("bishop" to "فيل"),
            PieceKind.KNIGHT to ("knight" to "حصان"),
            PieceKind.PAWN to ("pawn" to "بيدق"),
        )
        for ((kind, name) in names) {
            assertEquals("white ${name.first}", BoardSpeechNames.piece(Piece(Side.WHITE, kind), false))
            assertEquals("black ${name.first}", BoardSpeechNames.piece(Piece(Side.BLACK, kind), false))
            assertEquals("${name.second} أبيض", BoardSpeechNames.piece(Piece(Side.WHITE, kind), true))
            assertEquals("${name.second} أسود", BoardSpeechNames.piece(Piece(Side.BLACK, kind), true))
        }
    }

    @Test fun castlingCapturesPromotionAndMateComeFromChessPositions() {
        val castle = Position.fromFen("r3k2r/8/8/8/8/8/8/R3K2R w KQkq - 0 1")
        assertEquals(BoardCastle.KingSide, spoken(castle, "e1g1").castle)
        assertEquals(BoardCastle.QueenSide, spoken(castle, "e1c1").castle)
        val ep = Position.START.play("e2e4").play("a7a6").play("e4e5").play("d7d5")
        assertTrue(spoken(ep, "e5d6").capture)
        val promotion = Position.fromFen("1r5k/P7/8/8/8/8/8/7K w - - 0 1")
        val promoted = spoken(promotion, "a7b8q")
        assertTrue(promoted.capture)
        assertEquals(PieceKind.QUEEN, promoted.promotion)
        assertTrue(promoted.check)
        assertFalse(promoted.mate)
        val foolsMate = Position.START.play("f2f3").play("e7e5").play("g2g4")
        assertTrue(spoken(foolsMate, "d8h4").mate)
    }

    @Test fun reviewJumpsAndRewindsDoNotAnnounceAForwardMove() {
        val start = Position.START
        val after = start.play("g1f3")
        val move = requireNotNull(Move.parse("g1f3"))
        assertNull(SpokenBoardMove.between(after, start, move))
        assertNull(SpokenBoardMove.between(start, after.play("d7d5"), move))
    }

    private fun spoken(before: Position, uci: String): SpokenBoardMove {
        val move = requireNotNull(Move.parse(uci))
        return requireNotNull(SpokenBoardMove.between(before, before.play(move), move))
    }
}
