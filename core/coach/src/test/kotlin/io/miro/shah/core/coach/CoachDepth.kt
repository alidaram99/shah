package io.miro.shah.core.coach

import io.miro.shah.core.analysis.MoveAnalysis
import io.miro.shah.core.coach.coachmode.MoveContext
import io.miro.shah.core.coach.coachmode.MoveExplainer
import io.miro.shah.core.coach.coachmode.plainText
import io.miro.shah.core.coach.coachmode.MoveExplanation
import io.miro.shah.core.coach.template.TemplateCoach

/** Measures for R18 (how much of an engine line is quoted as text) and the no-key Nadeem sheet text of a move. */
object CoachDepth {
    private val san = Regex("^(O-O-O|O-O|[KQRBN][a-h]?[1-8]?x?[a-h][1-8](=[QRBN])?|[a-h]x[a-h][1-8](=[QRBN])?|[a-h][1-8](=[QRBN])?)[+#]?[.,:;!?)]*$")
    private val number = Regex("^\\(?\\d+\\.(\\.\\.)?$")

    /** The longest run of moves written one after another (move numbers do not break a run) in any one sentence. */
    fun longestQuotedRun(text: String): Int {
        var best = 0; var run = 0
        for (tok in text.replace(Regex("[⁦-⁩‎‏]"), "").split(Regex("[\\s ]+"))) {
            when {
                tok.isEmpty() -> Unit
                number.matches(tok) -> Unit
                // A move that ends a sentence or a clause ("Kh7." / "Rh2#:") ends the run.
                san.matches(tok) -> { run++; best = maxOf(best, run); if (tok.last() in ".:;!?،") run = 0 }
                else -> run = 0
            }
        }
        return best
    }

    fun longestQuotedRun(e: MoveExplanation): Int = e.allSentences.maxOfOrNull { longestQuotedRun(it.text) } ?: 0

    /** What the Nadeem sheet answers to "why?" about this move with no key (TemplateChat.whyMove, wave22: the full layers). */
    fun sheetText(coach: TemplateCoach, m: MoveAnalysis, ctx: MoveContext): String =
        MoveExplainer(coach).explain(ctx).plainText(coach)
}
