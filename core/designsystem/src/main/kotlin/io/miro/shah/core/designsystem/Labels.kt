package io.miro.shah.core.designsystem

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.miro.shah.core.chess.Piece
import io.miro.shah.core.chess.PieceKind
import io.miro.shah.core.chess.Side
import io.miro.shah.core.chess.Squares

/** Unicode LTR isolate (U+2066 … U+2069): SAN, numbers, usernames inside RTL text (DESIGN-SYSTEM §10). */
fun ltrIsolate(text: String): String = "⁦$text⁩"

@get:StringRes
val MoveQuality.labelRes: Int
    get() = when (this) {
        MoveQuality.Brilliant -> R.string.move_quality_brilliant
        MoveQuality.Great -> R.string.move_quality_great
        MoveQuality.Best -> R.string.move_quality_best
        MoveQuality.Excellent -> R.string.move_quality_excellent
        MoveQuality.Good -> R.string.move_quality_good
        MoveQuality.Book -> R.string.move_quality_book
        MoveQuality.Inaccuracy -> R.string.move_quality_inaccuracy
        MoveQuality.Mistake -> R.string.move_quality_mistake
        MoveQuality.Miss -> R.string.move_quality_miss
        MoveQuality.Blunder -> R.string.move_quality_blunder
    }

@Composable
fun MoveQuality.label(): String = stringResource(labelRes)

@get:StringRes
val BoardTheme.labelRes: Int
    get() = when (id) {
        "walnut" -> R.string.board_theme_walnut
        "slate" -> R.string.board_theme_slate
        "contrast" -> R.string.board_theme_contrast
        else -> R.string.board_theme_lapis
    }

@get:StringRes
val ArrowKind.labelRes: Int?
    get() = when (this) {
        ArrowKind.Best -> R.string.arrow_best
        ArrowKind.Played -> R.string.arrow_played
        ArrowKind.Threat -> R.string.arrow_threat
        ArrowKind.Idea -> R.string.arrow_idea
        ArrowKind.User -> null
    }

@get:StringRes
val PieceKind.labelRes: Int
    get() = when (this) {
        PieceKind.KING -> R.string.piece_king
        PieceKind.QUEEN -> R.string.piece_queen
        PieceKind.ROOK -> R.string.piece_rook
        PieceKind.BISHOP -> R.string.piece_bishop
        PieceKind.KNIGHT -> R.string.piece_knight
        PieceKind.PAWN -> R.string.piece_pawn
    }

@get:StringRes
val Side.colorLabelRes: Int get() = if (this == Side.WHITE) R.string.color_white else R.string.color_black

@get:StringRes
val Side.nameRes: Int get() = if (this == Side.WHITE) R.string.side_white else R.string.side_black

/**
 * TalkBack label for a square: "e4, white knight" / «e4، حصان أبيض» (word order comes from the
 * string resource). The square name is always Latin (notation never translates).
 */
fun squareLabel(context: Context, square: Int, piece: Piece?): String {
    val name = Squares.name(square)
    return if (piece == null) context.getString(R.string.a11y_square_empty, name)
    else context.getString(
        R.string.a11y_square_piece,
        name,
        context.getString(piece.side.colorLabelRes),
        context.getString(piece.kind.labelRes),
    )
}

/** Polite live-region text after a move: "Black: knight takes e5, check". */
fun moveAnnouncement(context: Context, piece: Piece, to: Int, capture: Boolean, check: Boolean): String {
    val base = context.getString(
        if (capture) R.string.a11y_move_announce_capture else R.string.a11y_move_announce,
        context.getString(piece.side.nameRes),
        context.getString(piece.kind.labelRes),
        Squares.name(to),
    )
    return if (check) base + (if (isArabic(context)) "، " else ", ") + context.getString(R.string.a11y_check_suffix) else base
}

internal fun isArabic(context: Context): Boolean =
    context.resources.configuration.locales[0].language == "ar"
