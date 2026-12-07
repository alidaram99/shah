package io.miro.shah.core.designsystem.board

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Squares.sq
import io.miro.shah.core.designsystem.ShahTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Real pointer input on the real composable: RTL must not mirror hit-testing; tap and drag both move. */
@RunWith(AndroidJUnit4::class)
class BoardInstrumentedTest {
    @get:Rule val rule = createComposeRule()

    private fun setBoard(direction: LayoutDirection, state: ChessBoardState, moves: MutableList<Move>) {
        val p = Position.START
        rule.setContent {
            ShahTheme(darkTheme = false) {
                CompositionLocalProvider(LocalLayoutDirection provides direction) {
                    ChessBoard(
                        state, Modifier.size(320.dp).testTag("board"),
                        legalMoves = legalMovesOf(p), interaction = BoardInteraction(),
                        onMove = { moves += it; state.setPosition(p.play(it), it, BoardAnimation.None) },
                    )
                }
            }
        }
    }

    private fun center(file: Int, rankFromTop: Int, sizePx: Float) = Offset((file + 0.5f) * sizePx / 8f, (rankFromTop + 0.5f) * sizePx / 8f)

    @Test fun ltrTapSelectsAndMoves() = tapA2A4(LayoutDirection.Ltr)

    /** Same pixel taps in RTL hit the same squares: the board never mirrors. */
    @Test fun rtlTapSelectsAndMovesTheSameSquares() = tapA2A4(LayoutDirection.Rtl)

    private fun tapA2A4(dir: LayoutDirection) {
        val state = ChessBoardState(BoardPosition.Start)
        val moves = mutableListOf<Move>()
        setBoard(dir, state, moves)
        rule.onNodeWithTag("board").performTouchInput {
            click(center(0, 6, width.toFloat())) // a2 (left edge, second rank from the bottom)
        }
        rule.waitForIdle()
        assertEquals("$dir", sq("a2"), state.selected)
        rule.onNodeWithTag("board").performTouchInput { click(center(0, 4, width.toFloat())) } // a4
        rule.waitForIdle()
        assertEquals("$dir", listOf(Move.parse("a2a4")), moves)
    }

    /** While the board asks for a square: a tap (quick or held) reports it, a drag still moves, either layout. */
    @Test fun askingForASquareATapAnswersAndADragMoves() {
        val state = ChessBoardState(BoardPosition.Start)
        val moves = mutableListOf<Move>()
        val taps = mutableListOf<Int>()
        val p = Position.START
        rule.setContent {
            ShahTheme(darkTheme = false) {
                ChessBoard(
                    state, Modifier.size(320.dp).testTag("board"),
                    legalMoves = legalMovesOf(p), interaction = BoardInteraction(),
                    onMove = { moves += it }, onSquareTap = { taps += it },
                )
            }
        }
        val board = rule.onNodeWithTag("board")
        board.performTouchInput { click(center(0, 6, width.toFloat())) } // a2, a quick tap
        board.performTouchInput { down(center(6, 7, width.toFloat())); advanceEventTime(600); up() } // g1, held
        board.performTouchInput { // d2, wiggled past the slop and put back on its own square
            val s = width.toFloat()
            down(center(3, 6, s) - Offset(s / 20f, 0f)); moveTo(center(3, 6, s) + Offset(s / 20f, 0f)); up()
        }
        rule.waitForIdle()
        assertEquals(listOf(sq("a2"), sq("g1"), sq("d2")), taps)
        assertEquals(null, state.selected)
        assertEquals(emptyList<Move>(), moves)
        board.performTouchInput {
            val s = width.toFloat()
            down(center(6, 7, s)); moveTo(center(6, 6, s)); moveTo(center(5, 5, s)); up() // g1 → f3
        }
        rule.waitForIdle()
        assertEquals(listOf(Move.parse("g1f3")), moves)
        assertEquals("a drag is not a tap", 3, taps.size)
    }

    @Test fun dragAndDropMakesAMove() {
        val state = ChessBoardState(BoardPosition.Start)
        val moves = mutableListOf<Move>()
        setBoard(LayoutDirection.Rtl, state, moves)
        rule.onNodeWithTag("board").performTouchInput {
            val s = width.toFloat()
            down(center(6, 7, s)) // g1
            moveTo(center(6, 6, s)); moveTo(center(5, 5, s)) // past slop, towards f3
            up()
        }
        rule.waitForIdle()
        assertEquals(listOf(Move.parse("g1f3")), moves)
    }
}
