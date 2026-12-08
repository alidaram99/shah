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
    private fun pct(v: Int) = n("$v%")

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
        // Nothing is stronger than a mate on the board: another mate is never offered as the better move.
        val best = (engine?.best ?: VerifiedLine.of(parent, ctx.bestLine.take(8)))?.takeIf { it.uci.first() != ctx.uci && !child.isCheckmate }
        val reply = engine?.reply ?: replyFromFacts(ctx.facts, child)
            ?: ctx.continuation.takeIf { it.firstOrNull() == ctx.uci }?.let { VerifiedLine.of(child, it.drop(1)) }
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
            return MoveExplanation(Verdict.FORCED, numbered, short, emptyList(), emptyList(), emptyList(), g.map, emptyList(), null, null, moverIsOpponent = !mine)
        }

        // What the move itself does (rules-verified), said first: the coach acknowledges the idea before the problem.
        // For an error, a fork or pin on the board is not claimed as its idea: the line shows it does not work.
        val own = ideaOf(parent, move, you, g, "moveIdea", max = 2, plainOnly = verdict?.isError == true)

        if (verdict?.isError == true) {
            // ---------------------------------------------------------------- errors: cause first
            // Older stored analyses can have a reply but no recorded cause.
            val main = causes.firstOrNull { fact ->
                // An immediate recapture can still leave a bad position, but the first capture is not free.
                fact !is HangingPieceFact || fact.role != Role.ALLOWED || !immediatelyRecaptured(fact.capture)
            } ?: reply?.takeIf { it.startFen == child.fen }
                ?.let { PvWalker.refutationCause(parent, move, it.uci) }
            val why = ArrayList<Sentence>()
            var gist: Sentence? = null
            var punishment: VerifiedLine? = null
            var replyIdeaUsedInWhy = false
            if (own != null) why += Sentence(t("What ${n(san)} does: ${own.text}.", "ما تفعله ${n(san)}: ${own.text}.", "شنو تسوي ${n(san)}: ${own.text}."), listOf(played, own.ref))
            when (main) {
                is MissedThreatFact -> {
                    val mate = mateIn(main.threat)
                    val id = g.add("threat") { line(main.before); line(main.threat.line); pieces(main.threat.targets); piece(main.threat.attacker); motif(MotifWord.THREAT); motifOf(main.threat.motif); number(*listOfNotNull(main.threat.materialGain, main.threat.mateIn).toIntArray()); if (mate != null) motif(MotifWord.MATE) }
                    val opp = whoOpp(main.threat.side, you)
                    why += Sentence(if (isYou(main.threat.side, you)) t("You were already threatening ${q(main.before)}, and ${n(san)} did nothing about it.",
                        "كنت تهدد بـ${q(main.before)}، و${n(san)} لم توقف التهديد.",
                        "چنت تهدد بـ${q(main.before)}، و${n(san)} ما وقّفت التهديد.")
                    else t("${cap(opp)} was already threatening ${q(main.before)}, and ${n(san)} did nothing about it.",
                        "كان $opp يهدد بـ${q(main.before)}، و${n(san)} لم توقف التهديد.",
                        "$opp چان يهدد بـ${q(main.before)}، و${n(san)} ما وقّفت التهديد."), listOf(played, id))
                    mechanism(main.threat, you)?.let { why += Sentence(it, listOf(id)) }
                    why += Sentence(resultOf(main.threat, you), listOf(id))
                    gist = Sentence(lossClause(mine, mate, main.threat.materialGain?.takeIf { mate == null && it < DECISIVE }, threatWord = true), listOf(id))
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
                    why += Sentence(if (isYou(main.piece.side.opposite, you)) t("You can take it: ${q(main.capture)}. That wins you ${pts(main.materialLost)}.",
                        "تستطيع أخذه: ${q(main.capture)}، وهذا يكسبك ${pts(main.materialLost)}.",
                        "تگدر تاخذه: ${q(main.capture)}، وهذا يربّحك ${pts(main.materialLost)}.")
                    else t("${cap(whoOpp(main.piece.side.opposite, you))} takes it: ${q(main.capture)}. That costs ${pts(main.materialLost)}.",
                        "${whoOpp(main.piece.side.opposite, you)} يأخذه: ${q(main.capture)}، وهذا يكلّف ${pts(main.materialLost)}.",
                        "${whoOpp(main.piece.side.opposite, you)} ياخذه: ${q(main.capture)}، وهذا يكلّف ${pts(main.materialLost)}."), listOf(id))
                    gist = Sentence(lostPieceClause(mine, main.piece, main.materialLost, you), listOf(id))
                    punishment = main.capture
                    keySquares += main.piece.square
                    threatUci = main.capture.uci.first()
                } else { gist = missed(main, you, g, why, keySquares, mine, best); punishment = null }
                is TacticFact -> if (main.role == Role.ALLOWED) {
                    val mate = mateIn(main)
                    val id = g.add("tactic") { line(main.line); piece(main.attacker); pieces(main.targets); motifOf(main.motif); number(*listOfNotNull(main.materialGain, main.mateIn).toIntArray()); if (mate != null) motif(MotifWord.MATE) }
                    val opp = whoOpp(main.side, you)
                    why += Sentence(when {
                        isYou(main.side, you) && mate != null -> t("This lets you mate: ${q(main.line)}.", "هذه النقلة تسمح لك بكش مات: ${q(main.line)}.",
                            "هالنقلة تخليك تسوي كش مات: ${q(main.line)}.")
                        isYou(main.side, you) -> t("This allows you ${motifEn(main.motif)}: ${q(main.line)}.", "هذه النقلة تسمح لك بـ${motifAr(main.motif)}: ${q(main.line)}.",
                            "هالنقلة تخليك تلعب ${motifAr(main.motif)}: ${q(main.line)}.")
                        mate != null -> t("This lets $opp mate: ${q(main.line)}.", "هذه النقلة تسمح لـ$opp بكش مات: ${q(main.line)}.",
                            "هالنقلة تخلي $opp يسوي كش مات: ${q(main.line)}.")
                        else -> t("This allows ${motifEn(main.motif)} for $opp: ${q(main.line)}.", "هذه النقلة تسمح لـ$opp بـ${motifAr(main.motif)}: ${q(main.line)}.",
                            "هالنقلة تخلي $opp يلعب ${motifAr(main.motif)}: ${q(main.line)}.")
                    }, listOf(played, id))
                    mechanism(main, you)?.let { why += Sentence(it, listOf(id)) }
                    why += Sentence(resultOf(main, you), listOf(id))
                    gist = Sentence(lossClause(mine, mate, main.materialGain?.takeIf { mate == null && it < DECISIVE }, motif = main.motif), listOf(id))
                    punishment = main.line
                    keySquares += main.targets.map { it.square }
                    threatUci = main.line.uci.first()
                } else gist = missed(main, you, g, why, keySquares, mine, best)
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
                        gist = Sentence(lossClause(mine, main.mateInLine?.let { 1 }, main.materialGain, inLine = true), listOf(id))
                        punishment = VerifiedLine.of(child, main.line.uci.drop(1))
                        threatUci = punishment?.uci?.first()
                    } else {
                        val bid = best?.let { b -> g.add("bestFirst") { line(b.copy(uci = b.uci.take(1), san = b.san.take(1))) } }
                        gist = Sentence(missClause(mine, main.mateInLine != null, main.materialGain, best?.let { numberedFirst(it) }, null), listOfNotNull(id, bid))
                    }
                }
                else -> {
                    // No board-proven tactical motif: state verified drawbacks, what the reply does, and what the line costs.
                    var lost: Int? = null
                    val capture = reply?.let { directCapture(child, it, you, g) }
                    val drawback = moveDrawback(parent, move, child, you, g)
                    val replyIdea = if (capture == null && reply != null) {
                        Move.parse(reply.uci.first())?.takeIf { child.isLegal(it) }?.let { ideaOf(child, it, you, g, "replyWhy") }
                    } else null
                    if (reply != null) {
                        // Counted from before the move: what the move itself took is part of the balance.
                        val walk = LineWalk.material(VerifiedLine.of(parent, listOf(ctx.uci) + reply.uci) ?: reply, mover)
                        val id = g.add("reply") { line(reply); number(-walk.net) }
                        if (walk.net < 0) {
                            why += Sentence(if (!mine) t("Your opponent loses ${pts(-walk.net)} of material here.",
                                "يخسر خصمك هنا ${pts(-walk.net)} من القطع.", "خصمك يخسر هنا ${pts(-walk.net)} من القطع.")
                            else t("You lose ${pts(-walk.net)} of material here.",
                                "تخسر هنا ${pts(-walk.net)} من القطع.", "تخسر هنا ${pts(-walk.net)} من القطع."), listOf(id))
                            why += capture ?: Sentence(coach.lineStart(reply), listOf(id))
                            lost = -walk.net
                            gist = Sentence(lossClause(mine, null, lost, inLine = true), listOf(id))
                        } else {
                            if (drawback != null) why += drawback
                            if (capture != null) {
                                why += Sentence(if (!mine) t("No material is lost yet, but your opponent's position gets worse.",
                                    "لا خسارة قطع بعد، لكن موقف خصمك يصبح أسوأ.", "بعد ما خسر قطع، بس موقف خصمك يصير أسوأ.")
                                else t("No material is lost yet, but your position gets worse.",
                                    "لا خسارة قطع بعد، لكن موقفك يصبح أسوأ.", "بعد ما خسرت قطع، بس موقفك يصير أسوأ."), listOf(id))
                                why += capture
                            } else if (replyIdea != null) {
                                replyIdeaUsedInWhy = true
                                val rFirst = n(Notation.numbered(child, reply.san.take(1)))
                                val rid = g.add("replyAllow") { line(reply.copy(uci = reply.uci.take(1), san = reply.san.take(1))) }
                                why += Sentence(if (!mine) t("This lets you answer with $rFirst: ${replyIdea.text}.",
                                    "تتيح هذه النقلة لك الرد بـ$rFirst: ${replyIdea.text}.",
                                    "هالنقلة تخليك ترد بـ$rFirst: ${replyIdea.text}.")
                                else t("This lets your opponent answer with $rFirst: ${replyIdea.text}.",
                                    "تتيح هذه النقلة لخصمك الرد بـ$rFirst: ${replyIdea.text}.",
                                    "هالنقلة تخلي خصمك يرد بـ$rFirst: ${replyIdea.text}."), listOf(played, rid, replyIdea.ref))
                                if (reply.size >= 2) why += Sentence(coach.lineStart(reply), listOf(id))
                            } else {
                                if (drawback == null) why += Sentence(if (!mine) t("No material is lost yet, but your opponent's position gets worse.",
                                    "لا خسارة قطع بعد، لكن موقف خصمك يصبح أسوأ.", "بعد ما خسر قطع، بس موقف خصمك يصير أسوأ.")
                                else t("No material is lost yet, but your position gets worse.",
                                    "لا خسارة قطع بعد، لكن موقفك يصبح أسوأ.", "بعد ما خسرت قطع، بس موقفك يصير أسوأ."), listOf(id))
                                why += Sentence(coach.lineStart(reply), listOf(id))
                            }
                        }
                        punishment = reply
                        threatUci = reply.uci.first()
                    } else if (drawback != null) {
                        why += drawback
                    }
                    if (capture == null && (verdict == Verdict.BLUNDER || (replyIdea == null && drawback == null))) {
                        why += Sentence(t("The tactical cause is unverified: no single trick explains it, so step through the line on the board.",
                            "سبب الخطأ التكتيكي غير مؤكّد: لا توجد ضربة واحدة تشرحه، فتابع الخط نقلة نقلة على الرقعة.",
                            "سبب الغلط التكتيكي بعده مو مؤكّد: ماكو ضربة وحدة تشرحه، فمشّي الخط نقلة نقلة على الرقعة."), listOf(played))
                    }
                    if (ctx.winBest != null && ctx.winPlayed != null && why.isEmpty().not()) {
                        val a = ctx.winBest.roundToInt(); val b = ctx.winPlayed.roundToInt()
                        val id = g.add("win") { number(a, b) }
                        why += Sentence(if (mine) t("Your winning chances went from ${pct(a)} to ${pct(b)}.".fix(you, mover),
                            "انخفضت فرص الفوز من ${pct(a)} إلى ${pct(b)}.", "فرصة الفوز نزلت من ${pct(a)} إلى ${pct(b)}.")
                        else t("Your opponent's winning chances went from ${pct(a)} to ${pct(b)}.",
                            "انخفضت فرص فوز خصمك من ${pct(a)} إلى ${pct(b)}.", "فرصة فوز خصمك نزلت من ${pct(a)} إلى ${pct(b)}."), listOf(id))
                        val cid = g.add("winDrop") { number(a, b); lost?.let { number(it) } }
                        gist = Sentence(chancesClause(mine, a, b, lost), listOf(cid))
                    }
                }
            }
            if (why.isNotEmpty()) rows += CoachRow(RowKind.WHY, why)

            // What the opponent wanted: his threat before the move (if not already the cause) or his best answer.
            val oppRow = ArrayList<Sentence>()
            if (main !is MissedThreatFact) opponentAnswer(child, reply, you, g, omitIdea = replyIdeaUsedInWhy)?.let { oppRow += it }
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
                    betterRow += Sentence(if (mine) t("It keeps ${pct(a)} winning chances; your move left ${pct(b)}.".fix(you, mover),
                        "تُبقي فرص الفوز ${pct(a)}، والنقلة الملعوبة تركت ${pct(b)}.", "تخلّي فرصة الفوز ${pct(a)}، ونقلتك خلّتها ${pct(b)}.")
                    else t("It keeps your opponent ${pct(a)} winning chances; the move played left ${pct(b)}.",
                        "تُبقي لخصمك فرص فوز ${pct(a)}، والنقلة الملعوبة تركت ${pct(b)}.", "تخلّي لخصمك فرصة فوز ${pct(a)}، ونقلته خلّتها ${pct(b)}."), listOf(wid))
                }
                lines += line(LineKind.BEST, parent, best, you = you, verdictOfFirst = Verdict.BEST, title = t("Best line", "الخط الأفضل", "الخط الأحسن"))
            }
            if (betterRow.isNotEmpty()) rows += CoachRow(RowKind.BETTER, betterRow)
            plan(child, reply, you, mover, g, decided = ctx.winPlayed?.let { it >= 97 || it <= 3 } == true)?.let { rows += it }
            val think = arrayListOf(if (mine) thinking(ctx, main, g) else opponentThinking(main, g))
            applyHabit(main, san, punishment ?: reply, best, mine, verdict == Verdict.MISS, g, played)?.let { think += it }
            rows += CoachRow(RowKind.THINK, think)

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
                    lines.add(0, line(LineKind.PUNISHMENT, parent, full, you = you, verdictOfFirst = verdict, title = t("Show the punishment", "أرني العقاب", "وريني العقاب"), result = res))
                }
            }
            short = shortForError(verdict, gist, rows, best, g, played, mine)
        } else {
            // ---------------------------------------------------------------- good moves: what it does and why it is right
            val why = ArrayList<Sentence>()
            var gist: Sentence? = null
            val sac = causes.filterIsInstance<SacrificeFact>().firstOrNull()
            val tactic = causes.filterIsInstance<TacticFact>().firstOrNull { it.role == Role.PLAYED }
            if (sac != null && verdict == Verdict.BRILLIANT) {
                val id = g.add("sacrifice") { piece(sac.piece); line(sac.line); motif(MotifWord.SACRIFICE); number(sac.invested) }
                // R16: "you gave up your queen" / "your opponent gave up their queen" (never "your opponent's queen" twice).
                val piece = if (mine) coach.piece(sac.piece, you) else theirPiece(sac.piece)
                val giver = if (mine) t("You gave up", "ضحّيت بـ", "ضحّيت بـ") else t("Your opponent gave up", "ضحّى خصمك بـ", "خصمك ضحّى بـ")
                why += Sentence(t("$giver $piece (${pts(sac.invested)}) on purpose.",
                    "$giver$piece (${pts(sac.invested)}) عن قصد.", "$giver$piece (${pts(sac.invested)}) عن قصد."), listOf(played, id))
                why += Sentence(t("If it is taken: ${q(sac.line)}.", "إذا أُخذ: ${q(sac.line)}.", "إذا انأخذ: ${q(sac.line)}."), listOf(id))
                val end = Notation.walk(Position.fromFen(sac.line.startFen), sac.line.uci).lastOrNull()
                val mates = end?.isCheckmate == true
                if (mates) { g.addMotif(id, MotifWord.MATE); why += Sentence(t("The line ends in checkmate.", "والخط ينتهي بكش مات.", "والخط يخلص بكش مات."), listOf(id)) }
                else why += Sentence(t("The attack is worth more than the piece: the engine keeps this as its first choice.",
                    "الهجوم يساوي أكثر من القطعة: المحرّك يختار هذه النقلة أولاً.", "الهجوم يسوى أكثر من القطعة: المحرّك يختار هالنقلة أول شي."), listOf(id))
                gist = Sentence(sacClause(mine, piece, sac.invested, mates), listOf(played, id))
                keySquares += sac.piece.square
                lines += line(LineKind.PLAYED, parent, sac.line, you = you, verdictOfFirst = verdict, title = t("Play it out", "شغّل الخط", "شغّل الخط"))
            } else if (tactic != null) {
                val mate = mateIn(tactic)
                val id = g.add("tactic") { line(tactic.line); piece(tactic.attacker); pieces(tactic.targets); motifOf(tactic.motif); number(*listOfNotNull(tactic.materialGain, tactic.mateIn).toIntArray()); if (mate != null) motif(MotifWord.MATE) }
                val mineT = you == null || you == tactic.side
                why += Sentence(if (mineT && you != null) t("You played ${motifEn(tactic.motif)}: ${q(tactic.line)}.",
                    "لعبت ${motifAr(tactic.motif)}: ${q(tactic.line)}.", "لعبت ${motifAr(tactic.motif)}: ${q(tactic.line)}.")
                else t("${cap(whoMe(tactic.side, you))} played ${motifEn(tactic.motif)}: ${q(tactic.line)}.",
                    "لعب ${whoMe(tactic.side, you)} ${motifAr(tactic.motif)}: ${q(tactic.line)}.",
                    "${whoMe(tactic.side, you)} لعب ${motifAr(tactic.motif)}: ${q(tactic.line)}."), listOf(played, id))
                mechanism(tactic, you)?.let { why += Sentence(it, listOf(id)) }
                why += Sentence(resultOf(tactic, you), listOf(id))
                gist = gainClause(mineT, mate, tactic.materialGain?.takeIf { mate == null && it < DECISIVE }, tactic.motif)?.let { Sentence(it, listOf(id)) }
                keySquares += tactic.targets.map { it.square }
                lines += line(LineKind.PLAYED, parent, tactic.line, you = you, verdictOfFirst = verdict, title = t("Play it out", "شغّل الخط", "شغّل الخط"))
            } else if (own != null) {
                why += Sentence(t("${n(san)}: ${own.text}.", "${n(san)}: ${own.text}.", "${n(san)}: ${own.text}."), listOf(played, own.ref))
            }
            val playedCause = causes.filterIsInstance<PvCauseFact>().firstOrNull {
                it.role == Role.PLAYED && it.side == mover && it.line.startFen == parent.fen && it.line.uci.first() == ctx.uci
            }
            val checker = if (parent.inCheck && parent[move.from]?.kind == PieceKind.KING) {
                Board.attackers(parent, move.from, mover.opposite).singleOrNull()?.let { PieceOn.at(parent, it) }
            } else null
            if (checker != null) {
                val square = Squares.name(move.to)
                val attacker = coach.piece(checker, you)
                val ref = g.add("leavesCheck") { san(san); piece(checker); square(square) }
                val leavesCheck = if (mine) t("you get your king out of check from $attacker by moving to ${n(square)}",
                    "تُخرج ملكك من كشّ $attacker بنقله إلى ${n(square)}")
                else t("your opponent gets their king out of check from $attacker by moving to ${n(square)}",
                    "يُخرج خصمك ملكه من كشّ $attacker بنقله إلى ${n(square)}")
                gist = Sentence(leavesCheck, listOf(ref))
                if (sac == null && tactic == null) why.clear()
                why.add(0, Sentence("${n(san)}: ${cap(leavesCheck)}.", listOf(ref)))
            }
            if (playedCause != null) {
                val id = g.add("playedCause") {
                    line(playedCause.line)
                    playedCause.hit?.let { hit -> piece(hit.actor); pieces(hit.targets); motif(hit.motif.claimWord()); line(hit.threat) }
                    playedCause.mateInLine?.let { motif(MotifWord.MATE) }
                    playedCause.materialGain?.let { number(it) }
                }
                why += playedCause.sentences(coach, you).map { Sentence(it, listOf(id)) }
                if (gist == null && playedCause.mateInLine == null) gist = gainClause(mine, null, playedCause.materialGain, null)
                    ?.let { Sentence(it, listOf(id)) }
                lines.removeAll { it.kind == LineKind.PLAYED }
                lines += line(LineKind.PLAYED, parent, playedCause.line, you, verdict, t("Replay the move", "شغّل خط النقلة"))
            }
            if (verdict == Verdict.BOOK) {
                val oid = g.add("opening") { san(san) }
                why.add(0, Sentence(ctx.opening?.let { t("Opening theory: ${n(it)}.", "نقلة من نظرية الافتتاح: ${n(it)}.", "نقلة كتاب: من افتتاح ${n(it)}.") }
                    ?: t("A known opening move.", "نقلة افتتاح معروفة.", "نقلة افتتاح معروفة."), listOf(oid)))
            }
            var stoppedInWhy = false
            if (why.isEmpty() && threat != null && threatStill == false) {
                val tid = g.add("threatStopped") { line(threat.line); pieces(threat.targets); motif(MotifWord.THREAT); motifOf(threat.motif) }
                val stopped = t("${n(san)} stops the threat ${n(threat.line.san.first())}.",
                    "توقف ${n(san)} تهديد ${n(threat.line.san.first())}.")
                val defence = Sentence(stopped, listOf(played, tid))
                why += defence
                stoppedInWhy = true
                if (gist == null) gist = Sentence(stopped.removeSuffix("."), defence.refs)
                if (threatUci == null) threatUci = threat.line.uci.first()
            } else if (why.isEmpty() && ctx.winPlayed != null) {
                val b = ctx.winPlayed.roundToInt()
                val wid = g.add("winHold") { san(san); number(b) }
                why += Sentence(if (mine) t("${n(san)} keeps your winning chances at ${pct(b)}.",
                    "تحافظ ${n(san)} على فرص فوزك عند ${pct(b)}.", "${n(san)} تخلّي فرصة فوزك ${pct(b)}.")
                else t("${n(san)} keeps your opponent's winning chances at ${pct(b)}.",
                    "تحافظ ${n(san)} على فرص فوز خصمك عند ${pct(b)}.", "${n(san)} تخلّي فرصة فوز خصمك ${pct(b)}."), listOf(played, wid))
            }
            if (why.isNotEmpty()) rows += CoachRow(RowKind.WHY, why)

            // The opponent's threat before the move and whether this move answered it; then the best answer to it.
            val oppRow = ArrayList<Sentence>()
            if (threat != null) {
                val tid = g.add("threatBefore") { line(threat.line); pieces(threat.targets); motif(MotifWord.THREAT); motifOf(threat.motif) }
                val opp = whoOpp(threat.side, you)
                oppRow += Sentence(if (isYou(threat.side, you)) t("You were threatening ${q(threat.line)}.", "كنت تهدد بـ${q(threat.line)}.", "چنت تهدد بـ${q(threat.line)}.")
                    else t("${cap(opp)} was threatening ${q(threat.line)}.", "كان $opp يهدد بـ${q(threat.line)}.", "$opp چان يهدد بـ${q(threat.line)}."), listOf(tid))
                if (threatStill == false && !stoppedInWhy) {
                    val stopped = t("${n(san)} stops the threat ${n(threat.line.san.first())}.",
                        "توقف ${n(san)} تهديد ${n(threat.line.san.first())}.")
                    val defence = Sentence(stopped, listOf(played, tid))
                    oppRow += defence
                    if (gist == null) gist = Sentence(stopped.removeSuffix("."), defence.refs)
                }
                if (threatUci == null && threatStill == false) threatUci = threat.line.uci.first()
            }
            if (!child.isCheckmate) opponentAnswer(child, reply, you, g)?.let { oppRow += it }
            if (oppRow.isNotEmpty()) rows += CoachRow(RowKind.OPPONENT, oppRow)

            // Why the best is best: the only-move gap, or the engine's choice when it differs from the move.
            val better = ArrayList<Sentence>()
            val only = ctx.facts.filterIsInstance<OnlyMoveFact>().firstOrNull()
            if (verdict == Verdict.GREAT && only != null) {
                val a = only.winBest.roundToInt(); val b = only.winSecond.roundToInt()
                val oid = g.add("only") { line(only.second?.let { it.copy(uci = it.uci.take(2), san = it.san.take(2)) }); number(a, b) }
                better += Sentence(t("The only good move: the next best keeps only ${pct(b)} winning chances instead of ${pct(a)}.",
                    "النقلة الجيدة الوحيدة: ثاني أفضل نقلة تُبقي ${pct(b)} فقط بدل ${pct(a)}.",
                    "هاي الوحيدة الزينة: ثاني أحسن نقلة تخلّي فرصة الفوز ${pct(b)} بس بدل ${pct(a)}."), listOf(oid))
                only.second?.let { s2 ->
                    if (s2.size >= 2) better += Sentence(t("For example ${n(s2.san[0])}? runs into ${n(s2.san[1])}.",
                        "مثلاً ${n(s2.san[0])} يُقابَل بـ${n(s2.san[1])}.", "مثلاً ${n(s2.san[0])} ينرد عليها بـ${n(s2.san[1])}."), listOf(oid))
                    lines += line(LineKind.NEXT_BEST, parent, s2, you = you, verdictOfFirst = null, title = t("Why not the other move?", "لماذا ليس الأخرى؟", "ليش مو الثانية؟"))
                }
                if (gist == null) gist = Sentence(onlyClause(mine, a, b), listOf(oid))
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
                if (ctx.winBest != null && ctx.winPlayed != null && ctx.winBest.roundToInt() != ctx.winPlayed.roundToInt()) {
                    val a = ctx.winBest.roundToInt(); val b = ctx.winPlayed.roundToInt()
                    val pa = pct(a); val pb = pct(b)
                    val wid = g.add("winKeep") { number(a, b) }
                    if (gist == null && (verdict == Verdict.EXCELLENT || verdict == Verdict.GOOD)) {
                        val gid = g.add("winGist") { number(a, b); line(best.copy(uci = best.uci.take(1), san = best.san.take(1))) }
                        val bf = numberedFirst(best)
                        gist = Sentence(if (mine) t("you keep $pb winning chances; $bf kept $pa", "تحافظ على فرص فوز $pb، و$bf كانت تُبقي $pa", "تخلّي فرصة فوزك $pb، و$bf چانت تخلّيها $pa")
                            else t("your opponent keeps $pb winning chances; $bf kept $pa", "يحافظ خصمك على فرص فوز $pb، و$bf كانت تُبقي $pa", "خصمك يخلّي فرصة فوزه $pb، و$bf چانت تخلّيها $pa"), listOf(gid))
                    }
                    better += Sentence(if (mine) t("The difference is small: $pa against $pb winning chances.", "الفرق صغير: $pa مقابل $pb من فرص الفوز.",
                        "الفرق صغير: $pa مقابل $pb من فرصة الفوز.")
                    else t("The difference is small: $pa against $pb winning chances for your opponent.", "الفرق صغير: $pa مقابل $pb من فرص فوز خصمك.",
                        "الفرق صغير: $pa مقابل $pb من فرصة فوز خصمك."), listOf(wid))
                }
                lines += line(LineKind.BEST, parent, best, you = you, verdictOfFirst = Verdict.BEST, title = t("Best line", "الخط الأفضل", "الخط الأحسن"))
            }
            if (lines.none { it.kind == LineKind.PLAYED }) {
                playedLine(ctx, engine, reply)?.let {
                    lines.add(0, line(LineKind.PLAYED, parent, it, you = you, verdictOfFirst = verdict,
                        title = t("Replay the move", "شغّل خط النقلة")))
                }
            }
            if (!child.isCheckmate) {
                val shown = lines.mapTo(mutableSetOf(ctx.uci)) { it.steps.first().uci }
                for ((i, alternative) in ctx.alternatives.withIndex()) {
                    val alt = alternative.line
                    if (alt.startFen != parent.fen || alt.size < 2 || !shown.add(alt.uci.first())) continue
                    val result = LineWalk.material(alt, mover).net
                    val altMate = endsInMate(alt) && alt.size % 2 == 0
                    val first = n(alt.san[0])
                    val answer = n(alt.san[1])
                    val compare = alternative.winChance?.roundToInt()
                    val current = ctx.winPlayed?.roundToInt()
                    val id = g.add("alternative$i") {
                        line(alt)
                        if (altMate) motif(MotifWord.MATE)
                        if (result < 0) number(-result)
                        if (compare != null && current != null) number(compare, current)
                    }
                    val lead = when {
                        alternative.fromGame -> t("In your game, you played $first. Your opponent can reply with $answer.",
                            "في مباراتك لعبت $first. ويستطيع خصمك الرد بـ$answer.")
                        mine -> t("If you play $first, your opponent can reply with $answer.", "إذا لعبت $first، يستطيع خصمك الرد بـ$answer.")
                        else -> t("If your opponent plays $first, you can reply with $answer.", "إذا لعب خصمك $first، تستطيع الرد بـ$answer.")
                    }
                    better += Sentence(lead, listOf(id))
                    val alternativePosition = parent.play(alt.uci.first())
                    val replyMove = Move.parse(alt.uci[1])!!
                    ideaOf(alternativePosition, replyMove, you, g, "alternativeReply$i", plainOnly = true)?.let { idea ->
                        better += Sentence(t("$answer ${idea.text}.", "$answer ${idea.text}."), listOf(id, idea.ref))
                    }
                    if (parent.inCheck && alternativePosition.play(replyMove).inCheck) {
                        better += Sentence(if (mine) t("That puts your king in check again.", "وهكذا يعود ملكك إلى الكش.")
                            else t("That puts your opponent's king in check again.", "وهكذا يعود ملك خصمك إلى الكش."), listOf(id))
                    }
                    val outcome = when {
                        altMate -> if (mine) t("That line ends with your opponent checkmating you.", "ينتهي هذا الخط بكش مات عليك.")
                            else t("That line ends with you checkmating your opponent.", "ينتهي هذا الخط بكش مات على خصمك.")
                        result < 0 -> if (mine) t("In that line you lose ${pts(-result)} of material.", "تخسر في هذا الخط ${pts(-result)} من القطع.")
                            else t("In that line your opponent loses ${pts(-result)} of material.", "يخسر خصمك في هذا الخط ${pts(-result)} من القطع.")
                        else -> null
                    }
                    outcome?.let { better += Sentence(it, listOf(id)) }
                    if (compare != null && current != null && compare < current) {
                        val altChance = n("$compare%")
                        val playedChance = n("$current%")
                        better += Sentence(if (mine) t("That leaves you $altChance winning chances compared with $playedChance after ${n(san)}.",
                            "تبقى لك فرص فوز قدرها $altChance مقابل $playedChance بعد ${n(san)}.")
                        else t("That leaves your opponent $altChance winning chances compared with $playedChance after ${n(san)}.",
                            "تبقى لخصمك فرص فوز قدرها $altChance مقابل $playedChance بعد ${n(san)}."), listOf(id))
                    }
                    lines += line(LineKind.NEXT_BEST, parent, alt, you = you, verdictOfFirst = null,
                        title = t("After $first", "بعد $first"))
                }
            }
            if (better.isNotEmpty()) rows += CoachRow(RowKind.BETTER, better)
            plan(child, reply, you, mover, g, decided = ctx.winPlayed?.let { it >= 97 || it <= 3 } == true)?.let { rows += it }
            val think = arrayListOf(habit(tactic?.motif, sac != null, threat != null && threatStill == false, g, mine))
            goodHabitHere(tactic, san, mine, played)?.let { think += it }
            rows += CoachRow(RowKind.THINK, think)
            short = shortForGood(verdict, gist, why, g, played)
        }

        // A cut line ends with "…": no full stop after it.
        fun Sentence.tidy() = copy(text = text.replace("….", "…"))
        val tidyRows = rows.map { r -> r.copy(sentences = r.sentences.map { it.tidy() }) }
        val tidyShort = short.tidy()
        val all = (listOf(tidyShort) + tidyRows.flatMap { it.sentences } + lines.mapNotNull { it.result }).joinToString(" ") { it.text }
        val bestUci = best?.uci?.first()
        return MoveExplanation(verdict, numbered, tidyShort, tidyRows, lines, Glossary.termsIn(all, coach), g.map, keySquares.toList(), bestUci, threatUci, moverIsOpponent = !mine)
    }

    private fun immediatelyRecaptured(line: VerifiedLine): Boolean {
        val reply = line.uci.getOrNull(1)?.let(Move::parse) ?: return false
        val start = Position.fromFen(line.startFen)
        val capture = Move.parse(line.uci.first()) ?: return false
        return Board.captureSquare(start.play(capture), reply) == capture.to
    }

    private fun playedLine(ctx: MoveContext, engine: EngineFact?, reply: VerifiedLine?): VerifiedLine? {
        val recorded = engine?.best?.uci ?: ctx.bestLine
        val uci = if (recorded.firstOrNull() == ctx.uci) recorded else listOf(ctx.uci) + reply?.uci.orEmpty()
        return VerifiedLine.of(ctx.parent, uci)
    }

    // ------------------------------------------------------------------ R18: the verdict line leads with the gain or loss

    /** A quoted engine line: at most [QUOTED_PLIES] plies, the rest is played on the board (ShownLine). */
    private fun q(l: VerifiedLine) = coach.shortLine(l)

    private fun numberedFirst(l: VerifiedLine) = n(Notation.numbered(Position.fromFen(l.startFen), l.san.take(1)))

    /** Mate in N for a tactic: the stored distance, or the line itself ends in checkmate (some threats store none). */
    private fun mateIn(f: TacticFact): Int? = f.mateIn ?: if (endsInMate(f.line)) (f.line.size + 1) / 2 else null

    private fun endsInMate(l: VerifiedLine) = Notation.walk(Position.fromFen(l.startFen), l.uci).lastOrNull()?.isCheckmate == true

    private fun named(m: Motif?) = m != null && m != Motif.WINS_MATERIAL && m != Motif.HANGING_PIECE

    /** What an error costs, in words ([mine] = Ali made the error; otherwise his opponent did, and Ali gains). */
    private fun lossClause(mine: Boolean, mate: Int?, material: Int?, threatWord: Boolean = false, motif: Motif? = null, inLine: Boolean = false): String {
        val mates = mate != null
        val m = motif?.takeIf { named(it) }
        return if (mine) when {
            mates && threatWord -> t("your opponent's threat still works and ends in checkmate", "تهديد خصمك ما زال قائماً وينتهي بكش مات عليك")
            mates -> t("this lets your opponent checkmate you", "هذه النقلة تسمح لخصمك بكش مات عليك")
            material != null && threatWord -> t("your opponent's threat still works: you lose ${pts(material)}", "تهديد خصمك ما زال قائماً: تخسر ${pts(material)}")
            material != null && m != null -> t("this allows ${motifEn(m)} and costs you ${pts(material)}", "هذه النقلة تسمح لخصمك بـ${motifAr(m)} وتكلّفك ${pts(material)}")
            material != null && inLine -> t("you lose ${pts(material)} of material in the engine's line", "تخسر ${pts(material)} من القطع في خط المحرّك")
            material != null -> t("this costs you ${pts(material)}", "هذه النقلة تكلّفك ${pts(material)}")
            threatWord -> t("your opponent's threat still works", "تهديد خصمك ما زال قائماً")
            m != null -> t("this allows ${motifEn(m)} against you", "هذه النقلة تسمح لخصمك بـ${motifAr(m)}")
            else -> t("this makes your position worse", "هذه النقلة تُضعف موقفك")
        } else when {
            mates && threatWord -> t("your threat still works and ends in checkmate", "تهديدك ما زال قائماً وينتهي بكش مات على خصمك")
            mates -> t("this lets you checkmate your opponent", "هذه النقلة تسمح لك بكش مات على خصمك")
            material != null && threatWord -> t("your threat still works: your opponent loses ${pts(material)}", "تهديدك ما زال قائماً: يخسر خصمك ${pts(material)}")
            material != null && m != null -> t("this allows you ${motifEn(m)} that wins ${pts(material)}", "هذه النقلة تسمح لك بـ${motifAr(m)} يكسب ${pts(material)}")
            material != null && inLine -> t("your opponent loses ${pts(material)} of material in the engine's line", "يخسر خصمك ${pts(material)} من القطع في خط المحرّك")
            material != null -> t("this costs your opponent ${pts(material)}", "هذه النقلة تكلّف خصمك ${pts(material)}")
            threatWord -> t("your threat still works", "تهديدك ما زال قائماً")
            m != null -> t("this allows you ${motifEn(m)}", "هذه النقلة تسمح لك بـ${motifAr(m)}")
            else -> t("this makes your opponent's position worse", "هذه النقلة تُضعف موقف خصمك")
        }
    }

    /** A piece left for nothing: "you lose your queen on c3 for nothing (9 points)". */
    private fun lostPieceClause(mine: Boolean, piece: PieceOn, points: Int, you: Side?): String {
        val losesYou = if (you == null) mine else piece.side == you
        return if (losesYou) t("you lose ${coach.piece(piece, you)} for nothing (${pts(points)})", "تخسر ${coach.piece(piece, you)} بلا مقابل (${pts(points)})")
        else t("your opponent loses ${theirPiece(piece)} for nothing (${pts(points)})", "يخسر خصمك ${theirPiece(piece)} بلا مقابل (${pts(points)})")
    }

    /** A chance not taken: "you could have won 3 points with 26... Rxc5". */
    private fun missClause(mine: Boolean, mates: Boolean, material: Int?, bestText: String?, motif: Motif?): String {
        val withEn = bestText?.let { " with $it" }.orEmpty()
        val withAr = bestText?.let { " بـ$it" }.orEmpty()
        val m = motif?.takeIf { named(it) }
        return if (mine) when {
            mates -> t("you had checkmate$withEn", "كان لديك كش مات$withAr")
            material != null && m != null -> t("you had ${motifEn(m)}$withEn that wins ${pts(material)}", "كان لديك ${motifAr(m)}$withAr يكسب ${pts(material)}")
            material != null -> t("you could have won ${pts(material)}$withEn", "كان بإمكانك أن تكسب ${pts(material)}$withAr")
            else -> t("you had a stronger move$withEn", "كانت لديك نقلة أقوى$withAr")
        } else when {
            mates -> t("your opponent had checkmate$withEn", "كان لدى خصمك كش مات$withAr")
            material != null && m != null -> t("your opponent had ${motifEn(m)}$withEn that wins ${pts(material)}", "كان لدى خصمك ${motifAr(m)}$withAr يكسب ${pts(material)}")
            material != null -> t("your opponent could have won ${pts(material)}$withEn", "كان بإمكان خصمك أن يكسب ${pts(material)}$withAr")
            else -> t("your opponent had a stronger move$withEn", "كانت لدى خصمك نقلة أقوى$withAr")
        }
    }

    /** No named cause: the winning chances, and the material when the engine's line loses some. */
    private fun chancesClause(mine: Boolean, a: Int, b: Int, lost: Int?): String {
        val pa = pct(a); val pb = pct(b)
        return if (mine) {
            if (lost != null) t("you lose ${pts(lost)} and your winning chances drop from $pa to $pb", "تخسر ${pts(lost)} وتنخفض فرص فوزك من $pa إلى $pb")
            else t("your winning chances drop from $pa to $pb", "تنخفض فرص فوزك من $pa إلى $pb")
        } else {
            if (lost != null) t("your opponent loses ${pts(lost)} and their winning chances drop from $pa to $pb", "يخسر خصمك ${pts(lost)} وتنخفض فرص فوزه من $pa إلى $pb")
            else t("your opponent's winning chances drop from $pa to $pb", "تنخفض فرص فوز خصمك من $pa إلى $pb")
        }
    }

    private fun sacClause(mine: Boolean, piece: String, invested: Int, mates: Boolean): String = if (mine) {
        if (mates) t("you give up $piece (${pts(invested)}) and the line ends in checkmate", "تتخلى عن $piece (${pts(invested)}) وينتهي الخط بكش مات")
        else t("you give up $piece (${pts(invested)}) for an attack worth more", "تتخلى عن $piece (${pts(invested)}) مقابل هجوم يساوي أكثر")
    } else {
        if (mates) t("your opponent gives up $piece (${pts(invested)}) and the line ends in checkmate", "يتخلى خصمك عن $piece (${pts(invested)}) وينتهي الخط بكش مات")
        else t("your opponent gives up $piece (${pts(invested)}) for an attack worth more", "يتخلى خصمك عن $piece (${pts(invested)}) مقابل هجوم يساوي أكثر")
    }

    /** What a good tactical move gains. Null when there is nothing concrete to say (the idea row speaks instead). */
    private fun gainClause(mine: Boolean, mate: Int?, material: Int?, motif: Motif?): String? {
        val m = motif?.takeIf { named(it) }
        return when {
            mate != null && mine -> t("you give checkmate in ${movesEn(mate)}", "تفرض كش مات في ${movesAr(mate)}")
            mate != null -> t("your opponent gives checkmate in ${movesEn(mate)}", "يفرض خصمك كش مات في ${movesAr(mate)}")
            material != null && m != null && mine -> t("you win ${pts(material)} with ${motifEn(m)}", "تكسب ${pts(material)} بـ${motifAr(m)}")
            material != null && m != null -> t("your opponent wins ${pts(material)} with ${motifEn(m)}", "يكسب خصمك ${pts(material)} بـ${motifAr(m)}")
            material != null && mine -> t("you win ${pts(material)}", "تكسب ${pts(material)}")
            material != null -> t("your opponent wins ${pts(material)}", "يكسب خصمك ${pts(material)}")
            else -> null
        }
    }

    private fun onlyClause(mine: Boolean, a: Int, b: Int): String {
        val pa = pct(a); val pb = pct(b)
        return if (mine)
            t("the only move that keeps your winning chances at $pa; the next best drops to $pb", "النقلة الوحيدة التي تُبقي فرص فوزك عند $pa، وثاني أفضل نقلة تهبط إلى $pb")
        else t("the only move that keeps your opponent's winning chances at $pa; the next best drops to $pb", "النقلة الوحيدة التي تُبقي فرص فوز خصمك عند $pa، وثاني أفضل نقلة تهبط إلى $pb")
    }

    /** The opponent's own piece, without "your opponent's" twice in one sentence. */
    private fun theirPiece(p: PieceOn): String = t("their ${p.kind.name.lowercase()} on ${n(p.square)}", "ال${kindAr(p.kind)} على ${n(p.square)}")

    // ------------------------------------------------------------------ R18: the plan for both sides

    /**
     * The plan after the move, for both sides: the mover's next step in the engine's line (after the strongest reply),
     * then one typical plan per side from verified features ([Understanding.plans], said as a suggestion).
     */
    private fun plan(child: Position, reply: VerifiedLine?, you: Side?, mover: Side, g: Grounds, decided: Boolean): CoachRow? {
        if (child.legalMoves().isEmpty()) return null
        val out = ArrayList<Sentence>()
        val moverIsYou = you == null || you == mover
        if (reply != null && reply.size >= 2 && reply.startFen.split(' ').take(4) == child.fen.split(' ').take(4)) {
            val r0 = n(Notation.numbered(child, reply.san.take(1)))
            val pos1 = child.play(Move.parse(reply.uci[0])!!)
            val m2 = Move.parse(reply.uci[1])!!
            val r1 = n(Notation.numbered(pos1, reply.san.drop(1).take(1)))
            val nid = g.add("planLine") { line(reply.copy(uci = reply.uci.take(2), san = reply.san.take(2))) }
            val idea = ideaOf(pos1, m2, you, g, "planIdea")
            val tail = idea?.let { ": ${it.text}" }.orEmpty()
            out += Sentence(if (moverIsYou) t("After $r0, your best next step is $r1$tail.", "بعد $r0، أفضل خطوة تالية لك هي $r1$tail.", "بعد $r0، أحسن خطوة جاية إلك هي $r1$tail.")
                else t("After $r0, your opponent's best next step is $r1$tail.", "بعد $r0، أفضل خطوة تالية لخصمك هي $r1$tail.", "بعد $r0، أحسن خطوة جاية لخصمك هي $r1$tail."),
                listOfNotNull(nid, idea?.ref))
        }
        // In a decided position (a mate on the board, or ≥ 97 % either way) a slow plan is noise.
        val mateNext = reply != null && reply.size >= 2 && Notation.walk(child, reply.uci.take(2)).lastOrNull()?.isCheckmate == true
        if (decided || mateNext) return if (out.isEmpty()) null else CoachRow(RowKind.PLAN, out)
        // Plans and castling rights hold after the expected reply: Kxf7 ends castling.
        val answer = reply?.takeIf { it.startFen.split(' ').take(4) == child.fen.split(' ').take(4) }
            ?.let { Move.parse(it.uci.first()) }?.takeIf { child.isLegal(it) }
        val after = answer?.let { child.play(it) } ?: child
        if (after.legalMoves().isEmpty()) return if (out.isEmpty()) null else CoachRow(RowKind.PLAN, out)
        val plans = Understanding.plans(after)
        val sides = if (you != null) listOf(you, you.opposite) else listOf(mover, mover.opposite)
        val dev = sides.map { s -> plans.filter { it.side == s }.maxByOrNull { it.weight }?.takeIf { it.code == FindingCode.FINISH_DEVELOPMENT } }
        if (dev.all { it != null }) {
            // Both sides' first plan is the same: say it once, with both counts.
            val mineN = dev[0]!!.detail.getValue("undeveloped_minor_pieces").toInt()
            val theirN = dev[1]!!.detail.getValue("undeveloped_minor_pieces").toInt()
            val pid = g.add("plan") { }
            out += Sentence(t("The natural plan for both sides is to finish development: you still have ${minorPieces(mineN)} on the starting squares, and your opponent has ${minorPieces(theirN)}.",
                "الخطة الطبيعية للطرفين هي إكمال التطوير: لديك ${minorPieces(mineN)} ولدى خصمك ${minorPieces(theirN)} على المربعات الأولى.",
                "الخطة الطبيعية للطرفين إكمال التطوير: بعدك عندك ${minorPieces(mineN)} وخصمك عنده ${minorPieces(theirN)} بمربعات البداية."), listOf(pid))
            return CoachRow(RowKind.PLAN, out)
        }
        for (s in sides) {
            val f = plans.filter { it.side == s }.maxByOrNull { it.weight } ?: continue
            val text = planText(f, after) ?: continue
            val pid = g.add("plan") { squares(f.squares); piecesAt(after, f.squares) }
            val forYou = if (you != null) s == you else s == mover
            out += Sentence(if (forYou) t("A natural plan for you from here: $text.", "خطة طبيعية لك من هنا: $text.", "خطة طبيعية إلك من هنا: $text.")
                else t("Your opponent's natural plan: $text.", "وخطة خصمك الطبيعية: $text.", "وخطة خصمك الطبيعية: $text."), listOf(pid))
        }
        return if (out.isEmpty()) null else CoachRow(RowKind.PLAN, out)
    }

    private fun minorPieces(count: Int): String = when (count) {
        1 -> t("one minor piece", "قطعة خفيفة واحدة")
        2 -> t("two minor pieces", "قطعتان خفيفتان")
        else -> t("$count minor pieces", "$count قطع خفيفة")
    }

    private fun directCapture(pos: Position, reply: VerifiedLine, you: Side?, g: Grounds): Sentence? {
        if (reply.startFen != pos.fen) return null
        val move = Move.parse(reply.uci.first())?.takeIf { pos.isLegal(it) } ?: return null
        val target = PieceOn.at(pos, move.to)?.takeIf { it.side != pos.sideToMove } ?: return null
        // Asked after the capture: a defender standing behind the capturing piece only appears once it has moved.
        val undefended = Board.attackers(pos.play(reply.uci.first()), move.to, target.side).isEmpty()
        val attacker = pos[move.from] ?: return null
        if (!undefended && attacker.kind.value >= target.kind.value) return null
        val id = g.add("directCapture") { piece(target); line(reply); if (undefended) motif(MotifWord.FREE_PIECE) }
        val piece = coach.piece(target, you)
        val first = numberedFirst(reply)
        val text = if (undefended) t("$piece has no defender. The reply $first takes it.",
            "$piece بلا حماية، ويأخذ الرد $first هذه القطعة.")
        else t("The reply $first captures $piece.",
            "الرد $first يأخذ $piece.")
        return Sentence(text, listOf(id))
    }

    private fun planText(f: Finding, pos: Position): String? {
        val canCastle = f.side?.let { if (it == Side.WHITE) pos.castling.whiteKing || pos.castling.whiteQueen else pos.castling.blackKing || pos.castling.blackQueen } == true
        val sq = f.squares.firstOrNull()?.let(::n)
        return when (f.code) {
            FindingCode.PUSH_PASSED_PAWN -> sq?.let { t("push the passed pawn on $it", "دفع البيدق الحر على $it") }
            FindingCode.TARGET_ISOLATED_PAWN -> sq?.let { t("attack the isolated pawn on $it", "الضغط على البيدق المعزول على $it") }
            FindingCode.FINISH_DEVELOPMENT -> f.detail["undeveloped_minor_pieces"]?.toIntOrNull()?.let { k ->
                t("finish development: ${minorPieces(k)} still on the starting squares",
                    "إكمال التطوير: ${minorPieces(k)} على المربعات الأولى") }
            FindingCode.SECURE_THE_KING -> sq?.let { if (canCastle) t("get the king on $it to safety by castling", "نقل الملك على $it إلى الأمان بالتبييت")
                else t("get the king on $it to safety", "نقل الملك على $it إلى مكان آمن") }
            FindingCode.ATTACK_UNCASTLED_KING -> sq?.let { t("attack the king on $it: it has not castled and the files near it are open", "مهاجمة الملك على $it: لم يبيّت والأعمدة القريبة منه مفتوحة") }
            FindingCode.PAWN_STORM_OPPOSITE_CASTLING -> sq?.let { t("the kings are on opposite wings, so push pawns toward the king on $it", "الملكان في جهتين مختلفتين، فادفع البيادق نحو الملك على $it") }
            else -> null
        }
    }

    // ------------------------------------------------------------------ R18: the habit, applied to this position

    /** The habit of the THINK row, pointed at the concrete move it would have found here. */
    private fun applyHabit(main: Fact?, san: String, answer: VerifiedLine?, best: VerifiedLine?, mine: Boolean, miss: Boolean, g: Grounds, played: String): Sentence? {
        fun ground(l: VerifiedLine) = g.add("habitHere") { line(l.copy(uci = l.uci.take(1), san = l.san.take(1))) }
        if (!mine) {
            val a = answer ?: return null
            return Sentence(t("Here it finds ${numberedFirst(a)} for you.", "وهنا يجد لك ${numberedFirst(a)}.", "وهنا يلگيلك ${numberedFirst(a)}."), listOf(ground(a)))
        }
        return when {
            main is MissedThreatFact -> Sentence(t("Here that question finds ${numberedFirst(main.before)}: it was on the board before you played ${n(san)}.",
                "وهنا كان هذا السؤال سيكشف ${numberedFirst(main.before)} قبل أن تلعب ${n(san)}.", "وهنا چان هالسؤال يكشف ${numberedFirst(main.before)} قبل ما تلعب ${n(san)}."),
                listOf(ground(main.before), played))
            miss || (main is HangingPieceFact && main.role == Role.MISSED) || (main is TacticFact && main.role == Role.MISSED) || (main is PvCauseFact && main.role == Role.MISSED) ->
                best?.let { b -> Sentence(t("Here that look finds ${numberedFirst(b)}.", "وهنا كانت هذه النظرة ستجد ${numberedFirst(b)}.", "وهنا چانت هالنظرة تلگى ${numberedFirst(b)}."), listOf(ground(b))) }
            main != null -> answer?.let { a -> Sentence(t("Here, after ${n(san)}, looking for the strongest reply reveals ${numberedFirst(a)}.", "وهنا، بعد ${n(san)}، كان هذا الفحص سيجد ${numberedFirst(a)}.",
                "وهنا، بعد ${n(san)}، چان هالفحص يلگى ${numberedFirst(a)}."), listOf(ground(a), played)) }
            else -> best?.let { b -> Sentence(t("Here the two moves to compare were ${n(san)} and ${numberedFirst(b)}.", "وهنا كان عليك أن تقارن بين ${n(san)} و${numberedFirst(b)}.",
                "وهنا چان لازم تگارن بين ${n(san)} و${numberedFirst(b)}."), listOf(ground(b), played)) }
        }
    }

    /** For a good tactical move: the habit found this very move. */
    private fun goodHabitHere(tactic: TacticFact?, san: String, mine: Boolean, played: String): Sentence? {
        if (tactic == null) return null
        return Sentence(if (mine) t("Here that habit finds ${n(san)}.", "وهنا هذه العادة تجد ${n(san)}.", "وهنا هالعادة تلگى ${n(san)}.")
            else t("Here that habit finds ${n(san)} for your opponent: look for such moves against you too.", "وهنا هذه العادة تجد ${n(san)} لخصمك: ابحث عن مثلها ضدك أيضاً.",
                "وهنا هالعادة تلگى ${n(san)} لخصمك: دوّر على مثلها ضدك هم."), listOf(played))
    }

    // ------------------------------------------------------------------ pieces of text

    private fun shortForError(v: Verdict?, gist: Sentence?, rows: List<CoachRow>, best: VerifiedLine?, g: Grounds, played: String, mine: Boolean): Sentence {
        val head = when (v) {
            Verdict.BLUNDER -> t("Blunder", "خطأ فادح", "غلطة كبيرة")
            Verdict.MISTAKE -> t("Mistake", "خطأ", "غلط")
            Verdict.MISS -> if (mine) t("Missed chance", "فرصة ضائعة", "فرصة راحت عليك") else t("Missed chance", "فرصة ضائعة لخصمك", "فرصة راحت على خصمك")
            else -> t("Not precise", "غير دقيقة", "مو دقيقة")
        }
        // R18: lead with what the move costs (or, for a miss, what it could have won), in plain words.
        if (gist != null) return Sentence("$head: ${gist.text}.", gist.refs)
        // Without a concrete loss, lead with the better move and its idea (never "engine prefers").
        val first = rows.firstOrNull { it.kind == RowKind.BETTER }?.sentences?.firstOrNull() ?: rows.firstOrNull { it.kind == RowKind.WHY }?.sentences?.firstOrNull()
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

    private fun shortForGood(v: Verdict?, gist: Sentence?, why: List<Sentence>, g: Grounds, played: String): Sentence {
        if (gist != null) {
            val text = when (v) {
                Verdict.BRILLIANT -> t("Brilliant! ${cap(gist.text)}.", "نقلة عبقرية! ${gist.text}.", "نقلة خرافية! ${gist.text}.")
                Verdict.GREAT -> t("Great move: ${gist.text}.", "نقلة قوية: ${gist.text}.", "نقلة قوية: ${gist.text}.")
                Verdict.BEST -> t("Best move: ${gist.text}.", "أفضل نقلة: ${gist.text}.", "أحسن نقلة: ${gist.text}.")
                Verdict.EXCELLENT -> t("Excellent: ${gist.text}.", "ممتازة: ${gist.text}.", "كلش زينة: ${gist.text}.")
                Verdict.GOOD -> t("Good move: ${gist.text}.", "نقلة جيدة: ${gist.text}.", "نقلة زينة: ${gist.text}.")
                Verdict.BOOK -> t("Book move: ${gist.text}.", "نقلة كتاب: ${gist.text}.", "نقلة كتاب: ${gist.text}.")
                else -> "${cap(gist.text)}."
            }
            return Sentence(text, gist.refs)
        }
        val head = when (v) {
            Verdict.BRILLIANT -> t("Brilliant!", "نقلة عبقرية!", "نقلة خرافية!")
            Verdict.GREAT -> t("Great move: the only good one!", "نقلة قوية: الوحيدة الجيدة!", "نقلة قوية: الوحيدة الزينة!")
            Verdict.BEST -> t("Best move.", "أفضل نقلة.", "أحسن نقلة.")
            Verdict.EXCELLENT -> t("Excellent, almost the best.", "ممتازة، تقريباً الأفضل.", "كلش زينة، تقريباً الأحسن.")
            Verdict.GOOD -> t("Good move.", "نقلة جيدة.", "نقلة زينة.")
            Verdict.BOOK -> t("Book move.", "نقلة كتاب.", "نقلة كتاب.")
            else -> ""
        }
        val first = why.firstOrNull { it.refs.any { r -> r != "opening" } } ?: why.firstOrNull()
        return if (first != null) Sentence("$head ${first.text}".trim(), first.refs) else Sentence(head.ifEmpty { "." }, listOf(played))
    }

    /** A MISSED fact: the chance, the line and what it wins. Returns the verdict line's clause. */
    private fun missed(f: Fact, you: Side?, g: Grounds, why: MutableList<Sentence>, keys: MutableSet<String>, mine: Boolean, best: VerifiedLine?): Sentence? {
        val bid = best?.let { b -> g.add("bestFirst") { line(b.copy(uci = b.uci.take(1), san = b.san.take(1))) } }
        return when (f) {
            is HangingPieceFact -> {
                val id = g.add("missedFree") { piece(f.piece); pieces(f.attackers); line(f.capture); motif(MotifWord.FREE_PIECE); number(f.materialLost) }
                why += Sentence(t("${cap(coach.piece(f.piece, you))} was free: ${q(f.capture)} wins ${pts(f.materialLost)}.",
                    "كان ${coach.piece(f.piece, you)} متاحاً بلا مقابل: ${q(f.capture)} تكسب ${pts(f.materialLost)}.",
                    "${coach.piece(f.piece, you)} چان ببلاش: ${q(f.capture)} تربّح ${pts(f.materialLost)}."), listOf(id))
                keys += f.piece.square
                Sentence(missClause(mine, false, f.materialLost, numberedFirst(f.capture), null), listOf(id))
            }
            is TacticFact -> {
                val mate = mateIn(f)
                val id = g.add("missedTactic") { line(f.line); piece(f.attacker); pieces(f.targets); motifOf(f.motif); number(*listOfNotNull(f.materialGain, f.mateIn).toIntArray()); if (mate != null) motif(MotifWord.MATE) }
                why += Sentence(if (you != null && you == f.side) t("You had ${motifEn(f.motif)}: ${q(f.line)}.", "كان لديك ${motifAr(f.motif)}: ${q(f.line)}.",
                    "چان عندك ${motifAr(f.motif)}: ${q(f.line)}.")
                else t("${cap(whoMe(f.side, you))} had ${motifEn(f.motif)}: ${q(f.line)}.", "كان لدى ${whoMe(f.side, you)} ${motifAr(f.motif)}: ${q(f.line)}.",
                    "چان عند ${whoMe(f.side, you)} ${motifAr(f.motif)}: ${q(f.line)}."), listOf(id))
                mechanism(f, you)?.let { why += Sentence(it, listOf(id)) }
                why += Sentence(resultOf(f, you), listOf(id))
                keys += f.targets.map { it.square }
                Sentence(missClause(mine, mate != null, f.materialGain?.takeIf { mate == null && it < DECISIVE }, numberedFirst(f.line), f.motif), listOf(id))
            }
            else -> bid?.let { Sentence(missClause(mine, false, null, numberedFirst(best), null), listOf(it)) }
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
        val mate = mateIn(f)
        val gain = f.materialGain ?: 0
        return when {
            mate != null -> t("Result: checkmate in ${movesEn(mate)}.", "النتيجة: كش مات في ${movesAr(mate)}.", "والنتيجة: كش مات بـ${movesAr(mate)}.")
            // A king "captured" in a short search is a mate the line did not show: never a number of points.
            gain >= DECISIVE -> t("Result: it wins decisive material.", "النتيجة: كسب حاسم في القطع.", "والنتيجة: ربح حاسم بالقطع.")
            gain > 0 -> {
                if (you != null && you != f.side && f.role == Role.MISSED) t("Result: it would have won your opponent ${pts(gain)}.",
                    "النتيجة: كانت ستكسب خصمك ${pts(gain)}.", "والنتيجة: چانت تربّح خصمك ${pts(gain)}.")
                else if (you != null && you != f.side) t("Result: you lose ${pts(gain)}.", "النتيجة: تخسر ${pts(gain)}.", "والنتيجة: تخسر ${pts(gain)}.")
                else if (you != null && f.role != Role.MISSED) t("Result: you win ${pts(gain)}.", "النتيجة: تكسب ${pts(gain)}.", "والنتيجة: تربح ${pts(gain)}.")
                else t("Result: it wins ${pts(gain)}.", "النتيجة: كسب ${pts(gain)}.", "والنتيجة: ربح ${pts(gain)}.")
            }
            else -> t("Result: it wins material.", "النتيجة: كسب قطع.", "والنتيجة: ربح قطع.")
        }
    }

    /** The opponent's best answer to an error, and what it does on the board. */
    private fun opponentAnswer(child: Position, reply: VerifiedLine?, you: Side?, g: Grounds, omitIdea: Boolean = false): Sentence? {
        if (reply == null || child.legalMoves().isEmpty()) return null
        val m = Move.parse(reply.uci.first()) ?: return null
        if (!child.isLegal(m)) return null
        val does = if (omitIdea) null else ideaOf(child, m, you, g, "replyIdea")
        val id = g.add("replyMove") { line(reply.copy(uci = reply.uci.take(1), san = reply.san.take(1))) }
        val first = n(Notation.numbered(child, reply.san.take(1)))
        val opp = whoOpp(child.sideToMove, you)
        val toOpp = if (you != null) "ل$opp" else "لـ$opp"
        // R16: when the answer is Ali's own (his opponent erred), it is "your strongest answer", never "you's".
        if (isYou(child.sideToMove, you)) return Sentence(if (does != null) t("Your strongest answer is $first: ${does.text}.", "أقوى رد لك هو $first: ${does.text}.",
            "أقوى رد عندك هو $first: ${does.text}.") else t("Your strongest answer is $first.", "أقوى رد لك هو $first.", "أقوى رد عندك هو $first."),
            listOfNotNull(id, does?.ref))
        return Sentence(if (does != null) t("${cap(opp)}'s strongest answer is $first: ${does.text}.", "أقوى رد $toOpp هو $first: ${does.text}.",
            "أقوى رد عند $opp هو $first: ${does.text}.") else t("${cap(opp)}'s strongest answer is $first.", "أقوى رد $toOpp هو $first.", "أقوى رد عند $opp هو $first."),
            listOfNotNull(id, does?.ref))
    }

    data class Idea(val text: String, val ref: String)

    /**
     * What a move does, from VERIFIED findings of [Understanding.move] only (checks, captures, attacks, defence,
     * development, castling, centre). Null when none of these applies.
     */
    private fun ideaOf(pos: Position, move: Move, you: Side?, g: Grounds, id: String, max: Int = 1, plainOnly: Boolean = false): Idea? {
        val side = pos.sideToMove
        val child = pos.play(move)
        val fs = Understanding.move(pos, move, depth = 0).findings
            .filter { it.certainty == FindingCertainty.VERIFIED && it.side == side && it.code in IDEA_CODES }
            .filter { !plainOnly || it.code in PLAIN_CODES }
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
            if (f.code == FindingCode.ATTACKS_UNDEFENDED || f.code == FindingCode.SECURES_PIECE) b.motif(MotifWord.FREE_PIECE)
        }
        val hasCentre = fs.any { it.code == FindingCode.INCREASES_CENTRE_CONTROL }
        if (texts.size < max) {
            for (extra in boardIdeas(pos, move, child, side, you, hasCentre, b)) {
                if (texts.size >= max) break
                texts += extra
            }
        }
        if (texts.isEmpty()) return null
        val ref = g.put(b.build())
        return Idea(texts.joinToString(t(", and ", "، و", "، و")), ref)
    }

    /** Rules-verified board ideas not emitted by Understanding.move (single-square centre occupation/control, opening a bishop diagonal). */
    private fun boardIdeas(
        pos: Position, move: Move, child: Position, side: Side, you: Side?, hasCentre: Boolean, b: GroundBuilder? = null,
    ): List<String> {
        val out = ArrayList<String>()
        val moverPiece = pos[move.from]
        if (!hasCentre) {
            if (moverPiece?.kind == PieceKind.PAWN && move.to in CENTRE_SQUARES) {
                val toName = Squares.name(move.to)
                b?.piece(PieceOn.at(child, move.to))
                out += t("places a pawn in the centre on ${n(toName)}", "يضع بيدقاً في المركز على ${n(toName)}", "يحط بيدق بالمركز على ${n(toName)}")
            } else {
                val gained = CENTRE_SQUARES.filter { Board.attackers(child, it, side).size > Board.attackers(pos, it, side).size }
                if (gained.isNotEmpty()) {
                    val names = gained.map(Squares::name)
                    b?.squares(names)
                    out += if (names.size == 1) {
                        t("controls the central square ${n(names[0])}", "يسيطر على المربع المركزي ${n(names[0])}", "يسيطر على المربع المركزي ${n(names[0])}")
                    } else {
                        t("controls the central squares ${and(names.map(::n))}",
                            if (names.size == 2) "يسيطر على المربعين المركزيين ${and(names.map(::n))}" else "يسيطر على المربعات المركزية ${and(names.map(::n))}")
                    }
                }
            }
        }
        if (moverPiece?.kind == PieceKind.PAWN) {
            val homes = if (side == Side.WHITE) WHITE_BISHOP_HOMES else BLACK_BISHOP_HOMES
            for (bSq in homes) {
                val bp = child[bSq] ?: continue
                if (bp.side != side || bp.kind != PieceKind.BISHOP || pos[bSq] != bp) continue
                val beforeOpen = Board.attacks(pos, bSq).count { pos[it]?.side != side }
                val afterOpen = Board.attacks(child, bSq).count { child[it]?.side != side }
                if (beforeOpen == 0 && afterOpen > 0) {
                    val pieceOn = PieceOn.of(bp, bSq)
                    b?.piece(pieceOn)
                    val bpText = coach.piece(pieceOn, you)
                    out += t("opens a diagonal for $bpText", "يفتح وتراً لـ$bpText", "يفتح وتر لـ$bpText")
                    break
                }
            }
        }
        return out
    }

    /** Verified positional drawbacks of an erroneous move (when no single tactic explains it). */
    private fun moveDrawback(parent: Position, move: Move, child: Position, you: Side?, g: Grounds): Sentence? {
        val side = parent.sideToMove
        val mine = you == null || you == side
        val san = parent.san(move)
        val findings = Understanding.move(parent, move, depth = 0).findings.filter { it.side == side }
        findings.firstOrNull { it.code == FindingCode.WEAKENS_KING_SHELTER }?.let { f ->
            val id = g.add("drawbackShelter") { san(san); squares(f.squares) }
            return Sentence(if (mine) t("This weakens the pawn shelter in front of your king.",
                "تُضعف هذه النقلة غطاء البيادق أمام ملكك.", "هالنقلة تضعّف غطاء البيادق گدام ملكك.")
            else t("This weakens the pawn shelter in front of your opponent's king.",
                "تُضعف هذه النقلة غطاء البيادق أمام ملك خصمك.", "هالنقلة تضعّف غطاء البيادق گدام ملك خصمك."), listOf(id))
        }
        findings.firstOrNull { it.code == FindingCode.DELAYS_DEVELOPMENT }?.let { f ->
            val pieceOn = PieceOn.at(child, move.to) ?: return@let
            val id = g.add("drawbackDev") { san(san); squares(f.squares); piece(pieceOn) }
            val p = coach.piece(pieceOn, you)
            return Sentence(if (mine) t("This moves $p early while minor pieces are still undeveloped.",
                "تحرّك هذه النقلة $p مبكراً بينما ما زالت قطعك الخفيفة لم تنتشر.",
                "هالنقلة تحرّك $p من وكت وقطعك الخفيفة بعدها ما طلعت.")
            else t("This moves $p early while your opponent's minor pieces are still undeveloped.",
                "تحرّك هذه النقلة $p مبكراً بينما ما زالت قطع خصمك الخفيفة لم تنتشر.",
                "هالنقلة تحرّك $p من وكت وقطع خصمك الخفيفة بعدها ما طلعت."), listOf(id))
        }
        findings.firstOrNull { it.code == FindingCode.ISOLATED_PAWN && it.certainty == FindingCertainty.VERIFIED }?.let { f ->
            val sq = f.squares.firstOrNull() ?: return@let
            val id = g.add("drawbackIso") { san(san); squares(f.squares); piecesAt(child, f.squares) }
            return Sentence(if (mine) t("This leaves you with an isolated pawn on ${n(sq)}.",
                "تتركك هذه النقلة ببيدق معزول على ${n(sq)}.", "هالنقلة تخلّيلك بيدق معزول على ${n(sq)}.")
            else t("This leaves your opponent with an isolated pawn on ${n(sq)}.",
                "تترك هذه النقلة خصمك ببيدق معزول على ${n(sq)}.", "هالنقلة تخلّي لخصمك بيدق معزول على ${n(sq)}."), listOf(id))
        }
        findings.firstOrNull { it.code == FindingCode.DOUBLED_PAWNS && it.certainty == FindingCertainty.VERIFIED }?.let { f ->
            val sq = f.squares.firstOrNull() ?: return@let
            val id = g.add("drawbackDoubled") { san(san); squares(f.squares); piecesAt(child, f.squares) }
            return Sentence(if (mine) t("This creates doubled pawns on ${n(sq)}.",
                "تسبّب هذه النقلة بيادق مزدوجة على ${n(sq)}.", "هالنقلة تسوّي بيادق مزدوجة على ${n(sq)}.")
            else t("This gives your opponent doubled pawns on ${n(sq)}.",
                "تسبّب هذه النقلة لخصمك بيادق مزدوجة على ${n(sq)}.", "هالنقلة تسوّي لخصمك بيادق مزدوجة على ${n(sq)}."), listOf(id))
        }
        return null
    }

    private fun phrase(f: Finding, child: Position, pos: Position, side: Side, you: Side?): String? {
        fun at(sq: String?, p: Position = child): String? = sq?.let { Squares.parse(it) }?.let { i -> PieceOn.at(p, i) }?.let { coach.piece(it, you) }
        val sq = f.squares
        return when (f.code) {
            FindingCode.CHECKMATE -> t("checkmate", "كش مات", "كش مات")
            FindingCode.CHECK -> t("gives check", "يعطي كش للملك", "ينطي كش للملك")
            FindingCode.CAPTURES -> at(sq.firstOrNull(), pos)?.let { p ->
                t("takes $p", "يأخذ $p", "ياخذ $p")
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
                else if (you == null) t("brings a piece closer to the enemy king", "يقرّب قطعة من ملك الخصم", "يقرّب قطعة من ملك الخصم")
                else t("brings a piece closer to your opponent's king", "يقرّب قطعة من ملك خصمك", "يقرّب قطعة من ملك خصمك")
            FindingCode.ROOK_ON_OPEN_FILE -> t("puts the rook on an open file", "يضع الرخ على عمود مفتوح", "يحط الرخ على عمود مفتوح")
            FindingCode.ROOK_ON_HALF_OPEN_FILE -> t("puts the rook on a half-open file", "يضع الرخ على عمود شبه مفتوح", "يحط الرخ على عمود شبه مفتوح")
            FindingCode.ADVANCES_PASSER -> sq.getOrNull(1)?.let { to -> t("pushes the passed pawn to ${n(to)}", "يدفع البيدق السالك إلى ${n(to)}", "يدفع البيدق السالك إلى ${n(to)}") }
            FindingCode.PASSED_PAWN_CREATED -> sq.firstOrNull()?.let { s -> t("creates a passed pawn on ${n(s)}", "ينشئ بيدقاً سالكاً على ${n(s)}", "يصنع بيدق سالك على ${n(s)}") }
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
            ctx.parent.inCheck -> t("When you are in check, find every way out first (take the checking piece, block it, move the king), then compare them.",
                "عندما يكون ملكك في كش، اعرف أولاً كل طرق الخروج (أخذ القطعة المهاجمة، أو الحجب، أو تحريك الملك) ثم قارن بينها.",
                "من يكون ملكك بكش، طلّع أول شي كل طرق الخلاص (تاخذ القطعة، تسد، تحرك الملك) وبعدين قارن بينها.")
            Board.isCapture(ctx.parent, ctx.move) || ctx.parent.play(ctx.move).inCheck -> t("Before a capture or a check, ask: what is my opponent's best answer, and what do I have after it?",
                "قبل أي أخذ أو كش اسأل: ما أفضل رد لخصمك، وماذا يبقى لك بعده؟",
                "قبل أي أخذ أو كش اسأل: شنو أحسن رد لخصمك، وشنو يبقالك بعده؟")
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

    private fun line(kind: LineKind, start: Position, l: VerifiedLine, you: Side?, verdictOfFirst: Verdict?, title: String, result: Sentence? = null): ShownLine {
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
                // R18: every step says what it does (rules-verified), so the line teaches on the board, not as text.
                else -> stepIdea(before, m, you)
            }
            val badge = if (i == 0) verdictOfFirst else if (kind == LineKind.PUNISHMENT || kind == LineKind.BEST || kind == LineKind.PLAYED) Verdict.BEST else null
            steps += LineStep(uci, l.san[i], Notation.numbered(before, listOf(l.san[i])), after.fen, caption, badge)
            pos = after
        }
        return ShownLine(kind, start.fen, title, steps, result)
    }

    /** What one step of a shown line does: the strongest verified finding (attacks, defends, develops, …), or null. */
    private fun stepIdea(pos: Position, move: Move, you: Side?): String? {
        val side = pos.sideToMove
        val child = pos.play(move)
        val fs = Understanding.move(pos, move, depth = 0).findings
            .filter { it.certainty == FindingCertainty.VERIFIED && it.side == side && it.code in IDEA_CODES }
            .filterNot { (it.code == FindingCode.PIN && it.detail["pinned"] == "pawn") || (it.code == FindingCode.SKEWER && it.detail["behind"] == "pawn") }
            .sortedByDescending { it.weight }
        return fs.firstNotNullOfOrNull { phrase(it, child, pos, side, you) }
            ?: boardIdeas(pos, move, child, side, you, fs.any { it.code == FindingCode.INCREASES_CENTRE_CONTROL }).firstOrNull()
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
        /** Material gains at or above this are a king in a short search (a mate the fact did not record), never points. */
        internal const val DECISIVE = 100
        /**
         * What an ERROR does, said before its problem: plain facts only. Tactic and "attacks a loose piece" findings are
         * left out there (the engine line shows they do not work, or the piece is only loose because of a check).
         */
        private val CENTRE_SQUARES = listOf("d4", "e4", "d5", "e5").map { Squares.sq(it) }
        private val WHITE_BISHOP_HOMES = listOf("c1", "f1").map { Squares.sq(it) }
        private val BLACK_BISHOP_HOMES = listOf("c8", "f8").map { Squares.sq(it) }
        private val PLAIN_CODES = setOf(FindingCode.CHECK, FindingCode.CAPTURES, FindingCode.PROMOTES, FindingCode.CASTLES,
            FindingCode.SECURES_PIECE, FindingCode.ADDS_DEFENDER, FindingCode.ANSWERS_CHECK, FindingCode.DEVELOPS,
            FindingCode.INCREASES_CENTRE_CONTROL, FindingCode.ADDS_ATTACKER_NEAR_KING, FindingCode.ROOK_ON_OPEN_FILE,
            FindingCode.ROOK_ON_HALF_OPEN_FILE, FindingCode.ADVANCES_PASSER, FindingCode.PASSED_PAWN_CREATED)
        private val IDEA_CODES = setOf(
            FindingCode.CHECKMATE, FindingCode.CHECK, FindingCode.CAPTURES, FindingCode.PROMOTES, FindingCode.CASTLES,
            FindingCode.FORK, FindingCode.PIN, FindingCode.SKEWER, FindingCode.DISCOVERED_ATTACK, FindingCode.ATTACKS_UNDEFENDED,
            FindingCode.ATTACKS_COSTLIER_PIECE, FindingCode.SECURES_PIECE, FindingCode.ADDS_DEFENDER, FindingCode.ANSWERS_CHECK,
            FindingCode.DEVELOPS, FindingCode.INCREASES_CENTRE_CONTROL, FindingCode.ADDS_ATTACKER_NEAR_KING, FindingCode.ROOK_ON_OPEN_FILE,
            FindingCode.ROOK_ON_HALF_OPEN_FILE, FindingCode.ADVANCES_PASSER, FindingCode.PASSED_PAWN_CREATED,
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
