package io.miro.shah.core.data.profile

import io.miro.shah.core.data.db.GameEntity
import io.miro.shah.core.data.db.OpeningStatEntity
import io.miro.shah.core.data.db.ShahDatabase
import io.miro.shah.core.data.db.transaction

object OpeningNames {
    private val FAMILY_END = setOf("Opening", "Defense", "Defence", "Game", "Gambit", "Attack", "System", "Variation")

    /**
     * Chess.com opening page URL → readable name:
     * `https://www.chess.com/openings/Italian-Game-Two-Knights-Defense-4.d3` → "Italian Game Two Knights Defense".
     * The trailing move list (tokens starting with a digit) is dropped.
     */
    fun fromChessComUrl(url: String?): String? {
        val slug = url?.substringAfter("/openings/", "")?.substringBefore('?')?.trim('/')?.takeIf { it.isNotEmpty() } ?: return null
        val words = slug.split('-').filter { it.isNotEmpty() }.takeWhile { !it.first().isDigit() && !it.startsWith("...") }
        return words.joinToString(" ").takeIf { it.isNotBlank() }
    }

    /** "Italian Game Two Knights Defense" → "Italian Game": the name up to its first family word. */
    fun family(name: String): String {
        val words = name.split(' ')
        val end = words.indexOfFirst { it in FAMILY_END }
        return if (end < 0) name else words.take(end + 1).joinToString(" ")
    }
}

/** One opening from one colour, with the owner's results. */
data class OpeningRecord(
    val color: String,
    val name: String,
    val family: String,
    val games: Int,
    val wins: Int,
    val draws: Int,
    val losses: Int,
    val lastPlayedMs: Long?,
) {
    val score: Double get() = if (games == 0) 0.0 else (wins + 0.5 * draws) / games
}

object OpeningStatsCache {
    /** Rebuilds the `opening_stats` cache from the studied games (`StudyFilter`; cheap: a few hundred rows). */
    suspend fun rebuild(db: ShahDatabase, now: Long) {
        val filter = io.miro.shah.core.data.library.StudyFilter(
            io.miro.shah.core.data.library.TimeClasses.parse(db.sync().get(io.miro.shah.core.data.Keys.KV_TIME_CLASSES)),
        )
        val rows = ProfileAggregates.openings(db.games().all().filter(filter::studied)).map {
            OpeningStatEntity(it.color, it.name, it.family, it.games, it.wins, it.draws, it.losses, it.lastPlayedMs, now)
        }
        db.transaction {
            db.profile().clearOpenings()
            if (rows.isNotEmpty()) db.profile().insertOpenings(rows)
        }
    }
}

internal fun GameEntity.knownOpening(): String? = openingName?.takeIf { it.isNotBlank() }
