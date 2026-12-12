package io.miro.shah.core.designsystem.board

import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.Piece
import io.miro.shah.core.chess.PieceKind
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.chess.Squares
import kotlin.math.abs

internal object BoardSpeechNames {
    private val kinds = mapOf(
        PieceKind.KING to ("king" to "ملك"),
        PieceKind.QUEEN to ("queen" to "وزير"),
        PieceKind.ROOK to ("rook" to "رخ"),
        PieceKind.BISHOP to ("bishop" to "فيل"),
        PieceKind.KNIGHT to ("knight" to "حصان"),
        PieceKind.PAWN to ("pawn" to "بيدق"),
    )

    fun coordinate(square: Int, arabic: Boolean): String {
        val name = Squares.name(square)
        // Isolate algebraic notation in Arabic sentences, including lists of targets.
        return if (arabic) "\u2066$name\u2069" else name
    }

    fun kind(kind: PieceKind, arabic: Boolean): String {
        val names = kinds.getValue(kind)
        return if (arabic) names.second else names.first
    }

    fun piece(piece: Piece, arabic: Boolean): String {
        val kind = kind(piece.kind, arabic)
        val white = piece.side == Side.WHITE
        return if (arabic) {
            "$kind ${if (white) "أبيض" else "أسود"}"
        } else {
            "${if (white) "white" else "black"} $kind"
        }
    }
}

internal enum class BoardCastle { KingSide, QueenSide }

internal data class SpokenBoardMove(
    val piece: Piece,
    val to: Int,
    val capture: Boolean,
    val castle: BoardCastle?,
    val promotion: PieceKind?,
    val check: Boolean,
    val mate: Boolean,
) {
    companion object {
        /** Review can jump or rewind. Only announce a move that actually produced the new board. */
        fun between(before: Position, after: Position, move: Move): SpokenBoardMove? {
            if (!before.isLegal(move) || before.play(move).key != after.key) return null
            val piece = requireNotNull(before[move.from])
            val fileDelta = Squares.file(move.to) - Squares.file(move.from)
            val castle = if (piece.kind == PieceKind.KING && abs(fileDelta) == 2) {
                if (fileDelta > 0) BoardCastle.KingSide else BoardCastle.QueenSide
            } else null
            val capture = before[move.to] != null || (piece.kind == PieceKind.PAWN && fileDelta != 0)
            val check = after.inCheck
            return SpokenBoardMove(piece, move.to, capture, castle, move.promotion, check, check && after.isCheckmate)
        }
    }
}
