package io.miro.shah.settings

import io.miro.shah.settings.ReminderRules.Decision
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.*
import org.junit.Test

/** Study reminder (P0-9): when it fires, when it is skipped, which copy, and the primer's two-asks rule. */
class ReminderRulesTest {
    private val utc: ZoneId = ZoneOffset.UTC
    private fun ms(y: Int, m: Int, d: Int, h: Int, min: Int = 0, zone: ZoneId = utc) =
        LocalDateTime.of(y, m, d, h, min).atZone(zone).toInstant().toEpochMilli()
    private val on = ReminderPrefs(enabled = true)    // 20:00 every day
    private val open = ReminderSnapshot(dueReviews = 3, hasMoment = true, puzzleTheme = "fork")

    private fun delivery(
        now: Long, prefs: ReminderPrefs = on, last: LocalDate? = null, session: ReminderSnapshot = open,
        foreground: Long? = null, allowed: Boolean = true, snoozed: Boolean = false,
    ) = ReminderRules.Delivery(now, utc, prefs, last, session, foreground, allowed, snoozed)

    private fun skip(d: ReminderRules.Delivery) = (ReminderRules.decide(d) as Decision.Skip).reason

    // ---- scheduling
    @Test fun nextTriggerIsTheChosenTimeTodayOrTomorrow() {
        assertEquals(ms(2027, 1, 10, 20), ReminderRules.nextTrigger(ms(2027, 1, 10, 9), utc, on))
        assertEquals("already past → tomorrow", ms(2027, 1, 11, 20), ReminderRules.nextTrigger(ms(2027, 1, 10, 20, 1), utc, on))
        assertEquals("never in the past or now", ms(2027, 1, 11, 20), ReminderRules.nextTrigger(ms(2027, 1, 10, 20), utc, on))
    }

    @Test fun nextTriggerSkipsUnselectedDays() {
        val weekdays = on.copy(days = setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY))
        // 2027-01-10 is a Sunday
        assertEquals(ms(2027, 1, 11, 20), ReminderRules.nextTrigger(ms(2027, 1, 10, 9), utc, weekdays))
        assertEquals(ms(2027, 1, 13, 20), ReminderRules.nextTrigger(ms(2027, 1, 11, 21), utc, weekdays))
        assertEquals(ms(2027, 1, 18, 20), ReminderRules.nextTrigger(ms(2027, 1, 13, 21), utc, weekdays.copy(days = setOf(DayOfWeek.MONDAY))))
    }

    @Test fun nothingIsScheduledWhenOffOrInQuietHours() {
        assertNull(ReminderRules.nextTrigger(ms(2027, 1, 10, 9), utc, on.copy(enabled = false)))
        assertNull(ReminderRules.nextTrigger(ms(2027, 1, 10, 9), utc, on.copy(days = emptySet())))
        assertNull(ReminderRules.nextTrigger(ms(2027, 1, 10, 9), utc, on.copy(hour = 22, minute = 45)))
        assertNull(ReminderRules.nextTrigger(ms(2027, 1, 10, 9), utc, on.copy(hour = 6)))
        assertTrue(ReminderRules.timeIsQuiet(on.copy(hour = 23)))
        assertFalse(ReminderRules.timeIsQuiet(on.copy(hour = 22, minute = 29)))
        assertFalse(ReminderRules.timeIsQuiet(on.copy(hour = 8)))
    }

    @Test fun quietHoursAreFixed2230To0800() {
        assertEquals(LocalTime.of(22, 30), ReminderRules.QUIET_START); assertEquals(LocalTime.of(8, 0), ReminderRules.QUIET_END)
        assertTrue(ReminderRules.inQuietHours(LocalTime.of(22, 30))); assertTrue(ReminderRules.inQuietHours(LocalTime.of(0, 0)))
        assertTrue(ReminderRules.inQuietHours(LocalTime.of(7, 59))); assertFalse(ReminderRules.inQuietHours(LocalTime.of(8, 0)))
        assertFalse(ReminderRules.inQuietHours(LocalTime.of(22, 29)))
    }

    @Test fun timeZoneChangeMovesTheTriggerToTheNewLocalTime() {
        val now = ms(2027, 1, 10, 9)
        val baghdad = ZoneId.of("Asia/Baghdad")   // UTC+3
        val inUtc = ReminderRules.nextTrigger(now, utc, on)!!
        val inBaghdad = ReminderRules.nextTrigger(now, baghdad, on)!!
        assertEquals(ms(2027, 1, 10, 20, zone = baghdad), inBaghdad)
        assertEquals(3 * 3_600_000L, inUtc - inBaghdad)
    }

    // ---- delivery
    @Test fun showsOnceWhenSomethingIsWaiting() {
        val d = ReminderRules.decide(delivery(ms(2027, 1, 10, 20, 5)))
        assertTrue(d is Decision.Show)
    }

    @Test fun neverSaysDoneForToday() {
        // No daily session or goal exists: there is no "done for today" skip, even with nothing due.
        val idle = open.copy(dueReviews = 0, hasMoment = false)
        assertTrue(ReminderRules.decide(delivery(ms(2027, 1, 10, 20, 5), session = idle)) is ReminderRules.Decision.Show)
        assertTrue(SkipReason.entries.none { it.name.contains("DONE") || it.name.contains("SESSION") })
    }

    @Test fun aWeekOfAlarmsPostsAtMostOnePerDay() {
        // Simulated week: the alarm fires twice a day (as a retry might); only the first one posts.
        var last: LocalDate? = null
        var posted = 0
        for (day in 10..16) for (minute in listOf(2, 11)) {
            val now = ms(2027, 1, day, 20, minute)
            val verdict = ReminderRules.decide(delivery(now, last = last))
            if (verdict is Decision.Show) { posted++; last = LocalDate.of(2027, 1, day) }
        }
        assertEquals(7, posted)
        assertEquals(SkipReason.ALREADY_SENT_TODAY, skip(delivery(ms(2027, 1, 16, 20, 11), last = LocalDate.of(2027, 1, 16))))
    }

    @Test fun neverInQuietHoursOrOnUnselectedDays() {
        assertEquals(SkipReason.QUIET_HOURS, skip(delivery(ms(2027, 1, 10, 23, 0))))
        assertEquals(SkipReason.QUIET_HOURS, skip(delivery(ms(2027, 1, 10, 6, 0))))
        assertEquals(SkipReason.DAY_NOT_SELECTED, skip(delivery(ms(2027, 1, 10, 20, 5), prefs = on.copy(days = setOf(DayOfWeek.MONDAY)))))
    }

    @Test fun neverWhenOffOrBlockedInAndroid() {
        assertEquals(SkipReason.DISABLED, skip(delivery(ms(2027, 1, 10, 20, 5), prefs = on.copy(enabled = false))))
        assertEquals(SkipReason.BLOCKED, skip(delivery(ms(2027, 1, 10, 20, 5), allowed = false)))
    }

    @Test fun notRightAfterHeUsedShah() {
        val now = ms(2027, 1, 10, 20, 5)
        assertEquals(SkipReason.OPENED_RECENTLY, skip(delivery(now, foreground = now - 30 * 60_000L)))
        assertTrue(ReminderRules.decide(delivery(now, foreground = now - 61 * 60_000L)) is Decision.Show)
    }

    @Test fun laterSnoozeSkipsTheOncePerDayCheckButNotTheOthers() {
        val now = ms(2027, 1, 10, 21, 10)
        assertTrue(ReminderRules.decide(delivery(now, last = LocalDate.of(2027, 1, 10), snoozed = true)) is Decision.Show)
        assertEquals(SkipReason.QUIET_HOURS, skip(delivery(ms(2027, 1, 10, 22, 40), snoozed = true)))
    }

    // ---- copy (N3)
    @Test fun copyVariantsFollowTheSituation() {
        assertEquals(ReminderCopy.Due(3, true), ReminderRules.copyFor(open))
        assertEquals(ReminderCopy.Due(3, false), ReminderRules.copyFor(open.copy(hasMoment = false)))
        assertEquals(ReminderCopy.Moment, ReminderRules.copyFor(open.copy(dueReviews = 0)))
        assertEquals(ReminderCopy.Idea("fork"), ReminderRules.copyFor(open.copy(dueReviews = 0, hasMoment = false)))
        assertEquals("shah://practice", ReminderRules.linkFor(ReminderCopy.Due(1, false)))
        assertEquals("shah://majlis", ReminderRules.linkFor(ReminderCopy.Moment))
    }

    @Test fun copyNeverCarriesMinutesStreaksOrSteps() {
        // The copy model only knows what is waiting: no minutes goal, no streak, no "steps left".
        val fields = ReminderSnapshot::class.java.declaredFields.map { it.name.lowercase() }
        assertTrue(fields.none { "minute" in it || "goal" in it || "streak" in it || "step" in it || "session" in it })
    }

    @Test fun primerAsksAtMostTwiceAndNotWithinAWeek() {
        val day = 86_400_000L
        assertTrue(PrimerPolicy.shouldShow(0, null, 1000, reminderOn = false, blocked = false))
        assertFalse("already on", PrimerPolicy.shouldShow(0, null, 1000, reminderOn = true, blocked = false))
        assertFalse("blocked in Android: only Settings", PrimerPolicy.shouldShow(0, null, 1000, reminderOn = false, blocked = true))
        assertFalse(PrimerPolicy.shouldShow(1, 0, 6 * day, reminderOn = false, blocked = false))
        assertTrue(PrimerPolicy.shouldShow(1, 0, 7 * day, reminderOn = false, blocked = false))
        assertFalse("never a third time", PrimerPolicy.shouldShow(2, 0, 100 * day, reminderOn = false, blocked = false))
    }

    @Test fun primerPreselectsTheNearestPresetAndDefaultsToEvening() {
        assertEquals(20, PrimerPolicy.presetFor(null)); assertEquals(8, PrimerPolicy.presetFor(9)); assertEquals(20, PrimerPolicy.presetFor(18))
        assertEquals(22, PrimerPolicy.presetFor(23)); assertEquals(8, PrimerPolicy.presetFor(2))
    }

    @Test fun dayMaskRoundTrips() {
        val set = setOf(DayOfWeek.SATURDAY, DayOfWeek.MONDAY)
        assertEquals(set, ReminderStore.daysOf(ReminderStore.maskOf(set)))
        assertEquals(DayOfWeek.entries.toSet(), ReminderStore.daysOf(0b1111111))
    }
}
