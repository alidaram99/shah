package io.miro.shah.core.coach.coachmode

import io.miro.shah.core.analysis.Board
import io.miro.shah.core.analysis.Detectors
import io.miro.shah.core.analysis.EngineFact
import io.miro.shah.core.analysis.Fact
import io.miro.shah.core.analysis.Finding
import io.miro.shah.core.analysis.FindingCertainty
import io.miro.shah.core.analysis.FindingCode
import io.miro.shah.core.analysis.HangingPieceFact
import io.miro.shah.core.analysis.MateSearch
import io.miro.shah.core.analysis.MissedThreatFact
import io.miro.shah.core.analysis.Motif
import io.miro.shah.core.analysis.OnlyMoveFact
import io.miro.shah.core.analysis.PieceOn
import io.miro.shah.core.analysis.PvCauseFact
import io.miro.shah.core.analysis.PvWalker
import io.miro.shah.core.analysis.Role
import io.miro.shah.core.analysis.SacrificeFact
import io.miro.shah.core.analysis.TacticFact
import io.miro.shah.core.analysis.TacticSearch
import io.miro.shah.core.analysis.Understanding
import io.miro.shah.core.analysis.VerifiedLine
import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.Notation
import io.miro.shah.core.chess.PieceKind
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Rules
import io.miro.shah.core.chess.Side
import io.miro.shah.core.chess.Squares
import io.miro.shah.core.coach.config.CoachLanguage
import io.miro.shah.core.coach.config.Dialect
import io.miro.shah.core.coach.template.TemplateCoach
import kotlin.math.roundToInt

/**
 * Template v2 for coach mode: one move → [MoveExplanation] at three depths, for every class (good moves too).
 * Structure: verdict → what happened (cause) → why it works (mechanism + line) → the better move and *its* idea →
 * the thinking question. Each sentence names the facts it uses; [ClaimVerifier] checks it (tests: 100 % pass).
 *
 * Without a needed fact the text says less, never something vague: e.g. no cause found → the engine's punishment
 * line walked move by move with its material result, never "the engine prefers X".
 */
class MoveExplainer(private val coach: TemplateCoach) {
    private val ar = coach.language == CoachLanguage.AR
    private val iq = ar && coach.dialect == Dialect.IRAQI
    private fun t(en: String, std: String, iraqi: String = std) = when { !ar -> en; iq -> iraqi; else -> std }
    private fun n(s: String) = coach.n(s)

    fun explain(ctx: MoveContext): MoveExplanation {
        val parent = ctx.parent
        val move = ctx.move
        val child = parent.play(move)
        val mover = parent.sideToMove
        val you = ctx.you
        // R16: the move is Ali's own (texts say "you"), or his opponent's (texts say "your opponent", never "you").
        val mine = you == null || you == mover
        val san = parent.san(move)
        val numbered = Notation.numbered(parent, listOf(san))
        val g = Grounds()
        val played = g.add("played") { san(san); square(Squares.name(move.from)); square(Squares.name(move.to)); piece(PieceOn.of(parent[move.from]!!, move.from)) }
        val verdict = ctx.verdict

        val engine = ctx.facts.filterIsInstance<EngineFact>().firstOrNull()
        val best = (engine?.best ?: VerifiedLine.of(parent, ctx.bestLine.take(8)))?.takeIf { it.uci.first() != ctx.uci }
        val reply = engine?.reply ?: replyFromFacts(ctx.facts, child)
        val causes = ctx.facts.filter { it !is EngineFact && it !is OnlyMoveFact }

        val rows = ArrayList<CoachRow>()
        val lines = ArrayList<ShownLine>()
        val keySquares = LinkedHashSet<String>()
        var threatUci: String? = null
        val short: Sentence

        // What the opponent threatened before the move (turn passed), and whether the move dealt with it.
        val threat = Threats.before(parent)
        val threatStill = threat?.let { Threats.stillWorks(child, it) }

        if (verdict == Verdict.FORCED || (verdict == null && parent.legalMoves().size == 1)) {
            short = Sentence(t("The only legal move: there was nothing else.", "النقلة الوحيدة الممكنة: لم يكن هناك غيرها.",
                "ماكو غيرها: هاي النقلة الوحيدة الممكنة."), listOf(played))
            return MoveExplanation(Verdict.FORCED, numbered, short, emptyList(), emptyList(), emptyList(), g.map, emptyList(), null, null)
        }

        if (verdict?.isError == true) {
            // ---------------------------------------------------------------- errors: cause first
            // Older stored analyses can have a reply but no recorded cause.
            val main = causes.firstOrNull() ?: engine?.reply?.takeIf { it.startFen == child.fen }
                ?.let { PvWalker.refutationCause(parent, move, it.uci) }
            val why = ArrayList<Sentence>()
            var punishment: VerifiedLine? = null
            when (main) {
                is MissedThreatFact -> {
                    val id = g.add("threat") { line(main.before); line(main.threat.line); pieces(main.threat.targets); piece(main.threat.attacker); motif(MotifWord.THREAT); motifOf(main.threat.motif); number(*listOfNotNull(main.threat.materialGain, main.threat.mateIn).toIntArray()) }
                    val opp = whoOpp(main.threat.side, you)
                    why += Sentence(if (isYou(main.threat.side, you)) t("You were already threatening ${n(main.before.text)}, and ${n(san)} did nothing about it.",
                        "كنت تهدد بـ${n(main.before.text)}، و${n(san)} لم توقف التهديد.",
                        "چنت تهدد بـ${n(main.before.text)}، و${n(san)} ما وقّفت التهديد.")
                    else t("${cap(opp)} was already threatening ${n(main.before.text)}, and ${n(san)} did nothing about it.",
                        "كان $opp يهدد بـ${n(main.before.text)}، و${n(san)} لم توقف التهديد.",
                        "$opp چان يهدد بـ${n(main.before.text)}، و${n(san)} ما وقّفت التهديد."), listOf(played, id))
                    mechanism(main.threat, you)?.let { why += Sentence(it, listOf(id)) }
                    why += Sentence(resultOf(main.threat, you), listOf(id))
                    punishment = main.threat.line
                    keySquares += main.threat.targets.map { it.square }
                    threatUci = main.before.uci.first()
                }
                is HangingPieceFact -> if (main.role == Role.ALLOWED) {
                    val id = g.add("hanging") { piece(main.piece); pieces(main.attackers); pieces(main.defenders); line(main.capture); motif(MotifWord.FREE_PIECE); number(main.materialLost) }
                    val p = coach.piece(main.piece, you)
                    why += if (main.defenders.isEmpty()) Sentence(t("After ${n(san)}, $p has no defender.", "بعد ${n(san)} أصبح $p بلا حماية.",
                        "بعد ${n(san)}، $p صار بلا حماية."), listOf(played, id))
                    else Sentence(t("After ${n(san)}, $p is attacked ${main.attackers.size} times and defended only ${main.defenders.size}.",
                        "بعد ${n(san)} أصبح $p مهاجَماً ${main.attackers.size} مرات ومحمياً ${main.defenders.size} فقط.",
                        "بعد ${n(san)}، $p مهجوم عليه ${main.attackers.size} مرات ومحمي ${main.defenders.size} بس."), listOf(played, id))
                    why += Sentence(if (isYou(main.piece.side.opposite, you)) t("You can take it: ${n(main.capture.text)}. That wins you ${pts(main.materialLost)}.",
                        "تستطيع أخذه: ${n(main.capture.text)}، وهذا يكسبك ${pts(main.materialLost)}.",
                        "تگدر تاخذه: ${n(main.capture.text)}، وهذا يربّحك ${pts(main.materialLost)}.")
                    else t("${cap(whoOpp(main.piece.side.opposite, you))} takes it: ${n(main.capture.text)}. That costs ${pts(main.materialLost)}.",
                        "${whoOpp(main.piece.side.opposite, you)} يأخذه: ${n(main.capture.text)}، وهذا يكلّف ${pts(main.materialLost)}.",
                        "${whoOpp(main.piece.side.opposite, you)} ياخذه: ${n(main.capture.text)}، وهذا يكلّف ${pts(main.materialLost)}."), listOf(id))
                    punishment = main.capture
                    keySquares += main.piece.square
                    threatUci = main.capture.uci.first()
                } else missed(main, you, g, why, keySquares).also { punishment = null }
                is TacticFact -> if (main.role == Role.ALLOWED) {
                    val id = g.add("tactic") { line(main.line); piece(main.attacker); pieces(main.targets); motifOf(main.motif); number(*listOfNotNull(main.materialGain, main.mateIn).toIntArray()) }
                    val opp = whoOpp(main.side, you)
                    why += Sentence(when {
                        isYou(main.side, you) && main.mateIn != null -> t("This lets you mate: ${n(main.line.text)}.", "هذه النقلة تسمح لك بكش مات: ${n(main.line.text)}.",
                            "هالنقلة تخليك تسوي كش مات: ${n(main.line.text)}.")
                        isYou(main.side, you) -> t("This allows you ${motifEn(main.motif)}: ${n(main.line.text)}.", "هذه النقلة تسمح لك بـ${motifAr(main.motif)}: ${n(main.line.text)}.",
                            "هالنقلة تخليك تلعب ${motifAr(main.motif)}: ${n(main.line.text)}.")
                        main.mateIn != null -> t("This lets $opp mate: ${n(main.line.text)}.", "هذه النقلة تسمح لـ$opp بكش مات: ${n(main.line.text)}.",
                            "هالنقلة تخلي $opp يسوي كش مات: ${n(main.line.text)}.")
                        else -> t("This allows ${motifEn(main.motif)} for $opp: ${n(main.line.text)}.", "هذه النقلة تسمح لـ$opp بـ${motifAr(main.motif)}: ${n(main.line.text)}.",
                            "هالنقلة تخلي $opp يلعب ${motifAr(main.motif)}: ${n(main.line.text)}.")
                    }, listOf(played, id))
                    mechanism(main, you)?.let { why += Sentence(it, listOf(id)) }
                    why += Sentence(resultOf(main, you), listOf(id))
                    punishment = main.line
                    keySquares += main.targets.map { it.square }
                    threatUci = main.line.uci.first()
                } else missed(main, you, g, why, keySquares)
                is PvCauseFact -> {
                    val id = g.add("pvCause") {
                        line(main.line)
                        main.hit?.let { hit ->
                            piece(hit.actor)
                            pieces(hit.targets)
                            motif(hit.motif.claimWord())
                            line(hit.threat)
                        }
                        if (main.mateInLine != null) motif(MotifWord.MATE)
                        main.materialGain?.let { number(it) }
                    }
                    why += main.sentences(coach, you).map { Sentence(it, listOf(id)) }
                    keySquares += main.hit?.targets.orEmpty().map { it.square }
                    if (main.role == Role.ALLOWED) {
                        punishment = VerifiedLine.of(child, main.line.uci.drop(1))
                        threatUci = punishment?.uci?.first()
                    }
                }
                else -> {
                    // No board-proven cause: what the engine's punishment line costs, in words, then how it starts.
                    if (reply != null) {
                        // Counted from before the move: what the move itself took is part of the balance.
                        val walk = LineWalk.material(VerifiedLine.of(parent, listOf(ctx.uci) + reply.uci) ?: reply, mover)
                        val id = g.add("reply") { line(reply); number(-walk.net) }
                        why += Sentence(if (walk.net < 0 && !mine) t("Your opponent loses ${pts(-walk.net)} of material here.",
                            "يخسر خصمك هنا ${pts(-walk.net)} من القطع.", "خصمك يخسر هنا ${pts(-walk.net)} من القطع.")
                        else if (walk.net < 0) t("You lose ${pts(-walk.net)} of material here.",
                            "تخسر هنا ${pts(-walk.net)} من القطع.", "تخسر هنا ${pts(-walk.net)} من القطع.")
                        else if (!mine) t("No material is lost yet, but your opponent's position gets worse.",
                            "لا خسارة قطع بعد، لكن موقف خصمك يصبح أسوأ.", "بعد ما خسر قطع، بس موقف خصمك يصير أسوأ.")
                        else t("No material is lost yet, but your position gets worse.",
                            "لا خسارة قطع بعد، لكن موقفك يصبح أسوأ.", "بعد ما خسرت قطع، بس موقفك يصير أسوأ."), listOf(id))
                        why += Sentence(coach.lineStart(reply), listOf(id))
                        punishment = reply
                        threatUci = reply.uci.first()
                    }
                    why += Sentence(t("The tactical cause is unverified.", "سبب الخطأ التكتيكي غير مؤكّد.",
                        "سبب الغلط التكتيكي بعده مو مؤكّد."), listOf(played))
                    if (ctx.winBest != null && ctx.winPlayed != null && why.isEmpty().not()) {
                        val a = ctx.winBest.roundToInt(); val b = ctx.winPlayed.roundToInt()
                        val id = g.add("win") { number(a, b) }
                        why += Sentence(if (mine) t("Your winning chances went from $a% to $b%.".fix(you, mover),
                            "انخفضت فرص الفوز من $a% إلى $b%.", "فرصة الفوز نزلت من $a% إلى $b%.")
                        else t("Your opponent's winning chances went from $a% to $b%.",
                            "انخفضت فرص فوز خصمك من $a% إلى $b%.", "فرصة فوز خصمك نزلت من $a% إلى $b%."), listOf(id))
                    }
                }
            }
            if (why.isNotEmpty()) rows += CoachRow(RowKind.WHY, why)

            // What the opponent wanted: his threat before the move (if not already the cause) or his best answer.
            val oppRow = ArrayList<Sentence>()
            if (main !is MissedThreatFact) opponentAnswer(child, reply, you, g)?.let { oppRow += it }
            if (oppRow.isNotEmpty()) rows += CoachRow(RowKind.OPPONENT, oppRow)

            // The better move and its own idea.
            val betterRow = ArrayList<Sentence>()
            if (best != null) {
                val bestSan = best.san.first()
                val bestMove = Move.parse(best.uci.first())!!
                val missedTactic = causes.filterIsInstance<TacticFact>().firstOrNull { it.role == Role.MISSED && it.line.uci.first() == best.uci.first() }
                val bid = g.add("best") { line(best.copy(uci = best.uci.take(1), san = best.san.take(1))); }
                val does = missedTactic?.let { null } ?: ideaOf(parent, bestMove, you, g, "bestIdea")
                betterRow += Sentence(betterWas(bestSan, mine, does?.text), listOfNotNull(bid, does?.ref))
                if (threat != null && threatStill == true && !Threats.stillWorks(parent.play(bestMove), threat)) {
                    val tid = g.add("bestStops") { line(threat.line); san(bestSan); motif(MotifWord.THREAT) }
                    betterRow += Sentence(t("It also stops the threat ${n(threat.line.san.first())}.", "وهي توقف التهديد ${n(threat.line.san.first())} أيضاً.",
                        "وهي توقّف التهديد ${n(threat.line.san.first())} بعد."), listOf(tid))
                }
                if (ctx.winBest != null && ctx.winPlayed != null) {
                    val a = ctx.winBest.roundToInt(); val b = ctx.winPlayed.roundToInt()
                    val wid = g.add("winKeep") { number(a, b) }
                    betterRow += Sentence(if (mine) t("It keeps $a% winning chances; your move left $b%.".fix(you, mover),
                        "تُبقي فرص الفوز $a%، والنقلة الملعوبة تركت $b%.", "تخلّي فرصة الفوز $a%، ونقلتك خلّتها $b%.")
                    else t("It keeps your opponent $a% winning chances; the move played left $b%.",
                        "تُبقي لخصمك فرص فوز $a%، والنقلة الملعوبة تركت $b%.", "تخلّي لخصمك فرصة فوز $a%، ونقلته خلّتها $b%."), listOf(wid))
                }
                lines += line(LineKind.BEST, parent, best, verdictOfFirst = Verdict.BEST, title = t("Best line", "الخط الأفضل", "الخط الأحسن"))
            }
            if (betterRow.isNotEmpty()) rows += CoachRow(RowKind.BETTER, betterRow)
            rows += CoachRow(RowKind.THINK, listOf(if (mine) thinking(ctx, main, g) else opponentThinking(main, g)))

            // Punishment line: the played move, then the opponent's answer.
            val pun = punishment ?: reply.takeIf { verdict != Verdict.MISS }
            if (pun != null && pun.startFen.split(' ').take(4) == child.fen.split(' ').take(4)) {
                val full = VerifiedLine.of(parent, listOf(ctx.uci) + pun.uci)
                if (full != null) {
                    val walk = LineWalk.material(full, mover)
                    val rid = g.add("punishResult") { line(full); number(-walk.net) }
                    val res = if (walk.net < 0 && !mine) Sentence(t("End of the line: your opponent is ${pts(-walk.net)} down.", "نهاية الخط: خسارة خصمك ${pts(-walk.net)}.",
                        "بنهاية الخط: خصمك خسران ${pts(-walk.net)}."), listOf(rid))
                    else if (walk.net < 0) Sentence(t("End of the line: you are ${pts(-walk.net)} down.".fix(you, mover), "نهاية الخط: الخسارة ${pts(-walk.net)}.",
                        "بنهاية الخط: الخسارة ${pts(-walk.net)}."), listOf(rid))
                    else if (Position.fromFen(full.startFen).let { Notation.walk(it, full.uci).lastOrNull()?.isCheckmate } == true)
                        Sentence(t("End of the line: checkmate.", "نهاية الخط: كش مات.", "بنهاية الخط: كش مات."), listOf(rid.also { g.addMotif(it, MotifWord.MATE) }))
                    else null
                    lines.add(0, line(LineKind.PUNISHMENT, parent, full, verdictOfFirst = verdict, title = t("Show the punishment", "أرني العقاب", "وريني العقاب"), result = res))
                }
            }
            short = shortForError(verdict, san, main, rows, best, g, played, mine)
        } else {
            // ---------------------------------------------------------------- good moves: what it does and why it is right
            val why = ArrayList<Sentence>()
            val sac = causes.filterIsInstance<SacrificeFact>().firstOrNull()
            val tactic = causes.filterIsInstance<TacticFact>().firstOrNull { it.role == Role.PLAYED }
            if (sac != null && verdict == Verdict.BRILLIANT) {
                val id = g.add("sacrifice") { piece(sac.piece); line(sac.line); motif(MotifWord.SACRIFICE); number(sac.invested) }
                val giver = if (you == null || you == mover) t("You gave up", "ضحّيت بـ", "ضحّيت بـ") else t("Your opponent gave up", "ضحّى خصمك بـ", "خصمك ضحّى بـ")
                why += Sentence(t("$giver ${coach.piece(sac.piece, you)} (${pts(sac.invested)}) on purpose.",
                    "$giver${coach.piece(sac.piece, you)} (${pts(sac.invested)}) عن قصد.", "$giver${coach.piece(sac.piece, you)} (${pts(sac.invested)}) عن قصد."), listOf(played, id))
                why += Sentence(t("If it is taken: ${n(sac.line.text)}.", "إذا أُخذ: ${n(sac.line.text)}.", "إذا انأخذ: ${n(sac.line.text)}."), listOf(id))
                val end = Notation.walk(Position.fromFen(sac.line.startFen), sac.line.uci).lastOrNull()
                if (end?.isCheckmate == true) { g.addMotif(id, MotifWord.MATE); why += Sentence(t("The line ends in checkmate.", "والخط ينتهي بكش مات.", "والخط يخلص بكش مات."), listOf(id)) }
                else why += Sentence(t("The attack is worth more than the piece: the engine keeps this as its first choice.",
                    "الهجوم يساوي أكثر من القطعة: المحرّك يختار هذه النقلة أولاً.", "الهجوم يسوى أكثر من القطعة: المحرّك يختار هالنقلة أول شي."), listOf(id))
                keySquares += sac.piece.square
                lines += line(LineKind.PLAYED, parent, sac.line, verdictOfFirst = verdict, title = t("Play it out", "شغّل الخط", "شغّل الخط"))
            } else if (tactic != null) {
                val id = g.add("tactic") { line(tactic.line); piece(tactic.attacker); pieces(tactic.targets); motifOf(tactic.motif); number(*listOfNotNull(tactic.materialGain, tactic.mateIn).toIntArray()) }
                val mine = you == null || you == tactic.side
                why += Sentence(if (mine && you != null) t("You played ${motifEn(tactic.motif)}: ${n(tactic.line.text)}.",
                    "لعبت ${motifAr(tactic.motif)}: ${n(tactic.line.text)}.", "لعبت ${motifAr(tactic.motif)}: ${n(tactic.line.text)}.")
                else t("${cap(whoMe(tactic.side, you))} played ${motifEn(tactic.motif)}: ${n(tactic.line.text)}.",
                    "لعب ${whoMe(tactic.side, you)} ${motifAr(tactic.motif)}: ${n(tactic.line.text)}.",
                    "${whoMe(tactic.side, you)} لعب ${motifAr(tactic.motif)}: ${n(tactic.line.text)}."), listOf(played, id))
                mechanism(tactic, you)?.let { why += Sentence(it, listOf(id)) }
                why += Sentence(resultOf(tactic, you), listOf(id))
                keySquares += tactic.targets.map { it.square }
                lines += line(LineKind.PLAYED, parent, tactic.line, verdictOfFirst = verdict, title = t("Play it out", "شغّل الخط", "شغّل الخط"))
            } else {
                ideaOf(parent, move, you, g, "idea", max = 2)?.let { why += Sentence(t("${n(san)}: ${it.text}.", "${n(san)}: ${it.text}.", "${n(san)}: ${it.text}."), listOf(played, it.ref)) }
            }
            if (verdict == Verdict.BOOK) {
                val oid = g.add("opening") { san(san) }
                why.add(0, Sentence(ctx.opening?.let { t("Opening theory: ${n(it)}.", "نقلة من نظرية الافتتاح: ${n(it)}.", "نقلة كتاب: من افتتاح ${n(it)}.") }
                    ?: t("A known opening move.", "نقلة افتتاح معروفة.", "نقلة افتتاح معروفة."), listOf(oid)))
            }
            if (why.isNotEmpty()) rows += CoachRow(RowKind.WHY, why)

            // The opponent's threat before the move and whether this move answered it.
            if (threat != null) {
                val tid = g.add("threatBefore") { line(threat.line); pieces(threat.targets); motif(MotifWord.THREAT); motifOf(threat.motif) }
                val opp = whoOpp(threat.side, you)
                val s1 = Sentence(if (isYou(threat.side, you)) t("You were threatening ${n(threat.line.text)}.", "كنت تهدد بـ${n(threat.line.text)}.", "چنت تهدد بـ${n(threat.line.text)}.")
                    else t("${cap(opp)} was threatening ${n(threat.line.text)}.", "كان $opp يهدد بـ${n(threat.line.text)}.", "$opp چان يهدد بـ${n(threat.line.text)}."), listOf(tid))
                val s2 = if (threatStill == false) Sentence(t("${n(san)} takes care of it.", "و${n(san)} تعالج هذا التهديد.", "و${n(san)} تعالج هالتهديد."), listOf(played, tid)) else null
                rows += CoachRow(RowKind.OPPONENT, listOfNotNull(s1, s2))
                if (threatUci == null && threatStill == false) threatUci = threat.line.uci.first()
            }

            // Why the best is best: the only-move gap, or the engine's choice when it differs from the move.
            val better = ArrayList<Sentence>()
            val only = ctx.facts.filterIsInstance<OnlyMoveFact>().firstOrNull()
            if (verdict == Verdict.GREAT && only != null) {
                val a = only.winBest.roundToInt(); val b = only.winSecond.roundToInt()
                val oid = g.add("only") { line(only.second?.let { it.copy(uci = it.uci.take(2), san = it.san.take(2)) }); number(a, b) }
                better += Sentence(t("The only good move: the next best keeps only $b% winning chances instead of $a%.",
                    "النقلة الجيدة الوحيدة: ثاني أفضل نقلة تُبقي $b% فقط بدل $a%.",
                    "هاي الوحيدة الزينة: ثاني أحسن نقلة تخلّي فرصة الفوز $b% بس بدل $a%."), listOf(oid))
                only.second?.let { s2 ->
                    if (s2.size >= 2) better += Sentence(t("For example ${n(s2.san[0])}? runs into ${n(s2.san[1])}.",
                        "مثلاً ${n(s2.san[0])} يُقابَل بـ${n(s2.san[1])}.", "مثلاً ${n(s2.san[0])} ينرد عليها بـ${n(s2.san[1])}."), listOf(oid))
                    lines += line(LineKind.NEXT_BEST, parent, s2, verdictOfFirst = null, title = t("Why not the other move?", "لماذا ليس الأخرى؟", "ليش مو الثانية؟"))
                }
            } else if (best != null && verdict != Verdict.BOOK) {
                val bestMove = Move.parse(best.uci.first())!!
                val bid = g.add("best") { line(best.copy(uci = best.uci.take(1), san = best.san.take(1))) }
                val does = ideaOf(parent, bestMove, you, g, "bestIdea")
                val forOppEn = if (mine) "" else " for your opponent"
                val forOppAr = if (mine) "" else " لخصمك"
                better += Sentence(when {
                    does != null -> t("Even stronger$forOppEn was ${n(best.san.first())}: ${does.text}.", "الأقوى$forOppAr كان ${n(best.san.first())}: ${does.text}.",
                        "الأقوى$forOppAr چانت ${n(best.san.first())}: ${does.text}.")
                    else -> t("The engine's first choice$forOppEn was ${n(best.san.first())}.", "اختيار المحرّك الأول$forOppAr كان ${n(best.san.first())}.",
                        "اختيار المحرّك الأول$forOppAr چان ${n(best.san.first())}.")
                }, listOfNotNull(bid, does?.ref))
                lines += line(LineKind.BEST, parent, best, verdictOfFirst = Verdict.BEST, title = t("Best line", "الخط الأفضل", "الخط الأحسن"))
            }
            if (better.isNotEmpty()) rows += CoachRow(RowKind.BETTER, better)
            rows += CoachRow(RowKind.THINK, listOf(habit(tactic?.motif, sac != null, threat != null && threatStill == false, g, mine)))
            short = shortForGood(verdict, san, why, g, played)
        }

        val all = (listOf(short) + rows.flatMap { it.sentences } + lines.mapNotNull { it.result }).joinToString(" ") { it.text }
        val bestUci = best?.uci?.first()
        return MoveExplanation(verdict, numbered, short, rows, lines, Glossary.termsIn(all, coach), g.map, keySquares.toList(), bestUci, threatUci)
    }

    // ------------------------------------------------------------------ pieces of text

    private fun shortForError(v: Verdict?, san: String, main: Fact?, rows: List<CoachRow>, best: VerifiedLine?, g: Grounds, played: String, mine: Boolean): Sentence {
        val head = when (v) {
            Verdict.BLUNDER -> t("Blunder", "خطأ فادح", "غلطة كبيرة")
            Verdict.MISTAKE -> t("Mistake", "خطأ", "غلط")
            Verdict.MISS -> if (mine) t("Missed chance", "فرصة ضائعة", "فرصة راحت عليك") else t("Missed chance", "فرصة ضائعة لخصمك", "فرصة راحت على خصمك")
            else -> t("Not precise", "غير دقيقة", "مو دقيقة")
        }
        // With a named cause, lead with it; without one, lead with the better move and its idea (never "engine prefers").
        val first = if (main != null) rows.firstOrNull { it.kind == RowKind.WHY }?.sentences?.firstOrNull()
            else rows.firstOrNull { it.kind == RowKind.BETTER }?.sentences?.firstOrNull() ?: rows.firstOrNull { it.kind == RowKind.WHY }?.sentences?.firstOrNull()
        if (first != null) return Sentence("$head: ${first.text}", first.refs)
        if (best != null) {
            val id = g.add("bestShort") { san(best.san.first()); line(best.copy(uci = best.uci.take(1), san = best.san.take(1))) }
            return Sentence("$head: ${betterWas(best.san.first(), mine, null)}", listOf(played, id))
        }
        return Sentence("$head.", listOf(played))
    }

    /** The better move after an error. When the error was the opponent's, so is the better move, and it says so (R16). */
    private fun betterWas(san: String, mine: Boolean, idea: String?): String {
        val end = idea?.let { ": $it." } ?: "."
        val move = n(san)
        return if (mine) t("$move was better$end", "كانت $move أفضل$end", "$move چانت أحسن$end")
        else t("$move was your opponent's better move$end", "كانت $move أفضل لخصمك$end", "$move چانت أحسن لخصمك$end")
    }

    private fun shortForGood(v: Verdict?, san: String, why: List<Sentence>, g: Grounds, played: String): Sentence {
        val head = when (v) {
            Verdict.BRILLIANT -> t("Brilliant!", "نقلة عبقرية!", "نقلة خرافية!")
            Verdict.GREAT -> t("Great move: the only good one!", "نقلة قوية: الوحيدة الجيدة!", "نقلة قوية: الوحيدة الزينة!")
            Verdict.BEST -> t("Best move.", "أفضل نقلة.", "أحسن نقلة.")
            Verdict.EXCELLENT -> t("Excellent, almost the best.", "ممتازة، تقريباً الأفضل.", "كلش زينة، تقريباً الأحسن.")
            Verdict.GOOD -> t("Good move.", "نقلة جيدة.", "نقلة زينة.")
            Verdict.BOOK -> t("Book move.", "نقلة كتاب.", "نقلة كتاب.")
            else -> n(san)
        }
        val first = why.firstOrNull { it.refs.any { r -> r != "opening" } } ?: why.firstOrNull()
        return if (first != null) Sentence("$head ${first.text}", first.refs) else Sentence(head, listOf(played))
    }

    /** A MISSED fact: the chance, the line and what it wins. */
    private fun missed(f: Fact, you: Side?, g: Grounds, why: MutableList<Sentence>, keys: MutableSet<String>) {
        when (f) {
            is HangingPieceFact -> {
                val id = g.add("missedFree") { piece(f.piece); pieces(f.attackers); line(f.capture); motif(MotifWord.FREE_PIECE); number(f.materialLost) }
                why += Sentence(t("${cap(coach.piece(f.piece, you))} was free: ${n(f.capture.text)} wins ${pts(f.materialLost)}.",
                    "كان ${coach.piece(f.piece, you)} متاحاً بلا مقابل: ${n(f.capture.text)} تكسب ${pts(f.materialLost)}.",
                    "${coach.piece(f.piece, you)} چان ببلاش: ${n(f.capture.text)} تربّح ${pts(f.materialLost)}."), listOf(id))
                keys += f.piece.square
            }
            is TacticFact -> {
                val id = g.add("missedTactic") { line(f.line); piece(f.attacker); pieces(f.targets); motifOf(f.motif); number(*listOfNotNull(f.materialGain, f.mateIn).toIntArray()) }
                why += Sentence(if (you != null && you == f.side) t("You had ${motifEn(f.motif)}: ${n(f.line.text)}.", "كان لديك ${motifAr(f.motif)}: ${n(f.line.text)}.",
                    "چان عندك ${motifAr(f.motif)}: ${n(f.line.text)}.")
                else t("${cap(whoMe(f.side, you))} had ${motifEn(f.motif)}: ${n(f.line.text)}.", "كان لدى ${whoMe(f.side, you)} ${motifAr(f.motif)}: ${n(f.line.text)}.",
                    "چان عند ${whoMe(f.side, you)} ${motifAr(f.motif)}: ${n(f.line.text)}."), listOf(id))
                mechanism(f, you)?.let { why += Sentence(it, listOf(id)) }
                why += Sentence(resultOf(f, you), listOf(id))
                keys += f.targets.map { it.square }
            }
            else -> Unit
        }
    }

    private fun mechanism(f: TacticFact, you: Side?): String? {
        val a = f.attacker?.let { coach.piece(it, you) }
        val ts = f.targets.map { coach.piece(it, you) }
        val t0 = ts.getOrNull(0); val t1 = ts.getOrNull(1)
        return when (f.motif) {
            Motif.FORK -> if (a != null && ts.size >= 2) t("${cap(a)} attacks ${and(ts)} at the same time; only one can be saved.",
                "$a يهاجم ${and(ts)} في الوقت نفسه، ولا يمكن إنقاذ الاثنين.", "$a يهجم على ${and(ts)} بنفس الوقت، وما تگدر تنقذ الاثنين.") else null
            Motif.PIN -> if (a != null && t0 != null) t("${cap(a)} pins $t0${t1?.let { " to $it" }.orEmpty()}: it cannot move away safely.",
                "$a يثبّت $t0${t1?.let { " أمام $it" }.orEmpty()}، فلا يستطيع التحرك بأمان.", "$a يثبّت $t0${t1?.let { " گدام $it" }.orEmpty()}، فما يگدر يتحرك بأمان.") else null
            Motif.SKEWER -> if (a != null && t0 != null && t1 != null) t("${cap(a)} hits $t0; when it moves, $t1 behind it falls.",
                "$a يهاجم $t0، وعندما يتحرك يسقط $t1 خلفه.", "$a يهجم على $t0، ولمّن يتحرك يروح $t1 اللي وراه.") else null
            Motif.DISCOVERED_ATTACK -> if (ts.isNotEmpty()) t("Moving one piece opens a second attack on ${and(ts)}.",
                "تحريك قطعة واحدة يفتح هجوماً ثانياً على ${and(ts)}.", "تحريك قطعة وحدة يفتح هجوم ثاني على ${and(ts)}.") else null
            Motif.BACK_RANK_MATE -> t("The king is stuck behind its own pawns on the back rank.", "الملك محبوس خلف بيادقه في الصف الأخير.",
                "الملك محبوس ورا بيادقه بالصف الأخير.")
            Motif.TRAPPED_PIECE -> t0?.let { t("${cap(it)} has no safe square left.", "لم يبقَ لـ$it مربع آمن.", "$it ما بقى إله مربع آمن.") }
            Motif.HANGING_PIECE -> t0?.let { t("${cap(it)} is not defended enough.", "$it غير محمي بما يكفي.", "$it مو محمي بما يكفي.") }
            else -> null
        }
    }

    private fun resultOf(f: TacticFact, you: Side?): String {
        val mate = f.mateIn
        return resultOf(f, you, mate)
    }

    private fun resultOf(f: TacticFact, you: Side?, mate: Int?): String = when {
        mate != null -> t("Result: checkmate in ${movesEn(mate)}.", "النتيجة: كش مات في ${movesAr(mate)}.", "والنتيجة: كش مات بـ${movesAr(mate)}.")
        (f.materialGain ?: 0) > 0 -> {
            val g = f.materialGain!!
            if (you != null && you != f.side && f.role == Role.MISSED) t("Result: it would have won your opponent ${pts(g)}.",
                "النتيجة: كانت ستكسب خصمك ${pts(g)}.", "والنتيجة: چانت تربّح خصمك ${pts(g)}.")
            else if (you != null && you != f.side) t("Result: you lose ${pts(g)}.", "النتيجة: تخسر ${pts(g)}.", "والنتيجة: تخسر ${pts(g)}.")
            else if (you != null && f.role != Role.MISSED) t("Result: you win ${pts(g)}.", "النتيجة: تكسب ${pts(g)}.", "والنتيجة: تربح ${pts(g)}.")
            else t("Result: it wins ${pts(g)}.", "النتيجة: كسب ${pts(g)}.", "والنتيجة: ربح ${pts(g)}.")
        }
        else -> t("Result: it wins material.", "النتيجة: كسب قطع.", "والنتيجة: ربح قطع.")
    }

    /** The opponent's best answer to an error, and what it does on the board. */
    private fun opponentAnswer(child: Position, reply: VerifiedLine?, you: Side?, g: Grounds): Sentence? {
        if (reply == null || child.legalMoves().isEmpty()) return null
        val m = Move.parse(reply.uci.first()) ?: return null
        if (!child.isLegal(m)) return null
        val does = ideaOf(child, m, you, g, "replyIdea")
        val id = g.add("replyMove") { line(reply.copy(uci = reply.uci.take(1), san = reply.san.take(1))) }
        val first = n(Notation.numbered(child, reply.san.take(1)))
        val opp = whoOpp(child.sideToMove, you)
        // R16: when the answer is Ali's own (his opponent erred), it is "your strongest answer", never "you's".
        if (isYou(child.sideToMove, you)) return Sentence(if (does != null) t("Your strongest answer is $first: ${does.text}.", "أقوى رد لك هو $first: ${does.text}.",
            "أقوى رد عندك هو $first: ${does.text}.") else t("Your strongest answer is $first.", "أقوى رد لك هو $first.", "أقوى رد عندك هو $first."),
            listOfNotNull(id, does?.ref))
        return Sentence(if (does != null) t("${cap(opp)}'s strongest answer is $first: ${does.text}.", "أقوى رد لـ$opp هو $first: ${does.text}.",
            "أقوى رد عند $opp هو $first: ${does.text}.") else t("${cap(opp)}'s strongest answer is $first.", "أقوى رد لـ$opp هو $first.", "أقوى رد عند $opp هو $first."),
            listOfNotNull(id, does?.ref))
    }

    data class Idea(val text: String, val ref: String)

    /**
     * What a move does, from VERIFIED findings of [Understanding.move] only (checks, captures, attacks, defence,
     * development, castling, centre). Null when none of these applies.
     */
    private fun ideaOf(pos: Position, move: Move, you: Side?, g: Grounds, id: String, max: Int = 1): Idea? {
        val side = pos.sideToMove
        val child = pos.play(move)
        val fs = Understanding.move(pos, move, depth = 0).findings
            .filter { it.certainty == FindingCertainty.VERIFIED && it.side == side && it.code in IDEA_CODES }
            .sortedByDescending { it.weight }
        val texts = ArrayList<String>()
        val b = GroundBuilder(id).san(pos.san(move)).square(Squares.name(move.from)).square(Squares.name(move.to))
        for (f in fs) {
            if (texts.size >= max) break
            // A "pin" of a pawn, or a "skewer" that only wins a pawn, is true but noise for a 600 player.
            if ((f.code == FindingCode.PIN && f.detail["pinned"] == "pawn") || (f.code == FindingCode.SKEWER && f.detail["behind"] == "pawn")) continue
            val s = phrase(f, child, pos, side, you) ?: continue
            texts += s
            b.squares(f.squares).piecesAt(child, f.squares).piecesAt(pos, f.squares)
            if (f.code == FindingCode.CHECKMATE) b.motif(MotifWord.MATE)
            if (f.code == FindingCode.FORK) b.motif(MotifWord.FORK)
            if (f.code == FindingCode.PIN) b.motif(MotifWord.PIN)
            if (f.code == FindingCode.SKEWER) b.motif(MotifWord.SKEWER)
            if (f.code == FindingCode.DISCOVERED_ATTACK) b.motif(MotifWord.DISCOVERED)
            if (f.code == FindingCode.ATTACKS_UNDEFENDED || f.code == FindingCode.SECURES_PIECE ||
                (f.code == FindingCode.CAPTURES && f.detail["recapturable"] == "false")) b.motif(MotifWord.FREE_PIECE)
        }
        if (texts.isEmpty()) return null
        val ref = g.put(b.build())
        return Idea(texts.joinToString(t(", and ", "، و", "، و")), ref)
    }

    private fun phrase(f: Finding, child: Position, pos: Position, side: Side, you: Side?): String? {
        fun at(sq: String?, p: Position = child): String? = sq?.let { Squares.parse(it) }?.let { i -> PieceOn.at(p, i) }?.let { coach.piece(it, you) }
        val sq = f.squares
        return when (f.code) {
            FindingCode.CHECKMATE -> t("checkmate", "كش مات", "كش مات")
            FindingCode.CHECK -> t("check to the king", "كش للملك", "كش للملك")
            FindingCode.CAPTURES -> at(sq.firstOrNull(), pos)?.let { p ->
                if (f.detail["recapturable"] == "false") t("takes $p for free", "يأخذ $p بلا مقابل", "ياخذ $p ببلاش") else t("takes $p", "يأخذ $p", "ياخذ $p")
            }
            FindingCode.PROMOTES -> t("promotes the pawn", "يرقّي البيدق", "يرقّي البيدق")
            FindingCode.CASTLES -> t("puts the king in safety (castling)", "يضع الملك في أمان (تبييت)", "يبيّت الملك بأمان")
            FindingCode.FORK -> at(sq.firstOrNull())?.let { a ->
                val ts = sq.drop(1).mapNotNull { at(it) }
                if (ts.size >= 2) t("a fork: ${a} attacks ${and(ts)}", "شوكة: $a يهاجم ${and(ts)}", "شوكة: $a يهجم على ${and(ts)}") else null
            }
            FindingCode.PIN -> if (sq.size == 3) at(sq[1])?.let { p -> t("pins $p", "يثبّت $p", "يثبّت $p") } else null
            FindingCode.SKEWER -> if (sq.size == 3) at(sq[1])?.let { p -> t("skewers $p", "سيخ على $p", "سيخ على $p") } else null
            FindingCode.DISCOVERED_ATTACK -> at(sq.getOrNull(1))?.let { p -> t("opens a discovered attack on $p", "يفتح هجوماً مكشوفاً على $p", "يفتح هجوم مكشوف على $p") }
            FindingCode.ATTACKS_UNDEFENDED -> at(sq.getOrNull(1))?.let { p -> t("attacks $p, which has no defender", "يهاجم $p وهو بلا حماية", "يهجم على $p وهو بلا حماية") }
            FindingCode.ATTACKS_COSTLIER_PIECE -> at(sq.getOrNull(1))?.let { p -> t("attacks $p with a cheaper piece", "يهاجم $p بقطعة أرخص", "يهجم على $p بقطعة أرخص") }
            FindingCode.SECURES_PIECE -> at(sq.firstOrNull())?.let { p -> t("saves $p, which was loose", "ينقذ $p الذي كان مهدداً", "ينقذ $p اللي چان معلّق") }
            FindingCode.ADDS_DEFENDER -> at(sq.getOrNull(1))?.let { p -> t("adds a defender to $p", "يضيف حماية لـ$p", "يضيف حماية لـ$p") }
            FindingCode.ANSWERS_CHECK -> t("gets out of check", "يخرج من الكش", "يطلع من الكش")
            FindingCode.DEVELOPS -> at(sq.getOrNull(1))?.let { p -> t("brings $p into play", "يُدخل $p إلى اللعب", "يطلّع $p للّعب") }
            FindingCode.INCREASES_CENTRE_CONTROL -> t("controls more of the centre", "يسيطر أكثر على المركز", "يسيطر أكثر على النص")
            FindingCode.ADDS_ATTACKER_NEAR_KING -> if (you != null && you != side) t("brings a piece closer to your king", "يقرّب قطعة من ملكك", "يقرّب قطعة من ملكك")
                else t("brings a piece closer to the enemy king", "يقرّب قطعة من ملك خصمك", "يقرّب قطعة من ملك خصمك")
            FindingCode.ROOK_ON_OPEN_FILE -> t("puts the rook on an open file", "يضع الرخ على عمود مفتوح", "يحط الرخ على عمود مفتوح")
            else -> null
        }
    }

    /** The question that would have found it (COACH-BRAIN §2.2 thinking flags), as a habit, not a guess about him. */
    private fun thinking(ctx: MoveContext, main: Fact?, g: Grounds): Sentence {
        val spent = ctx.spentMs
        val rushed = spent != null && spent < 5_000 && (ctx.verdict == Verdict.BLUNDER || ctx.verdict == Verdict.MISTAKE)
        val q = when {
            main is MissedThreatFact -> t("Before you move, ask: what does my opponent want after that last move?",
                "قبل أن تتحرك اسأل: ماذا يريد خصمك بعد نقلته الأخيرة؟", "قبل ما تحرك اسأل: شنو يريد خصمك بعد نقلته الأخيرة؟")
            (main is HangingPieceFact && main.role == Role.ALLOWED) || (main is TacticFact && main.role == Role.ALLOWED) -> {
                val greedy = Board.isCapture(ctx.parent, ctx.move)
                if (greedy) t("Before you take something, ask: why did my opponent leave it? What happens after I take?",
                    "قبل أن تأخذ شيئاً اسأل: لماذا تركه؟ وماذا يحدث بعد أن آخذ؟", "قبل ما تاخذ شي اسأل: ليش خلّاه؟ وشنو يصير بعد ما آخذ؟")
                else t("Before you let go of the piece, ask: what does my move leave undefended, and what checks and captures does my opponent get?",
                    "قبل أن تترك القطعة اسأل: ماذا تترك نقلتي بلا حماية، وما الكش والأخذ المتاح لخصمك؟",
                    "قبل ما تترك القطعة اسأل: شنو راح يبقى بلا حماية بعد نقلتي، وشنو الكش والأخذ اللي يصير لخصمك؟")
            }
            main is TacticFact || main is HangingPieceFact -> t("Every move, look first at checks, captures and threats — for you.",
                "في كل نقلة انظر أولاً إلى الكش والأخذ والتهديد — لصالحك.", "كل نقلة شوف أول شي: الكش، الأخذ، التهديد — إلك إنت.")
            else -> t("In quiet positions, pick 2–3 candidate moves and compare what each one leaves undefended.",
                "في المواقف الهادئة اختر 2–3 نقلات مرشحة وقارن ماذا تترك كل منها بلا حماية.",
                "بالمواقف الهادئة طلّع 2–3 نقلات مرشحة وقارن شنو تخلّي كل وحدة بلا حماية.")
        }
        val id = g.add("question") { motif(MotifWord.THREAT, MotifWord.FREE_PIECE) }
        val clock = if (rushed) " " + t("You played it in ${spent!! / 1000} s: here it was worth stopping.",
            "لعبتها في ${spent!! / 1000} ث: هنا كان يستحق التوقف والتفكير.", "لعبتها بـ${spent!! / 1000} ثواني: هنا چان يستاهل توگف وتفكر.") else ""
        return Sentence(q + clock, listOf(id))
    }

    /** The habit behind a good move (a principle; never a claim about what he thought). */
    private fun habit(motif: Motif?, sacrifice: Boolean, parried: Boolean, g: Grounds, mine: Boolean = true): Sentence {
        val id = g.add("habit") { motif(MotifWord.THREAT, MotifWord.FORK, MotifWord.PIN, MotifWord.SKEWER, MotifWord.DISCOVERED, MotifWord.MATE, MotifWord.SACRIFICE, MotifWord.FREE_PIECE) }
        val s = when {
            sacrifice -> t("The question behind sacrifices: if I give this piece, what do I get by force — check, mate, more material?",
                "سؤال التضحية: إذا أعطيت هذه القطعة، ماذا أربح بالقوة — كش، كش مات، قطع أكثر؟", "سؤال التضحية: إذا انطيت هالقطعة، شنو أربح غصباً — كش، كش مات، قطع أكثر؟")
            motif == Motif.FORK -> t("The idea to keep: look for a square where one piece attacks two things.", "الفكرة: ابحث عن مربع تهاجم منه قطعة واحدة شيئين.",
                "الفكرة اللي تحفظها: دوّر على مربع قطعة وحدة تهجم منه على شيئين.")
            motif == Motif.PIN -> t("The idea to keep: a piece standing in front of its king or queen can be attacked again and again.",
                "الفكرة: القطعة الواقفة أمام ملكها أو وزيرها يمكن مهاجمتها مرة بعد مرة.", "الفكرة اللي تحفظها: القطعة الواگفة گدام ملكها أو وزيرها تگدر تهجم عليها مرة ورا مرة.")
            motif == Motif.MATE_IN_1 || motif == Motif.MATE_IN_2 || motif == Motif.BACK_RANK_MATE -> t("The idea to keep: every move, look at the checks first — one of them may be mate.",
                "الفكرة: في كل نقلة انظر إلى الكش أولاً — قد يكون أحدها كش مات.", "الفكرة اللي تحفظها: كل نقلة شوف الكشّات أول شي — يمكن وحدة منهن كش مات.")
            motif != null -> t("The idea to keep: checks, captures, threats — for you first, then for your opponent.", "الفكرة: الكش، الأخذ، التهديد — لك أولاً ثم لخصمك.",
                "الفكرة اللي تحفظها: الكش، الأخذ، التهديد — إلك أول، وبعدين لخصمك.")
            parried && !mine -> t("Your opponent answered your threat first. When your threat is parried, look for the next one.",
                "عالج خصمك تهديدك أولاً. عندما يُصدّ تهديدك، ابحث عن التهديد التالي.", "خصمك عالج تهديدك أول شي. لمّن ينصد تهديدك، دوّر على التهديد اللي بعده.")
            parried -> t("Good habit: you answered your opponent's threat before your own plans.", "عادة جيدة: عالجت تهديد خصمك قبل خططك.", "عادة زينة: عالجت تهديد خصمك قبل خططك.")
            !mine -> t("Your opponent found a sound move. To find moves like this yourself, ask: what is my worst piece, and where does it do more?",
                "وجد خصمك نقلة سليمة. لتجد نقلات كهذه بنفسك اسأل: ما أضعف قطعة عندي، وأين تعمل أكثر؟",
                "خصمك لگى نقلة سليمة. حتى تلگى هيچ نقلات بنفسك اسأل: شنو أضعف قطعة عندي، ووين تشتغل أكثر؟")
            else -> t("The question that finds moves like this: what is my worst piece, and where does it do more?",
                "السؤال الذي يجد نقلات كهذه: ما أضعف قطعة عندي، وأين تعمل أكثر؟", "السؤال اللي يلگى هيچ نقلات: شنو أضعف قطعة عندي، ووين تشتغل أكثر؟")
        }
        return Sentence(s, listOf(id))
    }

    // ------------------------------------------------------------------ lines

    private fun line(kind: LineKind, start: Position, l: VerifiedLine, verdictOfFirst: Verdict?, title: String, result: Sentence? = null): ShownLine {
        val steps = ArrayList<LineStep>()
        var pos = start
        for ((i, uci) in l.uci.withIndex()) {
            val m = Move.parse(uci) ?: break
            val before = pos
            val after = before.play(m)
            val captureSquare = Board.captureSquare(before, m)
            val cap = captureSquare?.let { PieceOn.at(before, it) }
            val caption = when {
                after.isCheckmate -> t("checkmate", "كش مات", "كش مات")
                before.legalMoves().size == 1 && i > 0 -> t("the only legal move", "النقلة الوحيدة الممكنة", "ماكو غيرها")
                cap != null -> t("takes the ${cap.kind.name.lowercase()} on ${n(cap.square)}", "يأخذ ال${kindAr(cap.kind)} على ${n(cap.square)}",
                    "ياخذ ال${kindAr(cap.kind)} على ${n(cap.square)}")
                m.promotion != null -> t("promotes", "يرقّي البيدق", "يرقّي البيدق")
                after.inCheck -> t("check", "كش", "كش")
                else -> null
            }
            val badge = if (i == 0) verdictOfFirst else if (kind == LineKind.PUNISHMENT || kind == LineKind.BEST || kind == LineKind.PLAYED) Verdict.BEST else null
            steps += LineStep(uci, l.san[i], Notation.numbered(before, listOf(l.san[i])), after.fen, caption, badge)
            pos = after
        }
        return ShownLine(kind, start.fen, title, steps, result)
    }

    private fun replyFromFacts(facts: List<Fact>, child: Position): VerifiedLine? {
        for (f in facts) {
            val l = when (f) {
                is MissedThreatFact -> f.threat.line
                is HangingPieceFact -> if (f.role == Role.ALLOWED) f.capture else null
                is TacticFact -> if (f.role == Role.ALLOWED) f.line else null
                else -> null
            } ?: continue
            if (l.startFen.split(' ').take(4) == child.fen.split(' ').take(4)) return l
        }
        return null
    }

    // ------------------------------------------------------------------ words

    /** [side] is Ali's own colour (only when his colour is known). */
    private fun isYou(side: Side, you: Side?) = you != null && side == you

    /**
     * The THINK row for an error by Ali's OPPONENT (R16): the habit is still Ali's, never "before you moved…" about a
     * move he did not play: spot what the opponent's move leaves and take it.
     */
    private fun opponentThinking(main: Fact?, g: Grounds): Sentence {
        val s = when {
            main is MissedThreatFact -> t("Your opponent ignored your threat. After each of your opponent's moves ask: was my threat dealt with?",
                "تجاهل خصمك تهديدك. بعد كل نقلة له اسأل: هل عالج ما أهدده به؟", "خصمك ما انتبه لتهديدك. بعد كل نقلة إله اسأل: عالج اللي أهدده بيه لو لا؟")
            main is HangingPieceFact || main is TacticFact -> t("Your opponent left you a chance. After each of your opponent's moves, look first at checks, captures and threats — for you.",
                "ترك لك خصمك فرصة. بعد كل نقلة له انظر أولاً إلى الكش والأخذ والتهديد — لصالحك.", "خصمك خلّالك فرصة. بعد كل نقلة إله شوف أول شي: الكش، الأخذ، التهديد — إلك إنت.")
            else -> t("Your opponent's move weakened the position. Ask: what does it leave undefended, and how can I use it?",
                "نقلة خصمك أضعفت موقفه. اسأل: ماذا تركت بلا حماية، وكيف أستفيد منها؟", "نقلة خصمك ضعّفت موقفه. اسأل: شنو خلّت بلا حماية، وشلون أستفاد منها؟")
        }
        val id = g.add("question") { motif(MotifWord.THREAT, MotifWord.FREE_PIECE) }
        return Sentence(s, listOf(id))
    }

    private fun whoOpp(side: Side, you: Side?) = when {
        you != null && side != you -> t("your opponent", "خصمك", "خصمك")
        you != null -> t("you", "أنت", "إنت")
        else -> if (side == Side.WHITE) t("White", "الأبيض") else t("Black", "الأسود")
    }

    private fun whoMe(side: Side, you: Side?) = when {
        you != null && side == you -> t("you", "أنت", "إنت")
        you != null -> t("your opponent", "خصمك", "خصمك")
        else -> if (side == Side.WHITE) t("White", "الأبيض") else t("Black", "الأسود")
    }

    private fun String.fix(you: Side?, mover: Side): String =
        if (ar || you == mover) this else replace("Your winning", "The winning").replace("you are", "they are").replace("your move", "the move").replace("You gave", "They gave")

    private fun motifEn(m: Motif) = when (m) {
        Motif.FORK -> "a fork"; Motif.PIN -> "a pin"; Motif.SKEWER -> "a skewer"; Motif.DISCOVERED_ATTACK -> "a discovered attack"
        Motif.BACK_RANK_MATE -> "a back-rank mate"; Motif.MATE_IN_1 -> "checkmate in one"; Motif.MATE_IN_2 -> "checkmate in two"
        Motif.TRAPPED_PIECE -> "a trapped piece"; Motif.HANGING_PIECE -> "a free piece"; Motif.WINS_MATERIAL -> "a way to win material"
    }

    private fun motifAr(m: Motif) = when (m) {
        Motif.FORK -> "شوكة"; Motif.PIN -> "تثبيت"; Motif.SKEWER -> "سيخ"; Motif.DISCOVERED_ATTACK -> t("", "هجوماً مكشوفاً", "هجوم مكشوف")
        Motif.BACK_RANK_MATE -> t("", "كش مات في الصف الأخير", "كش مات بالصف الأخير"); Motif.MATE_IN_1 -> t("", "كش مات بنقلة واحدة", "كش مات بنقلة وحدة")
        Motif.MATE_IN_2 -> "كش مات بنقلتين"; Motif.TRAPPED_PIECE -> t("", "قطعة محاصرة", "قطعة محاصرة")
        Motif.HANGING_PIECE -> t("", "قطعة بلا مقابل", "قطعة ببلاش"); Motif.WINS_MATERIAL -> t("", "سلسلة تكسب قطعاً", "سلسلة تربح قطع")
    }

    private fun kindAr(k: PieceKind) = when (k) {
        PieceKind.PAWN -> "بيدق"; PieceKind.KNIGHT -> "حصان"; PieceKind.BISHOP -> "فيل"
        PieceKind.ROOK -> "رخ"; PieceKind.QUEEN -> "وزير"; PieceKind.KING -> "ملك"
    }

    private fun cap(s: String) = if (ar) s else s.replaceFirstChar { it.uppercase() }
    private fun and(items: List<String>): String = when (items.size) {
        0 -> ""; 1 -> items[0]
        else -> if (ar) items.dropLast(1).joinToString("، ") + " و" + items.last() else items.dropLast(1).joinToString(", ") + " and " + items.last()
    }
    private fun pts(n: Int) = if (!ar) (if (n == 1) "1 point" else "$n points") else when {
        n == 1 -> "نقطة واحدة"; n == 2 -> "نقطتين"; n in 3..10 -> "$n نقاط"; else -> "$n نقطة"
    }
    private fun movesEn(n: Int) = if (n == 1) "1 move" else "$n moves"
    private fun movesAr(n: Int) = when { n == 1 -> "نقلة واحدة"; n == 2 -> "نقلتين"; n in 3..10 -> "$n نقلات"; else -> "$n نقلة" }

    /** The fact sheet of one explanation (ids → grounds). */
    internal class Grounds {
        val map = LinkedHashMap<String, Ground>()
        fun add(id: String, block: GroundBuilder.() -> Unit): String {
            var key = id; var i = 2
            while (key in map) key = id + i++
            map[key] = GroundBuilder(key).apply(block).build()
            return key
        }
        fun put(g: Ground): String {
            var key = g.id; var i = 2
            while (key in map) key = g.id + i++
            map[key] = g.copy(id = key)
            return key
        }
        fun addMotif(id: String, m: MotifWord) { map[id]?.let { map[id] = it.copy(motifs = it.motifs + m) } }
    }

    private fun GroundBuilder.motifOf(m: Motif) = when (m) {
        Motif.FORK -> motif(MotifWord.FORK)
        Motif.PIN -> motif(MotifWord.PIN)
        Motif.SKEWER -> motif(MotifWord.SKEWER)
        Motif.DISCOVERED_ATTACK -> motif(MotifWord.DISCOVERED)
        Motif.BACK_RANK_MATE -> motif(MotifWord.BACK_RANK, MotifWord.MATE)
        Motif.MATE_IN_1, Motif.MATE_IN_2 -> motif(MotifWord.MATE)
        Motif.TRAPPED_PIECE -> motif(MotifWord.TRAPPED)
        Motif.HANGING_PIECE -> motif(MotifWord.FREE_PIECE)
        Motif.WINS_MATERIAL -> this
    }

    companion object {
        private val IDEA_CODES = setOf(
            FindingCode.CHECKMATE, FindingCode.CHECK, FindingCode.CAPTURES, FindingCode.PROMOTES, FindingCode.CASTLES,
            FindingCode.FORK, FindingCode.PIN, FindingCode.SKEWER, FindingCode.DISCOVERED_ATTACK, FindingCode.ATTACKS_UNDEFENDED,
            FindingCode.ATTACKS_COSTLIER_PIECE, FindingCode.SECURES_PIECE, FindingCode.ADDS_DEFENDER, FindingCode.ANSWERS_CHECK,
            FindingCode.DEVELOPS, FindingCode.INCREASES_CENTRE_CONTROL, FindingCode.ADDS_ATTACKER_NEAR_KING, FindingCode.ROOK_ON_OPEN_FILE,
        )
    }
}

/** Material along a line from one side's view (net at the end, settled so a line ending mid-exchange is not miscounted). */
object LineWalk {
    data class Material(val net: Int, val trace: List<Int>)

    fun material(line: VerifiedLine, side: Side): Material {
        val start = Position.fromFen(line.startFen)
        val base = Board.material(start, side)
        val boards = Notation.walk(start, line.uci)
        val trace = boards.map { Board.material(it, side) - base }
        val last = boards.lastOrNull() ?: return Material(0, emptyList())
        if (last.isCheckmate || last.legalMoves().isEmpty()) return Material(trace.last(), trace)
        val settled = Board.settle(last).score
        val settledForSide = if (last.sideToMove == side) settled else -settled
        // settle() scores the whole board: re-base it to the line's start.
        return Material((settledForSide - base).coerceIn(trace.last() - 9, trace.last() + 9), trace)
    }
}

/** What the side NOT to move threatens (turn passed): a mate in one or a board-proven gain ≥ 2. */
object Threats {
    data class Threat(val side: Side, val line: VerifiedLine, val motif: Motif, val targets: List<PieceOn>, val mateIn: Int?, val gain: Int?)

    fun before(pos: Position): Threat? {
        if (pos.inCheck) return null
        val passed = Rules.nullMove(pos) ?: return null
        val t = Detectors.tacticFor(passed, Role.ALLOWED) ?: return null
        return Threat(passed.sideToMove, t.line, t.motif, t.targets, t.mateIn, t.materialGain)
    }

    /** The same threat still works after the move (the opponent to move in [after]). */
    fun stillWorks(after: Position, threat: Threat): Boolean {
        if (after.legalMoves().isEmpty()) return false
        val first = Move.parse(threat.line.uci.first()) ?: return false
        if (!after.isLegal(first)) return false
        if (threat.mateIn != null) return MateSearch().win(after, threat.mateIn, first)?.firstOrNull() == first
        return TacticSearch.evaluate(after, first, 2) != null
    }
}
