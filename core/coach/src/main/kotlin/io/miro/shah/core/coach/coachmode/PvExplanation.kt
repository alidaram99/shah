package io.miro.shah.core.coach.coachmode

import io.miro.shah.core.analysis.PvCauseFact
import io.miro.shah.core.analysis.PvMotif
import io.miro.shah.core.analysis.Role
import io.miro.shah.core.analysis.VerifiedLine
import io.miro.shah.core.chess.Notation
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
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

/**
 * The most plies of an engine line a sentence quotes (R18): the loss or gain is said in words, the line only starts,
 * and the whole line is stepped on the board (ShownLine) instead of being read as text.
 */
const val QUOTED_PLIES = 3

private val moveNumber = Regex("""(\d+\.(?:\.\.)?) """)

/**
 * [line] cut to [QUOTED_PLIES], numbered and isolated for Arabic; "…" says that it goes on. A wrap never parts a move
 * number (or the "…") from its move (no-break spaces).
 */
internal fun TemplateCoach.shortLine(line: VerifiedLine): String = n(
    Notation.numbered(Position.fromFen(line.startFen), line.san.take(QUOTED_PLIES)).replace(moveNumber, "$1 ") +
        if (line.size > QUOTED_PLIES) " …" else "",
)

/** The sentence that quotes [line] after the words (no full stop after a cut line's "…"). */
internal fun TemplateCoach.lineStart(line: VerifiedLine, better: Boolean = false): String {
    val en = if (better) "The engine's better line" else "The engine's line"
    val quoted = shortLine(line)
    val stop = if (line.size > QUOTED_PLIES) "" else "."
    return if (language == CoachLanguage.EN) "$en${if (line.size > QUOTED_PLIES) " begins" else " is"} $quoted$stop"
    else {
        val ar = if (better) "الخط الأفضل" else "خط المحرّك"
        (if (line.size > QUOTED_PLIES) "يبدأ $ar هكذا" else ar) + ": $quoted$stop"
    }
}

internal fun PvCauseFact.sentences(coach: TemplateCoach, you: Side? = null): List<String> {
    fun t(en: String, ar: String) = if (coach.language == CoachLanguage.EN) en else ar
    val ownEn = if (side == Side.WHITE) "White" else "Black"
    val ownAr = if (side == Side.WHITE) "الأبيض" else "الأسود"
    // The concrete result first, in words, and who it is for (R16); then only the start of the line.
    val result = when {
        mateInLine != null && role == Role.MISSED -> when (you) {
            side -> t("You had a line that ends in checkmate.", "كان لديك خط ينتهي بكش مات.")
            null -> t("$ownEn had a line that ends in checkmate.", "كان لدى $ownAr خط ينتهي بكش مات.")
            else -> t("Your opponent had a line that ends in checkmate.", "كان لدى خصمك خط ينتهي بكش مات.")
        }
        mateInLine != null -> when (you) {
            side -> t("This line ends with you giving checkmate.", "ينتهي هذا الخط بكش مات لصالحك.")
            null -> t("This line ends with $ownEn giving checkmate.", "ينتهي هذا الخط بكش مات لصالح $ownAr.")
            else -> t("This line ends with you being checkmated.", "ينتهي هذا الخط بكش مات عليك.")
        }
        else -> materialGain?.let { gain ->
            val points = if (gain == 1) "1 point" else "$gain points"
            val pointsAr = when { gain == 1 -> "نقطة واحدة"; gain == 2 -> "نقطتين"; gain in 3..10 -> "$gain نقاط"; else -> "$gain نقطة" }
            when {
                role == Role.MISSED && you == side -> t("You could have won $points of material.", "كان بإمكانك أن تكسب $pointsAr من القطع.")
                role == Role.MISSED && you != null -> t("Your opponent could have won $points of material.", "كان بإمكان خصمك أن يكسب $pointsAr من القطع.")
                role == Role.MISSED -> t("$ownEn could have won $points of material.", "كان بإمكان $ownAr أن يكسب $pointsAr من القطع.")
                you == side -> t("You win $points of material here.", "تكسب هنا $pointsAr من القطع.")
                you != null -> t("You lose $points of material here.", "تخسر هنا $pointsAr من القطع.")
                else -> t("$ownEn wins $points of material here.", "يكسب $ownAr هنا $pointsAr من القطع.")
            }
        }
    }
    val quoted = coach.lineStart(line, better = role == Role.MISSED)
    // An idea that only shows up beyond the quoted plies is noise for the reader.
    val detail = hit?.takeIf { it.ply <= QUOTED_PLIES }?.let {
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
    return listOfNotNull(result, quoted, detail)
}
