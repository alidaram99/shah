package io.miro.shah.settings

import android.content.Context
import android.content.SharedPreferences
import java.time.DayOfWeek
import java.time.LocalDate

/**
 * Where the reminder choices and the little bookkeeping live: one private preferences file (not backed up: Android
 * backup is off for Shah). Nothing here is tracked about the person: only what the reminder needs to keep its own
 * promises (one a day, ask twice at most).
 */
class ReminderStore(private val prefs: SharedPreferences) {
    constructor(context: Context) : this(context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE))

    var reminder: ReminderPrefs
        get() = ReminderPrefs(
            enabled = prefs.getBoolean(ENABLED, false),
            hour = prefs.getInt(HOUR, ReminderPrefs.DEFAULT_HOUR),
            minute = prefs.getInt(MINUTE, 0),
            days = prefs.getInt(DAYS, ALL_DAYS).let(::daysOf),
        )
        set(v) {
            prefs.edit().putBoolean(ENABLED, v.enabled).putInt(HOUR, v.hour).putInt(MINUTE, v.minute).putInt(DAYS, maskOf(v.days)).apply()
        }

    /** Local date of the last notification we posted (the one-a-day guard). */
    var lastPostedDate: LocalDate?
        get() = prefs.getString(LAST_POSTED, null)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        set(v) { prefs.edit().putString(LAST_POSTED, v?.toString()).apply() }

    /** Date "Later" was used (once a day). */
    var snoozeDate: LocalDate?
        get() = prefs.getString(SNOOZED, null)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        set(v) { prefs.edit().putString(SNOOZED, v?.toString()).apply() }

    /** Android's POST_NOTIFICATIONS dialog was shown once (so Settings explains instead of asking again). */
    var permissionAsked: Boolean
        get() = prefs.getBoolean(PERM_ASKED, false)
        set(v) { prefs.edit().putBoolean(PERM_ASKED, v).apply() }

    var primerAsks: Int
        get() = prefs.getInt(PRIMER_ASKS, 0)
        set(v) { prefs.edit().putInt(PRIMER_ASKS, v).apply() }

    var primerLastAskMs: Long?
        get() = prefs.getLong(PRIMER_LAST, -1L).takeIf { it >= 0 }
        set(v) { prefs.edit().putLong(PRIMER_LAST, v ?: -1L).apply() }

    /** Last time an activity of Shah left the foreground (epoch ms): "he opened Shah in the last 60 minutes". */
    var lastForegroundMs: Long?
        get() = prefs.getLong(FOREGROUND, -1L).takeIf { it >= 0 }
        set(v) { prefs.edit().putLong(FOREGROUND, v ?: -1L).apply() }

    /** Last successful learning backup (epoch ms) — shown on the backup screen. */
    var lastBackupMs: Long?
        get() = prefs.getLong(LAST_BACKUP, -1L).takeIf { it >= 0 }
        set(v) { prefs.edit().putLong(LAST_BACKUP, v ?: -1L).apply() }

    companion object {
        const val FILE = "shah_memory_prefs"
        private const val ENABLED = "reminder.enabled"
        private const val HOUR = "reminder.hour"
        private const val MINUTE = "reminder.minute"
        private const val DAYS = "reminder.days"
        private const val LAST_POSTED = "reminder.lastPosted"
        private const val SNOOZED = "reminder.snoozed"
        private const val PERM_ASKED = "reminder.permissionAsked"
        private const val PRIMER_ASKS = "primer.asks"
        private const val PRIMER_LAST = "primer.lastAsk"
        private const val FOREGROUND = "app.lastForeground"
        private const val LAST_BACKUP = "backup.last"
        private const val ALL_DAYS = 0b1111111

        fun maskOf(days: Set<DayOfWeek>): Int = days.fold(0) { m, d -> m or (1 shl (d.value - 1)) }
        fun daysOf(mask: Int): Set<DayOfWeek> = DayOfWeek.entries.filter { mask and (1 shl (it.value - 1)) != 0 }.toSet()
    }
}
