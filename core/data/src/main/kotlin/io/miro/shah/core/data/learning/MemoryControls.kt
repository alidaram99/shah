package io.miro.shah.core.data.learning

import io.miro.shah.core.data.Keys
import io.miro.shah.core.data.Times
import io.miro.shah.core.data.db.KvEntity
import io.miro.shah.core.data.db.ShahDatabase
import io.miro.shah.core.data.db.transaction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * The numbers the "What the coach remembers" UI must share with the data layer (DECISIONS Q-M1: `:core:data` owns them).
 * The UI reads them from here and never repeats a literal.
 */
object MemoryRules {
    /** Studied games whose analysis can show patterns before the coach talks about patterns (Q-M1: ≥ 5). */
    const val MIN_PATTERN_GAMES = 5
    /** Games in the "recent" window and in the window before it ([PlayerModelBuilder.trend]). */
    const val TREND_WINDOW = PlayerModelBuilder.TREND_WINDOW
    /** Pattern games after training with no repeat before a pattern counts as mastered. */
    const val MASTERY_GAMES = PlayerModelBuilder.MASTERY_GAMES
    /** Patterns shown under "Working on" before "Show all". */
    const val WORKING_ON_VISIBLE = 3
    /** Days over which positions overdue at the moment a pattern is shown again are spread. */
    const val RESTORE_SPREAD_DAYS = 3
}

/**
 * M3: hide a pattern from the coach and bring it back. Hiding keeps everything: the pattern's review cards are
 * **suspended** (paused, not deleted), the pattern stops being used for Fix / Learn / Play focus (see
 * `SessionRepository.plannerInput`) and it moves to the "Hidden" section. Showing it again resumes the cards with
 * their old schedule; cards that became overdue meanwhile are spread over the next [MemoryRules.RESTORE_SPREAD_DAYS]
 * days so the player does not get a wall of them.
 *
 * The set of hidden keys is one KV row ([Keys.KV_HIDDEN_PATTERNS]); the backup carries it (B3c: union).
 */
class MemoryControls internal constructor(private val db: ShahDatabase, private val clock: () -> Long) {
    private val dao get() = db.learning()

    suspend fun hidden(): Set<String> = parseHidden(db.sync().get(Keys.KV_HIDDEN_PATTERNS))

    fun observeHidden(): Flow<Set<String>> = db.sync().observe(Keys.KV_HIDDEN_PATTERNS).map(::parseHidden)

    /** Hides [pattern] and pauses its review cards. Idempotent. */
    suspend fun hide(pattern: String, now: Long = clock()) {
        db.transaction {
            write(hidden() + pattern)
            for (c in dao.cardsForPattern(pattern)) if (!c.suspended) dao.updateCard(c.copy(suspended = true, updatedAt = now))
        }
    }

    /** Shows [pattern] again and resumes its cards (overdue ones spread over the next days). Idempotent. */
    suspend fun show(pattern: String, now: Long = clock()) {
        db.transaction {
            write(hidden() - pattern)
            val cards = dao.cardsForPattern(pattern).filter { it.suspended }
            var overdue = 0
            for (c in cards) {
                val due = if (c.due < now) now + (overdue++ % MemoryRules.RESTORE_SPREAD_DAYS) * Times.DAY_MS else c.due
                dao.updateCard(c.copy(suspended = false, due = due, updatedAt = now))
            }
        }
    }

    internal suspend fun write(keys: Set<String>) {
        db.sync().put(KvEntity(Keys.KV_HIDDEN_PATTERNS, keys.sorted().joinToString(",")))
    }

    companion object {
        fun parseHidden(raw: String?): Set<String> =
            raw?.split(',')?.map(String::trim)?.filter(String::isNotEmpty)?.toSortedSet().orEmpty()
    }
}
