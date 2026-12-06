package io.miro.shah.core.coach.coachmode

import io.miro.shah.core.analysis.Board
import io.miro.shah.core.analysis.HangingPieceFact
import io.miro.shah.core.analysis.MissedThreatFact
import io.miro.shah.core.analysis.Motif
import io.miro.shah.core.analysis.PieceOn
import io.miro.shah.core.analysis.Role
import io.miro.shah.core.analysis.TacticFact
import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.PieceKind
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Squares
import io.miro.shah.core.coach.config.CoachLanguage
import io.miro.shah.core.coach.config.Dialect
import io.miro.shah.core.coach.template.TemplateCoach

enum class DialogStep { ASK, TRY, EXPLAIN, FOLLOW_UP, TRANSFER, DONE }

/** What the board/card expects from the student next. */
enum class Expect { SELECT, CHIP, MOVE, NONE }

/** FSRS-style recall grade for the moment (no hint = good, H1–H2 = hard, H3+ or reveal = again). */
enum class Recall { AGAIN, HARD, GOOD, EASY }

enum class MarkKind { TARGET, PIECE, DANGER }

data class Mark(val square: String, val kind: MarkKind)
data class Chip(val id: String, val label: String)
data class Feedback(val good: Boolean, val text: String)

/** One coach turn: the line Nadeem says, what he expects, and what the board shows (overlays by type, not colour). */
data class CoachTurn(
    val step: DialogStep,
    val text: String,
    val feedback: Feedback? = null,
    val chips: List<Chip> = emptyList(),
    val expect: Expect = Expect.NONE,
    val marks: List<Mark> = emptyList(),
    val hintLevel: Int = 0,
    val canHint: Boolean = false,
    val explanation: MoveExplanation? = null,
    /** A line to play out now (the punishment after the follow-up answer). */
    val showLine: ShownLine? = null,
    /** Lichess puzzle theme for "same idea, new position". */
    val transferTheme: String? = null,
    /** Board position for this turn and whether the student moves on it. */
    val fen: String,
    val movable: Boolean = false,
    /** The move to draw on the board (the played move in ask mode, the found/revealed move after). */
    val shownMove: String? = null,
)

/** The engine's verdict on a tried move; the app judges, the dialog stays pure. */
data class TryResult(val uci: String, val kind: Kind, val replyUci: String? = null, val reason: String? = null) {
    enum class Kind { BEST, GOOD, SAME_AS_GAME, WRONG, UNCHECKED }
}

/**
 * The moment dialog (COACH-BRAIN §3) for one key moment, deterministic and engine-free:
 * ASK (a board question built only from verified facts; never an invented threat) → TRY (find the move) →
 * hint ladder H1 category · H2 target · H3 idea · H4 piece · H5 reveal → EXPLAIN (the three-depth explanation) →
 * FOLLOW_UP (why didn't your move work? — answer by choosing his reply) → TRANSFER (same idea, new puzzle) → DONE.
 * "Skip" is always possible: ask-before-reveal never traps the student.
 */
class MomentDialog(private val ctx: MoveContext, private val explanation: MoveExplanation, private val coach: TemplateCoach) {
    private val ar = coach.language == CoachLanguage.AR
    private val iq = ar && coach.dialect == Dialect.IRAQI
    private fun t(en: String, std: String, iraqi: String = std) = when { !ar -> en; iq -> iraqi; else -> std }
    private fun n(s: String) = coach.n(s)

    private val parent = ctx.parent
    private val child = parent.play(ctx.move)
    private val mover = parent.sideToMove
    private val verdict = ctx.verdict
    private val playedSan = parent.san(ctx.move)
    private val positive = verdict == Verdict.GREAT || verdict == Verdict.BRILLIANT

    /** The move the student should find: the best move (errors), the missed tactic (miss), or his own (great/brilliant). */
    val target: String? = when {
        positive -> ctx.uci
        else -> ctx.facts.filterIsInstance<TacticFact>().firstOrNull { it.role == Role.MISSED }?.line?.uci?.firstOrNull()
            ?: ctx.facts.filterIsInstance<HangingPieceFact>().firstOrNull { it.role == Role.MISSED }?.capture?.uci?.firstOrNull()
            ?: explanation.bestUci
    }?.takeIf { parent.isLegal(it) }

    private data class Ask(val kind: String, val fen: String, val text: String, val answers: Set<String>, val chips: List<Chip>, val shownMove: String?)

    private val ask: Ask? = buildAsk()
    private var hint = 0
    private var wrongAtLevel = 0
    private var tries = 0
    private var revealed = false
    private var solved = false
    private var step = if (ask != null) DialogStep.ASK else DialogStep.TRY
    var current: CoachTurn = if (ask != null) askTurn(null) else tryTurn(null)
        private set

    fun start(): CoachTurn = current

    // ------------------------------------------------------------------ events

    fun select(square: String): CoachTurn = when (step) {
        DialogStep.ASK -> answerAsk(square)
        else -> current
    }

    fun chip(id: String): CoachTurn = when (step) {
        DialogStep.ASK -> answerAsk(id)
        DialogStep.FOLLOW_UP -> answerFollowUp(id)
        DialogStep.TRANSFER -> finish()
        else -> current
    }

    fun tried(r: TryResult): CoachTurn {
        if (step != DialogStep.TRY) return current
        tries++
        val san = runCatching { parent.uciToSan(r.uci) }.getOrDefault(r.uci)
        return when (r.kind) {
            TryResult.Kind.BEST -> { solved = true; explain(Feedback(true, t("Right! ${n(san)} is the move.", "صحيح! ${n(san)} هي النقلة.", "صح! ${n(san)} هي النقلة."))) }
            TryResult.Kind.GOOD -> { solved = true; explain(Feedback(true, t("Good: ${n(san)} also keeps it.", "جيدة: ${n(san)} تحافظ على الموقف أيضاً.", "زينة: ${n(san)} هم تحافظ على موقفك."))) }
            TryResult.Kind.SAME_AS_GAME -> wrong(Feedback(false, t("That's the move you played in the game. Look again: ", "هذه نقلتك في المباراة. انظر مرة أخرى: ",
                "هاي نقلتك بالمباراة. شوف مرة ثانية: ") + firstThinking()))
            TryResult.Kind.WRONG -> {
                val reply = r.replyUci?.let { u -> runCatching { parent.play(r.uci).uciToSan(u) }.getOrNull() }
                val text = listOfNotNull(
                    if (reply != null) t("${n(san)} doesn't work: the answer is ${n(reply)}.", "${n(san)} لا تنجح: الرد ${n(reply)}.", "${n(san)} ما تزبط: الرد ${n(reply)}.")
                    else t("${n(san)} doesn't keep it.", "${n(san)} لا تحافظ على الموقف.", "${n(san)} ما تحافظ على موقفك."),
                    r.reason,
                ).joinToString(" ")
                wrong(Feedback(false, text))
            }
            TryResult.Kind.UNCHECKED -> wrong(Feedback(false, t("Not the engine's move; I can't check it without the engine.", "ليست نقلة المحرّك، ولا أستطيع فحصها بلا محرّك.",
                "مو نقلة المحرّك، وما أگدر أفحصها بلا محرّك.")))
        }
    }

    fun hint(): CoachTurn {
        if (step != DialogStep.TRY) return current
        if (hint >= 4) return reveal()
        hint++
        wrongAtLevel = 0
        current = tryTurn(null)
        return current
    }

    fun reveal(): CoachTurn {
        if (step == DialogStep.ASK) return skip()
        if (step != DialogStep.TRY) return current
        revealed = true
        hint = 5
        val san = target?.let { parent.uciToSan(it) }
        return explain(san?.let {
            val msg = if (positive) t("The move was ${n(it)}.", "النقلة كانت ${n(it)}.", "النقلة چانت ${n(it)}.")
            else t("The better move was ${n(it)}.", "النقلة الأفضل كانت ${n(it)}.", "النقلة الأحسن چانت ${n(it)}.")
            Feedback(true, msg)
        })
    }

    /** "Just explain": leave the questions and show the explanation now. */
    fun skip(): CoachTurn {
        if (step == DialogStep.ASK || step == DialogStep.TRY) { revealed = true; hint = maxOf(hint, 5); return explain(null) }
        return next()
    }

    /** From the explanation: follow-up (errors), then transfer, then done. */
    fun next(): CoachTurn = when (step) {
        DialogStep.EXPLAIN -> followUp() ?: transfer() ?: finish()
        DialogStep.FOLLOW_UP -> transfer() ?: finish()
        DialogStep.TRANSFER -> finish()
        else -> current
    }

    fun recall(): Recall = when {
        revealed || hint >= 3 -> Recall.AGAIN
        hint >= 1 || tries > 2 -> Recall.HARD
        tries <= 1 -> Recall.EASY
        else -> Recall.GOOD
    }

    // ------------------------------------------------------------------ ASK

    private fun buildAsk(): Ask? {
        if (positive) return null
        val f = ctx.facts.firstOrNull { it is MissedThreatFact || it is HangingPieceFact || it is TacticFact }
        return when {
            f is MissedThreatFact -> {
                val targets = f.threat.targets.filter { it.side == mover }.map { it.square }.toSet()
                    .ifEmpty { setOfNotNull(Move.parse(f.before.uci.first())?.let { Squares.name(it.to) }) }
                val answers = targets + setOfNotNull(Move.parse(f.before.uci.first())?.let { Squares.name(it.from) })
                Ask("threat", ctx.fenBefore, t("Before you play: your opponent already had a threat here. Which piece of yours does it hit? Tap it.",
                    "قبل أن تلعب: كان للخصم تهديد هنا. أي قطعة من قطعك يضرب؟ اضغطها.",
                    "قبل ما تلعب: الخصم چان عنده تهديد هنا. ياهي قطعتك اللي يضربها؟ اضغطها."),
                    answers, chipsFor(parent, targets) + Chip(NONE, t("No threat", "لا تهديد", "ماكو تهديد")), null)
            }
            f is HangingPieceFact && f.role == Role.ALLOWED -> Ask("loose", child.fen,
                t("After ${n(playedSan)}, one of your pieces is in danger. Which one? Tap it.", "بعد ${n(playedSan)} أصبحت إحدى قطعك في خطر. أيّها؟ اضغطها.",
                    "بعد ${n(playedSan)}، وحدة من قطعك صارت بخطر. ياهي؟ اضغطها."),
                setOf(f.piece.square), chipsFor(child, setOf(f.piece.square)), ctx.uci)
            f is TacticFact && f.role == Role.ALLOWED && f.mateIn == null && f.targets.any { it.side == mover } -> {
                val targets = f.targets.filter { it.side == mover }.map { it.square }.toSet()
                Ask("loose", child.fen, t("After ${n(playedSan)}, your opponent has a shot. Which of your pieces is in danger? Tap it.",
                    "بعد ${n(playedSan)} لدى الخصم ضربة. أي قطعة من قطعك في خطر؟ اضغطها.",
                    "بعد ${n(playedSan)}، الخصم عنده ضربة. ياهي قطعتك اللي بخطر؟ اضغطها."), targets, chipsFor(child, targets), ctx.uci)
            }
            f is TacticFact && f.role == Role.ALLOWED && f.mateIn != null -> {
                val k = Squares.name(child.kingSquare(mover))
                Ask("mate", child.fen, t("After ${n(playedSan)}, which of your pieces is in real danger? Tap it.", "بعد ${n(playedSan)}، أي قطعة لك في خطر حقيقي؟ اضغطها.",
                    "بعد ${n(playedSan)}، ياهي قطعتك اللي بخطر صدك؟ اضغطها."), setOf(k), chipsFor(child, setOf(k)), ctx.uci)
            }
            f is HangingPieceFact && f.role == Role.MISSED -> Ask("chance", ctx.fenBefore,
                t("Your opponent's last move left something. What could you win? Tap it.", "نقلة الخصم الأخيرة تركت شيئاً. ماذا يمكنك أن تكسب؟ اضغطه.",
                    "نقلة الخصم الأخيرة خلّت شي. شنو تگدر تربح؟ اضغطه."), setOf(f.piece.square), chipsForOpp(parent, setOf(f.piece.square)), null)
            f is TacticFact && f.role == Role.MISSED && f.targets.any { it.side != mover } -> {
                val targets = f.targets.filter { it.side != mover }.map { it.square }.toSet()
                Ask("chance", ctx.fenBefore, t("You had a strong shot here. Which of your opponent's pieces can you win? Tap it.", "كانت لديك ضربة قوية هنا. أي قطعة للخصم يمكنك كسبها؟ اضغطها.",
                    "چان عندك ضربة قوية هنا. ياهي قطعة الخصم اللي تگدر تربحها؟ اضغطها."), targets, chipsForOpp(parent, targets), null)
            }
            else -> null
        }
    }

    private fun answerAsk(answer: String): CoachTurn {
        val a = ask ?: return current
        if (answer in a.answers || (answer == NONE && a.answers.isEmpty())) {
            step = DialogStep.TRY
            val good = Feedback(true, when (a.kind) {
                "threat" -> t("Right: that was the threat.", "صحيح: هذا كان التهديد.", "صح: هذا چان التهديد.")
                "chance" -> t("Right: that was the chance.", "صحيح: هذه كانت الفرصة.", "صح: هاي چانت الفرصة.")
                else -> t("Right: that's the piece in danger.", "صحيح: هذه القطعة في خطر.", "صح: هاي القطعة اللي بخطر.")
            })
            current = tryTurn(good)
            return current
        }
        current = askTurn(Feedback(false, whyWrong(a, answer)))
        return current
    }

    /** A board-true reason why a tapped square is not the answer. */
    private fun whyWrong(a: Ask, answer: String): String {
        if (answer == NONE) return t("There is one. Look at what your opponent's pieces attack.", "يوجد تهديد. انظر إلى ما تهاجمه قطعه.", "أكو تهديد. شوف شنو تهجم عليه قطعه.")
        val pos = Position.fromFen(a.fen)
        val sq = Squares.parse(answer) ?: return t("Not that one.", "ليست هذه.", "مو هاي.")
        val p = PieceOn.at(pos, sq) ?: return t("There is no piece on ${n(answer)}.", "لا توجد قطعة على ${n(answer)}.", "ماكو قطعة على ${n(answer)}.")
        val who = coach.piece(p, ctx.you)
        val attackers = Board.attackers(pos, sq, p.side.opposite)
        val defenders = Board.attackers(pos, sq, p.side)
        return when {
            attackers.isEmpty() -> t("${cap(who)} is not attacked right now.", "$who غير مهاجَم الآن.", "$who مو مهجوم عليه هسه.")
            defenders.size >= attackers.size -> t("${cap(who)} is defended enough.", "$who محمي بما يكفي.", "$who محمي بما يكفي.")
            else -> t("Not the one I mean. Look again.", "ليست التي أقصدها. انظر مرة أخرى.", "مو هاي اللي أقصدها. شوف مرة ثانية.")
        }
    }

    private fun askTurn(fb: Feedback?): CoachTurn {
        val a = ask!!
        return CoachTurn(DialogStep.ASK, a.text, fb, a.chips, Expect.SELECT, fen = a.fen, shownMove = a.shownMove,
            marks = emptyList(), canHint = false)
    }

    // ------------------------------------------------------------------ TRY + hints

    private fun tryTurn(fb: Feedback?): CoachTurn {
        val text = when {
            hint > 0 -> hintText(hint)
            positive -> t("You found a strong move here. Can you find it again?", "وجدت نقلة قوية هنا. هل تجدها مرة أخرى؟", "هنا لگيت نقلة قوية. تگدر تلگاها مرة ثانية؟")
            verdict == Verdict.MISS -> t("Find the move that wins.", "جد النقلة التي تربح.", "لگّي النقلة اللي تربح.")
            else -> t("Back before ${n(playedSan)}. Find a better move.", "عدنا إلى ما قبل ${n(playedSan)}. جد نقلة أفضل.", "رجعنا لقبل ${n(playedSan)}. لگّي نقلة أحسن.")
        }
        return CoachTurn(DialogStep.TRY, text, fb, emptyList(), if (target != null) Expect.MOVE else Expect.NONE, marks = hintMarks(), hintLevel = hint,
            canHint = target != null, fen = ctx.fenBefore, movable = target != null)
    }

    private fun wrong(fb: Feedback): CoachTurn {
        wrongAtLevel++
        if (wrongAtLevel >= 3 && hint < 4) { hint++; wrongAtLevel = 0 }
        current = tryTurn(fb)
        return current
    }

    private fun hintMarks(): List<Mark> {
        val out = ArrayList<Mark>()
        // H2 rings what matters in the position on the board (before the move): his threatened piece or the chance
        // to win; when the error "allowed" something, the squares after the move mean nothing yet, so ring where
        // the right move goes instead.
        val beforeMove = ctx.facts.any { it is MissedThreatFact || (it is TacticFact && it.role == Role.MISSED) || (it is HangingPieceFact && it.role == Role.MISSED) }
        val targetTo = listOfNotNull(target?.let { Move.parse(it) }?.let { Squares.name(it.to) })
        if (hint >= 2) (if (beforeMove || positive) explanation.keySquares.ifEmpty { targetTo } else targetTo).forEach { out += Mark(it, MarkKind.TARGET) }
        if (hint >= 4) target?.let { Move.parse(it) }?.let { out += Mark(Squares.name(it.from), MarkKind.PIECE) }
        return out
    }

    private fun hintText(level: Int): String = when (level) {
        1 -> category()
        2 -> t("Look at the marked square.", "انظر إلى المربع المعلَّم.", "شوف المربع المعلَّم.")
        3 -> idea()
        else -> target?.let { Move.parse(it) }?.let { m ->
            t("Move the piece on ${n(Squares.name(m.from))}.", "حرّك القطعة التي على ${n(Squares.name(m.from))}.", "حرّك القطعة اللي على ${n(Squares.name(m.from))}.")
        } ?: idea()
    }

    private fun category(): String {
        val f = ctx.facts.firstOrNull { it is MissedThreatFact || it is HangingPieceFact || it is TacticFact }
        return when {
            positive -> t("There is a forcing move: check, capture or threat.", "هناك نقلة قاهرة: كش أو أخذ أو تهديد.", "أكو نقلة تجبر الخصم: كش أو أخذ أو تهديد.")
            f is MissedThreatFact -> t("Your opponent has a threat. Deal with it first.", "للخصم تهديد. عالجه أولاً.", "الخصم عنده تهديد. عالجه أول شي.")
            f is HangingPieceFact && f.role == Role.ALLOWED -> t("Keep your pieces protected.", "حافظ على حماية قطعك.", "خلّي قطعك محمية.")
            f is TacticFact && f.role == Role.ALLOWED && f.mateIn != null -> t("Watch your king.", "انتبه لملكك.", "انتبه لملكك.")
            f is TacticFact && f.role == Role.ALLOWED -> t("Your opponent has a shot after your move. Find a move that doesn't allow it.",
                "للخصم ضربة بعد نقلتك. جد نقلة لا تسمح بها.", "الخصم عنده ضربة بعد نقلتك. لگّي نقلة ما تسمحله بيها.")
            f is TacticFact || f is HangingPieceFact -> t("There is a shot for you here.", "هناك ضربة لك هنا.", "أكو ضربة إلك هنا.")
            else -> t("Compare 2–3 candidate moves: one of them keeps everything.", "قارن 2–3 نقلات مرشحة: واحدة منها تحافظ على كل شيء.",
                "قارن بين 2–3 نقلات: وحدة منهن تحافظ على كل شي.")
        }
    }

    private fun idea(): String {
        val motif = (ctx.facts.filterIsInstance<TacticFact>().firstOrNull { it.role == Role.MISSED || it.role == Role.PLAYED })?.motif
        return when (motif) {
            Motif.FORK -> t("Look for a fork: one piece attacking two.", "ابحث عن شوكة: قطعة واحدة تهاجم اثنتين.", "دوّر على شوكة: قطعة وحدة تهجم على ثنتين.")
            Motif.PIN -> t("Look for a pin.", "ابحث عن تثبيت.", "دوّر على تثبيت.")
            Motif.SKEWER -> t("Look for a skewer.", "ابحث عن سيخ.", "دوّر على سيخ.")
            Motif.DISCOVERED_ATTACK -> t("Look for a discovered attack: move one piece to unleash another.", "ابحث عن هجوم مكشوف.", "دوّر على هجوم مكشوف: حرّك قطعة حتى تفتح طريق لقطعة ثانية.")
            Motif.MATE_IN_1, Motif.MATE_IN_2, Motif.BACK_RANK_MATE -> t("Look at every check: one of them is mate.", "انظر إلى كل كش: أحدها كش مات.", "شوف كل الكشّات: وحدة منهن كش مات.")
            Motif.HANGING_PIECE -> t("One of your opponent's pieces is not protected.", "إحدى قطعه غير محمية.", "أكو قطعة إله مو محمية.")
            Motif.TRAPPED_PIECE -> t("One of your opponent's pieces has no safe square.", "إحدى قطعه ليس لها مربع آمن.", "أكو قطعة إله ما عندها مربع آمن.")
            else -> t("The right move protects what is attacked and leaves nothing loose.", "النقلة الصحيحة تحمي المهاجَم ولا تترك شيئاً بلا حماية.",
                "النقلة الصح تحمي اللي مهجوم عليه وما تخلّي شي بلا حماية.")
        }
    }

    private fun firstThinking(): String = explanation.rows.firstOrNull { it.kind == RowKind.THINK }?.sentences?.firstOrNull()?.text.orEmpty()

    // ------------------------------------------------------------------ EXPLAIN → FOLLOW_UP → TRANSFER

    private fun explain(fb: Feedback?): CoachTurn {
        step = DialogStep.EXPLAIN
        val shown = if (solved || revealed) target else null
        current = CoachTurn(DialogStep.EXPLAIN, explanation.short.text, fb, listOf(Chip(NEXT, t("Next", "التالي", "التالي"))), Expect.NONE,
            marks = explanation.keySquares.map { Mark(it, MarkKind.TARGET) }, hintLevel = hint, explanation = explanation,
            fen = ctx.fenBefore, shownMove = shown ?: ctx.uci)
        return current
    }

    private var followAnswer: String? = null

    private fun followUp(): CoachTurn? {
        if (positive || verdict?.isError != true || verdict == Verdict.MISS) return null
        val reply = explanation.threatUci?.takeIf { child.isLegal(it) } ?: return null
        val replies = child.legalMoves().filter { it.uci != reply }
            .sortedWith(compareByDescending<Move> { Board.isCapture(child, it) || child.play(it).inCheck }.thenBy { child.san(it) }).take(2)
        val chips = (replies.map { it.uci } + reply).sortedBy { child.uciToSan(it) }.map { Chip(it, n(child.uciToSan(it))) }
        followAnswer = reply
        step = DialogStep.FOLLOW_UP
        current = CoachTurn(DialogStep.FOLLOW_UP, t("Why didn't ${n(playedSan)} work? What is your opponent's strongest answer?",
            "لماذا لم تنجح ${n(playedSan)}؟ ما أقوى رد للخصم؟", "ليش ${n(playedSan)} ما زبطت؟ شنو أقوى رد للخصم؟"), null, chips, Expect.CHIP,
            fen = child.fen, shownMove = ctx.uci)
        return current
    }

    private fun answerFollowUp(id: String): CoachTurn {
        val reply = followAnswer ?: return current
        val san = n(child.uciToSan(reply))
        val fb = if (id == reply) Feedback(true, t("Exactly: $san.", "بالضبط: $san.", "بالضبط: $san."))
        else Feedback(false, t("No — the strongest answer is $san. Watch:", "لا — أقوى رد هو $san. شاهد:", "لا — أقوى رد هو $san. شوف:"))
        val line = explanation.lines.firstOrNull { it.kind == LineKind.PUNISHMENT }
        current = current.copy(feedback = fb, chips = listOf(Chip(NEXT, t("Next", "التالي", "التالي"))), expect = Expect.NONE, showLine = line)
        return current
    }

    private fun transfer(): CoachTurn? {
        val theme = transferTheme() ?: return null
        step = DialogStep.TRANSFER
        current = CoachTurn(DialogStep.TRANSFER, t("Let's try one with the same idea, in a new position.", "لنجرّب واحداً بالفكرة نفسها في موقف جديد.",
            "خل نجرب وحدة بنفس الفكرة بموقف جديد."), null,
            listOf(Chip(PUZZLE, t("Solve a puzzle like it", "حل لغزاً مشابهاً", "حل لغز يشبهه")), Chip(DONE, t("Done", "انتهينا", "خلصنا"))), Expect.CHIP,
            transferTheme = theme, fen = ctx.fenBefore, shownMove = target ?: ctx.uci)
        return current
    }

    private fun finish(): CoachTurn {
        step = DialogStep.DONE
        current = CoachTurn(DialogStep.DONE, explanation.short.text, null, emptyList(), Expect.NONE, explanation = explanation, fen = ctx.fenBefore, shownMove = ctx.uci)
        return current
    }

    /** Lichess theme for the transfer puzzle, from the fact that explains the moment. */
    fun transferTheme(): String? {
        val f = ctx.facts.firstOrNull { it is MissedThreatFact || it is HangingPieceFact || it is TacticFact }
        val motif = when (f) {
            is MissedThreatFact -> return "defensiveMove"
            is HangingPieceFact -> return "hangingPiece"
            is TacticFact -> f.motif
            else -> return null
        }
        return when (motif) {
            Motif.FORK -> "fork"; Motif.PIN -> "pin"; Motif.SKEWER -> "skewer"; Motif.DISCOVERED_ATTACK -> "discoveredAttack"
            Motif.BACK_RANK_MATE -> "backRankMate"; Motif.MATE_IN_1 -> "mateIn1"; Motif.MATE_IN_2 -> "mateIn2"
            Motif.TRAPPED_PIECE -> "trappedPiece"; Motif.HANGING_PIECE -> "hangingPiece"; Motif.WINS_MATERIAL -> null
        }
    }

    // ------------------------------------------------------------------ chips

    /** The answer squares plus two other pieces of the mover (deterministic, most valuable first), as square chips. */
    private fun chipsFor(pos: Position, answers: Set<String>): List<Chip> = chips(pos, answers, mover)
    private fun chipsForOpp(pos: Position, answers: Set<String>): List<Chip> = chips(pos, answers, mover.opposite)

    private fun chips(pos: Position, answers: Set<String>, side: io.miro.shah.core.chess.Side): List<Chip> {
        val others = pos.squaresOf(side).map { Squares.name(it) }.filter { it !in answers && pos[it]?.kind != PieceKind.KING }
            .sortedWith(compareByDescending<String> { pos[it]?.kind?.value ?: 0 }.thenBy { it }).take(2)
        return (answers.take(2) + others).sorted().map { sq ->
            val p = PieceOn.at(pos, Squares.sq(sq))
            Chip(sq, if (p != null) "${pieceGlyph(p.kind, p.side)} ${n(sq)}" else n(sq))
        }
    }

    private fun pieceGlyph(k: PieceKind, side: io.miro.shah.core.chess.Side) = if (side == io.miro.shah.core.chess.Side.WHITE) when (k) {
        PieceKind.KING -> "♔"; PieceKind.QUEEN -> "♕"; PieceKind.ROOK -> "♖"; PieceKind.BISHOP -> "♗"; PieceKind.KNIGHT -> "♘"; PieceKind.PAWN -> "♙"
    } else when (k) {
        PieceKind.KING -> "♚"; PieceKind.QUEEN -> "♛"; PieceKind.ROOK -> "♜"; PieceKind.BISHOP -> "♝"; PieceKind.KNIGHT -> "♞"; PieceKind.PAWN -> "♟"
    }

    private fun cap(s: String) = if (ar) s else s.replaceFirstChar { it.uppercase() }

    companion object {
        const val NONE = "none"
        const val NEXT = "next"
        const val PUZZLE = "puzzle"
        const val DONE = "done"

        /** A moment worth the dialog: the user's own error with a verified cause, or his own great/brilliant move. */
        fun worthAsking(ctx: MoveContext): Boolean {
            if (ctx.you == null || ctx.mover != ctx.you) return false
            val v = ctx.verdict ?: return false
            if (v == Verdict.GREAT || v == Verdict.BRILLIANT) return true
            if (v != Verdict.BLUNDER && v != Verdict.MISTAKE && v != Verdict.MISS) return false
            return ctx.facts.any { it is MissedThreatFact || it is HangingPieceFact || it is TacticFact } || ctx.bestLine.isNotEmpty()
        }
    }
}
