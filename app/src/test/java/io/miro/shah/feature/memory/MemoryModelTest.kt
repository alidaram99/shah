package io.miro.shah.feature.memory

import io.miro.shah.core.data.db.PatternTrend
import io.miro.shah.core.data.learning.MemoryRules
import io.miro.shah.core.designsystem.components.session.PatternTrend as UiTrend
import io.miro.shah.core.designsystem.components.session.RepeatOutcome
import io.miro.shah.feature.memory.MemoryTestData.DAY
import io.miro.shah.feature.memory.MemoryTestData.NOW
import io.miro.shah.feature.memory.MemoryTestData.ZONE
import io.miro.shah.feature.memory.MemoryTestData.card
import io.miro.shah.feature.memory.MemoryTestData.event
import io.miro.shah.feature.memory.MemoryTestData.log
import io.miro.shah.feature.memory.MemoryTestData.model
import io.miro.shah.feature.memory.MemoryTestData.pattern
import org.junit.Assert.*
import org.junit.Test

/** M1 / M2 state mapping: every state of "What the coach remembers" and the claims behind each number. */
class MemoryModelTest {
    private fun ready(rows: MemoryRows) = (MemoryMapper.map(rows, NOW, ZONE) as MemoryUi.Ready).memory

    @Test fun noGamesIsTheEmptyState() {
        assertEquals(MemoryUi.Empty, MemoryMapper.map(MemoryRows(model(studied = 0, patternGames = 0)), NOW, ZONE))
    }

    @Test fun belowTheThresholdNoPatternClaimsAreMade() {
        val weak = pattern("HANGING_PIECE")
        val m = ready(MemoryRows(model(listOf(weak), patternGames = MemoryRules.MIN_PATTERN_GAMES - 1), games = MemoryTestData.games("g" to "Sara")))
        assertTrue(m.fewGames)
        assertTrue("no Working on section before enough games", m.working.isEmpty())
        assertEquals(MemoryRules.MIN_PATTERN_GAMES, m.neededGames)
        assertEquals(MemoryRules.MIN_PATTERN_GAMES - 1, m.patternGames)
    }

    @Test fun thresholdComesFromDataLayerNotHardCoded() {
        assertEquals(5, MemoryRules.MIN_PATTERN_GAMES)
        assertEquals(10, MemoryRules.TREND_WINDOW)
        assertEquals(5, MemoryRules.MASTERY_GAMES)
        val at = ready(MemoryRows(model(listOf(pattern("FORK")), patternGames = MemoryRules.MIN_PATTERN_GAMES), games = MemoryTestData.games("g" to "A")))
        assertFalse(at.fewGames); assertEquals(1, at.working.size)
    }

    @Test fun normalStateOrdersWorkingOnAsTheModelDoesAndMapsTrends() {
        val rows = MemoryRows(model(listOf(
            pattern("HANGING_PIECE", PatternTrend.FALLING), pattern("MISSED_THREAT", PatternTrend.STEADY),
            pattern("MISSED_TACTIC", PatternTrend.RISING), pattern("FORK", PatternTrend.NEW),
        )), games = MemoryTestData.games("g" to "A"))
        val m = ready(rows)
        assertEquals(listOf("HANGING_PIECE", "MISSED_THREAT", "MISSED_TACTIC", "FORK"), m.working.map { it.key })
        assertEquals(listOf(UiTrend.Improving, UiTrend.Steady, UiTrend.Attention, UiTrend.TooEarly), m.working.map { it.trend })
        assertTrue("rates are shown only when two real windows were compared", m.working[0].showRates && !m.working[3].showRates)
    }

    @Test fun masteredAndHiddenAreSeparated() {
        val done = pattern("MISSED_MATE", PatternTrend.GONE, masteredAt = NOW - 8 * DAY)
        val rows = MemoryRows(model(listOf(pattern("HANGING_PIECE"), pattern("PIN")), listOf(done)), hidden = setOf("PIN"), games = MemoryTestData.games("g" to "A"))
        val m = ready(rows)
        assertEquals(listOf("HANGING_PIECE"), m.working.map { it.key })
        assertEquals(listOf("MISSED_MATE"), m.mastered.map { it.key })
        assertEquals(UiTrend.Mastered, m.mastered.single().trend)
        assertEquals(listOf("PIN"), m.hiddenRows.map { it.key })
        assertTrue(m.hiddenRows.single().hidden)
    }

    @Test fun allMasteredLeavesNothingWorkingOn() {
        val m = ready(MemoryRows(model(emptyList(), listOf(pattern("FORK", masteredAt = NOW - DAY))), games = MemoryTestData.games("g" to "A")))
        assertTrue(m.working.isEmpty()); assertEquals(1, m.mastered.size)
    }

    @Test fun timelineCountsAreTheLastTenVerdictsOldestFirst() {
        val events = (1..12).map { i ->
            event("HANGING_PIECE", "g$i", if (i % 4 == 0) "REPEATED" else if (i % 2 == 0) "AVOIDED" else "NOT_SEEN", ply = 10, repeated = if (i % 4 == 0) 1 else 0, end = NOW - (13 - i) * DAY, id = i.toLong())
        } + event("HANGING_PIECE", "gx", "AVOIDED", end = NOW - 20 * DAY)
        val row = ready(MemoryRows(model(listOf(pattern("HANGING_PIECE"))), events = events, games = MemoryTestData.games("g" to "A"))).working.single()
        assertEquals(10, row.timeline.size)
        assertTrue(row.tracked)
        assertEquals(row.timeline.count { it == RepeatOutcome.Repeated }, row.repeated)
        assertEquals(10, row.repeated + row.avoided + row.notSeen)
        assertEquals(3, row.repeated)
        assertEquals(listOf(RepeatOutcome.Untested, RepeatOutcome.Repeated), row.timeline.take(2))
    }

    @Test fun patternWithoutVerdictsIsNotTrackedYet() {
        assertFalse(ready(MemoryRows(model(listOf(pattern("FORK", trainedSince = null))), games = MemoryTestData.games("g" to "A"))).working.single().tracked)
    }

    @Test fun twoStateFallbackWhenNoVerdictEverSaidAvoided() {
        val noAvoid = listOf(event("FORK", "g1", "NOT_SEEN"), event("FORK", "g2", "REPEATED", ply = 5, repeated = 1))
        assertFalse(ready(MemoryRows(model(listOf(pattern("FORK"))), events = noAvoid, games = MemoryTestData.games("g" to "A"))).avoidedAvailable)
        assertTrue(ready(MemoryRows(model(listOf(pattern("FORK"))), events = noAvoid + event("FORK", "g3", "AVOIDED"), games = MemoryTestData.games("g" to "A"))).avoidedAvailable)
    }

    // ---- due card
    @Test fun firstDayHasNoCardsAndNoLogs() {
        val d = ready(MemoryRows(model(listOf(pattern("FORK"))), games = MemoryTestData.games("g" to "A"))).due
        assertEquals(DueKind.FIRST_DAY, d.kind)
    }

    @Test fun dueBucketsAreDaysInThePhonesZone() {
        val cards = listOf(card(1, 0), card(2, -3), card(3, 1), card(4, 1), card(5, 4), card(6, 12), card(7, 0, kind = "PATTERN"), card(8, 0, suspended = true))
        val d = ready(MemoryRows(model(listOf(pattern("FORK"))), cards = cards, games = MemoryTestData.games("g" to "A"))).due
        assertEquals(DueKind.HAS_DUE, d.kind)
        assertEquals("due today incl. overdue; pattern and paused cards are not positions", 2, d.dueToday)
        assertEquals(3, d.moreThisWeek)
        assertEquals(NextDue(1, NOW.let { (it / DAY + 1) * DAY }, 2), d.next)
        assertEquals(6, d.inMemory)
        assertTrue(d.canReview)
    }

    @Test fun ringCountsWhatWasReviewedToday() {
        val cards = listOf(card(1, 0), card(2, 3))
        val logs = listOf(log(2, ago = 30), log(2, ago = 20), log(9, ago = 10), log(1, ago = 5, source = "GAME"))
        val d = ready(MemoryRows(model(listOf(pattern("FORK"))), cards = cards, logs = logs, games = MemoryTestData.games("g" to "A"))).due
        assertEquals(1, d.reviewedToday); assertEquals(1, d.dueToday)
    }

    @Test fun nothingDueShowsTheNextDay() {
        val d = ready(MemoryRows(model(listOf(pattern("FORK"))), cards = listOf(card(1, 3), card(2, 3)), logs = listOf(log(1, ago = 60 * 24 * 5)), games = MemoryTestData.games("g" to "A"))).due
        assertEquals(DueKind.NOTHING_DUE, d.kind); assertEquals(3, d.next!!.daysAhead); assertEquals(2, d.next!!.count)
        assertFalse(d.canReview)
    }

    @Test fun lastGameCaptionNamesTheNewestStudiedGame() {
        val games = mapOf("a" to GameBrief("a", NOW - 3 * DAY, "Old"), "b" to GameBrief("b", NOW - DAY, "Sara"))
        assertEquals("Sara", ready(MemoryRows(model(listOf(pattern("FORK"))), games = games)).lastGame!!.opponent)
    }

    // ---- M2
    @Test fun detailTimelineIsNewestFirstAndOnlyRepeatedOrAvoidedRowsOpenAGame() {
        val events = listOf(
            event("HANGING_PIECE", "g1", "AVOIDED", ply = 12, avoided = 2, end = NOW - 3 * DAY, id = 1),
            event("HANGING_PIECE", "g2", "REPEATED", ply = 23, repeated = 1, end = NOW - 2 * DAY, id = 2),
            event("HANGING_PIECE", "g3", "NOT_SEEN", end = NOW - DAY, id = 3),
        )
        val rows = MemoryRows(model(listOf(pattern("HANGING_PIECE"))), events = events, cards = listOf(card(1, 2), card(2, 5), card(3, 0, suspended = true), card(4, 1, pattern = "FORK")),
            games = MemoryTestData.games("g1" to "Sara", "g2" to "Karim", "g3" to "Omar"))
        val d = MemoryMapper.detail("HANGING_PIECE", rows, NOW, ZONE)!!
        assertEquals(listOf("g3", "g2", "g1"), d.timeline.map { it.gameKey })
        assertEquals(listOf(false, true, true), d.timeline.map { it.tappable })
        assertEquals(listOf("Omar", "Karim", "Sara"), d.timeline.map { it.opponent })
        assertEquals(listOf(23, 12), d.timeline.filter { it.tappable }.map { it.ply })
        assertEquals("only this pattern's live positions", 2, d.positionsInMemory)
        assertEquals(2, d.nextDue!!.daysAhead)
        assertEquals(NOW - 20 * DAY, d.trackedSince)
        assertNull(MemoryMapper.detail("NOPE", rows, NOW, ZONE))
    }

    @Test fun masteredDetailKeepsItsDate() {
        val m = pattern("MISSED_MATE", PatternTrend.GONE, masteredAt = NOW - 8 * DAY)
        val d = MemoryMapper.detail("MISSED_MATE", MemoryRows(model(emptyList(), listOf(m)), games = MemoryTestData.games("g" to "A")), NOW, ZONE)!!
        assertTrue(d.row.mastered); assertEquals(NOW - 8 * DAY, d.row.masteredAt)
    }

    // ---- extras
    @Test fun sparklinePointsRunInReadingDirection() {
        assertEquals(listOf(0f to 1f, 1f to 0f), sparklinePoints(listOf(0, 2), rtl = false))
        assertEquals("newest value sits at x = 0 in Arabic", listOf(1f to 1f, 0f to 0f), sparklinePoints(listOf(0, 2), rtl = true))
        assertTrue(sparklinePoints(emptyList(), false).isEmpty())
        assertEquals(listOf(0.5f to 1f), sparklinePoints(listOf(0), false))
    }
}
