package io.miro.shah.core.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/*
 * Schema v3 (v0.2 "the coach remembers"): the learning memory. These tables hold what the user did and what Shah
 * concluded from it; they never point at analysis/move/moment row ids (those are replaced when a game is analysed
 * again) but at stable keys: game key + ply, puzzle id, pattern key. Nothing here has a foreign key to `games`, so
 * the learning history survives a "remove synced games" (D8) and can be restored on another phone.
 */

/** What a review card trains. Stored as the enum name. */
enum class CardKind {
    /** A position from the user's own game (`refKey` = `<gameKey>@<ply>`, see [ReviewCardEntity.momentRef]). */
    MOMENT,
    /** A Lichess puzzle (`refKey` = puzzle id). */
    PUZZLE,
    /** A recurring pattern as a whole (`refKey` = pattern key, e.g. `HANGING_PIECE`). Reviewed with any position of it. */
    PATTERN,
    /** Placeholder for v0.3 lessons (`refKey` = lesson id). Nothing creates these yet. */
    LESSON,
}

/** FSRS card state. */
enum class CardState {
    /** Never reviewed. */
    NEW,
    /** Reviewed and remembered at the last review. */
    REVIEW,
    /** Forgotten at the last review (rated AGAIN); back to REVIEW after the next successful review. */
    RELEARNING,
}

/** The four FSRS answers. `value` is FSRS's grade G (1..4). */
enum class Rating(val value: Int) { AGAIN(1), HARD(2), GOOD(3), EASY(4) }

/** Who produced a review log. */
enum class ReviewSource {
    /** The user answered a card (Fix / Review / puzzle screens). */
    USER,
    /** "Did it repeat?": a trained pattern came back in a real game (AGAIN) or was handled correctly (GOOD). */
    GAME,
    LESSON,
    PUZZLE,
}

/**
 * One spaced-repetition card (FSRS v5 memory state). Identity is ([kind], [refKey]) — unique, stable across
 * re-analysis and devices. [patternKey] is the pattern this card trains (a MOMENT/PUZZLE card may have one).
 * Times are epoch ms; [due] is when the card should be shown next.
 */
@Entity(
    tableName = "review_cards",
    indices = [Index(value = ["kind", "refKey"], unique = true), Index("due"), Index("patternKey")],
)
data class ReviewCardEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** [CardKind] name. */
    val kind: String,
    val refKey: String,
    val patternKey: String? = null,
    /** For MOMENT cards: the game and ply (also encoded in [refKey]); null otherwise. */
    val gameKey: String? = null,
    val ply: Int? = null,
    val due: Long,
    /** FSRS stability in days (0 while NEW). */
    val stability: Double = 0.0,
    /** FSRS difficulty 1..10 (0 while NEW). */
    val difficulty: Double = 0.0,
    val reps: Int = 0,
    val lapses: Int = 0,
    val lastReview: Long? = null,
    /** [CardState] name. */
    val state: String = CardState.NEW.name,
    /** The user removed the card from reviews (kept for history/backup). */
    val suspended: Boolean = false,
    val createdAt: Long,
    /** Last change of any field (backup merge: the newer row wins). */
    val updatedAt: Long,
) {
    companion object {
        fun momentRef(gameKey: String, ply: Int) = "$gameKey@$ply"
    }
}

/** One answer to a card. [state] is the card state *before* the review; stability/difficulty are the values *after*. */
@Entity(
    tableName = "review_logs",
    foreignKeys = [ForeignKey(ReviewCardEntity::class, ["id"], ["cardId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["cardId", "reviewedAt", "source"], unique = true), Index("reviewedAt")],
)
data class ReviewLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val cardId: Long,
    /** [Rating] name. */
    val rating: String,
    /** [CardState] name before this review. */
    val state: String,
    /** Whole days since the previous review (0 for the first). */
    val elapsedDays: Int,
    /** Days until the next due date this review set. */
    val scheduledDays: Int,
    val stability: Double,
    val difficulty: Double,
    /** The due date before this review (null for a new card). */
    val previousDue: Long? = null,
    val reviewedAt: Long,
    /** [ReviewSource] name. */
    val source: String = ReviewSource.USER.name,
    /** The game that caused a GAME review, if any. */
    val gameKey: String? = null,
)

/** Trend of a pattern, comparing the latest pattern-capable games with the ones before them. */
enum class PatternTrend { NEW, RISING, STEADY, FALLING, GONE }

/**
 * One recurring weakness of the player (the persisted player model). [patternKey] uses the analysis theme names
 * (`HANGING_PIECE`, `MISSED_THREAT`, `FORK`, `MISSED_MATE`, `TIME_PRESSURE`, …, chesskey names mapped by
 * `ProfileAggregates.pattern`) plus `OPENING_PHASE` (errors in the opening). Counts come from studied games only.
 * Fields from [trainedSince] on are the learning state and are kept when the counts are rebuilt.
 */
@Entity(tableName = "player_patterns")
data class PlayerPatternEntity(
    @PrimaryKey val patternKey: String,
    /** Owner error moves with this pattern (all studied, pattern-capable games). */
    val occurrences: Int,
    /** Distinct games with it. */
    val games: Int,
    val firstSeen: Long? = null,
    val lastSeen: Long? = null,
    val lastGame: String? = null,
    /** [PatternTrend] name. */
    val trend: String,
    /** Occurrences per game in the recent window / in the window before it. */
    val recentRate: Double,
    val previousRate: Double,
    /** When the user first trained it (completed a Learn/Fix on it or reviewed its PATTERN card). */
    val trainedSince: Long? = null,
    /** The last game (after training) in which it repeated. */
    val lastRepeatedAt: Long? = null,
    /** Pattern-capable games since training (or since the last repeat) without it. */
    val cleanGames: Int = 0,
    /** Set when [cleanGames] reached the mastery threshold; cleared by a repeat. */
    val masteredAt: Long? = null,
    val updatedAt: Long,
)

/** How a player fact is known (the coach must say which). */
enum class FactProvenance {
    /** Computed from games/analyses/attempts. */
    MEASURED,
    /** The user said so (goal, self-rated level). Never overwritten by the builder. */
    SELF_REPORTED,
    /** Shah's guess from indirect evidence. */
    INFERRED,
}

/** A key/value fact about the player with provenance. [sourceGames] = space-separated game keys behind it. */
@Entity(tableName = "player_facts")
data class PlayerFactEntity(
    @PrimaryKey val key: String,
    val value: String,
    /** [FactProvenance] name. */
    val provenance: String,
    /** 0..1. */
    val confidence: Double,
    val sourceGames: String? = null,
    val updatedAt: Long,
)

/** Result of "did it repeat?" for one trained pattern in one game. */
enum class RecurrenceOutcome {
    /** The user made the same kind of error again. */
    REPEATED,
    /** The same kind of position came up and the user handled it. */
    AVOIDED,
    /** The game had no position of that kind. */
    NOT_SEEN,
}

/** One "did it repeat?" verdict. Unique per (pattern, game): re-running it for a game replaces nothing. */
@Entity(
    tableName = "recurrence_events",
    indices = [Index(value = ["patternKey", "gameKey"], unique = true), Index("gameKey"), Index("detectedAt")],
)
data class RecurrenceEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val patternKey: String,
    val gameKey: String,
    /** First ply of the repeat (or of the handled position); null for NOT_SEEN. */
    val ply: Int? = null,
    /** [RecurrenceOutcome] name. */
    val outcome: String,
    /** Number of owner errors with the pattern in the game. */
    val repeatedCount: Int = 0,
    /** Number of positions of that kind handled without an error. */
    val avoidedCount: Int = 0,
    /** End time of the game (for ordering), if known. */
    val gameEndMs: Long? = null,
    val detectedAt: Long,
)

/** The four steps of the daily session. */
enum class SessionStepKind { FIX, LEARN, REVIEW, PLAY }

enum class StepStatus { PENDING, DONE, SKIPPED, EMPTY }

/**
 * One day's session (v0.2 "الجلسة اليومية"). [date] is the local calendar day `YYYY-MM-DD`. The plan is computed once
 * per day and stored so it stays the same all day; the steps are [SessionStepEntity] rows.
 */
/**
 * Legacy (wave 9): the daily session, its minutes goal and streak are gone from Shah. The table and its columns stay
 * (no destructive migration); old rows are kept and still travel in learning backups, but nothing reads them.
 */
@Entity(tableName = "daily_sessions")
data class DailySessionEntity(
    @PrimaryKey val date: String,
    /** Planned length in minutes (5 / 10 / 20). */
    val goalMinutes: Int,
    val seed: Long,
    val createdAt: Long,
    /** Set when every non-empty step is DONE or SKIPPED and at least one is DONE. */
    val completedAt: Long? = null,
    /** Consecutive completed days ending with this one (set on completion). */
    val streak: Int = 0,
    val updatedAt: Long,
)

/** One step of a day's plan. [payloadJson] is the step's content (see `SessionPlan` / `StepPayload`). */
@Entity(
    tableName = "session_steps",
    primaryKeys = ["date", "kind"],
    foreignKeys = [ForeignKey(DailySessionEntity::class, ["date"], ["date"], onDelete = ForeignKey.CASCADE)],
)
data class SessionStepEntity(
    val date: String,
    /** [SessionStepKind] name. */
    val kind: String,
    /** Display order 0..3. */
    val position: Int,
    /** [StepStatus] name. */
    val status: String,
    val payloadJson: String,
    val completedAt: Long? = null,
)
