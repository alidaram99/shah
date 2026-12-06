package io.miro.shah.feature.memory

import io.miro.shah.core.data.db.PatternTrend
import io.miro.shah.core.data.db.RecurrenceEventEntity
import io.miro.shah.core.data.db.ReviewCardEntity
import io.miro.shah.core.data.db.ReviewLogEntity
import io.miro.shah.core.data.learning.PatternStatus
import io.miro.shah.core.data.learning.PlayerModel
import java.time.LocalDateTime
import java.time.ZoneOffset

/** Synthetic rows for the memory tests: invented patterns, games and people only. */
object MemoryTestData {
    val ZONE: ZoneOffset = ZoneOffset.UTC
    /** 2027-01-10 09:00 UTC. */
    val NOW: Long = LocalDateTime.of(2027, 1, 10, 9, 0).toInstant(ZONE).toEpochMilli()
    const val DAY = 86_400_000L

    fun pattern(
        key: String, trend: PatternTrend = PatternTrend.FALLING, recent: Double = 0.8, previous: Double = 1.4,
        trainedSince: Long? = NOW - 20 * DAY, masteredAt: Long? = null, dueCards: Int = 0, occurrences: Int = 6, games: Int = 5,
    ) = PatternStatus(
        key = key, occurrences = occurrences, games = games, trend = trend, recentRate = recent, previousRate = previous,
        firstSeen = NOW - 30 * DAY, lastSeen = NOW - DAY, lastGame = "chesscom:g9", trainedSince = trainedSince, masteredAt = masteredAt,
        cleanGames = if (masteredAt != null) 5 else 0, puzzleTheme = "hangingPiece", dueCards = dueCards, lastOutcome = null,
    )

    fun model(weak: List<PatternStatus> = emptyList(), mastered: List<PatternStatus> = emptyList(), studied: Int = 12, patternGames: Int = 12) =
        PlayerModel(studied, patternGames, weak, mastered, weak + mastered, 0, emptyList(), emptyList(), emptyList())

    fun event(pattern: String, game: String, outcome: String, ply: Int? = null, repeated: Int = 0, avoided: Int = 0, end: Long = NOW - DAY, id: Long = 0) =
        RecurrenceEventEntity(id = id, patternKey = pattern, gameKey = game, ply = ply, outcome = outcome, repeatedCount = repeated,
            avoidedCount = avoided, gameEndMs = end, detectedAt = end + 1000)

    fun card(id: Long, dueOffsetDays: Long, pattern: String? = "HANGING_PIECE", kind: String = "MOMENT", suspended: Boolean = false) = ReviewCardEntity(
        id = id, kind = kind, refKey = "chesscom:g1@$id", patternKey = pattern, gameKey = "chesscom:g1", ply = id.toInt(),
        due = NOW + dueOffsetDays * DAY, createdAt = NOW - 5 * DAY, updatedAt = NOW - DAY, suspended = suspended,
    )

    fun log(cardId: Long, ago: Long = 0, source: String = "USER") = ReviewLogEntity(
        id = cardId * 10, cardId = cardId, rating = "GOOD", state = "REVIEW", elapsedDays = 1, scheduledDays = 3, stability = 3.0, difficulty = 5.0,
        reviewedAt = NOW - ago * 60_000L, source = source,
    )

    fun games(vararg keys: Pair<String, String>) =
        keys.associate { (k, opp) -> k to GameBrief(k, NOW - DAY, opp) }
}
