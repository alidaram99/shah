package io.miro.shah.feature

import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Rules
import io.miro.shah.core.designsystem.board.LegalMoveProvider

/*
 * R15, shared by the lesson board and the review board: a piece of EITHER colour can be moved. A move of the side that
 * is not to move is played as if the turn were passed. There is no pass out of check, so then only the side in check
 * moves.
 */

/** Every move the board accepts: the side to move's, and the other colour's as if the turn were passed. */
fun anyColourMoves(p: Position): List<Move> = p.legalMoves() + Rules.nullMove(p)?.legalMoves().orEmpty()

/** [anyColourMoves] by starting square, for the board. */
fun anyColourProvider(p: Position): LegalMoveProvider {
    val byFrom = anyColourMoves(p).groupBy { it.from }
    return { from -> byFrom[from].orEmpty() }
}

/** [move] and the position it is played [from]: [passed] = the turn was passed to make it possible. */
data class AnyColourMove(val from: Position, val move: Move, val passed: Boolean)

/** Where [uci] is played from when the board shows [here]; null when it is legal for neither colour. */
fun anyColourMove(here: Position, uci: String): AnyColourMove? {
    val move = Move.parse(uci) ?: return null
    if (here.isLegal(move)) return AnyColourMove(here, move, passed = false)
    val passed = Rules.nullMove(here)?.takeIf { it.isLegal(move) } ?: return null
    return AnyColourMove(passed, move, passed = true)
}
