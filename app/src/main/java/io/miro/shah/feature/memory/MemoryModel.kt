package io.miro.shah.feature.memory

import io.miro.shah.core.data.db.CardKind
import io.miro.shah.core.data.db.RecurrenceEventEntity
import io.miro.shah.core.data.db.RecurrenceOutcome
import io.miro.shah.core.data.db.ReviewCardEntity
import io.miro.shah.core.data.db.ReviewLogEntity
import io.miro.shah.core.data.db.ReviewSource
import io.miro.shah.core.data.learning.MemoryRules
import io.miro.shah.core.data.learning.PatternStatus
import io.miro.shah.core.data.learning.PlayerModel
import io.miro.shah.core.designsystem.components.session.PatternTrend
import io.miro.shah.core.designsystem.components.session.RepeatOutcome
import io.miro.shah.core.designsystem.components.session.classifyPatternTrend
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/*
 * "What the coach remembers" (v0.2 M1/M2): pure mapping from what `:core:data` stores to what the screens show.
 * No Android, no I/O: tests feed rows and read the state. Every number comes from the player model, the verdicts
 * ("did it repeat?") or the review cards; thresholds come from [MemoryRules].
 */

/** The little the UI needs about a game: where a claim came from. */
data class GameBrief(val key: String, val endMs: Long?, val opponent: String?)

/** Everything M1/M2 read, as one snapshot. */
data class MemoryRows(
    val model: PlayerModel,
    val hidden: Set<String> = emptySet(),
    /** Every "did it repeat?" verdict (any pattern, any game). */
    val events: List<RecurrenceEventEntity> = emptyList(),
    val cards: List<ReviewCardEntity> = emptyList(),
    val logs: List<ReviewLogEntity> = emptyList(),
    /** Studied games by key. */
    val games: Map<String, GameBrief> = emptyMap(),
)

/** One pattern as a PatternCard shows it. [timeline] runs oldest → newest. */
data class PatternRow(
    val key: String,
    val trend: PatternTrend,
    val mastered: Boolean,
    val masteredAt: Long?,
    val hidden: Boolean,
    val recentRate: Double,
    val previousRate: Double,
    /** "Was 1.4 per game, now 0.8" only when the trend compares two real windows. */
    val showRates: Boolean,
    val timeline: List<RepeatOutcome>,
    val repeated: Int,
    val avoided: Int,
    val notSeen: Int,
    /** The coach has checked games against it (it has verdicts). */
    val tracked: Boolean,
    val dueCards: Int,
    val puzzleTheme: String?,
    val lastGame: String?,
    val games: Int,
    val occurrences: Int,
)

data class NextDue(val daysAhead: Int, val dateMs: Long, val count: Int)

enum class DueKind { FIRST_DAY, HAS_DUE, NOTHING_DUE }

data class DueUi(
    val kind: DueKind,
    val dueToday: Int,
    val reviewedToday: Int,
    val moreThisWeek: Int,
    val next: NextDue?,
    val inMemory: Int,
) {
    /** "Review now" is offered while something is due. */
    val canReview: Boolean get() = dueToday > 0
}

data class MemoryReady(
    val studiedGames: Int,
    val patternGames: Int,
    /** Fewer pattern games than [MemoryRules.MIN_PATTERN_GAMES]: no pattern claims yet. */
    val fewGames: Boolean,
    val neededGames: Int,
    /** "Working on", worst first, not hidden; the screen shows [MemoryRules.WORKING_ON_VISIBLE] and "Show all". */
    val working: List<PatternRow>,
    val mastered: List<PatternRow>,
    val hiddenRows: List<PatternRow>,
    val due: DueUi,
    /** The newest studied game ("Updated … after your game vs …"). */
    val lastGame: GameBrief?,
    /** Some verdict ever said "avoided": the three-state wording is honest. Else the two-state fallback (Q-R1). */
    val avoidedAvailable: Boolean,
    /** Positions that came due this week, for the Me entry card. */
    val dueThisWeek: Int,
) {
    val topWorking: PatternRow? get() = working.firstOrNull()
}

sealed interface MemoryUi {
    data object Loading : MemoryUi
    /** No studied games at all. */
    data object Empty : MemoryUi
    data object Error : MemoryUi
    data class Ready(val memory: MemoryReady) : MemoryUi
}

object MemoryMapper {
    private val POSITION_KINDS = setOf(CardKind.MOMENT.name, CardKind.PUZZLE.name)

    fun map(rows: MemoryRows, now: Long, zone: ZoneId): MemoryUi {
        val model = rows.model
        if (model.studiedGames == 0 && rows.games.isEmpty()) return MemoryUi.Empty
        val few = model.patternGames < MemoryRules.MIN_PATTERN_GAMES
        val avoidedAvailable = rows.events.any { it.outcome == RecurrenceOutcome.AVOIDED.name }
        val byPattern = rows.events.groupBy { it.patternKey }
        fun row(p: PatternStatus) = patternRow(p, byPattern[p.key].orEmpty(), few, p.key in rows.hidden)
        val working = if (few) emptyList() else model.weaknesses.filter { it.key !in rows.hidden }.map(::row)
        val mastered = model.mastered.filter { it.key !in rows.hidden }.map(::row)
        val hiddenRows = model.all.filter { it.key in rows.hidden }.map(::row)
        val due = dueUi(rows.cards, rows.logs, now, zone)
        val last = rows.games.values.filter { it.endMs != null }.maxByOrNull { it.endMs!! }
        return MemoryUi.Ready(
            MemoryReady(
                studiedGames = model.studiedGames, patternGames = model.patternGames, fewGames = few,
                neededGames = MemoryRules.MIN_PATTERN_GAMES, working = working, mastered = mastered, hiddenRows = hiddenRows,
                due = due, lastGame = last, avoidedAvailable = avoidedAvailable, dueThisWeek = due.dueToday + due.moreThisWeek,
            ),
        )
    }

    internal fun patternRow(p: PatternStatus, events: List<RecurrenceEventEntity>, few: Boolean, hidden: Boolean): PatternRow {
        val ordered = events.sortedWith(compareBy<RecurrenceEventEntity> { it.gameEndMs ?: it.detectedAt }.thenBy { it.id })
        val shown = ordered.takeLast(10)
        val marks = shown.map { markOf(it) }
        val trend = when {
            p.mastered -> PatternTrend.Mastered
            few -> PatternTrend.TooEarly
            else -> classifyPatternTrend(p.trend.name)
        }
        val compares = !few && !p.mastered && trend != PatternTrend.TooEarly
        return PatternRow(
            key = p.key, trend = trend, mastered = p.mastered, masteredAt = p.masteredAt, hidden = hidden,
            recentRate = p.recentRate, previousRate = p.previousRate, showRates = compares,
            timeline = marks, repeated = shown.count { it.outcome == RecurrenceOutcome.REPEATED.name },
            avoided = shown.count { it.outcome == RecurrenceOutcome.AVOIDED.name },
            notSeen = shown.count { it.outcome == RecurrenceOutcome.NOT_SEEN.name },
            tracked = events.isNotEmpty(), dueCards = p.dueCards, puzzleTheme = p.puzzleTheme, lastGame = p.lastGame,
            games = p.games, occurrences = p.occurrences,
        )
    }

    fun markOf(e: RecurrenceEventEntity): RepeatOutcome = when (e.outcome) {
        RecurrenceOutcome.REPEATED.name -> if (e.avoidedCount > 0) RepeatOutcome.Mixed else RepeatOutcome.Repeated
        RecurrenceOutcome.AVOIDED.name -> RepeatOutcome.Avoided
        else -> RepeatOutcome.Untested
    }

    internal fun dueUi(cards: List<ReviewCardEntity>, logs: List<ReviewLogEntity>, now: Long, zone: ZoneId): DueUi {
        val today = day(now, zone)
        val live = cards.filter { it.kind in POSITION_KINDS && !it.suspended }
        val dueByDay = live.groupingBy { day(it.due, zone) }.eachCount()
        val dueToday = dueByDay.filterKeys { !it.isAfter(today) }.values.sum()
        val week = dueByDay.filterKeys { it.isAfter(today) && !it.isAfter(today.plusDays(6)) }.values.sum()
        val next = dueByDay.filterKeys { it.isAfter(today) }.minByOrNull { it.key }?.let { (d, n) ->
            NextDue(java.time.temporal.ChronoUnit.DAYS.between(today, d).toInt(), d.atStartOfDay(zone).toInstant().toEpochMilli(), n)
        }
        val cardIds = cards.filter { it.kind in POSITION_KINDS }.mapTo(HashSet()) { it.id }
        val reviewedToday = logs.filter { it.source == ReviewSource.USER.name && it.cardId in cardIds && day(it.reviewedAt, zone) == today }
            .mapTo(HashSet()) { it.cardId }.size
        val kind = when {
            live.isEmpty() && logs.none { it.cardId in cardIds } -> DueKind.FIRST_DAY
            dueToday > 0 || reviewedToday > 0 -> DueKind.HAS_DUE
            else -> DueKind.NOTHING_DUE
        }
        return DueUi(kind, dueToday, reviewedToday, week, next, live.size)
    }

    internal fun day(ms: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()

    // ------------------------------------------------------------------------------------------------- M2

    /** One D2 timeline row: a game, what happened there, and where to open it. */
    data class TimelineRow(
        val gameKey: String,
        val endMs: Long?,
        val opponent: String?,
        val outcome: RepeatOutcome,
        /** First repeat ply, or first handled position; null when the pattern did not come up. */
        val ply: Int?,
        val repeatedCount: Int,
        val avoidedCount: Int,
    ) {
        /** Repeated / avoided rows open the game at [ply]; "didn't come up" has nothing to show. */
        val tappable: Boolean get() = ply != null && outcome != RepeatOutcome.Untested
    }

    data class PatternDetail(
        val row: PatternRow,
        /** Newest first. */
        val timeline: List<TimelineRow>,
        /** The player's positions of this pattern that are in memory (not paused). */
        val positionsInMemory: Int,
        val nextDue: NextDue?,
        /** When the coach started checking this pattern (the divider in D2). */
        val trackedSince: Long?,
        val avoidedAvailable: Boolean,
    )

    fun detail(key: String, rows: MemoryRows, now: Long, zone: ZoneId): PatternDetail? {
        val model = rows.model
        val p = model.all.firstOrNull { it.key == key } ?: return null
        val few = model.patternGames < MemoryRules.MIN_PATTERN_GAMES
        val events = rows.events.filter { it.patternKey == key }
        val timeline = events.sortedWith(compareByDescending<RecurrenceEventEntity> { it.gameEndMs ?: it.detectedAt }.thenByDescending { it.id })
            .map { e ->
                val game = rows.games[e.gameKey]
                TimelineRow(e.gameKey, e.gameEndMs ?: game?.endMs, game?.opponent, markOf(e), e.ply, e.repeatedCount, e.avoidedCount)
            }
        val today = day(now, zone)
        val mine = rows.cards.filter { it.patternKey == key && it.kind in POSITION_KINDS && !it.suspended }
        val next = mine.filter { day(it.due, zone).isAfter(today) }.groupingBy { day(it.due, zone) }.eachCount()
            .minByOrNull { it.key }?.let { (d, n) ->
                NextDue(java.time.temporal.ChronoUnit.DAYS.between(today, d).toInt(), d.atStartOfDay(zone).toInstant().toEpochMilli(), n)
            }
        return PatternDetail(
            row = patternRow(p, events, few, key in rows.hidden), timeline = timeline, positionsInMemory = mine.size,
            nextDue = next, trackedSince = p.trainedSince, avoidedAvailable = rows.events.any { it.outcome == RecurrenceOutcome.AVOIDED.name },
        )
    }
}
