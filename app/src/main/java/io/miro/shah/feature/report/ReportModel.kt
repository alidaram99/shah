package io.miro.shah.feature.report

import io.miro.shah.core.analysis.Phase
import io.miro.shah.core.analysis.Phases
import io.miro.shah.core.analysis.Thresholds
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.feature.review.MoveLabel
import io.miro.shah.feature.review.ReviewGame
import io.miro.shah.feature.review.ReviewMoment

/** One row of the 10-class table (R6): how many moves of each side got the class, and where the first ones are. */
data class ClassRow(
    val label: MoveLabel,
    val mine: Int,
    val theirs: Int,
    /** First ply of his / the opponent's move with this class (1-based), for "row → first example". */
    val firstMine: Int?,
    val firstTheirs: Int?,
) {
    /** The row opens the review at his first example, else the opponent's; none = the row is inert. */
    val target: Int? get() = firstMine ?: firstTheirs
}

/** One phase of the game: how each side played it, as the class its average loss falls into (null = no moves). */
data class PhaseRow(val phase: Phase, val plies: Int, val mine: MoveLabel?, val theirs: MoveLabel?)

/** What the Report shows, computed from the stored review of a game. Pure; unit-tested. */
data class ReportModel(
    val me: Side,
    val myAccuracy: Double?,
    val opponentAccuracy: Double?,
    val classes: List<ClassRow>,
    val phases: List<PhaseRow>,
    /** Key moments, game order, at most [MAX_MOMENTS]; his own errors come first when more exist. */
    val moments: List<ReviewMoment>,
    /** Where "start from the decisive moment" goes: his first own error moment, else the first moment, else null. */
    val decisivePly: Int?,
    /** There are move labels to show (an analysis, Shah's or imported). */
    val hasLabels: Boolean,
) {
    companion object {
        const val MAX_MOMENTS = 10

        fun of(game: ReviewGame): ReportModel {
            val me = game.header.mySide ?: Side.WHITE
            val classes = MoveLabel.entries.map { l ->
                val mine = game.plies.filter { it.side == me && it.label == l }
                val theirs = game.plies.filter { it.side != me && it.label == l }
                ClassRow(l, mine.size, theirs.size, mine.firstOrNull()?.ply, theirs.firstOrNull()?.ply)
            }
            val moments = game.moments.let { all ->
                if (all.size <= MAX_MOMENTS) all else {
                    // Keep his own errors first, then the rest, then restore game order.
                    val ranked = all.sortedWith(compareByDescending<ReviewMoment> { it.mine && it.label?.isError == true }.thenBy { it.ply })
                    ranked.take(MAX_MOMENTS).sortedBy { it.ply }
                }
            }
            val decisive = game.moments.filter { it.mine && it.label?.isError == true }.minByOrNull { it.ply }?.ply
                ?: game.moments.minByOrNull { it.ply }?.ply
            return ReportModel(
                me = me,
                myAccuracy = game.accuracy[me],
                opponentAccuracy = game.accuracy[me.opposite],
                classes = classes,
                phases = phases(game, me),
                moments = moments,
                decisivePly = decisive,
                hasLabels = game.labelSource != null && game.plies.any { it.label != null },
            )
        }

        /** Per-phase badge: the class of the side's mean win-chance loss in the phase (book if it was all book). */
        fun phases(game: ReviewGame, me: Side): List<PhaseRow> {
            val positions = runCatching {
                listOf(Position.fromFen(game.startFen)) + game.plies.map { Position.fromFen(it.fenAfter) }
            }.getOrNull() ?: return emptyList()
            val phaseOf = Phases.of(positions)
            return Phase.entries.mapNotNull { phase ->
                val inPhase = game.plies.filter { phaseOf.getOrNull(it.ply - 1) == phase }
                if (inPhase.isEmpty()) null else PhaseRow(
                    phase, inPhase.size,
                    badge(inPhase.filter { it.side == me }), badge(inPhase.filter { it.side != me }),
                )
            }
        }

        /** The class a set of moves "plays like": all-book → book; else the mean loss against the judgment thresholds. */
        fun badge(plies: List<io.miro.shah.feature.review.ReviewPly>): MoveLabel? {
            if (plies.isEmpty()) return null
            if (plies.all { it.label == MoveLabel.BOOK }) return MoveLabel.BOOK
            val losses = plies.filter { it.label != MoveLabel.BOOK }.mapNotNull { p ->
                val best = p.winBest; val played = p.winPlayed
                if (best != null && played != null) (best - played).coerceAtLeast(0.0) else null
            }
            if (losses.isEmpty()) return null
            return classOfLoss(losses.average())
        }

        fun classOfLoss(loss: Double): MoveLabel = when {
            loss < Thresholds.BEST -> MoveLabel.BEST
            loss < Thresholds.EXCELLENT -> MoveLabel.EXCELLENT
            loss < Thresholds.GOOD -> MoveLabel.GOOD
            loss < Thresholds.MISTAKE -> MoveLabel.INACCURACY
            loss < Thresholds.BLUNDER -> MoveLabel.MISTAKE
            else -> MoveLabel.BLUNDER
        }
    }
}
