package io.miro.shah.feature.session

import io.miro.shah.core.data.db.SessionStepKind
import io.miro.shah.core.data.db.StepStatus
import io.miro.shah.core.data.learning.DailySession
import io.miro.shah.core.data.learning.SessionRules
import io.miro.shah.core.data.learning.StepPayload
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** The four steps, in session order. [route] is the `session/{step}` path segment and the deep-link name. */
enum class StepKind(val route: String, val data: SessionStepKind) {
    FIX("fix", SessionStepKind.FIX),
    LEARN("learn", SessionStepKind.LEARN),
    REVIEW("review", SessionStepKind.REVIEW),
    PLAY("play", SessionStepKind.PLAY);

    val number: Int get() = ordinal + 1
    val training: Boolean get() = this != PLAY

    companion object {
        fun of(route: String?): StepKind? = entries.firstOrNull { it.route == route }
        fun of(kind: SessionStepKind): StepKind = entries.first { it.data == kind }
        const val COUNT = 4
    }
}

/** The 04:00 session day (DECISIONS Q-D1), shared with `:core:data`'s [SessionRules]. */
object SessionDay {
    fun date(ms: Long, zone: ZoneId): LocalDate = SessionRules.sessionDate(ms, zone)
    fun start(date: LocalDate, zone: ZoneId): Long = SessionRules.dayStart(date, zone)
    fun nextStart(ms: Long, zone: ZoneId): Long = SessionRules.nextDayStart(ms, zone)
}

// =====================================================================================================================
// Streak (v0.1.1 meaning: a day counts once one step is done) + rest day (DECISIONS Q-D2)
// =====================================================================================================================

enum class DayMark { FULL, PARTIAL, REST, NONE }

data class StreakInfo(
    val days: Int,
    /** Today already counts (some training done today). */
    val countedToday: Boolean,
    val longest: Int,
    /** Missed days covered automatically inside the current streak. */
    val restDays: Set<LocalDate> = emptySet(),
) {
    companion object { val ZERO = StreakInfo(0, false, 0) }
}

object SessionStreak {
    /** A rest day needs ≥ this many days since the previous one ("one per rolling 7 days"). */
    const val REST_WINDOW_DAYS = 7

    /**
     * Days in a row with training, ending today (or yesterday while today is not counted yet: never "you lost your
     * streak" in the morning). One missed day per rolling 7 days is covered as a rest day: it keeps the streak alive
     * but does not add to it. Two missed days in a row end it.
     */
    fun compute(active: Set<LocalDate>, today: LocalDate): StreakInfo {
        val counted = today in active
        val (days, rest) = walk(active, if (counted) today else today.minusDays(1))
        val longest = maxOf(days, active.maxOfOrNull { walk(active, it).first } ?: 0)
        return StreakInfo(days, counted, longest, rest)
    }

    /** Streak ending at [end] (walking back), with the rest days it used. */
    private fun walk(active: Set<LocalDate>, end: LocalDate): Pair<Int, Set<LocalDate>> {
        var day = end
        var count = 0
        val rest = LinkedHashSet<LocalDate>()
        while (true) {
            if (day in active) { count++; day = day.minusDays(1); continue }
            val before = day.minusDays(1)
            val spaced = rest.all { ChronoUnit.DAYS.between(day, it) >= REST_WINDOW_DAYS }
            if (before in active && spaced) { rest += day; day = before; continue }
            break
        }
        return count to rest
    }

    /** Week-strip marks for [days] (FULL = training complete that day, PARTIAL = some, REST = covered, NONE). */
    fun marks(days: List<LocalDate>, full: Set<LocalDate>, active: Set<LocalDate>, rest: Set<LocalDate>): Map<LocalDate, DayMark> =
        days.associateWith { d ->
            when {
                d in full -> DayMark.FULL
                d in active -> DayMark.PARTIAL
                d in rest -> DayMark.REST
                else -> DayMark.NONE
            }
        }
}

// =====================================================================================================================
// Hub state machine (H1 §1.2)
// =====================================================================================================================

/** Visual state of a step node (mirrors the design system's SessionStepState; kept here so the logic stays pure). */
enum class NodeState { DONE, CURRENT, IN_PROGRESS, UPCOMING, SKIPPED, REST, PREPARING }

/** Why a step has nothing to do today (the caption / sheet text). */
enum class RestReason { NEEDS_GAMES, PREPARING, NO_NEW_MISTAKES, STARTS_TOMORROW, NOTHING_DUE }

data class StepNode(
    val kind: StepKind,
    val state: NodeState,
    val rest: RestReason? = null,
    /** Inner progress (done, total) for Learn (puzzles) and Review (positions). */
    val inner: Pair<Int, Int>? = null,
    /** Review: positions due in this session. */
    val dueCount: Int = 0,
    /** Fix: the position is from a game older than [SessionRules.RECENT_DAYS] days. */
    val fromEarlierGame: Boolean = false,
    /** Learn: pattern key and puzzle theme. */
    val pattern: String? = null,
    val theme: String? = null,
)

enum class HubKind { LOADING, ERROR, PREPARING, READY, IN_PROGRESS, TRAINING_DONE, ALL_DONE }

sealed interface HubPrimary {
    data object Start : HubPrimary
    data object StartWithLearn : HubPrimary
    data class Continue(val step: StepKind, val done: Int?, val total: Int?) : HubPrimary
    data object PlayRapid : HubPrimary
    data object TryAgain : HubPrimary
}

/** Everything the hub needs, read from the data layer + the day's progress store. */
data class HubInput(
    val session: DailySession,
    val progress: DayProgress,
    val studiedGames: Int,
    /** Shah's analysis is still running on some games. */
    val analysing: Boolean,
    /** Review positions that exist at all (0 = first day). */
    val totalCards: Int,
    val fixFromEarlierGame: Boolean = false,
)

data class HubModel(
    val kind: HubKind,
    val steps: List<StepNode>,
    /** The step the primary button opens (null = no filled button: All done, Error). */
    val target: StepKind?,
    val primary: HubPrimary?,
    val firstDay: Boolean,
    val noGames: Boolean,
    val minutesLeft: Int,
    val goalMinutes: Int,
    /** Some training was done (or skipped) today: the hero counts as "in progress". */
    val started: Boolean,
) {
    val trainingDone: Boolean get() = kind == HubKind.TRAINING_DONE || kind == HubKind.ALL_DONE
    fun step(kind: StepKind): StepNode = steps.first { it.kind == kind }
}

object SessionLogic {
    private val finished = setOf(StepStatus.DONE, StepStatus.SKIPPED, StepStatus.EMPTY)

    fun status(s: DailySession, k: StepKind): StepStatus = s.step(k.data).status

    /** A training step with nothing to do counts as done (00 §4 "Session complete"); Play never blocks. */
    fun trainingDone(s: DailySession): Boolean = StepKind.entries.filter { it.training }.all { status(s, it) in finished }

    fun allDone(s: DailySession): Boolean = trainingDone(s) && status(s, StepKind.PLAY) in finished

    /** The first step still to do, in session order (Play last); null when everything is finished. */
    fun nextUndone(s: DailySession): StepKind? = StepKind.entries.firstOrNull { status(s, it) == StepStatus.PENDING }

    /** The next undone step after [from] (skipping `rest` steps); null = none left. */
    fun nextAfter(s: DailySession, from: StepKind): StepKind? =
        StepKind.entries.drop(from.ordinal + 1).firstOrNull { status(s, it) == StepStatus.PENDING }

    /** The last training step that exists today (its completion opens the Recap). */
    fun lastTrainingStep(s: DailySession): StepKind? =
        StepKind.entries.filter { it.training }.lastOrNull { status(s, it) != StepStatus.EMPTY }

    /** "Partial" recap: a training step was skipped. */
    fun partial(s: DailySession): Boolean = StepKind.entries.filter { it.training }.any { status(s, it) == StepStatus.SKIPPED }

    fun inner(k: StepKind, s: DailySession, p: DayProgress): Pair<Int, Int>? = when (k) {
        StepKind.LEARN -> (p.learn.results.size to LearnRules.PUZZLES).takeIf { p.learn.results.isNotEmpty() }
        StepKind.REVIEW -> {
            val total = (s.step(SessionStepKind.REVIEW).payload as? StepPayload.Review)?.cardIds?.size ?: 0
            (p.review.results.size.coerceAtMost(total) to total).takeIf { total > 0 && p.review.results.isNotEmpty() }
        }
        else -> null
    }

    fun hub(input: HubInput): HubModel {
        val s = input.session
        val p = input.progress
        val noGames = input.studiedGames == 0
        // First day: no review position existed before today and nothing is due (H1 §1.2).
        val firstDay = input.totalCards == 0 && status(s, StepKind.REVIEW) == StepStatus.EMPTY
        val next = nextUndone(s)
        val trainingDone = trainingDone(s)
        val started = s.steps.any { it.status == StepStatus.DONE || it.status == StepStatus.SKIPPED } || p.started.isNotEmpty()
        val nodes = StepKind.entries.map { k ->
            val st = status(s, k)
            val inner = inner(k, s, p)
            val base = StepNode(
                kind = k, state = NodeState.UPCOMING,
                dueCount = (s.step(SessionStepKind.REVIEW).payload as? StepPayload.Review)?.cardIds?.size ?: 0,
                fromEarlierGame = k == StepKind.FIX && input.fixFromEarlierGame,
                pattern = (s.step(SessionStepKind.LEARN).payload as? StepPayload.Learn)?.pattern,
                theme = (s.step(SessionStepKind.LEARN).payload as? StepPayload.Learn)?.puzzleTheme,
                inner = inner,
            )
            when (st) {
                StepStatus.DONE -> base.copy(state = NodeState.DONE)
                StepStatus.SKIPPED -> base.copy(state = NodeState.SKIPPED)
                StepStatus.EMPTY -> when (k) {
                    StepKind.FIX -> when {
                        noGames -> base.copy(state = NodeState.REST, rest = RestReason.NEEDS_GAMES)
                        input.analysing -> base.copy(state = NodeState.PREPARING, rest = RestReason.PREPARING)
                        else -> base.copy(state = NodeState.REST, rest = RestReason.NO_NEW_MISTAKES)
                    }
                    StepKind.REVIEW -> base.copy(state = NodeState.REST, rest = if (firstDay) RestReason.STARTS_TOMORROW else RestReason.NOTHING_DUE)
                    else -> base.copy(state = NodeState.REST)
                }
                StepStatus.PENDING -> when {
                    k == next && (inner != null || k.route in p.started) -> base.copy(state = NodeState.IN_PROGRESS)
                    k == next -> base.copy(state = NodeState.CURRENT)
                    else -> base.copy(state = NodeState.UPCOMING)
                }
            }
        }
        val fixPreparing = nodes[0].state == NodeState.PREPARING
        val kind = when {
            s.steps.all { it.status in finished } -> HubKind.ALL_DONE
            trainingDone -> HubKind.TRAINING_DONE
            fixPreparing && !started -> HubKind.PREPARING
            started -> HubKind.IN_PROGRESS
            else -> HubKind.READY
        }
        val primary: HubPrimary? = when {
            kind == HubKind.ALL_DONE -> null
            kind == HubKind.TRAINING_DONE -> HubPrimary.PlayRapid
            next == null -> null
            started -> HubPrimary.Continue(next, nodes[next.ordinal].inner?.first?.plus(1)?.coerceAtMost(nodes[next.ordinal].inner!!.second), nodes[next.ordinal].inner?.second)
            next == StepKind.LEARN && (fixPreparing || noGames) -> HubPrimary.StartWithLearn
            else -> HubPrimary.Start
        }
        return HubModel(
            kind = kind, steps = nodes, target = if (primary == null) null else next, primary = primary,
            firstDay = firstDay, noGames = noGames, minutesLeft = minutesLeft(s, p), goalMinutes = s.goalMinutes, started = started,
        )
    }

    /** Rough minutes left for the eyebrow: Fix 2, Learn 4 (1 for the idea + 1 per puzzle), Review 1 per position. */
    fun minutesLeft(s: DailySession, p: DayProgress): Int {
        var m = 0
        if (status(s, StepKind.FIX) == StepStatus.PENDING) m += 2
        if (status(s, StepKind.LEARN) == StepStatus.PENDING) m += (if (p.learn.ideaSeen) 0 else 1) + (LearnRules.PUZZLES - p.learn.results.size).coerceAtLeast(0)
        if (status(s, StepKind.REVIEW) == StepStatus.PENDING) {
            val total = (s.step(SessionStepKind.REVIEW).payload as? StepPayload.Review)?.cardIds?.size ?: 0
            m += (total - p.review.results.size).coerceAtLeast(0)
        }
        return m.coerceAtLeast(1)
    }
}

object LearnRules {
    const val PUZZLES = 3
    /** A puzzle with this many wrong tries (or the answer shown) goes to the reviews (S2b). */
    const val MISSED_AFTER_WRONG = 2
}

object ReviewRules {
    /** Positions per session (00 §4); more due ones are offered as optional "Review more". */
    const val CAP = 4
    const val UNDO_MS = 8_000L
}

/** Where a step's "Next" goes (02 §0.1). */
sealed interface NextTarget {
    data class Step(val kind: StepKind) : NextTarget
    /** The last training step is finished: «أنهِ الجلسة» → Recap. */
    data object Recap : NextTarget
    data object Today : NextTarget
}

object StepFlow {
    /**
     * After [current]: the next undone training step (after it in order, else any earlier one left), skipping `rest`
     * steps; when no training step is left, the Recap (from Play: back to Today).
     */
    fun next(s: DailySession, current: StepKind): NextTarget {
        if (!current.training) return NextTarget.Today
        val pending = StepKind.entries.filter { it.training && it != current && SessionLogic.status(s, it) == StepStatus.PENDING }
        if (pending.isEmpty()) return NextTarget.Recap
        return NextTarget.Step(pending.firstOrNull { it.ordinal > current.ordinal } ?: pending.first())
    }

    /** Progress-bar segments: done = full, skipped/rest = empty, [current] filled to [fraction]. */
    fun segments(s: DailySession, current: StepKind, fraction: Float): List<Pair<SegmentKind, Float>> = StepKind.entries.map { k ->
        val st = SessionLogic.status(s, k)
        when {
            st == StepStatus.DONE -> SegmentKind.DONE to 1f
            k == current -> SegmentKind.CURRENT to fraction.coerceIn(0f, 1f)
            st == StepStatus.SKIPPED || st == StepStatus.EMPTY -> SegmentKind.EMPTY to 0f
            else -> SegmentKind.UPCOMING to 0f
        }
    }
}

enum class SegmentKind { DONE, CURRENT, UPCOMING, EMPTY }
