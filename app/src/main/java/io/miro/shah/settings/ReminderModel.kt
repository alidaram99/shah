package io.miro.shah.settings

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/*
 * Study reminder rules (06-NOTIFICATIONS). Everything that decides *whether* and *when* is here and pure, so the
 * "at most one a day, never in quiet hours" rules are unit-tested. Android bits (alarm, channel, posting)
 * are in `ReminderScheduler`.
 */

/** The player's reminder choices (N2). Default time 20:00 (DECISIONS Q-N1), every day. */
data class ReminderPrefs(
    val enabled: Boolean = false,
    val hour: Int = DEFAULT_HOUR,
    val minute: Int = 0,
    val days: Set<DayOfWeek> = DayOfWeek.entries.toSet(),
) {
    val time: LocalTime get() = LocalTime.of(hour.coerceIn(0, 23), minute.coerceIn(0, 59))

    companion object {
        const val DEFAULT_HOUR = 20
    }
}

/** Why no notification was posted (for tests and the Settings caption). */
enum class SkipReason { DISABLED, DAY_NOT_SELECTED, QUIET_HOURS, ALREADY_SENT_TODAY, OPENED_RECENTLY, BLOCKED }

/**
 * What the reminder can mention, read from `:core:data` at delivery time. There is no daily session, goal or streak
 * any more (wave 9): the reminder only says what is waiting, and nothing is ever "done for today".
 */
data class ReminderSnapshot(
    /** Review positions due now (FSRS spacing). */
    val dueReviews: Int,
    /** An untried moment from his games is waiting for the trainer. */
    val hasMoment: Boolean,
    /** The suggested puzzle theme (Lichess key), e.g. `fork`. */
    val puzzleTheme: String?,
)

/** Which N3 copy to show (the screen/notification builds the words from it). */
sealed interface ReminderCopy {
    /** "Positions are back": [count] review positions are due (and maybe a moment too). */
    data class Due(val count: Int, val hasMoment: Boolean) : ReminderCopy
    /** "Nadeem found a moment in your games". */
    data object Moment : ReminderCopy
    /** Nothing due and no moment: an idea to practise with puzzles. */
    data class Idea(val theme: String?) : ReminderCopy
}

object ReminderRules {
    /** Quiet hours are fixed in P0 (06 N2): no notification from 22:30 until 08:00. */
    val QUIET_START: LocalTime = LocalTime.of(22, 30)
    val QUIET_END: LocalTime = LocalTime.of(8, 0)
    /** The alarm is inexact: it may fire up to this long after the chosen time (`AlarmManager.setWindow`). */
    const val WINDOW_MINUTES = 15
    /** He opened Shah this recently: no reminder. */
    const val OPENED_RECENTLY_MINUTES = 60
    /** "Later" snoozes this long, once a day. */
    const val SNOOZE_MINUTES = 60

    fun inQuietHours(t: LocalTime): Boolean = !t.isBefore(QUIET_START) || t.isBefore(QUIET_END)

    /** The chosen time lands inside quiet hours (the reminder would never arrive: Settings says so). */
    fun timeIsQuiet(prefs: ReminderPrefs): Boolean = inQuietHours(prefs.time)

    /**
     * Epoch ms of the start of the next delivery window, or null when no reminder will ever arrive (off, no day, time in
     * quiet hours). Always strictly after [now].
     */
    fun nextTrigger(now: Long, zone: ZoneId, prefs: ReminderPrefs): Long? {
        if (!prefs.enabled || prefs.days.isEmpty() || timeIsQuiet(prefs)) return null
        val start = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        for (offset in 0L..7L) {
            val date = start.plusDays(offset)
            if (date.dayOfWeek !in prefs.days) continue
            val at = date.atTime(prefs.time).atZone(zone).toInstant().toEpochMilli()
            if (at > now) return at
        }
        return null
    }

    /** What the receiver must do when the alarm fires. Order of the checks = how obvious the reason is. */
    sealed interface Decision {
        data class Show(val copy: ReminderCopy) : Decision
        data class Skip(val reason: SkipReason) : Decision
    }

    data class Delivery(
        val now: Long,
        val zone: ZoneId,
        val prefs: ReminderPrefs,
        /** Local date of the last notification we posted (one a day). */
        val lastPostedDate: LocalDate?,
        val snapshot: ReminderSnapshot,
        /** When Shah was last in the foreground (epoch ms), if known. */
        val lastForegroundMs: Long?,
        /** Android lets us post (permission + channel on). */
        val allowed: Boolean,
        /** A snooze ("Later") firing: the daily-slot checks for time/day do not apply, the rest does. */
        val snoozed: Boolean = false,
    )

    fun decide(d: Delivery): Decision {
        val local = Instant.ofEpochMilli(d.now).atZone(d.zone)
        if (!d.prefs.enabled) return Decision.Skip(SkipReason.DISABLED)
        if (!d.allowed) return Decision.Skip(SkipReason.BLOCKED)
        if (inQuietHours(local.toLocalTime())) return Decision.Skip(SkipReason.QUIET_HOURS)
        if (!d.snoozed && local.dayOfWeek !in d.prefs.days) return Decision.Skip(SkipReason.DAY_NOT_SELECTED)
        if (d.lastPostedDate == local.toLocalDate() && !d.snoozed) return Decision.Skip(SkipReason.ALREADY_SENT_TODAY)
        d.lastForegroundMs?.let {
            if (d.now - it < OPENED_RECENTLY_MINUTES * 60_000L && d.now >= it) return Decision.Skip(SkipReason.OPENED_RECENTLY)
        }
        return Decision.Show(copyFor(d.snapshot))
    }

    /** N3: one variant per situation. */
    fun copyFor(s: ReminderSnapshot): ReminderCopy = when {
        s.dueReviews > 0 -> ReminderCopy.Due(s.dueReviews, s.hasMoment)
        s.hasMoment -> ReminderCopy.Moment
        else -> ReminderCopy.Idea(s.puzzleTheme)
    }

    /** Where the notification opens: the review when positions are due, else the home (المجلس). */
    fun linkFor(copy: ReminderCopy): String = if (copy is ReminderCopy.Due) "shah://practice" else "shah://majlis"
}

/**
 * N1 permission primer rules (the v0.2 Recap that showed it is gone; the primer is kept for a later home placement):
 * never at launch, at most twice:
 * the second time only on a Recap at least [REASK_AFTER_DAYS] days after the first.
 */
object PrimerPolicy {
    const val MAX_ASKS = 2
    const val REASK_AFTER_DAYS = 7

    fun shouldShow(asks: Int, lastAskMs: Long?, now: Long, reminderOn: Boolean, blocked: Boolean): Boolean = when {
        reminderOn || blocked -> false
        asks >= MAX_ASKS -> false
        asks == 0 -> true
        else -> lastAskMs != null && now - lastAskMs >= REASK_AFTER_DAYS * 86_400_000L
    }

    /** The preset (hour) nearest to the hour he trains; Evening when unknown (06 N1). */
    fun presetFor(trainedHour: Int?): Int {
        val presets = listOf(8, 20, 22)
        if (trainedHour == null) return 20
        return presets.minBy { kotlin.math.abs(it - trainedHour) }
    }
}
