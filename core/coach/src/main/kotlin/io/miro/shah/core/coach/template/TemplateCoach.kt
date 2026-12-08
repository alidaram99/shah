package io.miro.shah.core.coach.template

import io.miro.shah.core.analysis.EngineFact
import io.miro.shah.core.analysis.Fact
import io.miro.shah.core.analysis.GameAnalysis
import io.miro.shah.core.analysis.HangingPieceFact
import io.miro.shah.core.analysis.KeyMoment
import io.miro.shah.core.analysis.MissedThreatFact
import io.miro.shah.core.analysis.Motif
import io.miro.shah.core.analysis.MoveAnalysis
import io.miro.shah.core.analysis.MoveClass
import io.miro.shah.core.analysis.PieceOn
import io.miro.shah.core.analysis.Role
import io.miro.shah.core.analysis.OnlyMoveFact
import io.miro.shah.core.analysis.SacrificeFact
import io.miro.shah.core.analysis.PvCauseFact
import io.miro.shah.core.analysis.TacticFact
import io.miro.shah.core.coach.coachmode.sentences
import io.miro.shah.core.coach.coachmode.shortLine
import io.miro.shah.core.analysis.Theme
import io.miro.shah.core.analysis.Understanding
import io.miro.shah.core.analysis.Thresholds
import io.miro.shah.core.analysis.VerifiedLine
import io.miro.shah.core.chess.Notation
import io.miro.shah.core.chess.PieceKind
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.chess.Squares
import io.miro.shah.core.coach.config.CoachLanguage
import io.miro.shah.core.coach.config.Dialect
import io.miro.shah.core.coach.ports.OpeningStat
import io.miro.shah.core.coach.ports.PlayerProfile
import kotlin.math.roundToInt

/**
 * The template coach: deterministic Arabic/English explanations built only from verified facts and engine
 * classifications, for a 600–700 player — short sentences, concrete squares and moves, no jargon.
 * Used when no AI key is set, and as the "plain explanation" the AI is given to build on.
 *
 * Moves and squares inside Arabic text are wrapped in Unicode LEFT-TO-RIGHT ISOLATE … POP DIRECTIONAL ISOLATE
 * (U+2066/U+2069) so "18... Nxe5" renders correctly inside right-to-left text. Digits are Western (DECISIONS Q3).
 *
 * [you] = the user's colour when known: texts then say "you"/"your opponent" instead of "White"/"Black".
 */
class TemplateCoach(val language: CoachLanguage, val dialect: Dialect = Dialect.STANDARD) {
    private val ar = language == CoachLanguage.AR
    private val iq = ar && dialect == Dialect.IRAQI

    /** English, Modern Standard Arabic, Iraqi Arabic. */
    private fun t(en: String, std: String, iraqi: String = std) = when { !ar -> en; iq -> iraqi; else -> std }

    // ------------------------------------------------------------------ facts

    fun fact(f: Fact, you: Side? = null, mover: Side? = null): String = factText(f, you, mover).replace("….", "…")

    private fun factText(f: Fact, you: Side?, mover: Side?): String = when (f) {
        is TacticFact -> tactic(f, you)
        is PvCauseFact -> f.sentences(this, you).joinToString(" ")
        is HangingPieceFact -> hanging(f, you)
        is MissedThreatFact -> missedThreat(f, you)
        is EngineFact -> engine(f, you, mover)
        is SacrificeFact -> sacrifice(f, you)
        is OnlyMoveFact -> onlyMove(f)
    }

    private fun onlyMove(f: OnlyMoveFact): String {
        val next = f.second?.let { n(firstMove(it)) }
        val a = percent(f.winBest.roundToInt()); val b = percent(f.winSecond.roundToInt())
        return if (next != null) t("The only good move: the next best, $next, keeps only $b instead of $a.",
            "النقلة الجيدة الوحيدة: ثاني أفضل نقلة، $next، تُبقي $b فقط بدل $a.",
            "النقلة الزينة الوحيدة: ثاني أحسن نقلة، $next، تخلّي $b بس بدل $a.")
        else t("The only good move.", "النقلة الجيدة الوحيدة.", "النقلة الزينة الوحيدة.")
    }

    private fun tactic(f: TacticFact, you: Side?): String {
        val who = f.side
        val motif = motifName(f)
        val line = shortLine(f.line)
        val head = when (f.role) {
            Role.PLAYED -> when {
                you == who -> t("Well done! You played $motif: $line.", "أحسنت! لعبت $motif: $line.", "عفية! لعبت $motif: $line.")
                you != null -> t("Your opponent played $motif: $line.", "لعب خصمك $motif: $line.", "خصمك لعب $motif: $line.")
                else -> t("${sideEn(who)} played $motif: $line.", "لعب ${sideAr(who)} $motif: $line.", "${sideAr(who)} لعب $motif: $line.")
            }
            Role.MISSED -> when {
                you == who -> t("You missed $motif: $line.", "أضعت فرصة $motif: $line.", "راحت عليك فرصة $motif: $line.")
                you != null -> t("Your opponent missed $motif: $line.", "أضاع خصمك فرصة $motif: $line.", "خصمك ضيّع فرصة $motif: $line.")
                else -> t("${sideEn(who)} missed $motif: $line.", "أضاع ${sideAr(who)} فرصة $motif: $line.", "${sideAr(who)} ضيّع فرصة $motif: $line.")
            }
            Role.ALLOWED -> when {
                you == who -> t("This move gives you $motif: $line.", "هذه النقلة تمنحك فرصة $motif: $line.", "هالنقلة تنطيك فرصة $motif: $line.")
                you != null -> t("This move allows your opponent $motif: $line.", "هذه النقلة تسمح لخصمك ب$motif: $line.",
                    "هالنقلة تخلي خصمك يلعب $motif: $line.")
                else -> t("This move allows ${sideEn(who)} $motif: $line.", "هذه النقلة تسمح ${sideLi(who)} ب$motif: $line.",
                    "هالنقلة تخلي ${sideAr(who)} يلعب $motif: $line.")
            }
        }
        return listOfNotNull(head, how(f, you), result(f)).joinToString(" ")
    }

    private fun how(f: TacticFact, you: Side?): String? {
        val a = f.attacker?.let { piece(it, you) }
        val ts = f.targets.map { piece(it, you) }
        val t0 = ts.getOrNull(0); val t1 = ts.getOrNull(1)
        return when (f.motif) {
            Motif.FORK -> if (a != null && ts.isNotEmpty()) t("${cap(a)} attacks ${and(ts)} at the same time.",
                "$a يهاجم ${and(ts)} في الوقت نفسه.", "$a يهجم على ${and(ts)} بنفس الوقت.") else null
            Motif.PIN -> if (a != null && t0 != null) t("${cap(a)} pins $t0${t1?.let { " to $it" }.orEmpty()}.",
                "$a يثبّت $t0${t1?.let { " أمام $it" }.orEmpty()}.", "$a يثبّت $t0${t1?.let { " گدام $it" }.orEmpty()}.") else null
            Motif.SKEWER -> if (a != null && t0 != null && t1 != null) t("${cap(a)} hits $t0, and when it moves, $t1 behind it is lost.",
                "$a يهاجم $t0، وعندما يتحرك يسقط $t1 خلفه.", "$a يهجم على $t0، ولمّن يتحرك يروح $t1 اللي وراه.") else null
            Motif.DISCOVERED_ATTACK -> if (ts.isNotEmpty()) t("Moving one piece opens a second attack on ${and(ts)}.",
                "تحريك قطعة واحدة يفتح هجوماً ثانياً على ${and(ts)}.", "تحريك قطعة وحدة يفتح هجوم ثاني على ${and(ts)}.") else null
            Motif.BACK_RANK_MATE -> t("The king is stuck behind its own pawns on the back rank.",
                "الملك محبوس خلف بيادقه في الصف الأخير.", "الملك محبوس ورا بيادقه بالصف الأخير.")
            Motif.TRAPPED_PIECE -> t0?.let { t("${cap(it)} has no safe square.", "$it ليس له مربع آمن.", "$it ماعنده مربع آمن.") }
            Motif.HANGING_PIECE -> t0?.let { t("${cap(it)} is not defended well enough.", "$it غير محمي بما يكفي.", "$it مو محمي زين.") }
            else -> null
        }
    }

    private fun result(f: TacticFact): String? {
        // Some threats store no mate distance although their line ends in checkmate (a king "won" in a short search).
        val mate = f.mateIn ?: Notation.walk(Position.fromFen(f.line.startFen), f.line.uci).lastOrNull()?.takeIf { it.isCheckmate }?.let { (f.line.size + 1) / 2 }
        val gain = (f.materialGain ?: 0).takeIf { it < 100 } ?: 0
        return when {
            mate != null -> t("It is checkmate in ${movesEn(mate)}.", "النتيجة: كش مات في ${movesAr(mate)}.",
                "والنتيجة: كش مات بـ${movesAr(mate)}.")
            gain > 0 -> t("It wins ${pointsEn(gain)} of material.", "النتيجة: كسب ${pointsAr(gain)}.", "والنتيجة: ربح ${pointsAr(gain)}.")
            else -> null
        }
    }

    private fun hanging(f: HangingPieceFact, you: Side?): String {
        val owner = f.piece.side
        val taker = owner.opposite
        val p = piece(f.piece, you)
        val cap = shortLine(f.capture)
        val cost = f.materialLost
        return if (f.role == Role.MISSED) {
            t("${cap(p)} was free to take: $cap would have won ${pointsEn(cost)}.",
                "كان $p متاحاً للأخذ: $cap كانت ستكسب ${pointsAr(cost)}.",
                "$p چان ببلاش: $cap چان يربّح ${pointsAr(cost)}.")
        } else {
            val unguarded = f.defenders.isEmpty()
            val stateEn = if (unguarded) "has no defender" else "is attacked more times than it is defended"
            val stateStd = if (unguarded) "بلا حماية" else "مهاجَماً أكثر مما هو محمي"
            val stateIq = if (unguarded) "بلا حماية" else "مهجوم عليه أكثر من حمايته"
            val takeEn = when { you == taker -> "You can take it"; you != null -> "Your opponent can take it"; else -> "${sideEn(taker)} can take it" }
            val takeStd = when { you == taker -> "يمكنك أخذه"; you != null -> "يستطيع خصمك أخذه"; else -> "يستطيع ${sideAr(taker)} أخذه" }
            val takeIq = when { you == taker -> "تگدر تاخذه"; you != null -> "خصمك يگدر ياخذه"; else -> "${sideAr(taker)} يگدر ياخذه" }
            t("After this move ${p} $stateEn. $takeEn: $cap. That costs ${pointsEn(cost)}.",
                "بعد هذه النقلة أصبح $p $stateStd. $takeStd: $cap. هذا يكلّف ${pointsAr(cost)}.",
                "بعد هالنقلة $p صار $stateIq. $takeIq: $cap. هذا يكلّف ${pointsAr(cost)}.")
        }
    }

    private fun missedThreat(f: MissedThreatFact, you: Side?): String {
        val who = f.threat.side
        val before = shortLine(f.before)
        val now = shortLine(f.threat.line)
        val head = when {
            you != null && you != who -> t("Your opponent was already threatening $before.", "كان خصمك يهدد بـ$before.", "خصمك چان يهدد بـ$before.")
            you == who -> t("You were already threatening $before.", "كنت تهدد بـ$before.", "چنت تهدد بـ$before.")
            else -> t("${sideEn(who)} was already threatening $before.", "كان ${sideAr(who)} يهدد بـ$before.", "${sideAr(who)} چان يهدد بـ$before.")
        }
        val body = t("This move did not stop it. Now: $now.", "هذه النقلة لم توقف التهديد. والآن: $now.", "هالنقلة ما وقّفت التهديد. وهسه: $now.")
        return listOfNotNull(head, body, result(f.threat)).joinToString(" ")
    }

    private fun engine(f: EngineFact, you: Side?, mover: Side?): String {
        val parts = ArrayList<String>()
        f.best?.let { best ->
            val first = n(firstMove(best))
            parts += if (theirs(you, mover)) t("The engine's best move for your opponent was $first.", "أفضل نقلة لخصمك حسب المحرّك كانت $first.",
                "أحسن نقلة لخصمك حسب المحرّك چانت $first.")
            else t("The engine's best move was $first.", "أفضل نقلة حسب المحرّك كانت $first.", "أحسن نقلة حسب المحرّك چانت $first.")
        }
        if (f.loss >= Thresholds.INACCURACY) {
            val a = percent(f.winBest.roundToInt()); val b = percent(f.winPlayed.roundToInt())
            parts += when {
                mover != null && you == mover -> t("Your winning chances went from $a to $b.", "انخفضت فرص فوزك من $a إلى $b.",
                    "فرصة فوزك نزلت من $a إلى $b.")
                mover != null && you != null -> t("Your opponent's winning chances went from $a to $b.",
                    "انخفضت فرص فوز خصمك من $a إلى $b.", "فرصة فوز خصمك نزلت من $a إلى $b.")
                mover != null -> t("${sideEn(mover)}'s winning chances went from $a to $b.",
                    "انخفضت فرص فوز ${sideAr(mover)} من $a إلى $b.", "فرصة فوز ${sideAr(mover)} نزلت من $a إلى $b.")
                else -> t("The winning chances went from $a to $b.", "انخفضت فرص الفوز من $a إلى $b.", "فرصة الفوز نزلت من $a إلى $b.")
            }
        }
        if (f.loss >= Thresholds.MISTAKE) f.reply?.let { r ->
            val first = n(firstMove(r))
            parts += t("The strongest answer is $first.", "أقوى رد هو $first.", "أقوى رد هو $first.")
        }
        return parts.joinToString(" ")
    }

    /** The move in question was played by the user's opponent (both colours known). */
    private fun theirs(you: Side?, mover: Side?) = you != null && mover != null && you != mover

    private fun sacrifice(f: SacrificeFact, you: Side?): String {
        val who = f.piece.side
        val p = piece(f.piece, you)
        val pts = f.invested
        val line = shortLine(f.line)
        return when {
            you == who -> t("A real sacrifice! You gave up $p (${pointsEn(pts)}) for the attack: $line.",
                "تضحية حقيقية! ضحّيت بـ$p (${pointsAr(pts)}) من أجل الهجوم: $line.",
                "تضحية صدك! ضحّيت بـ$p (${pointsAr(pts)}) علمود الهجوم: $line.")
            you != null -> t("A real sacrifice by your opponent: they gave up $p (${pointsEn(pts)}) for the attack: $line.",
                "تضحية حقيقية من خصمك: ضحّى بـ$p (${pointsAr(pts)}) من أجل الهجوم: $line.",
                "خصمك ضحّى بـ$p (${pointsAr(pts)}) علمود الهجوم: $line.")
            else -> t("A real sacrifice! ${sideEn(who)} gave up $p (${pointsEn(pts)}) for the attack: $line.",
                "تضحية حقيقية! ضحّى ${sideAr(who)} بـ$p (${pointsAr(pts)}) من أجل الهجوم: $line.",
                "تضحية صدك! ${sideAr(who)} ضحّى بـ$p (${pointsAr(pts)}) علمود الهجوم: $line.")
        }
    }

    // ------------------------------------------------------------------ moves, moments, games

    fun moveClass(cls: MoveClass): String = when (cls) {
        MoveClass.BRILLIANT -> t("Brilliant move!", "نقلة رائعة!", "نقلة خرافية!")
        MoveClass.GREAT -> t("Great move: the only good one!", "نقلة قوية: الوحيدة الجيدة!", "نقلة قوية: الوحيدة الزينة!")
        MoveClass.BEST -> t("Best move.", "أفضل نقلة.", "أحسن نقلة.")
        MoveClass.EXCELLENT -> t("Excellent move.", "نقلة ممتازة.", "نقلة كلش زينة.")
        MoveClass.GOOD -> t("Good move.", "نقلة جيدة.", "نقلة زينة.")
        MoveClass.INACCURACY -> t("Inaccuracy: there was something better.", "عدم دقة: كان هناك ما هو أفضل.", "مو دقيقة: چان أكو أحسن منها.")
        MoveClass.MISTAKE -> t("Mistake.", "خطأ.", "غلط.")
        MoveClass.MISS -> t("Missed chance.", "فرصة ضائعة.", "فرصة راحت.")
        MoveClass.BLUNDER -> t("Blunder: this one costs a lot.", "خطأ فادح: هذه النقلة تكلّف كثيراً.", "غلطة كبيرة: هالنقلة تكلّف هواية.")
    }

    /** "18. Bd3 — Blunder… <most important fact>". At most two sentences of facts. */
    fun move(m: MoveAnalysis, you: Side? = null): String {
        val label = n(Notation.numbered(Position.fromFen(m.fenBefore), listOf(m.san)))
        val cls = m.moveClass ?: return "$label: " + t("The engine has not checked this move yet.",
            "لم يفحص المحرّك هذه النقلة بعد.", "المحرّك بعد ما فحص هالنقلة.")
        val parts = arrayListOf("$label: ${moveClass(cls)}")
        val main = m.facts.firstOrNull { it !is EngineFact }
        if (main != null) parts += fact(main, you, m.side)
        if (cls.isError && main == null) m.engine?.let { parts += engine(it, you, m.side) }
        else if (cls.isError) m.engine?.best?.let { b ->
            if (b.uci.firstOrNull() != m.uci) parts += if (theirs(you, m.side)) t("Your opponent's better move was ${n(firstMove(b))}.",
                "الأفضل لخصمك كان ${n(firstMove(b))}.", "الأحسن لخصمك چان ${n(firstMove(b))}.")
            else t("Better was ${n(firstMove(b))}.", "الأفضل كان ${n(firstMove(b))}.", "الأحسن چان ${n(firstMove(b))}.")
        }
        return parts.filter { it.isNotBlank() }.joinToString(" ")
    }

    fun moment(k: KeyMoment, m: MoveAnalysis?, you: Side? = null): String {
        if (m != null) return move(m, you)
        return k.facts.firstOrNull { it !is EngineFact }?.let { fact(it, you, k.side) }
            ?: k.moveClass?.let(::moveClass) ?: ""
    }

    /** 1–3 sentences for the review summary card and the "Explain my last game" chip. */
    fun gameSummary(a: GameAnalysis, you: Side): String {
        val parts = ArrayList<String>()
        a.accuracy[you]?.roundToInt()?.let { val p = percent(it); parts += t("Your accuracy: $p.", "دقتك: $p.", "دقتك: $p.") }
        val mine = a.keyMoments.filter { it.side == you && it.moveClass?.isError == true }.maxByOrNull { it.priority }
        if (mine == null) {
            parts += t("No big mistakes from you in this game. Well played!", "لا أخطاء كبيرة منك في هذه المباراة. أحسنت!",
                "ماكو غلطات كبيرة منك بهالمباراة. عفية!")
        } else {
            val m = a.moves.getOrNull(mine.ply - 1)
            parts += t("The key moment:", "اللحظة الحاسمة:", "اللحظة الحاسمة:") + " " + moment(mine, m, you)
        }
        return parts.joinToString(" ")
    }

    // ------------------------------------------------------------------ chat phrases

    fun intro(p: PlayerProfile?): String {
        val name = p?.name?.takeIf { it.isNotBlank() }
        val top = p?.themes?.firstOrNull()
        if (p == null || p.gamesAnalysed == 0 || top == null) {
            return t("Hi! I'm Nadeem, your coach. I can explain your games and exercises.", "أهلاً! أنا نديم، مدرّبك. أستطيع شرح مبارياتك وتمارينك.",
                "هلا! آني نديم، مدرّبك. أگدر أشرحلك مبارياتك وتمارينك.")
        }
        val g = p.gamesAnalysed
        return t(
            "Hi${name?.let { " $it" }.orEmpty()}! I looked at your last ${gamesEn(g)}. The most common problem: ${themeName(top.theme).lowercase()} (${gamesEn(top.games)}). Want to work on it?",
            "أهلاً${name?.let { " يا $it" }.orEmpty()}! راجعت آخر ${gamesAr(g)}. أكثر مشكلة تتكرر: ${themeName(top.theme)} (${gamesAr(top.games)}). هل نعمل عليها؟",
            "هلا${name?.let { " $it" }.orEmpty()}! شفت آخر ${gamesAr(g)}. أكثر مشكلة تتكرر: ${themeName(top.theme)} (${gamesAr(top.games)}). نشتغل عليها؟",
        )
    }

    /** SCREENS C1 "Basic coach, unsupported question": never a dead end. */
    fun keyOffer(): String = t("I can answer this better with an AI key. Here's what I know now:",
        "أستطيع الإجابة على هذا بشكل أفضل مع مفتاح AI. ما أعرفه الآن:", "أگدر أجاوبك أحسن إذا ضفت مفتاح AI. اللي أعرفه هسه:")

    fun setUpKeyLabel(): String = t("Set up key", "إعداد المفتاح", "إعداد المفتاح")

    fun basicBanner(): String = t("You're using the basic coach. Add an AI key for real conversation.",
        "تستخدم المدرّب الأساسي. أضف مفتاح AI لمحادثة حقيقية.", "دتستخدم المدرّب الأساسي. ضيف مفتاح AI حتى نسولف صدك.")

    /** Hard rule 2. */
    fun liveGameRefusal(): String = t("I don't help during a live game. Send it after it ends and we'll review it together.",
        "لا أساعد أثناء مباراة جارية. أرسلها لي بعد أن تنتهي وسنراجعها معاً.",
        "ما أساعد بنص مباراة شغّالة. دزّها إلي بعد ما تخلص ونراجعها سوا.")

    fun noGames(): String = t("I don't see any analysed games yet. Sync your Chess.com games and I'll look at them.",
        "لا أرى مباريات محلّلة بعد. زامن مبارياتك من Chess.com وسأراجعها.",
        "بعد ما أشوف مباريات محلّلة. زامن مبارياتك من Chess.com وأراجعها.")

    fun notAnalysed(): String = t("I haven't analysed this game yet. It will be ready in a moment.",
        "لم أحلّل هذه المباراة بعد. ستكون جاهزة بعد قليل.", "بعد ما حلّلت هالمباراة. شوية وتصير جاهزة.")

    fun attachHint(): String = t("Open a move from one of your games, or a position on the board, and ask me again. I'll explain it.",
        "افتح نقلة من إحدى مبارياتك أو وضعية على الرقعة واسألني مرة أخرى وسأشرحها.",
        "افتح نقلة من وحدة من مبارياتك أو وضعية على الرقعة واسألني مرة ثانية وأشرحهالك.")

    fun studyLine(theme: Theme, games: Int): String = t(
        "Work on ${themeName(theme).lowercase()}: it showed up in ${gamesEn(games)}. Here are puzzles for it.",
        "اعمل على ${themeName(theme)}: ظهرت في ${gamesAr(games)}. هذه تمارين لها.",
        "اشتغل على ${themeName(theme)}: طلعت بـ${gamesAr(games)}. هاي تمارين إلها.")

    fun studyDefault(): String = t("Start with simple tactics: forks and loose pieces. Here are puzzles at your level.",
        "ابدأ بالتكتيك البسيط: الشوكة والقطع غير المحمية. هذه تمارين بمستواك.",
        "ابدأ بالتكتيك البسيط: الشوكة والقطع اللي بلا حماية. هاي تمارين على مستواك.")

    fun themeName(theme: Theme): String = when (theme) {
        Theme.HANGING_PIECE -> t("Leaving pieces unprotected", "ترك القطع بلا حماية")
        Theme.MISSED_FREE_PIECE -> t("Missing free pieces", "تفويت قطع مجانية")
        Theme.MISSED_THREAT -> t("Not seeing your opponent's threat", "عدم رؤية تهديد خصمك")
        Theme.MISSED_TACTIC -> t("Missed tactics", "تفويت الضربات التكتيكية")
        Theme.ALLOWED_TACTIC -> t("Allowing tactics", "السماح بضربات تكتيكية")
        Theme.MISSED_MATE -> t("Missed checkmates", "تفويت كش مات")
        Theme.ALLOWED_MATE -> t("Allowing checkmate", "السماح بكش مات")
        Theme.FORK -> t("Forks", "الشوكة")
        Theme.PIN -> t("Pins", "التثبيت")
        Theme.SKEWER -> t("Skewers", "السيخ")
        Theme.DISCOVERED_ATTACK -> t("Discovered attacks", "الهجوم المكشوف")
        Theme.BACK_RANK -> t("Back-rank weakness", "ضعف الصف الأخير")
        Theme.TRAPPED_PIECE -> t("Trapped pieces", "القطع المحاصرة")
        Theme.SACRIFICE -> t("Sacrifices", "التضحيات")
        Theme.PLAYED_TACTIC -> t("Tactics you played", "ضربات تكتيكية لعبتها")
        Theme.TIME_PRESSURE -> t("Time trouble", "ضيق الوقت")
    }

    /** R16: with [you] known the verdict is about "you" or "your opponent", never about a colour. */
    fun assessment(a: io.miro.shah.core.coach.tools.Assessment, you: Side): String {
        val side = when (a) {
            io.miro.shah.core.coach.tools.Assessment.WHITE_WINNING, io.miro.shah.core.coach.tools.Assessment.WHITE_CLEARLY_BETTER,
            io.miro.shah.core.coach.tools.Assessment.WHITE_SLIGHTLY_BETTER -> Side.WHITE
            io.miro.shah.core.coach.tools.Assessment.EQUAL -> return assessment(a)
            else -> Side.BLACK
        }
        val mine = side == you
        val en = if (mine) "You are" else "Your opponent is"
        val who = if (mine) "أنت" else "خصمك"
        val whoIq = if (mine) "إنت" else "خصمك"
        return when (a) {
            io.miro.shah.core.coach.tools.Assessment.WHITE_WINNING, io.miro.shah.core.coach.tools.Assessment.BLACK_WINNING ->
                t("$en winning.", "$who فائز.", "$whoIq رابح.")
            io.miro.shah.core.coach.tools.Assessment.WHITE_CLEARLY_BETTER, io.miro.shah.core.coach.tools.Assessment.BLACK_CLEARLY_BETTER ->
                t("$en clearly better.", "$who أفضل بوضوح.", "$whoIq أحسن بوضوح.")
            else -> t("$en a little better.", "$who أفضل قليلاً.", "$whoIq أحسن شوية.")
        }
    }

    fun assessment(a: io.miro.shah.core.coach.tools.Assessment): String = when (a) {
        io.miro.shah.core.coach.tools.Assessment.WHITE_WINNING -> t("White is winning.", "الأبيض فائز.", "الأبيض رابح.")
        io.miro.shah.core.coach.tools.Assessment.WHITE_CLEARLY_BETTER -> t("White is clearly better.", "الأبيض أفضل بوضوح.", "الأبيض أحسن بوضوح.")
        io.miro.shah.core.coach.tools.Assessment.WHITE_SLIGHTLY_BETTER -> t("White is a little better.", "الأبيض أفضل قليلاً.", "الأبيض أحسن شوية.")
        io.miro.shah.core.coach.tools.Assessment.EQUAL -> t("The position is about equal.", "الموقف متعادل تقريباً.", "الموقف تقريباً متعادل.")
        io.miro.shah.core.coach.tools.Assessment.BLACK_SLIGHTLY_BETTER -> t("Black is a little better.", "الأسود أفضل قليلاً.", "الأسود أحسن شوية.")
        io.miro.shah.core.coach.tools.Assessment.BLACK_CLEARLY_BETTER -> t("Black is clearly better.", "الأسود أفضل بوضوح.", "الأسود أحسن بوضوح.")
        io.miro.shah.core.coach.tools.Assessment.BLACK_WINNING -> t("Black is winning.", "الأسود فائز.", "الأسود رابح.")
    }

    /** The no-key answer to "explain this position": verdict, best move, a likely line, what can be taken now. */
    fun positionAnswer(a: io.miro.shah.core.coach.tools.PositionAnalysis, you: Side? = null): String {
        val mover = a.position.sideToMove
        a.terminal?.let { end ->
            if (you != null) {
                val mine = mover == you
                return if (end == "checkmate") {
                    if (mine) t("This is checkmate: you have been mated.", "هذا كش مات: أنت المغلوب.", "هذا كش مات: إنت انمتت.")
                    else t("This is checkmate: your opponent has been mated.", "هذا كش مات: خصمك هو المغلوب.", "هذا كش مات: خصمك انمات.")
                } else {
                    if (mine) t("This is stalemate: you have no legal move but are not in check, so it is a draw.",
                        "هذا تعادل بالجمود: لا نقلة قانونية لك وأنت لست في كش.", "هذا تعادل بالجمود: ما عندك نقلة قانونية وإنت مو مكشوش.")
                    else t("This is stalemate: your opponent has no legal move but is not in check, so it is a draw.",
                        "هذا تعادل بالجمود: لا نقلة قانونية لخصمك وهو ليس في كش.", "هذا تعادل بالجمود: ما عند خصمك نقلة قانونية وما مكشوش.")
                }
            }
            return if (end == "checkmate") t("This is checkmate: ${sideEn(mover)} has been mated.", "هذا كش مات: تم مات ${sideAr(mover)}.", "هذا كش مات: ${sideAr(mover)} انمات.")
            else t("This is stalemate: ${sideEn(mover)} has no legal move but is not in check, so it is a draw.",
                "هذا تعادل بالجمود: لا نقلة قانونية لـ${sideAr(mover)} وهو ليس في كش.", "هذا تعادل بالجمود: ما عند ${sideAr(mover)} نقلة قانونية وما مكشوش.")
        }
        val parts = ArrayList<String>()
        a.assessment?.let { parts += if (you != null) assessment(it, you) else assessment(it) }
        a.lines.firstOrNull()?.let { l ->
            val first = n(Notation.numbered(a.position, l.line.san.take(1)))
            parts += when {
                you == mover -> t("The engine's best move for you here is $first.", "أفضل نقلة لك هنا حسب المحرّك هي $first.",
                    "أحسن نقلة إلك هنا حسب المحرّك هي $first.")
                you != null -> t("The engine's best move for your opponent here is $first.", "أفضل نقلة لخصمك هنا حسب المحرّك هي $first.",
                    "أحسن نقلة لخصمك هنا حسب المحرّك هي $first.")
                else -> t("The engine's best move for ${sideEn(mover)} is $first.", "أفضل نقلة لـ${sideAr(mover)} حسب المحرّك هي $first.",
                    "أحسن نقلة لـ${sideAr(mover)} حسب المحرّك هي $first.")
            }
            if (l.line.san.size > 1) parts += t("A likely continuation: ${shortLine(l.line)}", "استمرار محتمل: ${shortLine(l.line)}") + if (l.line.size > io.miro.shah.core.coach.coachmode.QUOTED_PLIES) "" else "."
        }
        val hanging = Side.entries.associateWith { side ->
            Understanding.features(a.position)[side].hanging.mapNotNull { sq -> a.position[sq]?.let { p -> p.kind to Squares.name(sq) } }
        }.filterValues { it.isNotEmpty() }
        if (hanging.isNotEmpty()) {
            fun ownerEn(side: Side) = when { you == side -> "your "; you != null -> "your opponent's "; else -> "${sideEn(side)}'s " }
            fun ownerAr(side: Side) = when { you == side -> "قطعك"; you != null -> "قطع خصمك"; else -> sideAr(side) }
            val en = hanging.entries.joinToString("; ") { (side, list) -> ownerEn(side) + list.joinToString(", ") { (k, sq) -> "${pieceWordEn(k)} on $sq" } }
            val ar = hanging.entries.joinToString("؛ ") { (side, list) -> "${ownerAr(side)}: " + list.joinToString("، ") { (k, sq) -> "${pieceWordAr(k)} على $sq" } }
            parts += t("Pieces that can be taken right now: $en.", "قطع يمكن أخذها الآن: $ar.")
        }
        return parts.joinToString(" ")
    }

    // ------------------------------------------------------------------ openings (his own record; no AI key needed)

    /** What the games of one opening showed: how many were analysed and how many had a key mistake in the first 10 moves. */
    data class OpeningEvidence(val analysed: Int, val earlyMistakes: Int)

    private fun colourEn(color: String) = if (color == "white") "White" else "Black"
    private fun colourAr(color: String) = if (color == "white") "بالأبيض" else "بالأسود"

    private fun winsAr(n: Int) = arCount(n, "لا فوز", "فوز واحد", "فوزان", "$n انتصارات", "$n فوزاً")
    private fun drawsAr(n: Int) = arCount(n, "لا تعادل", "تعادل واحد", "تعادلان", "$n تعادلات", "$n تعادلاً")
    private fun lossesAr(n: Int) = arCount(n, "لا خسارة", "خسارة واحدة", "خسارتان", "$n خسائر", "$n خسارة")

    /** Arabic plural: 0, 1, 2, 3–10, 11+ (the pieces are passed in so each noun reads naturally). */
    private fun arCount(n: Int, zero: String, one: String, two: String, few: String, many: String) = when {
        n == 0 -> zero
        n == 1 -> one
        n == 2 -> two
        n in 3..10 -> few
        else -> many
    }

    /** "in one of them / in two of them / in 5 of them" (Arabic). */
    private fun inThem(n: Int) = arCount(n, "لم يقع", "في إحداها", "في اثنتين منها", "في $n منها", "في $n منها")

    private fun recordEn(s: OpeningStat) =
        "${s.wins} ${if (s.wins == 1) "win" else "wins"}, ${s.draws} ${if (s.draws == 1) "draw" else "draws"}, " +
            "${s.losses} ${if (s.losses == 1) "loss" else "losses"}"

    private fun pct(s: OpeningStat) = (s.score * 100).roundToInt()

    /** Nadeem's answer about one opening, from his own games: the record, then where the analysed games went wrong. */
    fun openingAnswer(s: OpeningStat, e: OpeningEvidence): String {
        val name = n(s.name)
        val score = percent(pct(s))
        val head = t(
            "$name as ${colourEn(s.color)}: ${gamesEn(s.games)} (${recordEn(s)}), a score of $score.",
            "$name ${colourAr(s.color)}: ${gamesAr(s.games)} (${winsAr(s.wins)}، ${drawsAr(s.draws)}، ${lossesAr(s.losses)})، والنتيجة $score.",
            "$name ${colourAr(s.color)}: ${gamesAr(s.games)} (${winsAr(s.wins)}، ${drawsAr(s.draws)}، ${lossesAr(s.losses)})، والنتيجة $score.",
        )
        val body = when {
            e.analysed == 0 -> t(
                "I haven't analysed these games yet, so I can't say where it goes wrong.",
                "لم أحلّل هذه المباريات بعد، فلا أستطيع القول أين يحدث الخطأ.",
                "بعد ما حلّلت هالمباريات، فما أگدر أگول وين يصير الغلط.",
            )
            e.earlyMistakes > 0 -> t(
                "In ${e.earlyMistakes} of ${gamesEn(e.analysed)} I analysed, a key mistake came in the first 10 moves. Open that game and we'll see it together.",
                "حلّلت ${gamesAr(e.analysed)}، و${inThem(e.earlyMistakes)} وقع خطأ مهم في أول 10 نقلات. افتح تلك المباراة ونراها معاً.",
                "حلّلت ${gamesAr(e.analysed)}، و${inThem(e.earlyMistakes)} صار غلط مهم بأول 10 نقلات. افتح هاي المباراة ونشوفها سوا.",
            )
            else -> t(
                "In the ${gamesEn(e.analysed)} I analysed, no key mistake came in the first 10 moves, so look at the middlegame.",
                "في ${gamesAr(e.analysed)} حلّلتها لم يقع خطأ مهم في أول 10 نقلات، فانظر إلى منتصف المباراة.",
                "بـ${gamesAr(e.analysed)} حلّلتها ما صار غلط مهم بأول 10 نقلات، فشوف وسط المباراة.",
            )
        }
        val note = if (s.games >= 3 && s.score < 0.5) t(
            " It is your hardest kind of game, so it is worth the time.",
            " هذه من أصعب مبارياتك عليك، فهي تستحق الوقت.",
            " هاي من أصعب مبارياتك، تستاهل الوقت.",
        ) else ""
        return "$head $body$note"
    }

    /** About his openings in general: the one he plays most, the one that went worst, the one that went best. */
    fun openingsOverview(all: List<OpeningStat>): String {
        if (all.isEmpty()) return t(
            "I don't have opening results for you yet. Add games that carry opening names, such as your Chess.com games, and I'll tell you which openings work for you.",
            "ليس عندي نتائج افتتاحيات لك بعد. أضف مباريات تحمل أسماء الافتتاحيات، مثل مبارياتك من Chess.com، وسأخبرك أيّها ينفع معك.",
            "بعد ما عندي نتائج افتتاحيات إلك. ضيف مباريات بيها أسماء الافتتاحيات، مثل مبارياتك من Chess.com، وأگولك أيهم يناسبك.",
        )
        fun label(s: OpeningStat) = t("${n(s.name)} as ${colourEn(s.color)}", "${n(s.name)} ${colourAr(s.color)}")
        val most = all.maxByOrNull { it.games }!!
        val rated = all.filter { it.games >= 3 }
        val worst = rated.minByOrNull { it.score }?.takeIf { it.score < 0.5 }
        val best = rated.maxByOrNull { it.score }?.takeIf { it.score > 0.5 && it != worst }
        val parts = buildList {
            add(t("You play ${label(most)} most: ${gamesEn(most.games)}.",
                "تلعب ${label(most)} أكثر: ${gamesAr(most.games)}.", "تلعب ${label(most)} أكثر شي: ${gamesAr(most.games)}."))
            if (worst != null) {
                val p = percent(pct(worst))
                add(t("It has gone worst in ${label(worst)}: $p from ${gamesEn(worst.games)}.",
                    "الأسوأ كان ${label(worst)}: $p من ${gamesAr(worst.games)}.", "الأسوأ كان ${label(worst)}: $p من ${gamesAr(worst.games)}."))
            }
            if (best != null) {
                val p = percent(pct(best))
                add(t("It has gone best in ${label(best)}: $p from ${gamesEn(best.games)}.",
                    "الأفضل كان ${label(best)}: $p من ${gamesAr(best.games)}.", "الأحسن كان ${label(best)}: $p من ${gamesAr(best.games)}."))
            }
            if (worst == null && best == null) add(t("Three games or more are needed in an opening before I compare them.",
                "أحتاج ثلاث مباريات أو أكثر في الافتتاحية قبل أن أقارن بينها.", "أحتاج ثلاث مباريات أو أكثر بالافتتاحية قبل ما أگارن."))
        }
        return parts.joinToString(" ")
    }

    // ------------------------------------------------------------------ words

    /** Notation (moves, squares) inside Arabic text is isolated left-to-right. */
    fun n(s: String) = if (ar) "⁦$s⁩" else s

    /** Percentage with Arabic percent sign (`٪`) and LTR bidi isolation in Arabic prose. */
    fun percent(value: Int) = n(if (ar) "$value٪" else "$value%")

    private fun firstMove(l: VerifiedLine) = Notation.numbered(Position.fromFen(l.startFen), l.san.take(1))

    private fun motifName(f: TacticFact): String = when (f.motif) {
        Motif.FORK -> t("a fork", "شوكة")
        Motif.PIN -> t("a pin", "تثبيت")
        Motif.SKEWER -> t("a skewer", "سيخ")
        Motif.DISCOVERED_ATTACK -> t("a discovered attack", "هجوم مكشوف")
        Motif.BACK_RANK_MATE -> t("a back-rank mate", "كش مات في الصف الأخير", "كش مات بالصف الأخير")
        Motif.MATE_IN_1 -> t("checkmate in one", "كش مات بنقلة واحدة", "كش مات بنقلة وحدة")
        Motif.MATE_IN_2 -> t("checkmate in two", "كش مات بنقلتين")
        Motif.TRAPPED_PIECE -> t("a trapped piece", "قطعة محاصرة")
        Motif.HANGING_PIECE -> t("a free piece", "قطعة مجانية", "قطعة ببلاش")
        Motif.WINS_MATERIAL -> t("a way to win material", "كسب قطع", "ربح قطع")
    }

    private fun pieceWordEn(k: PieceKind) = k.name.lowercase()
    private fun pieceWordAr(k: PieceKind) = when (k) {
        PieceKind.PAWN -> "بيدق"; PieceKind.KNIGHT -> "حصان"; PieceKind.BISHOP -> "فيل"
        PieceKind.ROOK -> "رخ"; PieceKind.QUEEN -> "وزير"; PieceKind.KING -> "ملك"
    }

    /** "your knight on e5" / "your opponent's knight on e5" / "the black knight on e5" (and Arabic). */
    fun piece(p: PieceOn, you: Side?): String {
        val sq = n(p.square)
        return if (!ar) when {
            you == p.side -> "your ${pieceWordEn(p.kind)} on $sq"
            you != null -> "your opponent's ${pieceWordEn(p.kind)} on $sq"
            else -> "the ${p.side.name.lowercase()} ${pieceWordEn(p.kind)} on $sq"
        } else {
            val w = pieceWordAr(p.kind)
            when {
                you == p.side -> "${possessive(w)} على $sq"
                you != null -> "$w خصمك على $sq"
                else -> "ال$w ${if (p.side == Side.WHITE) "الأبيض" else "الأسود"} على $sq"
            }
        }
    }

    /** حصان → حصانك (all six piece nouns take the suffix directly). */
    private fun possessive(w: String) = w + "ك"

    private fun sideEn(s: Side) = if (s == Side.WHITE) "White" else "Black"
    private fun sideAr(s: Side) = if (s == Side.WHITE) "الأبيض" else "الأسود"
    /** "to White" with the attached preposition: للأبيض / للأسود. */
    private fun sideLi(s: Side) = if (s == Side.WHITE) "للأبيض" else "للأسود"

    private fun cap(s: String) = if (ar) s else s.replaceFirstChar { it.uppercase() }

    private fun and(items: List<String>): String = when (items.size) {
        0 -> ""
        1 -> items[0]
        else -> if (ar) items.dropLast(1).joinToString("، ") + " و" + items.last()
        else items.dropLast(1).joinToString(", ") + " and " + items.last()
    }

    private fun pointsEn(n: Int) = if (n == 1) "1 point" else "$n points"
    private fun pointsAr(n: Int) = when {
        n == 1 -> "نقطة واحدة"
        n == 2 -> if (iq) "نقطتين" else "نقطتين"
        n in 3..10 -> "$n نقاط"
        else -> "$n نقطة"
    }
    private fun movesEn(n: Int) = if (n == 1) "1 move" else "$n moves"
    private fun movesAr(n: Int) = when {
        n == 1 -> "نقلة واحدة"
        n == 2 -> "نقلتين"
        n in 3..10 -> "$n نقلات"
        else -> "$n نقلة"
    }
    private fun gamesEn(n: Int) = if (n == 1) "1 game" else "$n games"
    private fun gamesAr(n: Int) = when {
        n == 1 -> "مباراة واحدة"
        n == 2 -> "مباراتين"
        n in 3..10 -> "$n مباريات"
        else -> "$n مباراة"
    }

    companion object {
        /** Lichess puzzle theme to practise a recurring problem. */
        fun puzzleTheme(theme: Theme): String = when (theme) {
            Theme.HANGING_PIECE, Theme.MISSED_FREE_PIECE -> "hangingPiece"
            Theme.MISSED_THREAT, Theme.ALLOWED_TACTIC -> "defensiveMove"
            Theme.MISSED_MATE -> "mateIn2"
            Theme.ALLOWED_MATE -> "mateIn1"
            Theme.FORK, Theme.MISSED_TACTIC, Theme.PLAYED_TACTIC -> "fork"
            Theme.PIN -> "pin"
            Theme.SKEWER -> "skewer"
            Theme.DISCOVERED_ATTACK -> "discoveredAttack"
            Theme.BACK_RANK -> "backRankMate"
            Theme.TRAPPED_PIECE -> "trappedPiece"
            Theme.SACRIFICE -> "sacrifice"
            Theme.TIME_PRESSURE -> "short"
        }
    }
}
