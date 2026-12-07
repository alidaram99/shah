package io.miro.shah.feature.report

import io.miro.shah.core.analysis.Phase
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.feature.review.GameOutcome
import io.miro.shah.feature.review.GameSourceKind
import io.miro.shah.feature.review.LabelSource
import io.miro.shah.feature.review.MomentReason
import io.miro.shah.feature.review.MoveLabel
import io.miro.shah.feature.review.ReviewGame
import io.miro.shah.feature.review.ReviewHeader
import io.miro.shah.feature.review.ReviewMoment
import io.miro.shah.feature.review.ReviewPly
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReportModelTest {
    private val line = listOf("e2e4", "e7e5", "g1f3", "b8c6", "f1c4", "g8f6", "f3g5", "d7d5", "e4d5", "f6d5")

    /** [labels] by ply (1-based); [loss] = win-chance loss of that ply (best 50, played 50 - loss). */
    private fun game(
        labels: Map<Int, MoveLabel> = emptyMap(),
        loss: Map<Int, Double> = emptyMap(),
        moments: List<ReviewMoment> = emptyList(),
        me: Side = Side.WHITE,
        source: LabelSource? = LabelSource.SHAH,
        moves: List<String> = line,
    ): ReviewGame {
        var pos = Position.fromFen(Position.START_FEN)
        val plies = moves.mapIndexed { i, uci ->
            val before = pos
            pos = pos.play(uci)
            val ply = i + 1
            ReviewPly(
                ply = ply, side = before.sideToMove, san = uci, uci = uci, fenBefore = before.fen, fenAfter = pos.fen,
                label = labels[ply], labelSource = if (ply in labels) source else null,
                winBest = 50.0, winPlayed = 50.0 - (loss[ply] ?: 0.0), owner = before.sideToMove == me,
            )
        }
        return ReviewGame(
            gameId = "g", header = header(me), startFen = Position.START_FEN, plies = plies, evals = emptyList(),
            accuracy = mapOf(Side.WHITE to 71.0, Side.BLACK to 88.5), counts = emptyMap(), moments = moments,
            labelSource = source, shahAnalysed = source == LabelSource.SHAH, pgn = "",
        )
    }

    private fun header(me: Side) = ReviewHeader(
        opponent = "rival", opponentRating = 800, myName = "me", myRating = 780, mySide = me, outcome = GameOutcome.LOSS,
        timeClass = "rapid", timeControl = "600+5", endTimeMs = null, source = GameSourceKind.CHESSCOM, url = null,
        opening = null, termination = null,
    )

    private fun moment(ply: Int, label: MoveLabel, mine: Boolean) =
        ReviewMoment(id = ply.toLong(), ply = ply, side = if (ply % 2 == 1) Side.WHITE else Side.BLACK, label = label,
            reason = MomentReason.OTHER, mine = mine)

    @Test fun tenClassesInTheDesignOrderWithCountsPerSide() {
        val r = ReportModel.of(game(labels = mapOf(1 to MoveLabel.BOOK, 2 to MoveLabel.BOOK, 3 to MoveLabel.BEST, 4 to MoveLabel.GOOD,
            7 to MoveLabel.BLUNDER, 8 to MoveLabel.MISTAKE, 9 to MoveLabel.BEST)))
        assertEquals(listOf("BRILLIANT", "GREAT", "BEST", "EXCELLENT", "GOOD", "BOOK", "INACCURACY", "MISTAKE", "MISS", "BLUNDER"), r.classes.map { it.label.name })
        val best = r.classes.first { it.label == MoveLabel.BEST }
        assertEquals(2, best.mine) // plies 3 and 9 are White's
        assertEquals(0, best.theirs)
        assertEquals(3, best.firstMine)
        val mistake = r.classes.first { it.label == MoveLabel.MISTAKE }
        assertEquals(0, mistake.mine)
        assertEquals(1, mistake.theirs)
        assertEquals(8, mistake.target) // his own first, else the opponent's
        assertNull(r.classes.first { it.label == MoveLabel.BRILLIANT }.target)
        assertEquals(1, r.classes.first { it.label == MoveLabel.BLUNDER }.mine)
    }

    @Test fun asBlackTheSidesSwap() {
        val r = ReportModel.of(game(labels = mapOf(1 to MoveLabel.BEST, 2 to MoveLabel.BLUNDER), me = Side.BLACK))
        assertEquals(Side.BLACK, r.me)
        assertEquals(1, r.classes.first { it.label == MoveLabel.BLUNDER }.mine)
        assertEquals(1, r.classes.first { it.label == MoveLabel.BEST }.theirs)
        assertEquals(88.5, r.myAccuracy!!, 0.0)
        assertEquals(71.0, r.opponentAccuracy!!, 0.0)
    }

    @Test fun decisiveMomentIsHisFirstOwnErrorElseTheFirstMomentElseNone() {
        val own = listOf(moment(4, MoveLabel.BLUNDER, mine = false), moment(7, MoveLabel.MISTAKE, mine = true), moment(9, MoveLabel.BLUNDER, mine = true))
        assertEquals(7, ReportModel.of(game(moments = own)).decisivePly)
        val onlyTheirs = listOf(moment(6, MoveLabel.BRILLIANT, mine = true), moment(4, MoveLabel.BLUNDER, mine = false))
        assertEquals(4, ReportModel.of(game(moments = onlyTheirs)).decisivePly)
        assertNull(ReportModel.of(game()).decisivePly)
    }

    @Test fun capKeepsOwnErrorsFirst() {
        val many = (1..10).map { moment(it, if (it == 10) MoveLabel.BLUNDER else MoveLabel.GOOD, mine = it == 10) } +
            listOf(moment(5, MoveLabel.GOOD, mine = true))
        val g = game(moments = many)
        val r = ReportModel.of(g)
        assertEquals(ReportModel.MAX_MOMENTS, r.moments.size)
        assertTrue(r.moments.any { it.ply == 10 && it.label == MoveLabel.BLUNDER })
        assertEquals(r.moments.map { it.ply }, r.moments.map { it.ply }.sorted())
    }

    @Test fun phaseBadgeFollowsTheJudgmentThresholds() {
        val g = game()
        fun badgeOfLoss(l: Double) = ReportModel.badge(game(loss = (1..10).associateWith { l }).plies)
        assertEquals(MoveLabel.BEST, badgeOfLoss(0.2))
        assertEquals(MoveLabel.EXCELLENT, badgeOfLoss(1.0))
        assertEquals(MoveLabel.GOOD, badgeOfLoss(3.0))
        assertEquals(MoveLabel.INACCURACY, badgeOfLoss(7.0))
        assertEquals(MoveLabel.MISTAKE, badgeOfLoss(12.0))
        assertEquals(MoveLabel.BLUNDER, badgeOfLoss(25.0))
        assertNull(ReportModel.badge(emptyList()))
        assertEquals(MoveLabel.BOOK, ReportModel.badge(game(labels = (1..10).associateWith { MoveLabel.BOOK }).plies))
        assertEquals(g.plyCount, 10)
    }

    @Test fun phasesCoverEveryPlyOnceAndAShortGameIsAllOpening() {
        val r = ReportModel.of(game(labels = mapOf(1 to MoveLabel.BEST), loss = mapOf(7 to 30.0)))
        assertEquals(listOf(Phase.OPENING), r.phases.map { it.phase })
        assertEquals(10, r.phases.sumOf { it.plies })
        // White's seven ply carries 30 points of loss over five White plies: mean 6 -> inaccuracy; Black played cleanly.
        assertEquals(MoveLabel.INACCURACY, r.phases.single().mine)
        assertEquals(MoveLabel.BEST, r.phases.single().theirs)
    }

    @Test fun noLabelsMeansNoTable() {
        assertFalse(ReportModel.of(game(source = null)).hasLabels)
        assertTrue(ReportModel.of(game(labels = mapOf(1 to MoveLabel.BEST))).hasLabels)
    }
}
