package io.miro.shah.core.data.learning

import io.miro.shah.core.data.ShahData
import io.miro.shah.core.data.Times
import io.miro.shah.core.data.analysis.FakeEvaluator
import io.miro.shah.core.data.db.CardKind
import io.miro.shah.core.data.db.CardState
import io.miro.shah.core.data.db.Rating
import io.miro.shah.core.data.db.SessionStepKind
import io.miro.shah.core.data.db.ShahDatabase
import io.miro.shah.core.data.db.StepStatus
import io.miro.shah.core.data.testing.TestDb
import io.miro.shah.core.sources.chesscom.ChessComClient
import io.miro.shah.core.sources.http.SourceHttpClient
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.2 session-side additions: 04:00 day boundary, first-due "add to reviews", undo of an answer. */
class SessionDayTest {
    private val zone = ZoneId.of("Asia/Baghdad")
    private val db: ShahDatabase = TestDb.create()
    private var now = at(2027, 1, 10, 21, 30)
    private val data = ShahData(db, SourceHttpClient(), ChessComClient(SourceHttpClient()), { null }, { FakeEvaluator() }, { now },
        zone = { zone })

    private fun at(y: Int, m: Int, d: Int, h: Int, min: Int = 0) = LocalDateTime.of(y, m, d, h, min).atZone(zone).toInstant().toEpochMilli()

    @After fun close() = db.close()

    @Test fun sessionDayStartsAt0400() {
        assertEquals(LocalDate.of(2027, 1, 9), SessionRules.sessionDate(at(2027, 1, 10, 1, 30), zone))
        assertEquals(LocalDate.of(2027, 1, 9), SessionRules.sessionDate(at(2027, 1, 10, 3, 59), zone))
        assertEquals(LocalDate.of(2027, 1, 10), SessionRules.sessionDate(at(2027, 1, 10, 4, 0), zone))
        assertEquals(at(2027, 1, 11, 4), SessionRules.nextDayStart(at(2027, 1, 10, 21, 30), zone))
        assertEquals(at(2027, 1, 10, 4), SessionRules.nextDayStart(at(2027, 1, 10, 1, 30), zone))
    }

    @Test fun sessionAt0130BelongsToTheEveningBefore() = runBlocking {
        now = at(2027, 1, 10, 1, 30)
        assertEquals(LocalDate.of(2027, 1, 9), data.sessions.todaySession().date)
        now = at(2027, 1, 10, 4, 5)
        assertEquals(LocalDate.of(2027, 1, 10), data.sessions.todaySession().date)
        data.sessions.setStepStatus(LocalDate.of(2027, 1, 10), SessionStepKind.LEARN, StepStatus.DONE)
        assertEquals(setOf(LocalDate.of(2027, 1, 10)), data.sessions.activeDays())
    }

    @Test fun fixedPositionComesBackInTomorrowsReview() = runBlocking {
        // Fix at 21:30: added to the reviews, first due at 04:00 tomorrow, not due tonight.
        val card = data.reviews.addToReviews(CardKind.MOMENT, "chesscom:g1@18", "HANGING_PIECE", "chesscom:g1", 18)
        assertEquals(at(2027, 1, 11, 4), card.due)
        assertEquals(CardState.NEW.name, card.state)
        assertTrue(data.reviews.logs(card.id).isEmpty())
        assertFalse(data.reviews.dueCards().any { it.id == card.id })
        // Idempotent: adding again never moves the date.
        assertEquals(card, data.reviews.addToReviews(CardKind.MOMENT, "chesscom:g1@18", "FORK", "chesscom:g1", 18, now = at(2027, 1, 12, 9)))

        // Next morning (clock override): the planner puts it in the Review step.
        now = at(2027, 1, 11, 8, 15)
        val session = data.sessions.todaySession()
        assertEquals(LocalDate.of(2027, 1, 11), session.date)
        val review = session.step(SessionStepKind.REVIEW)
        assertEquals(StepStatus.PENDING, review.status)
        assertTrue(card.id in (review.payload as StepPayload.Review).cardIds)
    }

    @Test fun cardDueLaterTodayCountsForTodaysSession() = runBlocking {
        // A card reviewed at 21:00 with a 1-day interval is due at 21:00 tomorrow; tomorrow's 08:00 session includes it.
        now = at(2027, 1, 10, 21)
        val c = data.reviews.ensurePuzzleCard("p1")
        data.reviews.review(c.id, Rating.AGAIN)
        now = at(2027, 1, 11, 8)
        val ids = (data.sessions.todaySession().step(SessionStepKind.REVIEW).payload as StepPayload.Review).cardIds
        assertTrue(c.id in ids)
    }

    @Test fun undoRestoresTheCardAndRemovesTheLog() = runBlocking {
        val c = data.reviews.ensurePuzzleCard("p2")
        val before = data.reviews.card(c.id)!!
        val r = data.reviews.review(c.id, Rating.GOOD)
        assertEquals(1, data.reviews.logs(c.id).size)
        assertEquals(now + 3 * Times.DAY_MS, data.reviews.card(c.id)!!.due)
        data.reviews.undoReview(before, r)
        assertEquals(before, data.reviews.card(c.id))
        assertTrue(data.reviews.logs(c.id).isEmpty())
        // Re-rating after an undo works (no unique-key clash).
        data.reviews.review(c.id, Rating.HARD)
        assertEquals(Rating.HARD.name, data.reviews.logs(c.id).single().rating)
    }
}
