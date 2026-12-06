package io.miro.shah.feature.today

import io.miro.shah.core.data.db.MomentAttemptEntity

/** Pure rules of the moment trainer (unit-tested through the ViewModels and directly). */
object TodayLogic {


    /** Result of a moment in the trainer run that started at [since] (earlier attempts belong to earlier runs). */
    fun status(key: MomentKey, attempts: List<MomentAttemptEntity>, since: Long): MomentStatus {
        val mine = attempts.filter { it.gameKey == key.gameKey && it.ply == key.ply && it.attemptedAt >= since }
        if (mine.isEmpty()) return MomentStatus.TODO
        return if (mine.any { it.found && !it.revealed }) MomentStatus.FOUND else MomentStatus.REVISIT
    }


}

/** Shah pattern (`Theme` name, or a chesskey theme) → Lichess puzzle theme, same table as `:core:data`'s recommender. */
object PuzzleThemeFor {
    fun pattern(pattern: String): String? =
        io.miro.shah.core.data.profile.ProfileAggregates.PUZZLE_THEME[io.miro.shah.core.data.profile.ProfileAggregates.pattern(pattern)]
}
