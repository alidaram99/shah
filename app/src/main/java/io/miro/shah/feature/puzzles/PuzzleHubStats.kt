package io.miro.shah.feature.puzzles

import io.miro.shah.core.data.db.CardKind
import io.miro.shah.core.data.db.PuzzleAttemptEntity
import io.miro.shah.core.data.db.PuzzleEntity
import io.miro.shah.core.data.db.ReviewCardEntity
import io.miro.shah.core.data.profile.ProfileAggregates
import io.miro.shah.core.data.puzzles.ThemeProgress
import io.miro.shah.core.designsystem.ltrIsolate
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** A single chronological point on the player's rated puzzle trajectory. */
data class RatingTrendPoint(
    val index: Int,
    val rating: Int,
    val attemptedAt: Long,
)

/** Reconstructed Glicko-1 puzzle rating trajectory and recent delta for the Puzzles hub. */
data class PuzzleRatingTrend(
    val currentRating: Int,
    /** Downsampled chronological trajectory; empty when fewer than 2 rated attempts exist. */
    val points: List<RatingTrendPoint>,
    /** Rating change over the recent window (up to last 10 rated attempts); null when < 2 rated attempts. */
    val recentDelta: Int?,
    /** Total rated attempts that entered the Glicko calculation. */
    val ratedAttempts: Int,
    val minRating: Int,
    val maxRating: Int,
) {
    val hasTrend: Boolean get() = points.size >= 2
}

/** Result of comparing a finished Sprint/Survival run against the previous personal best. */
data class PersonalBestUpdate(
    val previousBest: Int,
    val newBest: Int,
    val isNewPersonalBest: Boolean,
)

/** Per-theme attempt/solve summary for the Puzzles hub. */
data class PuzzleThemeStat(
    val theme: String,
    val attempts: Int,
    val solved: Int,
) {
    /** Rounded solve percentage (0..100), or null when the theme has not been attempted yet. */
    val solvePercent: Int?
        get() = if (attempts <= 0) null
        else ((solved.coerceIn(0, attempts) * 100.0) / attempts).roundToInt().coerceIn(0, 100)

    /** True when the player has tried this theme enough times and struggles with it (< 60% after >= 3 attempts). */
    val needsWork: Boolean
        get() = attempts >= PuzzleHubStats.NEEDS_WORK_MIN_ATTEMPTS &&
            (solvePercent ?: 100) < PuzzleHubStats.NEEDS_WORK_MAX_PERCENT
}

enum class ThemeFilterMode { ALL, NEEDS_WORK }

/** Readiness counts for the "From my games" personal puzzle queue (R8: always playable, never capped). */
data class PersonalPuzzleReadyCount(
    /** Non-suspended MOMENT/PATTERN cards currently due (`due <= nowMs`). */
    val dueNow: Int,
    /** All non-suspended MOMENT/PATTERN cards available for practice anytime. */
    val totalAvailable: Int,
)

/** Informational status for today's daily puzzle (R8: never locks or blocks replaying). */
data class DailyPuzzleStatus(
    val puzzleId: String?,
    val theme: String?,
    val rating: Int?,
    val solvedToday: Boolean,
)

/** Complete pure snapshot rendered by [PuzzleHub]. */
data class PuzzleHubSnapshot(
    val trend: PuzzleRatingTrend,
    val sprintBest: Int,
    val survivalBest: Int,
    val personalReady: PersonalPuzzleReadyCount,
    val daily: DailyPuzzleStatus,
    val themes: List<PuzzleThemeStat>,
) {
    val needsWorkCount: Int get() = themes.count { it.needsWork }
}

/**
 * Pure, deterministic analytics and personal-record calculations for the Puzzles hub and
 * Sprint/Survival runs. Uses existing `:core:data` entities and matches [ProfileAggregates.puzzleRating].
 */
object PuzzleHubStats {
    const val KV_PB_SPRINT = "puzzle.pb.sprint"
    const val KV_PB_SURVIVAL = "puzzle.pb.survival"

    const val DEFAULT_MAX_TREND_POINTS = 24
    const val DEFAULT_DELTA_WINDOW = 10
    const val NEEDS_WORK_MIN_ATTEMPTS = 3
    const val NEEDS_WORK_MAX_PERCENT = 60

    private const val CHALLENGE_MAX_MISSES = 3
    private const val SPRINT_WINDOW_MS = 185_000L
    private const val SURVIVAL_SESSION_GAP_MS = 30 * 60_000L

    fun kvKeyForMode(mode: PuzzleMode): String? = when (mode) {
        PuzzleMode.SPRINT -> KV_PB_SPRINT
        PuzzleMode.SURVIVAL -> KV_PB_SURVIVAL
        else -> null
    }

    /**
     * Reconstructs the chronological Glicko-1 puzzle rating trajectory from [attempts], using the
     * exact filtering, sorting, and update math of [ProfileAggregates.puzzleRating].
     */
    fun buildRatingTrend(
        attempts: List<PuzzleAttemptEntity>,
        baseRating: Int?,
        deviationOf: (String) -> Int? = { null },
        maxPoints: Int = DEFAULT_MAX_TREND_POINTS,
        deltaWindow: Int = DEFAULT_DELTA_WINDOW,
    ): PuzzleRatingTrend {
        require(maxPoints >= 2) { "maxPoints must be >= 2" }
        require(deltaWindow >= 1) { "deltaWindow must be >= 1" }

        val q = ln(10.0) / 400.0
        var rating = (baseRating ?: 800).toDouble()
        val initialClamped = rating.toInt().coerceIn(ProfileAggregates.PUZZLE_MIN_RATING, ProfileAggregates.PUZZLE_MAX_RATING)
        var rd = 350.0
        var last: Long? = null

        val rated = attempts
            .asSequence()
            .filter { (it.mode == null || it.mode == "RATED") && !(it.solved && it.hintUsed) }
            .sortedWith(compareBy({ it.attemptedAt }, { it.id }))
            .toList()

        val fullPoints = ArrayList<RatingTrendPoint>(rated.size)
        for ((idx, a) in rated.withIndex()) {
            val days = last?.let { ((a.attemptedAt - it) / 86_400_000.0).coerceAtLeast(0.0) } ?: 0.0
            rd = sqrt(rd * rd + 34.6 * 34.6 * days).coerceAtMost(350.0)
            val opponentRd = (deviationOf(a.puzzleId) ?: 75).toDouble()
            val g = 1.0 / sqrt(1.0 + 3.0 * q * q * opponentRd * opponentRd / (Math.PI * Math.PI))
            val expected = 1.0 / (1.0 + 10.0.pow(g * (a.puzzleRating - rating) / 400.0))
            val precision = 1.0 / (rd * rd) + q * q * g * g * expected * (1.0 - expected)
            rating += q / precision * g * ((if (a.solved) 1.0 else 0.0) - expected)
            rd = sqrt(1.0 / precision)
            last = a.attemptedAt
            val clamped = rating.toInt().coerceIn(ProfileAggregates.PUZZLE_MIN_RATING, ProfileAggregates.PUZZLE_MAX_RATING)
            fullPoints += RatingTrendPoint(index = idx, rating = clamped, attemptedAt = a.attemptedAt)
        }

        val currentRating = rating.toInt().coerceIn(ProfileAggregates.PUZZLE_MIN_RATING, ProfileAggregates.PUZZLE_MAX_RATING)
        if (fullPoints.size < 2) {
            return PuzzleRatingTrend(
                currentRating = currentRating,
                points = emptyList(),
                recentDelta = null,
                ratedAttempts = fullPoints.size,
                minRating = currentRating,
                maxRating = currentRating,
            )
        }

        val anchorRating = if (fullPoints.size > deltaWindow) {
            fullPoints[fullPoints.size - 1 - deltaWindow].rating
        } else {
            initialClamped
        }
        val recentDelta = currentRating - anchorRating
        val sampled = downsample(fullPoints, maxPoints)
        return PuzzleRatingTrend(
            currentRating = currentRating,
            points = sampled,
            recentDelta = recentDelta,
            ratedAttempts = fullPoints.size,
            minRating = sampled.minOf { it.rating },
            maxRating = sampled.maxOf { it.rating },
        )
    }

    private fun downsample(points: List<RatingTrendPoint>, maxPoints: Int): List<RatingTrendPoint> {
        if (points.size <= maxPoints) return points
        val step = (points.size - 1).toDouble() / (maxPoints - 1)
        return List(maxPoints) { k ->
            val idx = when (k) {
                0 -> 0
                maxPoints - 1 -> points.lastIndex
                else -> (k * step).roundToInt().coerceIn(1, points.lastIndex - 1)
            }
            points[idx]
        }
    }

    /**
     * Infers the best clean run score for [mode] (`SPRINT` or `SURVIVAL`) from historical attempt rows,
     * used as a non-regressing fallback/backfill when KV has not yet persisted a record.
     */
    fun inferBestRunFromAttempts(attempts: List<PuzzleAttemptEntity>, mode: PuzzleMode): Int {
        if (mode != PuzzleMode.SPRINT && mode != PuzzleMode.SURVIVAL) return 0
        val modeAttempts = attempts
            .asSequence()
            .filter { it.mode == mode.name }
            .sortedWith(compareBy({ it.attemptedAt }, { it.id }))
            .toList()
        if (modeAttempts.isEmpty()) return 0

        var best = 0
        var runSolved = 0
        var runMisses = 0
        var runStartAt: Long? = null
        var lastAt: Long? = null

        for (a in modeAttempts) {
            val expired = when (mode) {
                PuzzleMode.SPRINT -> runStartAt != null && (a.attemptedAt - runStartAt > SPRINT_WINDOW_MS)
                PuzzleMode.SURVIVAL -> lastAt != null && (a.attemptedAt - lastAt > SURVIVAL_SESSION_GAP_MS)
                else -> false
            }
            if (expired) {
                runSolved = 0
                runMisses = 0
                runStartAt = null
            }
            if (runStartAt == null) runStartAt = a.attemptedAt

            if (a.solved && !a.hintUsed) {
                runSolved++
                if (runSolved > best) best = runSolved
            } else {
                runMisses++
                if (runMisses >= CHALLENGE_MAX_MISSES) {
                    runSolved = 0
                    runMisses = 0
                    runStartAt = null
                }
            }
            lastAt = a.attemptedAt
        }
        return best
    }

    /** Combines persisted KV personal best with historical backfill without ever regressing. */
    fun effectivePersonalBest(
        storedKv: Int?,
        attempts: List<PuzzleAttemptEntity>,
        mode: PuzzleMode,
    ): Int = maxOf((storedKv ?: 0).coerceAtLeast(0), inferBestRunFromAttempts(attempts, mode))

    /** Evaluates whether a completed Sprint/Survival run beat [previousBest]. Never regresses. */
    fun evaluatePersonalBest(previousBest: Int, runSolved: Int): PersonalBestUpdate {
        val safePrev = previousBest.coerceAtLeast(0)
        val safeRun = runSolved.coerceAtLeast(0)
        val beaten = safeRun > 0 && safeRun > safePrev
        return PersonalBestUpdate(
            previousBest = safePrev,
            newBest = if (beaten) safeRun else safePrev,
            isNewPersonalBest = beaten,
        )
    }

    /**
     * Joins [availableThemes] with per-theme [progress] and orders themes so weak attempted themes
     * (< 60% after >= 3 attempts) surface first, followed by other attempted themes (lowest solve % first),
     * followed by unattempted themes alphabetically. Never hides any known theme.
     */
    fun buildThemeStats(
        availableThemes: Collection<String>,
        progress: List<ThemeProgress>,
        knownThemes: Set<String> = PuzzleThemes.known,
    ): List<PuzzleThemeStat> {
        val byTheme = progress.associateBy { it.theme }
        return availableThemes
            .asSequence()
            .filter { it in knownThemes }
            .distinct()
            .map { theme ->
                val p = byTheme[theme]
                PuzzleThemeStat(theme = theme, attempts = p?.attempts ?: 0, solved = p?.solved ?: 0)
            }
            .sortedWith(
                compareBy<PuzzleThemeStat> { stat ->
                    when {
                        stat.needsWork -> 0
                        stat.attempts > 0 -> 1
                        else -> 2
                    }
                }
                    .thenBy { it.solvePercent ?: 101 }
                    .thenByDescending { it.attempts }
                    .thenBy { it.theme },
            )
            .toList()
    }

    fun filterThemeStats(stats: List<PuzzleThemeStat>, filter: ThemeFilterMode): List<PuzzleThemeStat> =
        when (filter) {
            ThemeFilterMode.ALL -> stats
            ThemeFilterMode.NEEDS_WORK -> stats.filter { it.needsWork }
        }

    /** Counts non-suspended FSRS MOMENT and PATTERN cards due now vs total available. */
    fun countPersonalReady(cards: List<ReviewCardEntity>, nowMs: Long): PersonalPuzzleReadyCount {
        val eligible = cards.filter {
            !it.suspended && (it.kind == CardKind.MOMENT.name || it.kind == CardKind.PATTERN.name)
        }
        return PersonalPuzzleReadyCount(
            dueNow = eligible.count { it.due <= nowMs },
            totalAvailable = eligible.size,
        )
    }

    /**
     * Computes informational status for today's daily puzzle. Strictly informational (R8):
     * solving today's daily puzzle never blocks replaying or doing more puzzles.
     */
    fun dailyPuzzleStatus(
        dailyPuzzle: PuzzleEntity?,
        attempts: List<PuzzleAttemptEntity>,
        today: LocalDate,
        zone: ZoneId = ZoneId.systemDefault(),
    ): DailyPuzzleStatus {
        if (dailyPuzzle == null) {
            return DailyPuzzleStatus(puzzleId = null, theme = null, rating = null, solvedToday = false)
        }
        val dayStartMs = today.atStartOfDay(zone).toInstant().toEpochMilli()
        val dayEndMs = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val solvedToday = attempts.any { a ->
            a.puzzleId == dailyPuzzle.id && a.solved && a.attemptedAt in dayStartMs until dayEndMs
        }
        val primaryTheme = dailyPuzzle.themes
            .split(Regex("[\\s,]+"))
            .firstOrNull { it in PuzzleThemes.known }
        return DailyPuzzleStatus(
            puzzleId = dailyPuzzle.id,
            theme = primaryTheme,
            rating = dailyPuzzle.rating,
            solvedToday = solvedToday,
        )
    }

    /** Formats a signed rating delta (`+18`, `-12`, `0`) with LTR isolation for Arabic RTL safety. */
    fun formatRatingDelta(delta: Int): String = when {
        delta > 0 -> ltrIsolate("+$delta")
        delta < 0 -> ltrIsolate("$delta")
        else -> ltrIsolate("0")
    }
}
