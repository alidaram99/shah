package io.miro.shah.feature.review

import io.miro.shah.core.coach.coachmode.CoachRow
import io.miro.shah.core.coach.coachmode.MoveExplanation
import io.miro.shah.core.coach.coachmode.RowKind
import io.miro.shah.core.coach.coachmode.Sentence
import io.miro.shah.core.coach.coachmode.Verdict
import io.miro.shah.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CoachModeCardsTest {
    private fun explanation(short: String, rows: List<CoachRow>) = MoveExplanation(
        verdict = Verdict.BLUNDER,
        moveText = "5. Nxf7",
        short = Sentence(short, emptyList()),
        rows = rows,
        lines = emptyList(),
        terms = emptyList(),
        grounds = emptyMap(),
        keySquares = emptyList(),
        bestUci = null,
        threatUci = null,
    )

    @Test
    fun shortRepeatsRowDetectsVerbatimWhyOrBetterLead() {
        val why = Sentence("This allows a free piece — 5... Qxf7 wins a knight.", emptyList())
        val e = explanation("Blunder: ${why.text}", listOf(CoachRow(RowKind.WHY, listOf(why))))
        assertTrue(shortRepeatsRow(e))
    }

    @Test
    fun shortRepeatsRowIsFalseWhenHeadlineIsNotInRows() {
        val think = Sentence("In quiet positions, pick 2-3 candidate moves.", emptyList())
        val e = explanation("Blunder.", listOf(CoachRow(RowKind.THINK, listOf(think))))
        assertFalse(shortRepeatsRow(e))
    }

    @Test
    fun opponentRowLabelSwitchesToYourReplyForOpponentMoves() {
        assertEquals(R.string.cm_row_your_opponent, rowLabelRes(RowKind.OPPONENT, moverIsOpponent = false))
        assertEquals(R.string.cm_row_your_reply, rowLabelRes(RowKind.OPPONENT, moverIsOpponent = true))
        assertEquals(R.string.cm_row_why, rowLabelRes(RowKind.WHY, moverIsOpponent = true))
        assertEquals(R.string.cm_row_better, rowLabelRes(RowKind.BETTER, moverIsOpponent = true))
    }
}