package io.miro.shah.core.data.learning

import io.miro.shah.core.data.ShahData
import io.miro.shah.core.data.Times
import io.miro.shah.core.data.analysis.FakeEvaluator
import io.miro.shah.core.data.db.CardKind
import io.miro.shah.core.data.db.CardState
import io.miro.shah.core.data.db.Rating
import io.miro.shah.core.data.db.ShahDatabase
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

/** Learning day (04:00 boundary for FSRS spacing), first-due "add to reviews", undo of an answer. No daily plan or limit. */
class LearningDayTest {
    private val zone = ZoneId.of("Asia/Baghdad")
    private val db: ShahDatabase = TestDb.create()
    private var now = at(2027, 1, 10, 21, 30)
    private val data = ShahData(db, SourceHttpClient(), ChessComClient(SourceHttpClient()), { null }, { FakeEvaluator() }, { now },
        zone = { zone })

    private fun at(y: Int, m: Int, d: Int, h: Int, min: Int = 0) = LocalDateTime.of(y, m, d, h, min).atZone(zone).toInstant().toEpochMilli()

    @After fun close() = db.close()

    @Test fun learningDayStartsAt0400() {
        assertEquals(LocalDate.of(2027, 1, 9), LearningDay.date(at(2027, 1, 10, 1, 30), zone))
        assertEquals(LocalDate.of(2027, 1, 9), LearningDay.date(at(2027, 1, 10, 3, 59), zone))
        assertEquals(LocalDate.of(2027, 1, 10), LearningDay.date(at(2027, 1, 10, 4, 0), zone))
        assertEquals(at(2027, 1, 11, 4), LearningDay.nextDayStart(at(2027, 1, 10, 21, 30), zone))
        assertEquals(at(2027, 1, 10, 4), LearningDay.nextDayStart(at(2027, 1, 10, 1, 30), zone))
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

        // Next morning it is due (no daily plan decides that any more: the due list is the source).
        now = at(2027, 1, 11, 8, 15)
        assertTrue(data.reviews.dueCards().any { it.id == card.id })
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
