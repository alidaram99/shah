package io.miro.shah.core.coach.coachmode

import io.miro.shah.core.analysis.VerifiedLine
import io.miro.shah.core.chess.Position
import io.miro.shah.core.coach.config.CoachLanguage
import io.miro.shah.core.coach.config.Dialect
import io.miro.shah.core.coach.template.TemplateCoach

/** The label of a row in chat text (the coach-mode card shows the same labels as pills). */
fun RowKind.label(coach: TemplateCoach, moverIsOpponent: Boolean = false): String {
    val ar = coach.language == CoachLanguage.AR
    val iq = ar && coach.dialect == Dialect.IRAQI
    return when (this) {
        RowKind.WHY -> if (ar) (if (iq) "ليش" else "السبب") else "Why"
        RowKind.OPPONENT -> if (moverIsOpponent) (if (ar) "ردّك" else "Your reply") else (if (ar) "خصمك" else "Your opponent")
        RowKind.BETTER -> if (ar) (if (iq) "الأحسن" else "الأفضل") else "Better"
        RowKind.PLAN -> if (ar) "الخطة" else "The plan"
        RowKind.THINK -> if (ar) "التفكير" else "Thinking"
    }
}

/**
 * R18: the whole explanation as chat text, in layers — the verdict line (gain or loss first), then every row with its
 * label, then where the lines are (they are stepped on the board, never read as long text). Used by the Nadeem sheet
 * without a key and handed to the LLM as the verified explanation it expands.
 */
fun MoveExplanation.plainText(coach: TemplateCoach): String = buildString {
    val ar = coach.language == CoachLanguage.AR
    append(coach.n(moveText)).append(": ").append(short.text)
    for (r in rows) {
        // A sentence the verdict line already says is not repeated.
        val said = r.sentences.filterNot { it.text.isNotBlank() && short.text.endsWith(it.text) }
        if (said.isEmpty()) continue
        append("\n\n").append(r.kind.label(coach, moverIsOpponent)).append(": ")
        append(said.joinToString(" ") { it.text })
    }
    val results = lines.mapNotNull { it.result?.text }
    if (results.isNotEmpty()) append("\n\n").append(results.joinToString(" "))
    if (lines.isNotEmpty()) {
        append("\n\n")
        append(if (ar) "تابع ${if (lines.size == 1) "الخط" else "الخطوط"} نقلة نقلة على الرقعة: ${lines.joinToString("، ") { "«${it.title}»" }}."
            else "Step through ${if (lines.size == 1) "the line" else "the lines"} move by move on the board: ${lines.joinToString(", ") { "“${it.title}”" }}.")
    }
}

/** The shown lines as verified lines (for a chat reply's mini board). */
fun MoveExplanation.verifiedLines(): List<VerifiedLine> =
    lines.mapNotNull { l -> VerifiedLine.of(Position.fromFen(l.startFen), l.steps.map { it.uci }) }

/**
 * Follow-up questions the student can ask next, each about something this explanation has facts for (used by the LLM
 * prompt to invite the next question; never a question the coach cannot answer from the facts).
 */
fun MoveExplanation.followUps(coach: TemplateCoach): List<String> {
    val ar = coach.language == CoachLanguage.AR
    val out = ArrayList<String>()
    val best = lines.firstOrNull { it.kind == LineKind.BEST }?.steps?.firstOrNull()?.san
    if (best != null) out += if (ar) "لماذا ${coach.n(best)} أفضل؟" else "Why is $best better?"
    if (rows.any { it.kind == RowKind.OPPONENT }) out += if (moverIsOpponent) (if (ar) "ما أفضل رد لي هنا؟" else "What is my best reply here?") else (if (ar) "ماذا كان يريد خصمي هنا؟" else "What did my opponent want here?")
    if (rows.any { it.kind == RowKind.PLAN }) out += if (ar) "ما الخطة بعد هذه النقلة؟" else "What is the plan after this move?"
    if (lines.any { it.kind == LineKind.PUNISHMENT }) out += if (ar) "امشِ معي في خط العقاب نقلة نقلة." else "Walk me through the punishment line."
    return out.take(3)
}
