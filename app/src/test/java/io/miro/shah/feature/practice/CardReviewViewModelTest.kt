package io.miro.shah.feature.practice

import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.data.db.CardKind
import io.miro.shah.core.data.db.PuzzleEntity
import io.miro.shah.core.data.db.Rating
import io.miro.shah.core.data.db.ReviewCardEntity
import io.miro.shah.core.data.db.ReviewLogEntity
import io.miro.shah.core.data.learning.ScheduleResult
import io.miro.shah.feature.MainDispatcherRule
import io.miro.shah.feature.today.MomentKey
import io.miro.shah.feature.today.TrainingMoment
import java.time.ZoneId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** «راجع مواضعك»: FSRS spacing stays, but there is no daily set and "review ahead" is always possible. */
@OptIn(ExperimentalCoroutinesApi::class)
class CardReviewViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    private val now = 1_000_000L
    private val day = 86_400_000L

    @Test fun servesEveryDuePositionWithoutACap() = runTest {
        // 25 due positions: more than the old session cap (4) and more than one fetch batch (20).
        val port = FakePort((1..25).map { card(it.toLong(), due = now - it) })
        val vm = CardReviewViewModel(port, judge = null, undoDelayMs = 0, replyDelayMs = 0, snackMs = 1)
        advanceUntilIdle()
        repeat(25) {
            assertEquals(CardReviewPhase.SOLVING, vm.state.value.phase)
            vm.onMove("e2e4"); advanceUntilIdle()
            assertEquals(CardReviewPhase.FOUND, vm.state.value.phase)
            vm.rate(Rating.GOOD); advanceUntilIdle()
        }
        assertEquals(25, port.reviewed.size)
        assertEquals(25, vm.state.value.count)
        assertEquals(CardReviewPhase.CAUGHT_UP, vm.state.value.phase)
    }

    @Test fun reviewAheadIsAlwaysOfferedWhenNothingIsDue() = runTest {
        val port = FakePort(listOf(card(1, due = now + 3 * day), card(2, due = now + 9 * day)))
        val vm = CardReviewViewModel(port, judge = null, undoDelayMs = 0, replyDelayMs = 0, snackMs = 1)
        advanceUntilIdle()
        assertEquals(CardReviewPhase.CAUGHT_UP, vm.state.value.phase)
        assertTrue(vm.state.value.canReviewAhead)
        assertEquals(now + 3 * day, vm.state.value.nextDue)
        vm.reviewAhead(); advanceUntilIdle()
        assertEquals(CardReviewPhase.SOLVING, vm.state.value.phase)
        assertTrue(vm.state.value.ahead)
        assertEquals("soonest first", 1L, vm.state.value.task?.card?.id)
        vm.onMove("e2e4"); advanceUntilIdle(); vm.rate(Rating.GOOD); advanceUntilIdle()
        assertEquals(2L, vm.state.value.task?.card?.id)
    }

    @Test fun aMissRecordsAgainAndMovesOn() = runTest {
        val port = FakePort(listOf(card(1, due = now - 1), card(2, due = now - 1)))
        val vm = CardReviewViewModel(port, judge = null, undoDelayMs = 0, replyDelayMs = 0, snackMs = 1)
        advanceUntilIdle()
        vm.onMove("d2d4"); advanceUntilIdle()
        assertEquals(CardReviewPhase.MISSED, vm.state.value.phase)
        assertEquals(listOf(1L to Rating.AGAIN), port.reviewed)
        vm.nextAfterMiss(); advanceUntilIdle()
        assertEquals(2L, vm.state.value.task?.card?.id)
    }

    @Test fun noPositionsYetShowsTheEmptyState() = runTest {
        val vm = CardReviewViewModel(FakePort(emptyList()), judge = null)
        advanceUntilIdle()
        assertEquals(CardReviewPhase.EMPTY, vm.state.value.phase)
        assertFalse(vm.state.value.canReviewAhead)
    }

    @Test fun aLessonCardIsServedFromTheCourseAndALostOneIsLeftOut() = runTest {
        val lesson = ReviewCardEntity(id = 7, kind = CardKind.LESSON.name, refKey = "S1.T1.L01/m1", due = now - 2, createdAt = 0, updatedAt = 0)
        val gone = ReviewCardEntity(id = 6, kind = CardKind.LESSON.name, refKey = "S1.T1.L01/removed", due = now - 3, createdAt = 0, updatedAt = 0)
        val port = FakePort(listOf(gone, lesson))
        val vm = CardReviewViewModel(port, judge = null, undoDelayMs = 0, replyDelayMs = 0, snackMs = 1)
        advanceUntilIdle()
        assertEquals(7L, vm.state.value.task?.card?.id)
        vm.onMove("e2e4"); advanceUntilIdle()
        assertEquals(CardReviewPhase.FOUND, vm.state.value.phase)
        assertTrue("the removed one got no grade", port.reviewed.none { it.first == 6L })
    }

    // After the setup move a2a3 Black has two mates in one: Rd1# and Re1#.
    private val twoRooks = "3rr1k1/8/8/8/8/8/P4PPP/6K1 w - - 0 1"
    private fun after(vararg moves: String) = moves.fold(Position.fromFen(twoRooks)) { p, m -> p.play(m) }

    private fun puzzleReview(): Pair<CardReviewViewModel, FakePort> {
        val port = FakePort(listOf(ReviewCardEntity(id = 3, kind = CardKind.PUZZLE.name, refKey = "demo", due = now - 1, createdAt = 0, updatedAt = 0)))
        port.stored = PuzzleEntity("demo", twoRooks, "a2a3 g8h8 a3a4 d8d1", 900, 60, 80, 20, "mate")
        return CardReviewViewModel(port, judge = null, undoDelayMs = 0, replyDelayMs = 0, snackMs = 1) to port
    }

    @Test fun anotherMateSolvesAPuzzleCardAtAnyStepAndUndoKeepsHisMove() = runTest {
        for (line in listOf(listOf("e8e1"), listOf("g8h8", "e8e1"))) {
            val (vm, port) = puzzleReview()
            advanceUntilIdle()
            line.forEach { vm.onMove(it); advanceUntilIdle() }
            val end = if (line.size == 1) after("a2a3", "e8e1") else after("a2a3", "g8h8", "a3a4", "e8e1")
            assertEquals(CardReviewPhase.FOUND, vm.state.value.phase)
            assertEquals(end.fen, vm.state.value.board.fen)
            assertTrue(port.reviewed.isEmpty())
            val san = vm.state.value.foundSan
            vm.rate(Rating.GOOD); advanceUntilIdle()
            vm.undo(); advanceUntilIdle()
            assertEquals(end.fen, vm.state.value.board.fen)
            assertEquals("e8e1", vm.state.value.board.lastMoveUci)
            assertEquals(san, vm.state.value.foundSan)
        }
    }

    @Test fun aPuzzleCardMoveThatDoesNotMateIsStillMissed() = runTest {
        val (vm, port) = puzzleReview()
        advanceUntilIdle()
        vm.onMove("e8e2"); advanceUntilIdle()
        assertEquals(CardReviewPhase.MISSED, vm.state.value.phase)
        assertEquals(listOf(3L to Rating.AGAIN), port.reviewed)
    }

    @Test fun anotherMateSolvesAMomentCardWithoutAskingTheEngine() = runTest {
        val port = FakePort(listOf(card(1, due = now - 1)))
        port.fen = after("a2a3").fen
        port.best = "d8d1"
        val vm = CardReviewViewModel(port, judge = null, undoDelayMs = 0, replyDelayMs = 0, snackMs = 1)
        advanceUntilIdle()
        vm.onMove("e8e1"); advanceUntilIdle()
        assertEquals(CardReviewPhase.FOUND, vm.state.value.phase)
        assertEquals("Re1#", vm.state.value.foundSan)
        assertTrue(port.reviewed.isEmpty())
    }

    private fun card(id: Long, due: Long) = ReviewCardEntity(id = id, kind = CardKind.MOMENT.name, refKey = "g$id@1", gameKey = "g$id",
        ply = 1, due = due, createdAt = 0, updatedAt = 0)

    private inner class FakePort(cards: List<ReviewCardEntity>) : CardReviewPort {
        val cards = cards.associateBy { it.id }.toMutableMap()
        val reviewed = mutableListOf<Pair<Long, Rating>>()
        var stored: PuzzleEntity? = null
        var fen = Position.START.fen
        var best = "e2e4"
        override val zone: ZoneId = ZoneId.of("UTC")
        override fun now() = now
        override suspend fun card(id: Long) = cards[id]
        override suspend fun preview(cardId: Long) = mapOf(Rating.AGAIN to 1, Rating.HARD to 2, Rating.GOOD to 3, Rating.EASY to 6)
        override suspend fun review(cardId: Long, rating: Rating): ScheduleResult {
            reviewed += cardId to rating
            val c = cards.getValue(cardId)
            val next = c.copy(due = now + 3 * day, reps = c.reps + 1)
            cards[cardId] = next
            return ScheduleResult(next, ReviewLogEntity(cardId = cardId, rating = rating.name, state = "REVIEW", elapsedDays = 0,
                scheduledDays = 3, stability = 1.0, difficulty = 5.0, reviewedAt = now))
        }
        override suspend fun undo(previous: ReviewCardEntity, result: ScheduleResult) { cards[previous.id] = previous }
        override suspend fun lastTime(card: ReviewCardEntity): LastTime? = null
        override suspend fun moment(key: MomentKey) = TrainingMoment(key, "synthetic", fen, "d2d4", best,
            listOf(best), listOf(best), "MISTAKE", "MISTAKE", 20.0, emptyList(), emptyList(), "Example", 900, "rapid", 100,
            Position.fromFen(fen).sideToMove)
        override suspend fun puzzle(id: String): PuzzleEntity? = stored
        override suspend fun lesson(ref: String): LessonPosition? =
            if (ref == "S1.T1.L01/m1") LessonPosition(Position.START.fen, Side.WHITE, listOf("e2e4"), emptyList()) else null
        override suspend fun puzzleForPattern(pattern: String, exclude: Set<String>): PuzzleEntity? = null
        override suspend fun due(exclude: Set<Long>, batch: Int) =
            cards.values.filter { it.due <= now && it.id !in exclude }.sortedBy { it.due }.take(batch)
        override suspend fun ahead(exclude: Set<Long>, batch: Int) =
            cards.values.filter { it.id !in exclude }.sortedBy { it.due }.take(batch)
        override suspend fun nextDue() = cards.values.filter { it.due > now }.minOfOrNull { it.due }
        override suspend fun hasCards() = cards.isNotEmpty()
    }
}
