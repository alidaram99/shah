package io.miro.shah.core.coach.coachmode

import io.miro.shah.core.analysis.PvCauseFact
import io.miro.shah.core.analysis.PvMotif
import io.miro.shah.core.analysis.Role
import io.miro.shah.core.coach.config.CoachLanguage
import io.miro.shah.core.coach.template.TemplateCoach

internal fun PvMotif.claimWord(): MotifWord = when (this) {
    PvMotif.DISCOVERED_ATTACK -> MotifWord.DISCOVERED
    PvMotif.HANGING_PIECE -> MotifWord.FREE_PIECE
    PvMotif.TRAPPED_PIECE -> MotifWord.TRAPPED
    PvMotif.BACK_RANK_MATE -> MotifWord.BACK_RANK
    PvMotif.MATE_THREAT -> MotifWord.THREAT
    else -> MotifWord.valueOf(name)
}

internal fun PvCauseFact.sentences(coach: TemplateCoach, you: io.miro.shah.core.chess.Side? = null): List<String> {
    fun t(en: String, ar: String) = if (coach.language == CoachLanguage.EN) en else ar
    val lineText = coach.n(line.text)
    val summary = when {
        mateInLine != null && role == Role.MISSED -> t(
            "The engine's better line ends in checkmate: $lineText.",
            "خط المحرّك الأفضل ينتهي بكش مات: $lineText.",
        )
        mateInLine != null -> t(
            "The engine's reply leads to checkmate in this line: $lineText.",
            "ردّ المحرّك ينتهي بكش مات في هذا الخط: $lineText.",
        )
        role == Role.MISSED -> t("The engine's better line is $lineText.", "خط المحرّك الأفضل هو $lineText.")
        else -> t("The engine's reply plays out as $lineText.", "خطّ ردّ المحرّك هو $lineText.")
    }
    val detail = hit?.let {
        val san = coach.n(line.san[it.ply - 1])
        val payoff = coach.n(line.san[it.payoffPly - 1])
        if (it.motif == PvMotif.ATTACK_AND_CAPTURE) {
            val actor = coach.piece(it.actor, you)
            val target = coach.piece(it.targets.single(), you)
            return@let t("$san attacks $target with $actor and later captures it with $payoff.",
                "مع $san يهاجم $actor $target ثم يأخذه مع $payoff.")
        }
        val name = when (it.motif) {
            PvMotif.FORK -> t("a fork", "شوكة")
            PvMotif.PIN -> t("a pin", "تثبيت")
            PvMotif.SKEWER -> t("a skewer", "سيخ")
            PvMotif.DISCOVERED_ATTACK -> t("a discovered attack", "هجوم مكشوف")
            PvMotif.DOUBLE_CHECK -> t("a double check", "كش مزدوج")
            PvMotif.TRAPPED_PIECE -> t("a trapped piece", "قطعة محاصرة")
            PvMotif.HANGING_PIECE -> t("an undefended piece", "قطعة بلا حماية")
            PvMotif.REMOVE_DEFENDER -> t("removal of the defender", "إزالة المدافع")
            PvMotif.ATTRACTION -> t("a decoy", "استدراج")
            PvMotif.DEFLECTION -> t("a deflection", "إبعاد المدافع")
            PvMotif.INTERFERENCE -> t("interference", "قطع خط الدفاع")
            PvMotif.CLEARANCE -> t("clearance", "إخلاء الخط")
            PvMotif.X_RAY -> t("an x-ray attack", "هجوم عبر القطع")
            PvMotif.INTERMEZZO -> t("an intermediate move", "نقلة بينية")
            PvMotif.PROMOTION -> t("a promotion", "ترقية")
            PvMotif.EN_PASSANT -> t("an en passant capture", "أخذ بالتجاوز")
            PvMotif.BACK_RANK_MATE -> t("a back-rank mate", "كش مات على الصف الأخير")
            PvMotif.MATE_THREAT -> t("a mate threat", "تهديد بكش مات")
            PvMotif.ATTACK_AND_CAPTURE -> error("Rendered with both pieces above")
            PvMotif.SMOTHERED_MATE -> t("a smothered mate", "كش مات خنقاً")
        }
        val threat = it.threat?.san?.singleOrNull()?.let(coach::n)
        if (threat != null) t("After $san, the threat is $threat.", "بعد $san، التهديد هو $threat.")
        else if (it.ply == it.payoffPly) t("In this line, $san shows $name.", "في هذا الخط، تُظهر $san $name.")
        else t("In this line, $san shows $name and $payoff is the payoff.",
            "في هذا الخط، تُظهر $san $name وتأتي النتيجة مع $payoff.")
    }
    val material = materialGain?.let {
        t("The line gains $it material points.", "مكسب القطع في هذا الخط: $it نقطة.")
    }
    return listOfNotNull(summary, detail, material)
}
