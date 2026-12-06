package io.miro.shah.settings

import io.miro.shah.core.data.db.SessionStepKind
import io.miro.shah.core.data.db.StepStatus
import io.miro.shah.core.data.learning.DailySession
import io.miro.shah.core.data.learning.StepPayload
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/*
 * Study reminder rules (06-NOTIFICATIONS). Everything that decides *whether* and *when* is here and pure, so the
 * "one a day, never when done, never in quiet hours" rules are unit-tested. Android bits (alarm, channel, posting)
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
enum class SkipReason { DISABLED, DAY_NOT_SELECTED, QUIET_HOURS, SESSION_DONE, ALREADY_SENT_TODAY, OPENED_RECENTLY, BLOCKED }

/** The facts about today's session the reminder needs (read from `SessionRepository` at delivery time). */
data class SessionSnapshot(
    /** Every available step is done: nothing left to remind about. */
    val complete: Boolean,
    val anyStepDone: Boolean,
    /** Positions waiting in the Review step (0 if nothing is due or the step is done). */
    val dueReviews: Int,
    val hasFix: Boolean,
    /** The next undone, non-empty step among Fix / Learn / Review (Play is optional and never named). */
    val nextStep: SessionStepKind?,
    /** Learn step's puzzle theme (Lichess key), e.g. `fork`. */
    val learnTheme: String?,
    val streakDays: Int,
    /** The only completed session so far was yesterday: "Yesterday's position is back". */
    val firstSessionWasYesterday: Boolean,
    /** The player's session length (5 / 10 / 20): "About 10 min". */
    val goalMinutes: Int = 10,
) {
    companion object {
        fun of(session: DailySession, streakDays: Int, completedDates: List<LocalDate>): SessionSnapshot {
            fun step(k: SessionStepKind) = session.step(k)
            val steps = SessionStepKind.entries.map(::step)
            val review = step(SessionStepKind.REVIEW)
            val reviewPending = review.status == StepStatus.PENDING
            val due = (review.payload as? StepPayload.Review)?.cardIds?.size?.takeIf { reviewPending } ?: 0
            val fix = step(SessionStepKind.FIX)
            val learn = step(SessionStepKind.LEARN)
            val next = listOf(SessionStepKind.FIX, SessionStepKind.LEARN, SessionStepKind.REVIEW)
                .firstOrNull { step(it).status == StepStatus.PENDING }
            return SessionSnapshot(
                complete = session.isComplete, anyStepDone = steps.any { it.status == StepStatus.DONE },
                dueReviews = due, hasFix = fix.status == StepStatus.PENDING, nextStep = next,
                learnTheme = (learn.payload as? StepPayload.Learn)?.puzzleTheme, streakDays = streakDays,
                firstSessionWasYesterday = completedDates.size == 1 && completedDates.single() == session.date.minusDays(1),
                goalMinutes = session.goalMinutes,
            )
        }
    }
}

/** Which N3 copy to show (the screen/notification builds the words from it). */
sealed interface ReminderCopy {
    /** "Your session is ready": reviews and/or a fix waiting. */
    data class Ready(val dueReviews: Int, val hasFix: Boolean) : ReminderCopy
    /** "Your session is ready": nothing due, today's idea. */
    data class Idea(val theme: String?) : ReminderCopy
    data object YesterdayBack : ReminderCopy
    data class Streak(val days: Int) : ReminderCopy
    data class OneStepLeft(val step: SessionStepKind, val count: Int) : ReminderCopy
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
        val session: SessionSnapshot,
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
        if (d.session.complete) return Decision.Skip(SkipReason.SESSION_DONE)
        d.lastForegroundMs?.let {
            if (d.now - it < OPENED_RECENTLY_MINUTES * 60_000L && d.now >= it) return Decision.Skip(SkipReason.OPENED_RECENTLY)
        }
        return Decision.Show(copyFor(d.session))
    }

    /** N3: one variant per situation. */
    fun copyFor(s: SessionSnapshot): ReminderCopy = when {
        s.anyStepDone && s.nextStep != null -> ReminderCopy.OneStepLeft(s.nextStep, if (s.nextStep == SessionStepKind.REVIEW) s.dueReviews else 0)
        s.firstSessionWasYesterday && s.dueReviews > 0 -> ReminderCopy.YesterdayBack
        s.dueReviews > 0 || s.hasFix -> ReminderCopy.Ready(s.dueReviews, s.hasFix)
        s.streakDays >= 3 -> ReminderCopy.Streak(s.streakDays)
        else -> ReminderCopy.Idea(s.learnTheme)
    }
}

/**
 * N1 permission primer rules: never at launch (the caller is the Recap after a finished session), at most twice:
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
