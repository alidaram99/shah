package io.miro.shah.feature.today

import io.miro.shah.core.data.db.MomentAttemptEntity
import io.miro.shah.core.data.profile.PuzzleRecommendation
import java.time.LocalDate

/** Pure rules of the daily session (unit-tested through the ViewModels and directly). */
object TodayLogic {

    /**
     * Days in a row with any training (a moment or a puzzle). Today counts once he trains; until then the streak
     * from yesterday still stands (never "you lost your streak" in the morning).
     */
    fun streak(trainingDays: Set<String>, today: String): Int {
        var day = LocalDate.parse(today)
        if (today !in trainingDays) day = day.minusDays(1)
        var n = 0
        while (day.toString() in trainingDays) { n++; day = day.minusDays(1) }
        return n
    }

    /** Result of a moment in the session that started at [since] (attempts before it belong to earlier days). */
    fun status(key: MomentKey, attempts: List<MomentAttemptEntity>, since: Long): MomentStatus {
        val mine = attempts.filter { it.gameKey == key.gameKey && it.ply == key.ply && it.attemptedAt >= since }
        if (mine.isEmpty()) return MomentStatus.TODO
        return if (mine.any { it.found && !it.revealed }) MomentStatus.FOUND else MomentStatus.REVISIT
    }

    /**
     * Today's plan: kept for the whole day once made. While none of its moments has been tried yet it is topped up
     * to [TodayPlan.MOMENTS_PER_DAY] from the selector (analysis may finish later in the day). A new day = a new plan.
     */
    fun plan(
        existing: TodayPlan?,
        today: String,
        now: Long,
        candidates: List<TrainingMoment>,
        recommendation: PuzzleRecommendation,
        attempts: List<MomentAttemptEntity>,
    ): TodayPlan {
        val firstTheme = candidates.firstNotNullOfOrNull { c -> c.themes.firstNotNullOfOrNull { PuzzleThemeFor.pattern(it) } }
        if (existing == null || existing.day != today) {
            return TodayPlan(
                day = today, createdAt = now, moments = candidates.take(TodayPlan.MOMENTS_PER_DAY).map { it.key },
                puzzleTheme = if (recommendation.reason == "default" && firstTheme != null) firstTheme else recommendation.theme,
                puzzleMin = recommendation.minRating, puzzleMax = recommendation.maxRating,
            )
        }
        val started = existing.moments.any { status(it, attempts, existing.createdAt) != MomentStatus.TODO }
        if (started || existing.moments.size >= TodayPlan.MOMENTS_PER_DAY) return existing
        val extra = candidates.map { it.key }.filter { it !in existing.moments }
        if (extra.isEmpty()) return existing
        return existing.copy(moments = (existing.moments + extra).take(TodayPlan.MOMENTS_PER_DAY))
    }

    /** "Good morning" (5–11), "Good afternoon" (12–16), "Good evening" (17–4). */
    fun partOfDay(hour: Int): PartOfDay = when (hour) {
        in 5..11 -> PartOfDay.MORNING
        in 12..16 -> PartOfDay.AFTERNOON
        else -> PartOfDay.EVENING
    }
}

enum class PartOfDay { MORNING, AFTERNOON, EVENING }

/** Shah pattern (`Theme` name, or a chesskey theme) → Lichess puzzle theme, same table as `:core:data`'s recommender. */
object PuzzleThemeFor {
    fun pattern(pattern: String): String? =
        io.miro.shah.core.data.profile.ProfileAggregates.PUZZLE_THEME[io.miro.shah.core.data.profile.ProfileAggregates.pattern(pattern)]
}
