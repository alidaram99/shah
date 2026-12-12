package io.miro.shah.core.designsystem.board

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.PieceKind
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.designsystem.ArrowKind
import io.miro.shah.core.designsystem.ShahMotion

/** Legal moves for the piece on a square (empty if none / not that side's turn). Usually `position.legalMoves().filter { it.from == sq }`. */
typealias LegalMoveProvider = (from: Int) -> List<Move>

/** Builds a [LegalMoveProvider] from a `:core:chess` [Position]. */
fun legalMovesOf(position: Position): LegalMoveProvider {
    val byFrom = position.legalMoves().groupBy { it.from }
    return { from -> byFrom[from].orEmpty() }
}

/** Outcome of a tap / keyboard activation / TalkBack click on a square. Drives haptics. */
sealed interface BoardTapOutcome {
    data class Selected(val square: Int) : BoardTapOutcome
    data object Cleared : BoardTapOutcome
    /** An illegal target with a selection: clears, Reject haptic, nothing else (BOARD.md §7.1). */
    data object Rejected : BoardTapOutcome
    data class Moved(val move: Move, val capture: Boolean) : BoardTapOutcome
    data class PromotionRequested(val from: Int, val to: Int) : BoardTapOutcome
    data object Ignored : BoardTapOutcome
}

/** A promotion waiting for the player's piece choice. The pawn is shown on [to] meanwhile. */
data class PromotionRequest(
    val from: Int,
    val to: Int,
    val side: Side,
    val options: List<Move>,
    internal val kind: BoardAnimation,
    internal val dropPoint: Offset?,
)

internal data class PendingUserMove(val move: Move, val kind: BoardAnimation, val dropPoint: Offset?)

/** Piece springing back to [square] from [from] (board units) after an illegal drop. */
internal data class ReturningPiece(val square: Int, val from: Offset)

/**
 * Hoisted state of [ChessBoard]. Owns what is on the board and the interaction state; it knows no
 * chess rules (legality is the [LegalMoveProvider] lambda).
 *
 * Flow: the board calls `onMove(move)`; the owner validates/applies it and calls [setPosition] with
 * the new position and `lastMove = move`. The board recognises its own pending move and animates it
 * as a user move (tap slide or drag settle). If the owner never answers, the piece returns after 600 ms.
 */
@Stable
class ChessBoardState(
    initial: BoardPosition,
    orientation: Side = Side.WHITE,
    lastMove: Move? = null,
    private val clockMs: () -> Long = { System.nanoTime() / 1_000_000L },
) {
    // A diagram can be replaced by the same squares with a full chess position for move speech.
    var position: BoardPosition by mutableStateOf(initial, referentialEqualityPolicy())
        private set
    var lastMove: Move? by mutableStateOf(lastMove)
        private set

    private var orientationState by mutableStateOf(orientation)

    /** Side shown at the bottom. Changing it animates the flip (300 ms; instant under reduce motion). */
    var orientation: Side
        get() = orientationState
        set(value) {
            if (value == orientationState) return
            orientationState = value
            flipProgress = if (reduceMotion) 1f else 0f
            flipId++
        }

    /** 0→1 while the board flips (square positions rotate 180°, pieces stay upright). */
    internal var flipProgress: Float by mutableFloatStateOf(1f)
    internal var flipId: Int by mutableIntStateOf(0)
        private set

    internal var spokenMove: SpokenBoardMove? by mutableStateOf(null)
        private set

    var selected: Int? by mutableStateOf(null)
        private set

    var pendingPromotion: PromotionRequest? by mutableStateOf(null)
        private set

    /** Arrows and rings drawn by the player (long-press). */
    val userArrows = mutableStateListOf<BoardArrow>()
    val userCircles = mutableStateListOf<BoardCircle>()

    /** Last accessibility announcement (polite live region). */
    var announcement: String? by mutableStateOf(null)
        internal set

    /** Hardware-keyboard / switch cursor (file/rank order, never mirrored). */
    var keyboardCursor: Int? by mutableStateOf(null)
        internal set

    // --- animation state; read only inside the draw phase so frames never recompose ---------
    internal var transition: PositionTransition by mutableStateOf(PositionTransition.None)
        private set
    internal var transitionId: Int by mutableIntStateOf(0)
        private set
    internal var transitionMs: Int by mutableIntStateOf(0)
        private set
    internal var moveProgress: Float by mutableFloatStateOf(1f)

    internal var reduceMotion: Boolean = false

    // --- drag ---------------------------------------------------------------------------------
    internal var dragFrom: Int? by mutableStateOf(null)
        private set
    /** Finger position in px (board-local). Read in draw only. */
    internal var dragPointer: Offset by mutableStateOf(Offset.Unspecified)
    internal var returning: ReturningPiece? by mutableStateOf(null)
    internal var returnProgress: Float by mutableFloatStateOf(1f)
    internal var returnId: Int by mutableIntStateOf(0)
        private set

    internal var pendingUserMove: PendingUserMove? by mutableStateOf(null)
        private set

    // --- arrows being drawn -------------------------------------------------------------------
    internal var arrowDraftFrom: Int? by mutableStateOf(null)
    internal var arrowDraftTo: Int? by mutableStateOf(null)

    // --- "your king would be in check" blink ---------------------------------------------------
    internal var blinkSquare: Int? by mutableStateOf(null)
    internal var blinkId: Int by mutableIntStateOf(0)
        private set

    private var lastReviewStepAt = Long.MIN_VALUE / 2

    /**
     * Shows [position]. [lastMove] gets the last-move tint and pins the animated piece. [animation]
     * is how a non-user change animates; a change that answers the board's own pending move is
     * always animated as that user move.
     */
    fun setPosition(
        position: BoardPosition,
        lastMove: Move? = null,
        animation: BoardAnimation = BoardAnimation.Opponent,
        announcement: String? = null,
    ) {
        val pending = pendingUserMove
        var anim = animation
        var drop: Offset? = null
        if (pending != null && lastMove == pending.move) {
            anim = pending.kind
            drop = pending.dropPoint
        }
        if (anim == BoardAnimation.ReviewStep) {
            val now = clockMs()
            if (now - lastReviewStepAt < ShahMotion.scrubThresholdMs) anim = BoardAnimation.None
            lastReviewStepAt = now
        }
        if (reduceMotion) anim = BoardAnimation.None
        val t = if (anim == BoardAnimation.None) PositionTransition.None
        else PositionTransition.between(this.position, position, lastMove, drop)
        spokenMove = if (announcement == null) {
            val before = this.position.chessPosition
            val after = position.chessPosition
            if (before != null && after != null && lastMove != null) SpokenBoardMove.between(before, after, lastMove)
            else null
        } else null
        this.position = position
        this.lastMove = lastMove
        transition = t
        transitionMs = anim.durationMs
        moveProgress = if (t.isEmpty || anim.durationMs == 0) 1f else 0f
        transitionId++
        pendingUserMove = null
        pendingPromotion = null
        selected = null
        dragFrom = null
        dragPointer = Offset.Unspecified
        this.announcement = announcement
    }

    /** Convenience: show a `:core:chess` position. */
    fun setPosition(
        position: Position,
        lastMove: Move? = null,
        animation: BoardAnimation = BoardAnimation.Opponent,
        announcement: String? = null,
    ) = setPosition(BoardPosition.fromPosition(position), lastMove, animation, announcement)

    fun flip() {
        orientation = orientation.opposite
    }

    fun clearSelection() {
        selected = null
    }

    fun clearUserArrows() {
        userArrows.clear()
        userCircles.clear()
    }

    /** Blink the check overlay twice on [kingSquare] — "Your king would be in check" (BOARD.md §7.1 #5). */
    fun blinkCheck(kingSquare: Int, announcement: String? = null) {
        blinkSquare = kingSquare
        blinkId++
        if (announcement != null) this.announcement = announcement
    }

    // -------------------------------------------------------------------------------------------
    // Interaction (internal; driven by ChessBoard's pointer/keyboard/semantics handlers)
    // -------------------------------------------------------------------------------------------

    internal fun canPickUp(square: Int, interaction: BoardInteraction, legal: LegalMoveProvider): Boolean {
        val piece = position[square] ?: return false
        return interaction.canMove(piece.side, position.sideToMove) && legal(square).isNotEmpty()
    }

    internal fun tap(square: Int, interaction: BoardInteraction, legal: LegalMoveProvider): BoardTapOutcome {
        if (pendingPromotion != null || pendingUserMove != null) return BoardTapOutcome.Ignored
        val sel = selected
        if (sel == null) {
            if (canPickUp(square, interaction, legal)) {
                selected = square
                return BoardTapOutcome.Selected(square)
            }
            return BoardTapOutcome.Ignored
        }
        val selPiece = position[sel]
        if (selPiece == null || !interaction.canMove(selPiece.side, position.sideToMove)) {
            selected = null
            if (canPickUp(square, interaction, legal)) {
                selected = square
                return BoardTapOutcome.Selected(square)
            }
            return BoardTapOutcome.Ignored
        }
        if (square == sel) {
            selected = null
            return BoardTapOutcome.Cleared
        }
        val candidates = legal(sel).filter { it.to == square }
        if (candidates.isNotEmpty()) return commit(sel, square, candidates, interaction, BoardAnimation.UserTap, null)
        val tapped = position[square]
        if (tapped != null && tapped.side == selPiece.side && canPickUp(square, interaction, legal)) {
            selected = square
            return BoardTapOutcome.Selected(square)
        }
        selected = null
        return BoardTapOutcome.Rejected
    }

    internal fun startDrag(square: Int, interaction: BoardInteraction, legal: LegalMoveProvider, pointerPx: Offset): Boolean {
        if (pendingPromotion != null || pendingUserMove != null) return false
        if (!canPickUp(square, interaction, legal)) return false
        selected = square
        dragFrom = square
        dragPointer = pointerPx
        return true
    }

    /**
     * Ends a drag. [target] is the square under the finger (null = off-board); [dropPoint] is the
     * lifted piece's centre in board units, where a legal move settles from.
     */
    internal fun endDrag(
        target: Int?,
        dropPoint: Offset,
        legal: LegalMoveProvider,
        interaction: BoardInteraction = BoardInteraction(),
    ): BoardTapOutcome {
        val from = dragFrom ?: return BoardTapOutcome.Ignored
        dragFrom = null
        dragPointer = Offset.Unspecified
        val fromPiece = position[from]
        if (fromPiece == null || !interaction.canMove(fromPiece.side, position.sideToMove)) {
            selected = null
            returning = ReturningPiece(from, dropPoint)
            returnProgress = if (reduceMotion) 1f else 0f
            returnId++
            return BoardTapOutcome.Rejected
        }
        if (target == from) {
            // Put back where it was: keep it selected so a tap can finish the move.
            return BoardTapOutcome.Selected(from)
        }
        val candidates = if (target != null) legal(from).filter { it.to == target } else emptyList()
        if (target != null && candidates.isNotEmpty()) return commit(from, target, candidates, interaction, BoardAnimation.UserDrag, dropPoint)
        selected = null
        returning = ReturningPiece(from, dropPoint)
        returnProgress = if (reduceMotion) 1f else 0f
        returnId++
        return BoardTapOutcome.Rejected
    }

    internal fun cancelDrag() {
        val from = dragFrom ?: return
        dragFrom = null
        dragPointer = Offset.Unspecified
        selected = from
    }

    private fun commit(
        from: Int,
        to: Int,
        candidates: List<Move>,
        interaction: BoardInteraction,
        kind: BoardAnimation,
        drop: Offset?,
    ): BoardTapOutcome {
        val mover = position[from]
        if (mover == null || !interaction.canMove(mover.side, position.sideToMove)) {
            selected = null
            return BoardTapOutcome.Rejected
        }
        val promos = candidates.filter { it.promotion != null }
        if (promos.isNotEmpty()) {
            pendingPromotion = PromotionRequest(from, to, mover.side, promos, kind, drop)
            selected = null
            return BoardTapOutcome.PromotionRequested(from, to)
        }
        val move = candidates.first()
        val capture = position[to] != null || (mover.kind == PieceKind.PAWN && (from % 8) != (to % 8))
        pendingUserMove = PendingUserMove(move, kind, drop)
        selected = null
        return BoardTapOutcome.Moved(move, capture)
    }

    /** Resolves the promotion picker. Null [kind] cancels (pawn returns). */
    internal fun choosePromotion(
        kind: PieceKind?,
        interaction: BoardInteraction = BoardInteraction(),
    ): BoardTapOutcome {
        val req = pendingPromotion ?: return BoardTapOutcome.Ignored
        pendingPromotion = null
        if (kind == null) return BoardTapOutcome.Cleared
        val mover = position[req.from]
        if (mover == null || !interaction.canMove(mover.side, position.sideToMove)) return BoardTapOutcome.Rejected
        val move = req.options.firstOrNull { it.promotion == kind } ?: return BoardTapOutcome.Cleared
        pendingUserMove = PendingUserMove(move, if (req.dropPoint != null) BoardAnimation.UserDrag else BoardAnimation.UserTap, null)
        return BoardTapOutcome.Moved(move, position[req.to] != null)
    }

    /** The owner did not answer a move: drop the pending state (the piece returns). */
    internal fun abandonPendingMove() {
        val p = pendingUserMove ?: return
        pendingUserMove = null
        if (p.dropPoint != null) {
            returning = ReturningPiece(p.move.from, p.dropPoint)
            returnProgress = if (reduceMotion) 1f else 0f
            returnId++
        }
    }

    internal fun toggleUserArrow(from: Int, to: Int) {
        if (from == to) {
            val c = BoardCircle(from, ArrowKind.User)
            if (!userCircles.remove(c)) userCircles += c
        } else {
            val a = BoardArrow(from, to, ArrowKind.User)
            if (!userArrows.remove(a)) userArrows += a
        }
    }
}

@Composable
fun rememberChessBoardState(
    position: BoardPosition = BoardPosition.Start,
    orientation: Side = Side.WHITE,
    lastMove: Move? = null,
): ChessBoardState = remember { ChessBoardState(position, orientation, lastMove) }
