package io.miro.shah.core.coach

import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.coach.coachmode.ClaimVerifier
import io.miro.shah.core.coach.coachmode.MoveContext
import io.miro.shah.core.coach.coachmode.MoveExplainer
import io.miro.shah.core.coach.coachmode.RowKind
import io.miro.shah.core.coach.coachmode.Verdict
import io.miro.shah.core.coach.config.CoachLanguage
import io.miro.shah.core.coach.config.Dialect
import io.miro.shah.core.analysis.EngineFact
import io.miro.shah.core.analysis.VerifiedLine
import io.miro.shah.core.coach.template.TemplateCoach
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 3...Nd4 4. Bxf7+: the expected reply Kxf7 ends Black's castling, so no text may tell Black to castle. */
class PlanAfterReplyTest {
    private val parent = Position.fromFen("r1bqkbnr/pppp1ppp/8/4p3/2BnP3/5N2/PPPP1PPP/RNBQK2R w KQkq - 4 4")

    @Test fun noCastlingPlanWhenTheReplyEndsCastling() {
        val child = parent.play(Move.parse("c4f7")!!)
        val fact = EngineFact(55.0, 40.0, 15.0, VerifiedLine.of(parent, listOf("f3d4")), VerifiedLine.of(child, listOf("e8f7", "f3e5")), null, null)
        for (c in listOf(TemplateCoach(CoachLanguage.EN), TemplateCoach(CoachLanguage.AR, Dialect.STANDARD), TemplateCoach(CoachLanguage.AR, Dialect.IRAQI))) {
            val e = MoveExplainer(c).explain(MoveContext(parent.fen, "c4f7", Verdict.MISTAKE, listOf(fact), listOf("f3d4"), winBest = 55.0, winPlayed = 40.0, you = Side.WHITE))
            val plan = e.rows.filter { it.kind == RowKind.PLAN }.flatMap { it.sentences }.joinToString(" ") { it.text }
            assertTrue("a plan is still given", plan.isNotBlank())
            for (bad in listOf("castling", "التبييت", "بالتبييت")) assertFalse("'$bad' in $plan", plan.contains(bad))
            val think = e.rows.first { it.kind == RowKind.THINK }.sentences.joinToString(" ") { it.text }
            for (bad in listOf("quiet", "الهادئة")) assertFalse("'$bad' in $think", think.contains(bad))
            assertTrue(ClaimVerifier.check(e, Side.WHITE).toString(), ClaimVerifier.check(e, Side.WHITE).isEmpty())
        }
    }
}
