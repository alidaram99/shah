package io.miro.shah.core.designsystem.board

import androidx.compose.ui.geometry.Offset
import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.PieceKind
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.chess.Squares.sq
import io.miro.shah.core.chess.Rules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChessBoardStateTest {
    private val start = Position.START
    private val legal = legalMovesOf(start)
    private val both = BoardInteraction()

    private fun state(p: Position = start, clock: () -> Long = { 0L }) =
        ChessBoardState(BoardPosition.fromPosition(p), clockMs = clock)

    @Test fun tapSelectsThenMoves() {
        val s = state()
        assertEquals(BoardTapOutcome.Selected(sq("e2")), s.tap(sq("e2"), both, legal))
        assertEquals(sq("e2"), s.selected)
        val out = s.tap(sq("e4"), both, legal)
        assertEquals(BoardTapOutcome.Moved(Move.parse("e2e4")!!, capture = false), out)
        assertNull(s.selected)
    }

    @Test fun tapSamePieceClearsAndOwnPieceSwitches() {
        val s = state()
        s.tap(sq("e2"), both, legal)
        assertEquals(BoardTapOutcome.Selected(sq("g1")), s.tap(sq("g1"), both, legal))
        assertEquals(BoardTapOutcome.Cleared, s.tap(sq("g1"), both, legal))
        assertNull(s.selected)
    }

    @Test fun illegalTargetRejectsAndClears() {
        val s = state()
        s.tap(sq("e2"), both, legal)
        assertEquals(BoardTapOutcome.Rejected, s.tap(sq("e5"), both, legal))
        assertNull(s.selected)
    }

    @Test fun piecesWithoutMovesOrOfTheWrongSideAreNotSelectable() {
        val s = state()
        assertEquals(BoardTapOutcome.Ignored, s.tap(sq("a1"), both, legal)) // rook has no moves
        assertEquals(BoardTapOutcome.Ignored, s.tap(sq("e7"), both, legal)) // black, not its turn
        assertEquals(BoardTapOutcome.Ignored, s.tap(sq("e2"), BoardInteraction.ReadOnly, legal))
        assertEquals(BoardTapOutcome.Ignored, s.tap(sq("e2"), BoardInteraction(movableSides = setOf(Side.BLACK)), legal))
    }

    @Test fun promotionAsksForAPiece() {
        val p = Position.fromFen("4k3/1P6/8/8/8/8/8/4K3 w - - 0 1")
        val s = state(p)
        val l = legalMovesOf(p)
        s.tap(sq("b7"), both, l)
        assertEquals(BoardTapOutcome.PromotionRequested(sq("b7"), sq("b8")), s.tap(sq("b8"), both, l))
        assertNotNull(s.pendingPromotion)
        assertEquals(BoardTapOutcome.Moved(Move.parse("b7b8n")!!, false), s.choosePromotion(PieceKind.KNIGHT))
        assertNull(s.pendingPromotion)
    }

    @Test fun promotionCanBeCancelled() {
        val p = Position.fromFen("4k3/1P6/8/8/8/8/8/4K3 w - - 0 1")
        val s = state(p)
        val l = legalMovesOf(p)
        s.tap(sq("b7"), both, l); s.tap(sq("b8"), both, l)
        assertEquals(BoardTapOutcome.Cleared, s.choosePromotion(null))
        assertNull(s.pendingPromotion)
    }

    @Test fun dragDropOnLegalSquareSettlesFromTheDropPoint() {
        val s = state()
        assertTrue(s.startDrag(sq("g1"), both, legal, Offset(10f, 10f)))
        val drop = Offset(5.1f, 2.2f)
        val out = s.endDrag(sq("f3"), drop, legal)
        assertEquals(BoardTapOutcome.Moved(Move.parse("g1f3")!!, false), out)
        // Owner answers: the transition starts at the drop point and uses the 90 ms settle.
        s.setPosition(start.play("g1f3"), Move.parse("g1f3"))
        assertEquals(BoardAnimation.UserDrag.durationMs, s.transitionMs)
        assertEquals(drop, s.transition.motions.single().from)
        assertEquals(0f, s.moveProgress)
    }

    @Test fun dragDropOffBoardOrIllegalSpringsBack() {
        val s = state()
        s.startDrag(sq("g1"), both, legal, Offset.Zero)
        assertEquals(BoardTapOutcome.Rejected, s.endDrag(null, Offset(9f, 3f), legal))
        assertEquals(sq("g1"), s.returning!!.square)
        s.startDrag(sq("g1"), both, legal, Offset.Zero)
        assertEquals(BoardTapOutcome.Rejected, s.endDrag(sq("g3"), Offset(6f, 2f), legal))
    }

    @Test fun dropOnOriginKeepsSelection() {
        val s = state()
        s.startDrag(sq("e2"), both, legal, Offset.Zero)
        assertEquals(BoardTapOutcome.Selected(sq("e2")), s.endDrag(sq("e2"), Offset(4f, 1f), legal))
        assertEquals(sq("e2"), s.selected)
    }

    @Test fun opponentMovesUseTheSlowerTiming() {
        val s = state()
        s.setPosition(start.play("e2e4"), Move.parse("e2e4"))
        assertEquals(BoardAnimation.Opponent.durationMs, s.transitionMs)
        assertEquals(Move.parse("e2e4"), s.lastMove)
    }

    @Test fun fastReviewStepsBecomeInstant() {
        var now = 1_000L
        val s = state(clock = { now })
        val p1 = start.play("e2e4")
        val p2 = p1.play("e7e5")
        s.setPosition(p1, Move.parse("e2e4"), BoardAnimation.ReviewStep)
        assertEquals(BoardAnimation.ReviewStep.durationMs, s.transitionMs)
        now += 100 // < 180 ms: scrubbing
        s.setPosition(p2, Move.parse("e7e5"), BoardAnimation.ReviewStep)
        assertEquals(0, s.transitionMs)
        assertEquals(1f, s.moveProgress)
        now += 500
        s.setPosition(p1, Move.parse("e2e4"), BoardAnimation.ReviewStep)
        assertEquals(BoardAnimation.ReviewStep.durationMs, s.transitionMs)
    }

    @Test fun reduceMotionMakesEverythingInstant() {
        val s = state()
        s.reduceMotion = true
        s.setPosition(start.play("e2e4"), Move.parse("e2e4"))
        assertEquals(1f, s.moveProgress)
        s.flip()
        assertEquals(1f, s.flipProgress)
    }

    @Test fun flipAnimatesAndChangesOrientation() {
        val s = state()
        s.flip()
        assertEquals(Side.BLACK, s.orientation)
        assertEquals(0f, s.flipProgress)
    }

    @Test fun userArrowsToggle() {
        val s = state()
        s.toggleUserArrow(sq("e2"), sq("e4"))
        s.toggleUserArrow(sq("d4"), sq("d4"))
        assertEquals(1, s.userArrows.size)
        assertEquals(1, s.userCircles.size)
        s.toggleUserArrow(sq("e2"), sq("e4"))
        assertTrue(s.userArrows.isEmpty())
        s.clearUserArrows()
        assertTrue(s.userCircles.isEmpty())
    }

    @Test fun abandonedDragMoveReturnsThePiece() {
        val s = state()
        s.startDrag(sq("g1"), both, legal, Offset.Zero)
        s.endDrag(sq("f3"), Offset(5f, 2f), legal)
        s.abandonPendingMove()
        assertEquals(sq("g1"), s.returning!!.square)
    }

    @Test fun outOfTurnPiecesAreRejectedEvenWhenLegalProviderSuppliesBothColours() {
        val passed = Rules.nullMove(start)!!
        val permissiveLegal: LegalMoveProvider = { from ->
            (start.legalMoves() + passed.legalMoves()).filter { it.from == from }
        }
        val s = state(start) // White to move

        // Default BoardInteraction has allowOutOfTurn = false: Black piece cannot be picked up, tapped, or dragged.
        assertFalse(both.allowOutOfTurn)
        assertFalse(s.canPickUp(sq("e7"), both, permissiveLegal))
        assertEquals(BoardTapOutcome.Ignored, s.tap(sq("e7"), both, permissiveLegal))
        assertFalse(s.startDrag(sq("e7"), both, permissiveLegal, Offset.Zero))

        // Even with movableSides = BLACK only, Black still cannot move on White's turn unless allowOutOfTurn = true.
        val blackOnly = BoardInteraction(movableSides = setOf(Side.BLACK))
        assertFalse(s.canPickUp(sq("e7"), blackOnly, permissiveLegal))
        assertEquals(BoardTapOutcome.Ignored, s.tap(sq("e7"), blackOnly, permissiveLegal))
        assertFalse(s.startDrag(sq("e7"), blackOnly, permissiveLegal, Offset.Zero))

        // After White plays 1. e4, it is Black's turn: White cannot play a second consecutive move.
        val afterE4 = start.play("e2e4")
        val afterE4Permissive: LegalMoveProvider = { from ->
            (afterE4.legalMoves() + Rules.nullMove(afterE4)!!.legalMoves()).filter { it.from == from }
        }
        s.setPosition(afterE4, Move.parse("e2e4"))
        assertFalse(s.canPickUp(sq("d2"), both, afterE4Permissive))
        assertEquals(BoardTapOutcome.Ignored, s.tap(sq("d2"), both, afterE4Permissive))
        assertFalse(s.startDrag(sq("d2"), both, afterE4Permissive, Offset.Zero))
        assertTrue(s.canPickUp(sq("e7"), both, afterE4Permissive))

        // Explicit opt-in allowOutOfTurn = true permits selecting/moving the non-side-to-move piece.
        val optIn = BoardInteraction(movableSides = setOf(Side.WHITE, Side.BLACK), allowOutOfTurn = true)
        assertTrue(s.canPickUp(sq("d2"), optIn, afterE4Permissive))
        assertEquals(BoardTapOutcome.Selected(sq("d2")), s.tap(sq("d2"), optIn, afterE4Permissive))
        assertEquals(BoardTapOutcome.Moved(Move.parse("d2d4")!!, false), s.tap(sq("d4"), optIn, afterE4Permissive))
    }

    @Test fun tapDragAndPromotionCannotBypassSideToMoveIfInteractionTightens() {
        val p = Position.fromFen("4k3/1P6/8/8/8/8/8/4K3 w - - 0 1")
        val l = legalMovesOf(p)
        val s = state(p)

        // Selection cleared and rejected if movableSides no longer permits the selected piece.
        assertEquals(BoardTapOutcome.Selected(sq("b7")), s.tap(sq("b7"), both, l))
        assertEquals(BoardTapOutcome.Ignored, s.tap(sq("b8"), BoardInteraction.ReadOnly, l))
        assertNull(s.selected)

        // Drag rejected at drop if interaction no longer permits the dragged piece.
        assertTrue(s.startDrag(sq("b7"), both, l, Offset.Zero))
        assertEquals(BoardTapOutcome.Rejected, s.endDrag(sq("b8"), Offset(1f, 7f), l, BoardInteraction.ReadOnly))
        assertNull(s.pendingPromotion)

        // Promotion resolution rejected if interaction no longer permits the promoting piece.
        assertEquals(BoardTapOutcome.Selected(sq("b7")), s.tap(sq("b7"), both, l))
        assertEquals(BoardTapOutcome.PromotionRequested(sq("b7"), sq("b8")), s.tap(sq("b8"), both, l))
        assertEquals(BoardTapOutcome.Rejected, s.choosePromotion(PieceKind.QUEEN, BoardInteraction.ReadOnly))
        assertNull(s.pendingPromotion)
    }
}
