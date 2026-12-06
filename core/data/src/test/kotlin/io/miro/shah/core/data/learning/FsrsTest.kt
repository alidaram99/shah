package io.miro.shah.core.data.learning

import io.miro.shah.core.data.Times
import io.miro.shah.core.data.db.CardState
import io.miro.shah.core.data.db.Rating
import io.miro.shah.core.data.db.Rating.AGAIN
import io.miro.shah.core.data.db.Rating.EASY
import io.miro.shah.core.data.db.Rating.GOOD
import io.miro.shah.core.data.db.Rating.HARD
import io.miro.shah.core.data.db.ReviewCardEntity
import io.miro.shah.core.data.db.ReviewSource
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * FSRS v5 golden values. The five sequences and their expected interval / stability / difficulty histories are copied
 * from ts-fsrs v4.7.1 `__tests__/impl/long-term_scheduler.test.ts` (open-spaced-repetition, long-term scheduler,
 * `enable_short_term = false`, no fuzz, retention 0.9, custom weights [TEST_W]); each review happens exactly when the
 * previous one made the card due. Our scheduler must reproduce them to 8 decimals.
 */
class FsrsTest {
    private val TEST_W = listOf(
        0.4197, 1.1869, 3.0412, 15.2441, 7.1434, 0.6477, 1.0007, 0.0674, 1.6597,
        0.1712, 1.1178, 2.0225, 0.0904, 0.3025, 2.1214, 0.2498, 2.9466, 0.4891, 0.6468,
    )
    private val start = LocalDateTime.of(2022, 12, 29, 12, 30).toInstant(ZoneOffset.UTC).toEpochMilli()

    private fun newCard(now: Long) = ReviewCardEntity(id = 1, kind = "PATTERN", refKey = "HANGING_PIECE", due = now, createdAt = now, updatedAt = now)

    private data class History(val ivl: List<Int>, val s: List<Double>, val d: List<Double>, val states: List<String>, val lapses: Int)

    private fun run(ratings: List<Rating>, w: List<Double> = TEST_W, zone: ZoneId = ZoneOffset.UTC): History {
        val f = FsrsScheduler(FsrsParameters(w = w), zone)
        var now = start
        var card = newCard(now)
        val ivl = ArrayList<Int>(); val s = ArrayList<Double>(); val d = ArrayList<Double>(); val st = ArrayList<String>()
        for (r in ratings) {
            val res = f.schedule(card, r, now)
            ivl += res.log.scheduledDays; s += res.card.stability; d += res.card.difficulty; st += res.card.state
            assertEquals(now + res.log.scheduledDays * Times.DAY_MS, res.card.due)
            card = res.card
            now = card.due
        }
        return History(ivl, s, d, st, card.lapses)
    }

    private fun assertHistory(h: History, ivl: List<Int>, s: List<Double>, d: List<Double>) {
        assertEquals(ivl, h.ivl)
        s.indices.forEach { assertEquals("stability[$it]", s[it], h.s[it], 1e-8) }
        d.indices.forEach { assertEquals("difficulty[$it]", d[it], h.d[it], 1e-8) }
    }

    @Test fun tsFsrsLongTermTest1() = assertHistory(
        run(listOf(GOOD, GOOD, GOOD, GOOD, GOOD, GOOD, AGAIN, AGAIN, GOOD, GOOD, GOOD, GOOD, GOOD)),
        listOf(3, 13, 48, 155, 445, 1158, 17, 3, 11, 37, 112, 307, 773),
        listOf(3.0412, 13.09130698, 48.15848988, 154.93732625, 445.05562739, 1158.07779739, 16.63063166, 3.01732209,
            11.42247264, 37.37521902, 111.8752758, 306.5974569, 772.94031572),
        listOf(4.49094334, 4.26664289, 4.05746029, 3.86237659, 3.68044154, 3.51076891, 4.69833071, 5.55956298, 5.26323756,
            4.98688448, 4.72915759, 4.4888015, 4.26464541),
    )

    @Test fun tsFsrsLongTermTest2() = assertHistory(
        run(listOf(AGAIN, HARD, GOOD, EASY, AGAIN, HARD, GOOD, EASY)),
        listOf(1, 2, 6, 41, 4, 7, 21, 133),
        listOf(0.4197, 1.0344317, 5.5356759, 41.0033667, 4.46605519, 6.67743292, 20.88868155, 132.81849454),
        listOf(7.1434, 7.03653841, 6.64066485, 5.92312772, 6.44779861, 6.45995078, 6.10293922, 5.36588547),
    )

    @Test fun tsFsrsLongTermTest3() = assertHistory(
        run(listOf(HARD, GOOD, EASY, AGAIN, HARD, GOOD, EASY, AGAIN)),
        listOf(2, 7, 54, 5, 8, 26, 171, 8),
        listOf(1.1869, 6.59167572, 53.76078737, 5.0853693, 8.09786749, 25.52991279, 171.16195166, 8.11072373),
        listOf(6.23225985, 5.89059466, 5.14583392, 5.884097, 5.99269555, 5.667177, 4.91430736, 5.71619151),
    )

    @Test fun tsFsrsLongTermTest4() = assertHistory(
        run(listOf(GOOD, EASY, AGAIN, HARD, GOOD, EASY, AGAIN, HARD)),
        listOf(3, 33, 4, 7, 26, 193, 9, 14),
        listOf(3.0412, 32.65484522, 4.22256838, 7.23250123, 25.52681848, 193.36619432, 8.63899858, 14.31323884),
        listOf(4.49094334, 3.69538259, 4.83221448, 5.12078462, 4.85403286, 4.07165035, 5.1050878, 5.34697075),
    )

    @Test fun tsFsrsLongTermTest5() = assertHistory(
        run(listOf(EASY, AGAIN, HARD, GOOD, EASY, AGAIN, HARD, GOOD)),
        listOf(15, 3, 6, 27, 240, 10, 17, 60),
        listOf(15.2441, 3.25621013, 6.32684549, 26.56339029, 239.70462771, 9.75621519, 17.06035531, 59.59547542),
        listOf(1.16304343, 2.99573557, 3.59851762, 3.43436666, 2.60045771, 4.03816348, 4.46259158, 4.24020203),
    )

    /** Default FSRS-5 weights: hand-checked first intervals (S0 = w[0..3], ordering again < hard < good < easy). */
    @Test fun defaultWeightsFirstReview() {
        val f = FsrsScheduler()
        assertEquals(1.0, f.intervalModifier, 0.0)
        val c = newCard(start)
        assertEquals(mapOf(AGAIN to 1, HARD to 2, GOOD to 3, EASY to 16), f.preview(c, start))
        val good = f.schedule(c, GOOD, start)
        assertEquals(3.173, good.card.stability, 0.0)
        // D0(3) = w4 − e^(2·w5) + 1
        assertEquals(FsrsScheduler.round8(7.1949 - Math.exp(2 * 0.5345) + 1), good.card.difficulty, 1e-12)
        assertEquals(CardState.REVIEW.name, good.card.state)
        assertEquals(1, good.card.reps); assertEquals(0, good.card.lapses)
        assertEquals(CardState.NEW.name, good.log.state); assertNull(good.log.previousDue)
        assertEquals(ReviewSource.USER.name, good.log.source)
        // Again on a review card: lapse, RELEARNING, stability never above the previous one.
        val later = good.card.due
        val again = f.schedule(good.card, AGAIN, later, ReviewSource.GAME, "chesscom:g")
        assertEquals(1, again.card.lapses); assertEquals(CardState.RELEARNING.name, again.card.state)
        assertTrue(again.card.stability <= good.card.stability)
        assertEquals("chesscom:g", again.log.gameKey); assertEquals(3, again.log.elapsedDays)
    }

    @Test fun retentionTargetChangesIntervals() {
        val c = newCard(start)
        val low = FsrsScheduler(FsrsParameters(requestRetention = 0.8)).preview(c, start).getValue(EASY)
        val mid = FsrsScheduler(FsrsParameters(requestRetention = 0.9)).preview(c, start).getValue(EASY)
        val high = FsrsScheduler(FsrsParameters(requestRetention = 0.97)).preview(c, start).getValue(EASY)
        assertTrue("$low > $mid > $high", low > mid && mid > high)
        // R(t = S) = 0.9 by construction of FACTOR.
        assertEquals(0.9, FsrsScheduler().forgettingCurve(10, 10.0), 1e-8)
    }

    @Test fun deterministicAndDayBasedInTheGivenZone() {
        assertEquals(run(listOf(GOOD, HARD, AGAIN, EASY)), run(listOf(GOOD, HARD, AGAIN, EASY)))
        // 23:30 → 00:30 next day is one calendar day in that zone, zero in a zone where both are the same day.
        val zone = ZoneId.of("Asia/Baghdad")
        val a = LocalDateTime.of(2026, 12, 6, 23, 30).atZone(zone).toInstant().toEpochMilli()
        val b = a + 3_600_000
        assertEquals(1, FsrsScheduler(zone = zone).elapsedDays(a, b))
        assertEquals(0, FsrsScheduler(zone = ZoneOffset.ofHours(-5)).elapsedDays(a, b))
        // Same-day re-review keeps stability (R = 1): reviewing early cannot inflate memory.
        val f = FsrsScheduler()
        val first = f.schedule(newCard(start), GOOD, start).card
        val sameDay = f.schedule(first, GOOD, start + 3_600_000).card
        assertEquals(first.stability, sameDay.stability, 1e-8)
    }
}
