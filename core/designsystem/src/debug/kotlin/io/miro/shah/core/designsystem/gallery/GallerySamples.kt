package io.miro.shah.core.designsystem.gallery

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.tooling.preview.Preview
import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.Position
import io.miro.shah.core.designsystem.ArrowKind
import io.miro.shah.core.designsystem.BoardTheme
import io.miro.shah.core.designsystem.MoveQuality
import io.miro.shah.core.designsystem.ShahBoardThemes
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.board.BoardArrow
import io.miro.shah.core.designsystem.board.BoardBadge
import io.miro.shah.core.designsystem.board.BoardCircle
import io.miro.shah.core.designsystem.board.BoardDecorations
import io.miro.shah.core.designsystem.board.BoardPosition
import io.miro.shah.core.designsystem.board.ChessBoardState
import io.miro.shah.core.designsystem.board.legalMovesOf
import io.miro.shah.core.designsystem.components.Evaluation
import io.miro.shah.core.designsystem.components.MoveItem
import io.miro.shah.core.chess.Squares.sq

/**
 * Four previews per component: EN-LTR light/dark and AR-RTL light/dark (DESIGN-SYSTEM §10 "Testing").
 * Debug source set only.
 */
@Preview(name = "EN · light", locale = "en", showBackground = true, widthDp = 412)
@Preview(name = "EN · dark", locale = "en", uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true, widthDp = 412)
@Preview(name = "AR · light", locale = "ar", showBackground = true, widthDp = 412)
@Preview(name = "AR · dark", locale = "ar", uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true, widthDp = 412)
annotation class ShahPreviews

/** Theme + `bg` canvas for previews and renders. */
@Composable
fun GalleryTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    boardTheme: BoardTheme = ShahBoardThemes.Default,
    content: @Composable () -> Unit,
) {
    ShahTheme(darkTheme = darkTheme, boardTheme = boardTheme) {
        Box(Modifier.background(ShahTheme.colors.bg)) { content() }
    }
}

/** Sample copy in the current language (gallery only — product strings live in strings.xml). */
@Composable
@ReadOnlyComposable
fun t(en: String, ar: String): String = if (LocalConfiguration.current.locales[0].language == "ar") ar else en

object Samples {
    /** 1.e4 e5 2.Nf3 Nc6 3.Bc4 Nd4 4.Nxe5? — Black now has …Qg5. */
    val gameUci = listOf("e2e4", "e7e5", "g1f3", "b8c6", "f1c4", "c6d4", "f3e5")
    val gameSan = listOf("e4", "e5", "Nf3", "Nc6", "Bc4", "Nd4", "Nxe5")
    val qualities = listOf(MoveQuality.Book, MoveQuality.Book, MoveQuality.Best, MoveQuality.Best, MoveQuality.Good, MoveQuality.Inaccuracy, MoveQuality.Mistake)

    fun positionAfter(plies: Int): Position = gameUci.take(plies).fold(Position.START) { p, m -> p.play(m) }

    val moves: List<MoveItem> = gameSan.mapIndexed { i, s -> MoveItem(i + 1, s, qualities[i]) } +
        listOf(MoveItem(8, "Qg5", MoveQuality.Great), MoveItem(9, "Nxf7", MoveQuality.Blunder), MoveItem(10, "Qxg2", MoveQuality.Best), MoveItem(11, "Rf1", MoveQuality.Best), MoveItem(12, "Qxe4+", MoveQuality.Brilliant))

    val evals: List<Evaluation?> = listOf(30, 25, 35, 30, 20, 60, -150, -140, -620, -600, -610, -900).map { Evaluation.Cp(it) }

    /** Review state: mistake badge on e5, "your move" arrow, best arrow, the threat, an idea ring. */
    val reviewDecorations = BoardDecorations(
        arrows = listOf(
            BoardArrow(sq("f3"), sq("e5"), ArrowKind.Played),
            BoardArrow(sq("f3"), sq("d4"), ArrowKind.Best),
            BoardArrow(sq("d8"), sq("g5"), ArrowKind.Threat),
        ),
        circles = listOf(BoardCircle(sq("g2"), ArrowKind.Idea)),
        badge = BoardBadge(sq("e5"), MoveQuality.Mistake),
    )

    fun reviewState(): ChessBoardState {
        val p = positionAfter(7)
        return ChessBoardState(BoardPosition.fromPosition(p), lastMove = Move.parse("f3e5"))
    }

    /** White to move with the c4 bishop selected (legal dots + capture ring on f7). */
    fun selectedState(): ChessBoardState {
        val p = positionAfter(6)
        return ChessBoardState(BoardPosition.fromPosition(p), lastMove = Move.parse("c6d4")).also {
            it.tap(sq("c4"), io.miro.shah.core.designsystem.board.BoardInteraction(), legalMovesOf(p))
        }
    }

    /** Black king in check after Bxf7+. */
    fun checkState(): ChessBoardState {
        val p = Position.fromFen("r1bqkbnr/pppp1Bpp/8/4p3/3nP3/5N2/PPPP1PPP/RNBQK2R b KQkq - 0 4")
        return ChessBoardState(BoardPosition.fromPosition(p), lastMove = Move.parse("c4f7"))
    }

    /** Promotion picker open on b8. */
    fun promotionState(): ChessBoardState {
        val p = Position.fromFen("6k1/1P6/8/8/8/8/5PPP/6K1 w - - 0 1")
        val l = legalMovesOf(p)
        return ChessBoardState(BoardPosition.fromPosition(p)).also {
            val inter = io.miro.shah.core.designsystem.board.BoardInteraction()
            it.tap(sq("b7"), inter, l)
            it.tap(sq("b8"), inter, l)
        }
    }

    /** v1.1 board deltas: danger arrow, a short (1-square) arrow, an h8 badge clamped inside the board, and the f2 pulse. */
    val majlisDecorations = BoardDecorations(
        arrows = listOf(
            BoardArrow(sq("d4"), sq("f3"), ArrowKind.Danger),
            BoardArrow(sq("d7"), sq("d6"), ArrowKind.Best),
        ),
        badge = BoardBadge(sq("h8"), MoveQuality.Blunder),
        pulse = sq("f2"),
    )

    fun majlisBoardState(): ChessBoardState =
        ChessBoardState(BoardPosition.fromPosition(positionAfter(7)))

    /** Black at the bottom (flipped), with a brilliant badge. */
    fun flippedState(): ChessBoardState {
        val p = positionAfter(6)
        return ChessBoardState(BoardPosition.fromPosition(p), orientation = io.miro.shah.core.chess.Side.BLACK, lastMove = Move.parse("c6d4"))
    }
}
