package io.miro.shah.core.data.learning

import io.miro.shah.core.data.Times
import io.miro.shah.core.data.db.CardKind
import io.miro.shah.core.data.db.ReviewCardEntity
import io.miro.shah.core.data.db.SessionStepKind
import io.miro.shah.core.data.db.StepStatus
import java.time.LocalDate
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** A training position from the user's games (a key moment): stable identity (game, ply). */
@Serializable
data class MomentRef(val gameKey: String, val ply: Int)

/** The content of one session step, stored as JSON in `session_steps.payloadJson`. */
@Serializable
sealed interface StepPayload {
    /** Fix: 1–3 positions from recent games, on [pattern] when possible. */
    @Serializable @SerialName("fix")
    data class Fix(val pattern: String?, val moments: List<MomentRef>) : StepPayload

    /** Learn: one idea — [pattern] with its Lichess puzzle theme [puzzleTheme]. [reason]: see [SessionRules]. */
    @Serializable @SerialName("learn")
    data class Learn(val pattern: String?, val puzzleTheme: String, val reason: String) : StepPayload

    /** Review: due cards (ids in `review_cards`), most overdue first. */
    @Serializable @SerialName("review")
    data class Review(val cardIds: List<Long>) : StepPayload

    /** Play: one game on Chess.com (Shah never plays it for the user), with something to watch for. */
    @Serializable @SerialName("play")
    data class Play(val timeClass: String, val timeControl: String, val focusPattern: String?) : StepPayload

    companion object {
        val json = Json { classDiscriminator = "type"; encodeDefaults = true; ignoreUnknownKeys = true }
        fun encode(p: StepPayload): String = json.encodeToString(serializer(), p)
        fun decode(s: String): StepPayload = json.decodeFromString(serializer(), s)
    }
}

data class PlannedStep(val kind: SessionStepKind, val status: StepStatus, val payload: StepPayload)

/** Today's 4-step plan, always in the order FIX, LEARN, REVIEW, PLAY. A step with nothing to do is EMPTY. */
data class SessionPlan(val date: LocalDate, val goalMinutes: Int, val seed: Long, val steps: List<PlannedStep>) {
    fun step(kind: SessionStepKind): PlannedStep = steps.first { it.kind == kind }
}

/** A Fix candidate: a key moment of a studied game (see `ProfileAggregates.selectTodayMoments`). */
data class MomentCandidate(
    val ref: MomentRef,
    val patterns: List<String>,
    val gameEndMs: Long?,
    /** Higher = more worth training (the Today score). */
    val score: Double,
)

data class PlannerInput(
    val date: LocalDate,
    val now: Long,
    val model: PlayerModel,
    /** Due cards, any order (the planner sorts them). */
    val dueCards: List<ReviewCardEntity>,
    val moments: List<MomentCandidate>,
    /** 5, 10 or 20 (other values are rounded to the nearest). */
    val goalMinutes: Int = SessionRules.DEFAULT_GOAL_MINUTES,
    val seed: Long = SessionRules.seedFor(date),
    /** Patterns used by the Learn step on the previous days (newest first), to vary the idea. */
    val recentLearn: List<String> = emptyList(),
    /** Cards due up to this instant count as due today (the end of the session day; default [now]). */
    val dueBy: Long = now,
)

/** Plans a day. Implementations must be pure and deterministic for the same input (including [PlannerInput.seed]). */
fun interface SessionPlanner {
    fun plan(input: PlannerInput): SessionPlan
}

/** Numbers and rules of [DefaultSessionPlanner] (documented in NOTES-memory-core.md). */
object SessionRules {
    const val DEFAULT_GOAL_MINUTES = 10
    val GOALS = listOf(5, 10, 20)
    /** Moments from games that ended within this many days are "recent". */
    const val RECENT_DAYS = 30
    const val DEFAULT_THEME = "hangingPiece"
    const val DEFAULT_PATTERN = "HANGING_PIECE"
    /** The session day starts at 04:00 local time (DECISIONS Q-D1): a session at 01:30 counts for the evening before. */
    const val DAY_START_HOUR = 4

    /** The session day of [now] in [zone] (04:00 boundary). */
    fun sessionDate(now: Long, zone: java.time.ZoneId): LocalDate =
        java.time.Instant.ofEpochMilli(now).atZone(zone).minusHours(DAY_START_HOUR.toLong()).toLocalDate()

    /** First instant of the session day [date] (04:00 local). */
    fun dayStart(date: LocalDate, zone: java.time.ZoneId): Long =
        date.atTime(DAY_START_HOUR, 0).atZone(zone).toInstant().toEpochMilli()

    /** First instant of the session day after the one containing [now]. */
    fun nextDayStart(now: Long, zone: java.time.ZoneId): Long = dayStart(sessionDate(now, zone).plusDays(1), zone)

    fun goal(minutes: Int): Int = GOALS.minBy { kotlin.math.abs(it - minutes) }
    fun fixCount(goal: Int) = when (goal(goal)) { 5 -> 1; 10 -> 2; else -> 3 }
    fun reviewCount(goal: Int) = when (goal(goal)) { 5 -> 2; 10 -> 3; else -> 4 }
    fun playTimeControl(goal: Int) = if (goal(goal) >= 20) "15+10" else "10+0"

    /** The default seed of a day (stable: same date → same seed). */
    fun seedFor(date: LocalDate): Long = date.toEpochDay() * 1_000_003L + 7

    /** Deterministic tie-break key from the seed and a string (FNV-1a 64). */
    fun mix(seed: Long, s: String): Long {
        var h = -0x340d631b7bdddcdbL xor seed
        for (c in s) { h = h xor c.code.toLong(); h *= 0x100000001b3L }
        return h
    }
}

/**
 * The v0.2 daily session:
 * 1. **FIX** — [SessionRules.fixCount] moments (1/2/3 for 5/10/20 min). Candidates from games that ended in the last
 *    [SessionRules.RECENT_DAYS] days (all candidates when there are none); those showing the top weakness first,
 *    then by score, newer game, seeded tie-break. No candidate → EMPTY.
 * 2. **LEARN** — one pattern with a puzzle set: the first not-mastered weakness (model order) that has a puzzle theme
 *    and was not yesterday's Learn (`reason = "top-weakness"` or `"next-weakness"`); with no usable weakness, the
 *    default theme (`hangingPiece`, `reason = "default"`). Ties in rate are broken by the seed.
 * 3. **REVIEW** — [SessionRules.reviewCount] due cards (2/3/4), most overdue first, never a card for a moment already in
 *    FIX. None due → EMPTY (cards are never invented).
 * 4. **PLAY** — one Rapid game on Chess.com (`10+0`, `15+10` for 20 min) with the top weakness as the thing to
 *    watch for.
 */
class DefaultSessionPlanner : SessionPlanner {
    override fun plan(input: PlannerInput): SessionPlan {
        val goal = SessionRules.goal(input.goalMinutes)
        val top = input.model.topWeakness?.key
        val fix = pickFix(input, top, SessionRules.fixCount(goal))
        val learn = pickLearn(input)
        val fixRefs = fix.map { ReviewCardEntity.momentRef(it.gameKey, it.ply) }.toSet()
        val review = input.dueCards
            .filter { !it.suspended && it.due <= maxOf(input.now, input.dueBy) }
            .filterNot { it.kind == CardKind.MOMENT.name && it.refKey in fixRefs }
            .sortedWith(compareBy<ReviewCardEntity> { it.due }.thenBy { it.id })
            .take(SessionRules.reviewCount(goal))
        val steps = listOf(
            PlannedStep(SessionStepKind.FIX, if (fix.isEmpty()) StepStatus.EMPTY else StepStatus.PENDING,
                StepPayload.Fix(top?.takeIf { t -> fix.isNotEmpty() && input.moments.any { it.ref in fix && t in it.patterns } }, fix)),
            PlannedStep(SessionStepKind.LEARN, StepStatus.PENDING, learn),
            PlannedStep(SessionStepKind.REVIEW, if (review.isEmpty()) StepStatus.EMPTY else StepStatus.PENDING,
                StepPayload.Review(review.map { it.id })),
            PlannedStep(SessionStepKind.PLAY, StepStatus.PENDING,
                StepPayload.Play("rapid", SessionRules.playTimeControl(goal), top)),
        )
        return SessionPlan(input.date, goal, input.seed, steps)
    }

    private fun pickFix(input: PlannerInput, top: String?, count: Int): List<MomentRef> {
        val since = input.now - SessionRules.RECENT_DAYS * Times.DAY_MS
        val recent = input.moments.filter { (it.gameEndMs ?: Long.MIN_VALUE) >= since }
        val pool = recent.ifEmpty { input.moments }
        return pool.distinctBy { it.ref }
            .sortedWith(
                compareBy<MomentCandidate> { if (top != null && top in it.patterns) 0 else 1 }
                    .thenByDescending { it.score }
                    .thenByDescending { it.gameEndMs ?: Long.MIN_VALUE }
                    .thenBy { SessionRules.mix(input.seed, "${it.ref.gameKey}@${it.ref.ply}") },
            )
            .take(count).map { it.ref }
    }

    private fun pickLearn(input: PlannerInput): StepPayload.Learn {
        val yesterday = input.recentLearn.firstOrNull()
        val usable = input.model.weaknesses.filter { !it.mastered && it.puzzleTheme != null }
        // Equal rates are ordered by the seed so the choice is stable within a day but can vary across days.
        val ordered = usable.sortedWith(
            compareByDescending<PatternStatus> { it.recentRate }
                .thenBy { SessionRules.mix(input.seed, it.key) },
        )
        val first = ordered.firstOrNull { it.key != yesterday }
        return when {
            first == null && ordered.isNotEmpty() -> StepPayload.Learn(ordered.first().key, ordered.first().puzzleTheme!!, "top-weakness")
            first == null -> StepPayload.Learn(SessionRules.DEFAULT_PATTERN, SessionRules.DEFAULT_THEME, "default")
            first.key == ordered.first().key -> StepPayload.Learn(first.key, first.puzzleTheme!!, "top-weakness")
            else -> StepPayload.Learn(first.key, first.puzzleTheme!!, "next-weakness")
        }
    }
}
