package io.miro.shah.core.designsystem.board

import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import io.miro.shah.core.chess.Piece
import io.miro.shah.core.chess.PieceKind
import io.miro.shah.core.chess.Side
import io.miro.shah.core.designsystem.R
import androidx.compose.ui.graphics.Canvas as ComposeCanvas

/**
 * Bundled piece sets (licences in `third_party/pieces/`). Both are GPL-2.0-or-later, compatible with
 * Shah's GPL-3.0-or-later. Stored id is [id] (Settings › Board › Pieces).
 */
enum class PieceSet(val id: String) {
    /** Colin M.L. Burnett. Default (BOARD.md §2.1). */
    Cburnett("cburnett"),
    /** Armando Hernandez Marroquin. */
    Merida("merida");

    @DrawableRes
    fun drawable(piece: Piece): Int = when (this) {
        Cburnett -> when (piece.side) {
            Side.WHITE -> when (piece.kind) {
                PieceKind.KING -> R.drawable.piece_cburnett_wk
                PieceKind.QUEEN -> R.drawable.piece_cburnett_wq
                PieceKind.ROOK -> R.drawable.piece_cburnett_wr
                PieceKind.BISHOP -> R.drawable.piece_cburnett_wb
                PieceKind.KNIGHT -> R.drawable.piece_cburnett_wn
                PieceKind.PAWN -> R.drawable.piece_cburnett_wp
            }
            Side.BLACK -> when (piece.kind) {
                PieceKind.KING -> R.drawable.piece_cburnett_bk
                PieceKind.QUEEN -> R.drawable.piece_cburnett_bq
                PieceKind.ROOK -> R.drawable.piece_cburnett_br
                PieceKind.BISHOP -> R.drawable.piece_cburnett_bb
                PieceKind.KNIGHT -> R.drawable.piece_cburnett_bn
                PieceKind.PAWN -> R.drawable.piece_cburnett_bp
            }
        }
        Merida -> when (piece.side) {
            Side.WHITE -> when (piece.kind) {
                PieceKind.KING -> R.drawable.piece_merida_wk
                PieceKind.QUEEN -> R.drawable.piece_merida_wq
                PieceKind.ROOK -> R.drawable.piece_merida_wr
                PieceKind.BISHOP -> R.drawable.piece_merida_wb
                PieceKind.KNIGHT -> R.drawable.piece_merida_wn
                PieceKind.PAWN -> R.drawable.piece_merida_wp
            }
            Side.BLACK -> when (piece.kind) {
                PieceKind.KING -> R.drawable.piece_merida_bk
                PieceKind.QUEEN -> R.drawable.piece_merida_bq
                PieceKind.ROOK -> R.drawable.piece_merida_br
                PieceKind.BISHOP -> R.drawable.piece_merida_bb
                PieceKind.KNIGHT -> R.drawable.piece_merida_bn
                PieceKind.PAWN -> R.drawable.piece_merida_bp
            }
        }
    }

    companion object {
        val Default = Cburnett
        fun byId(id: String?): PieceSet = entries.firstOrNull { it.id == id } ?: Default

        /** The 12 pieces in a fixed order (index = [indexOf]). */
        val AllPieces: List<Piece> = Side.entries.flatMap { s -> PieceKind.entries.map { k -> Piece(s, k) } }
        fun indexOf(piece: Piece): Int = piece.side.ordinal * 6 + piece.kind.ordinal
    }
}

/** Vector painters for the 12 pieces of a set (crisp at any size; used for the lifted piece and small glyphs). */
@Immutable
class PiecePainters internal constructor(private val painters: List<Painter>) {
    operator fun get(piece: Piece): Painter = painters[PieceSet.indexOf(piece)]
}

@Composable
fun rememberPiecePainters(set: PieceSet): PiecePainters {
    // Fixed-size loop: always 12 composable calls in the same order, so this is composition-safe.
    val painters = PieceSet.AllPieces.map { piece ->
        rememberVectorPainter(ImageVector.vectorResource(set.drawable(piece)))
    }
    return remember(set, *painters.toTypedArray()) { PiecePainters(painters) }
}

/**
 * Pieces rasterised once per square size (BOARD.md §9: 12 bitmaps per set and size), so drawing the
 * board each frame is 32 bitmap blits at most, no vector work.
 */
@Immutable
class PieceBitmaps internal constructor(val sizePx: Int, private val bitmaps: List<ImageBitmap>) {
    operator fun get(piece: Piece): ImageBitmap = bitmaps[PieceSet.indexOf(piece)]
}

internal fun rasterizePieces(painters: PiecePainters, sizePx: Int, density: Density): PieceBitmaps {
    val px = sizePx.coerceAtLeast(1)
    val scope = CanvasDrawScope()
    val bitmaps = PieceSet.AllPieces.map { piece ->
        val bmp = ImageBitmap(px, px)
        scope.draw(density, LayoutDirection.Ltr, ComposeCanvas(bmp), Size(px.toFloat(), px.toFloat())) {
            with(painters[piece]) { draw(size) }
        }
        bmp
    }
    return PieceBitmaps(px, bitmaps)
}
