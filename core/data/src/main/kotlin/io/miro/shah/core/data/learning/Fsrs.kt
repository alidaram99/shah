package io.miro.shah.core.data.learning

import io.miro.shah.core.data.Times
import io.miro.shah.core.data.db.CardState
import io.miro.shah.core.data.db.Rating
import io.miro.shah.core.data.db.ReviewCardEntity
import io.miro.shah.core.data.db.ReviewLogEntity
import io.miro.shah.core.data.db.ReviewSource
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * FSRS v5 parameters. [w] are the 19 model weights (defaults = FSRS-5 defaults, as shipped by ts-fsrs 4.x);
 * [requestRetention] is the "retention target" (probability of remembering a card when it comes due).
 */
data class FsrsParameters(
    val w: List<Double> = DEFAULT_W,
    val requestRetention: Double = DEFAULT_RETENTION,
    val maximumInterval: Int = 36_500,
) {
    init {
        require(w.size == 19) { "FSRS-5 needs 19 weights" }
        require(requestRetention > 0 && requestRetention <= 1) { "retention must be in (0, 1]" }
    }

    companion object {
        val DEFAULT_W = listOf(
            0.40255, 1.18385, 3.173, 15.69105, 7.1949, 0.5345, 1.4604, 0.0046, 1.54575,
            0.1192, 1.01925, 1.9395, 0.11, 0.29605, 2.2698, 0.2315, 2.9898, 0.51655, 0.6621,
        )
        const val DEFAULT_RETENTION = 0.9
        /** The settings screen offers this range; values outside it are clamped when read from storage. */
        const val MIN_RETENTION = 0.70
        const val MAX_RETENTION = 0.97
    }
}

/** A review result: the card after the answer and the log row to store (cardId = the card's id). */
data class ScheduleResult(val card: ReviewCardEntity, val log: ReviewLogEntity)

/**
 * FSRS v5 scheduler, long-term only (every interval is ≥ 1 day; no minute learning steps), without fuzz, so it is
 * fully deterministic. It reproduces ts-fsrs 4.7.1 `LongTermScheduler` (`enable_short_term = false`,
 * `enable_fuzz = false`) number for number, including its 8-decimal rounding — see `FsrsTest`, whose golden vectors
 * come from ts-fsrs's own long-term scheduler tests.
 *
 * Days are calendar days in [zone] (ts-fsrs uses UTC; the app passes the phone's zone so "tomorrow" means the
 * user's tomorrow). Pure: no I/O, no clock.
 */
class FsrsScheduler(val params: FsrsParameters = FsrsParameters(), private val zone: ZoneId = ZoneOffset.UTC) {
    private val w = params.w
    /** Interval multiplier for the retention target (1.0 at 0.9). */
    val intervalModifier: Double = round8((params.requestRetention.pow(1 / DECAY) - 1) / FACTOR)

    /** Probability (0..1) of recalling [card] at [now]; 0 for a new card. */
    fun retrievability(card: ReviewCardEntity, now: Long): Double {
        if (card.state == CardState.NEW.name || card.stability <= 0) return 0.0
        return forgettingCurve(elapsedDays(card.lastReview, now), card.stability)
    }

    /** Days until the next review for each answer (what the four buttons would schedule), without changing anything. */
    fun preview(card: ReviewCardEntity, now: Long): Map<Rating, Int> = outcomes(card, now).mapValues { it.value.interval }

    /** Applies [rating] at [now]. [source]/[gameKey] are copied into the log. */
    fun schedule(
        card: ReviewCardEntity,
        rating: Rating,
        now: Long,
        source: ReviewSource = ReviewSource.USER,
        gameKey: String? = null,
    ): ScheduleResult {
        val isNew = card.state == CardState.NEW.name
        val elapsed = if (isNew) 0 else elapsedDays(card.lastReview, now)
        val o = outcomes(card, now).getValue(rating)
        val next = card.copy(
            due = now + o.interval * Times.DAY_MS,
            stability = o.stability,
            difficulty = o.difficulty,
            reps = card.reps + 1,
            lapses = card.lapses + if (!isNew && rating == Rating.AGAIN) 1 else 0,
            lastReview = now,
            state = if (rating == Rating.AGAIN) CardState.RELEARNING.name else CardState.REVIEW.name,
            updatedAt = now,
        )
        val log = ReviewLogEntity(
            cardId = card.id, rating = rating.name, state = card.state, elapsedDays = elapsed, scheduledDays = o.interval,
            stability = o.stability, difficulty = o.difficulty, previousDue = if (isNew) null else card.due,
            reviewedAt = now, source = source.name, gameKey = gameKey,
        )
        return ScheduleResult(next, log)
    }

    private data class Outcome(val stability: Double, val difficulty: Double, val interval: Int)

    private fun outcomes(card: ReviewCardEntity, now: Long): Map<Rating, Outcome> {
        val raw: Map<Rating, Pair<Double, Double>> // rating → (stability, difficulty)
        if (card.state == CardState.NEW.name) {
            raw = Rating.entries.associateWith { g -> initStability(g) to initDifficulty(g) }
        } else {
            val elapsed = elapsedDays(card.lastReview, now)
            val d = card.difficulty
            val s = card.stability
            val r = forgettingCurve(elapsed, s)
            raw = Rating.entries.associateWith { g ->
                if (g == Rating.AGAIN) {
                    // ts-fsrs: clamp(stability, S_MIN, s_after_fail) — never above the pre-lapse stability.
                    min(max(s, S_MIN), nextForgetStability(d, s, r)) to nextDifficulty(d, g)
                } else {
                    nextRecallStability(d, s, r, g) to nextDifficulty(d, g)
                }
            }
        }
        var again = nextInterval(raw.getValue(Rating.AGAIN).first)
        var hard = nextInterval(raw.getValue(Rating.HARD).first)
        var good = nextInterval(raw.getValue(Rating.GOOD).first)
        var easy = nextInterval(raw.getValue(Rating.EASY).first)
        again = min(again, hard)
        hard = max(hard, again + 1)
        good = max(good, hard + 1)
        easy = max(easy, good + 1)
        val ivl = mapOf(Rating.AGAIN to again, Rating.HARD to hard, Rating.GOOD to good, Rating.EASY to easy)
        return raw.mapValues { (g, sd) -> Outcome(sd.first, sd.second, ivl.getValue(g)) }
    }

    // ---- FSRS-5 formulas (ts-fsrs 4.7.1 algorithm.ts) ----

    fun forgettingCurve(elapsedDays: Int, stability: Double): Double =
        round8((1 + FACTOR * elapsedDays / stability).pow(DECAY))

    fun initStability(g: Rating): Double = max(w[g.value - 1], 0.1)

    fun initDifficulty(g: Rating): Double = constrainDifficulty(w[4] - exp((g.value - 1) * w[5]) + 1)

    fun nextInterval(stability: Double): Int =
        min(max(1, jsRound(stability * intervalModifier)), params.maximumInterval)

    fun nextDifficulty(d: Double, g: Rating): Double {
        val delta = -w[6] * (g.value - 3)
        val next = d + round8(delta * (10 - d) / 9)
        return constrainDifficulty(round8(w[7] * initDifficulty(Rating.EASY) + (1 - w[7]) * next))
    }

    fun nextRecallStability(d: Double, s: Double, r: Double, g: Rating): Double {
        val hardPenalty = if (g == Rating.HARD) w[15] else 1.0
        val easyBonus = if (g == Rating.EASY) w[16] else 1.0
        val v = s * (1 + exp(w[8]) * (11 - d) * s.pow(-w[9]) * (exp((1 - r) * w[10]) - 1) * hardPenalty * easyBonus)
        return round8(v.coerceIn(S_MIN, MAX_S))
    }

    fun nextForgetStability(d: Double, s: Double, r: Double): Double {
        val v = w[11] * d.pow(-w[12]) * ((s + 1).pow(w[13]) - 1) * exp((1 - r) * w[14])
        return round8(v.coerceIn(S_MIN, MAX_S))
    }

    private fun constrainDifficulty(d: Double): Double = min(max(round8(d), 1.0), 10.0)

    /** Whole calendar days between [last] and [now] in [zone] (0 when unknown). */
    fun elapsedDays(last: Long?, now: Long): Int {
        if (last == null) return 0
        val a = Instant.ofEpochMilli(last).atZone(zone).toLocalDate()
        val b = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        return ChronoUnit.DAYS.between(a, b).toInt().coerceAtLeast(0)
    }

    companion object {
        const val DECAY = -0.5
        const val FACTOR = 19.0 / 81.0
        const val S_MIN = 0.01
        const val MAX_S = 36_500.0

        /** JavaScript `+x.toFixed(8)` (exact binary value, ties up). */
        internal fun round8(x: Double): Double = BigDecimal(x).setScale(8, RoundingMode.HALF_UP).toDouble()

        /** JavaScript `Math.round` (ties toward +∞). */
        private fun jsRound(x: Double): Int = floor(x + 0.5).toInt()
    }
}
