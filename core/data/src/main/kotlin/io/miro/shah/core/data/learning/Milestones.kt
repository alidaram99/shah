package io.miro.shah.core.data.learning

import io.miro.shah.core.analysis.Accuracy
import io.miro.shah.core.analysis.WinChance
import io.miro.shah.core.data.db.AnalysisEntity
import io.miro.shah.core.data.db.AnalysisSource
import io.miro.shah.core.data.db.GameEntity
import io.miro.shah.core.data.db.MoveEntity
import io.miro.shah.core.data.db.ProfileSnapshotEntity
import io.miro.shah.core.data.db.PuzzleAttemptEntity
import io.miro.shah.core.data.library.TimeClasses
import io.miro.shah.core.data.profile.ProfileAggregates
import kotlinx.serialization.Serializable

@Serializable
enum class MilestoneKind { NEMESIS, CLEAN_GAMES, ACCURACY, PUZZLE_RATING, CHESSCOM_RATING, COURSE, STAGE }

@Serializable
data class MilestoneKey(val kind: MilestoneKind, val subject: String = "", val target: Int = 0)

@Serializable
data class EarnedMilestone(val key: MilestoneKey, val earnedAt: Long, val celebrated: Boolean = false)

data class MilestoneTarget(val key: MilestoneKey, val current: Double? = null, val total: Int? = null)

data class MilestoneSnapshot(
    val earned: List<EarnedMilestone>,
    val next: List<MilestoneTarget>,
)

/** Only groups whose required lessons are all available are offered as reachable. */
data class MilestoneCurriculum(val key: MilestoneKey, val lessonIds: Set<String>)

internal data class MilestoneEvidence(
    val earned: Map<MilestoneKey, Long>,
    val next: List<MilestoneTarget>,
)

internal object MilestoneRules {
    private val ratingTargets = listOf(700, 800, 900, 1000, 1200)
    private val accuracyTargets = listOf(80, 85, 90)
    private const val CLEAN_TARGET = 10

    fun evaluate(
        games: List<GameEntity>,
        analyses: List<AnalysisEntity>,
        ownerMoves: List<MoveEntity>,
        ratings: List<ProfileSnapshotEntity>,
        attempts: List<PuzzleAttemptEntity>,
        deviations: Map<String, Int>,
        nemesisRecords: Collection<NemesisSealRecord>,
        nemeses: List<NemesisState>,
        lessons: Map<String, LessonProgress>,
        curriculum: List<MilestoneCurriculum>,
        observedAt: Long,
    ): MilestoneEvidence {
        val earned = mutableMapOf<MilestoneKey, Long>()
        val next = mutableListOf<MilestoneTarget>()
        val byAnalysis = ownerMoves.filter { it.owner }.groupBy { it.analysisId }
        val ready = ProfileAggregates.statsAnalyses(analyses)
        val full = ProfileAggregates.statsAnalyses(analyses.filter { it.level == "full" })
        val shah = ProfileAggregates.statsAnalyses(analyses.filter { it.source == AnalysisSource.SHAH_ENGINE })
        val orderedGames = games.sortedWith(compareBy<GameEntity> { it.endTimeMs }.thenBy { it.key })
        var run = 0
        var bestRun = 0
        var runVerifiedAt = 0L
        var bestAccuracy: Double? = null
        val cleanKey = MilestoneKey(MilestoneKind.CLEAN_GAMES, target = CLEAN_TARGET)

        for (game in orderedGames) {
            val analysis = full[game.key]
            if (game.endTimeMs != null && game.key in ready) {
                val moves = byAnalysis[analysis?.id].orEmpty()
                val clean = analysis != null && completeOwnerMoves(game, moves) && moves.none { move ->
                    move.themes.orEmpty().split(' ').any { ProfileAggregates.pattern(it) == "HANGING_PIECE" }
                }
                run = if (clean) run + 1 else 0
                bestRun = maxOf(run, bestRun)
                runVerifiedAt = if (clean) maxOf(runVerifiedAt, analysis!!.createdAt) else 0L
                if (run == CLEAN_TARGET) earned.putIfAbsent(cleanKey, runVerifiedAt)
            }

            val calibrated = shah[game.key] ?: continue
            val moves = byAnalysis[calibrated.id].orEmpty()
            if (!completeOwnerMoves(game, moves)) continue
            val accuracy = calibratedAccuracy(calibrated, moves)
                ?.takeIf { it.isFinite() && it in 0.0..100.0 } ?: continue
            bestAccuracy = maxOf(bestAccuracy ?: 0.0, accuracy)
            for (target in accuracyTargets.filter { accuracy > it }) {
                val key = MilestoneKey(MilestoneKind.ACCURACY, target = target)
                earned.merge(key, calibrated.createdAt, ::minOf)
            }
        }
        next += MilestoneTarget(cleanKey, bestRun.toDouble())
        next += accuracyTargets.map { MilestoneTarget(MilestoneKey(MilestoneKind.ACCURACY, target = it), bestAccuracy) }

        for (timeClass in TimeClasses.all) {
            val history = ratings.filter { it.timeClass == timeClass }.mapNotNull { r ->
                r.rating?.takeIf { it > 0 }?.let { r.takenAt to it }
            }
            if (history.isNotEmpty() || timeClass == TimeClasses.RAPID) {
                rating(MilestoneKind.CHESSCOM_RATING, timeClass, history, earned, next)
            }
        }
        val firstAttempt = ProfileAggregates.ratedPuzzleAttempts(attempts).firstOrNull()
        if (firstAttempt != null) {
            // Freeze the replay seed to evidence available when rated play began.
            val seed = ratings.lastOrNull {
                it.timeClass == TimeClasses.RAPID && it.takenAt <= firstAttempt.attemptedAt && (it.rating ?: 0) > 0
            }?.rating ?: 800
            val history = listOf(firstAttempt.attemptedAt to seed) +
                ProfileAggregates.puzzleRatingHistory(attempts, seed, deviations::get).toList()
            rating(MilestoneKind.PUZZLE_RATING, "", history, earned, next)
        } else {
            val startingRating = ratings.lastOrNull { it.timeClass == TimeClasses.RAPID && (it.rating ?: 0) > 0 }?.rating ?: 800
            next += ratingTargets.filter { it > startingRating }
                .map { MilestoneTarget(MilestoneKey(MilestoneKind.PUZZLE_RATING, target = it)) }
        }

        nemesisRecords.filter { it.broken || it.timesBroken > 0 || it.knownFirstBreak != null }.forEach { record ->
            earned[MilestoneKey(MilestoneKind.NEMESIS, record.patternKey)] =
                record.knownFirstBreak ?: observedAt
        }
        nemeses.filterNot { it.broken }.forEach { state ->
            next += MilestoneTarget(MilestoneKey(MilestoneKind.NEMESIS, state.patternKey),
                state.earnedSeals.size.toDouble(), NemesisRules.MAX_POWER)
        }
        for ((key, ids) in curriculum) {
            if (ids.isEmpty()) continue
            val completed = ids.mapNotNull { lessons[it]?.completedAt }
            if (completed.size == ids.size) earned[key] = completed.max()
            else next += MilestoneTarget(key, completed.size.toDouble(), ids.size)
        }
        return MilestoneEvidence(earned, next)
    }

    private fun completeOwnerMoves(game: GameEntity, moves: List<MoveEntity>): Boolean {
        val plies = game.plies?.takeIf { it > 0 } ?: return false
        val owner = game.myColor?.takeIf { it == "white" || it == "black" } ?: return false
        val startsWhite = game.startFen?.split(' ')?.getOrNull(1) != "b"
        val first = if ((owner == "white") == startsWhite) 1 else 2
        val expected = (first..plies step 2).toSet()
        return expected.isNotEmpty() && moves.mapTo(hashSetOf()) { it.ply } == expected &&
            moves.all { it.side == owner && it.state != "UNSETTLED" && !it.classification.isNullOrBlank() }
    }

    private fun calibratedAccuracy(analysis: AnalysisEntity, moves: List<MoveEntity>): Double? {
        if (analysis.accuracyVersion == Accuracy.MODEL_VERSION) return analysis.accuracyOwner
        // Older Shah rows predate the version tag. Replay the current formula from saved losses.
        val scored = moves.filter { it.accuracy != null && it.state != "FORCED" && it.state != "UNSETTLED" }
        val values = scored.mapNotNull { m -> m.loss?.takeIf { it.isFinite() }?.let { m.ply to WinChance.moveAccuracy(it) } }
        return if (values.size == scored.size) Accuracy.game(values, emptyList()) else null
    }

    private fun rating(
        kind: MilestoneKind,
        subject: String,
        history: List<Pair<Long, Int>>,
        earned: MutableMap<MilestoneKey, Long>,
        next: MutableList<MilestoneTarget>,
    ) {
        val current = history.lastOrNull()?.second
        for (target in ratingTargets) {
            val key = MilestoneKey(kind, subject, target)
            val crossing = history.zipWithNext().firstOrNull { (before, after) ->
                before.second < target && after.second >= target
            }
            if (crossing != null) earned[key] = crossing.second.first
            else if (current == null || current < target) next += MilestoneTarget(key, current?.toDouble())
        }
    }
}
