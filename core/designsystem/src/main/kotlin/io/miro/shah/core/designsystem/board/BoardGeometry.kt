package io.miro.shah.core.designsystem.board

import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.Offset
import io.miro.shah.core.chess.Side
import io.miro.shah.core.chess.Squares
import kotlin.math.floor

/**
 * Pixel geometry of the board. Pure (no Android types besides [Offset]) so it is JVM-testable.
 *
 * The board NEVER mirrors in RTL (BOARD.md §6, DESIGN-SYSTEM §10): this class deliberately takes
 * no layout direction. Only [orientation] (the explicit Flip control) changes where a square is.
 *
 * Squares are integer-pixel aligned: `squarePx = floor(boardPx / 8)`, and the remainder is centred
 * as transparent padding ([inset]) so there are no hairline seams (BOARD.md §1.4).
 */
@Immutable
data class BoardGeometry(val boardSizePx: Float, val orientation: Side = Side.WHITE) {
    val squarePx: Float = floor(boardSizePx / 8f).coerceAtLeast(0f)
    val inset: Float = floor((boardSizePx - squarePx * 8f) / 2f)
    val boardPx: Float get() = squarePx * 8f

    /** Column 0..7 from the left edge of the screen. */
    fun column(square: Int): Int = if (orientation == Side.WHITE) Squares.file(square) else 7 - Squares.file(square)

    /** Row 0..7 from the top edge of the screen. */
    fun row(square: Int): Int = if (orientation == Side.WHITE) 7 - Squares.rank(square) else Squares.rank(square)

    fun squareAtCell(column: Int, row: Int): Int =
        if (orientation == Side.WHITE) Squares.of(column, 7 - row) else Squares.of(7 - column, row)

    fun topLeft(square: Int): Offset = Offset(inset + column(square) * squarePx, inset + row(square) * squarePx)

    fun center(square: Int): Offset = topLeft(square) + Offset(squarePx / 2f, squarePx / 2f)

    /**
     * Pixel centre of a fractional board point given in **board units** (file, rank as floats, a1 centre =
     * (0,0)). Used for animations that start between squares (drag drop point).
     */
    fun centerOf(boardPoint: Offset): Offset {
        val col = if (orientation == Side.WHITE) boardPoint.x else 7f - boardPoint.x
        val row = if (orientation == Side.WHITE) 7f - boardPoint.y else boardPoint.y
        return Offset(inset + (col + 0.5f) * squarePx, inset + (row + 0.5f) * squarePx)
    }

    /** Inverse of [centerOf]: a pixel point to board units (file, rank floats). */
    fun boardPointOf(px: Offset): Offset {
        if (squarePx <= 0f) return Offset.Zero
        val col = (px.x - inset) / squarePx - 0.5f
        val row = (px.y - inset) / squarePx - 0.5f
        return if (orientation == Side.WHITE) Offset(col, 7f - row) else Offset(7f - col, row)
    }

    fun boardPointOf(square: Int): Offset = Offset(Squares.file(square).toFloat(), Squares.rank(square).toFloat())

    /** Hit test: the square under [px], or null when outside the 8×8 grid (including the inset padding). */
    fun squareAt(px: Offset): Int? {
        if (squarePx <= 0f) return null
        val x = px.x - inset
        val y = px.y - inset
        if (x < 0f || y < 0f || x >= boardPx || y >= boardPx) return null
        val col = (x / squarePx).toInt().coerceIn(0, 7)
        val row = (y / squarePx).toInt().coerceIn(0, 7)
        return squareAtCell(col, row)
    }

    fun isLightSquare(square: Int): Boolean = (Squares.file(square) + Squares.rank(square)) % 2 == 1

    /** Squares that carry a file label (bottom row on screen) and a rank label (left column on screen). */
    fun fileLabelSquares(): List<Int> = (0..7).map { col -> squareAtCell(col, 7) }
    fun rankLabelSquares(): List<Int> = (0..7).map { row -> squareAtCell(0, row) }
}
