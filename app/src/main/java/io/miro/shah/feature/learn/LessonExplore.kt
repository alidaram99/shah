package io.miro.shah.feature.learn

import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Rules
import io.miro.shah.core.chess.Side
import io.miro.shah.core.coach.coachmode.MoveContext
import io.miro.shah.core.designsystem.MoveQuality
import io.miro.shah.core.designsystem.components.Evaluation
import io.miro.shah.feature.today.ArrowType
import io.miro.shah.feature.today.ArrowUi
import io.miro.shah.feature.today.BoardMotion
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/*
 * Free board inside a lesson: any legal move of either colour, from the position on the board. It lives beside the
 * lesson state and never touches it: nothing here solves a step, grades a card or moves the resume point.
 */

/** Every move the board accepts: the side to move's, and the other colour's as if the turn were passed. */
fun anyColourMoves(p: Position): List<Move> = p.legalMoves() + Rules.nullMove(p)?.legalMoves().orEmpty()

data class ExploreMove(
    val uci: String,
    val san: String,
    /** The position it was played in (with the turn passed when [passed]). */
    val fenBefore: String,
    val fenAfter: String,
    /** Played out of turn: the other side did nothing first. */
    val passed: Boolean = false,
    /** The engine (or the lesson) played it, not he. */
    val byEngine: Boolean = false,
    val quality: MoveQuality? = null,
    val context: MoveContext? = null,
    val evaluation: Evaluation? = null,
    val judged: Boolean = false,
)

data class ExploreUi(
    val startFen: String,
    val moves: List<ExploreMove> = emptyList(),
    /** 0 = the start position, i = after move i. */
    val cursor: Int = 0,
    val version: Int = 0,
    val motion: BoardMotion = BoardMotion.NONE,
    /** Of the position on the board. */
    val evaluation: Evaluation? = null,
    val thinking: Boolean = false,
    val noEngine: Boolean = false,
    val arrows: List<ArrowUi> = emptyList(),
    /** The step is still open here, so his best move is not drawn until he asks for it. */
    val bestHidden: Boolean = false,
    /** The engine answers his moves by itself. */
    val autoReply: Boolean = true,
) {
    val fen: String get() = if (cursor == 0) startFen else moves[cursor - 1].fenAfter
    val current: ExploreMove? get() = moves.getOrNull(cursor - 1)
    val lastMoveUci: String? get() = current?.uci

    /** The latest move he played, still the one to talk about after the engine's answer. */
    val tried: ExploreMove? get() = current?.takeUnless { it.byEngine } ?: moves.getOrNull(cursor - 2)?.takeUnless { it.byEngine }

    /** The class badge of [tried], while that piece is still on its square. */
    val badge: Pair<Int, MoveQuality>? get() {
        val t = tried ?: return null
        val quality = t.quality ?: return null
        val to = Move.parse(t.uci)!!.to
        if (t !== current && Move.parse(current!!.uci)!!.to == to) return null
        return to to quality
    }

    /** The same move as the next one steps into the line; a different one starts a new branch. Null when illegal. */
    fun play(uci: String, byEngine: Boolean = false): ExploreUi? {
        val here = Position.fromFen(fen)
        val move = Move.parse(uci) ?: return null
        val passed = !here.isLegal(move)
        val from = if (passed) Rules.nullMove(here)?.takeIf { it.isLegal(move) } ?: return null else here
        val next = moves.getOrNull(cursor)
        if (next != null && next.uci == uci && next.passed == passed) return copy(cursor = cursor + 1)
        val played = ExploreMove(uci, from.uciToSan(uci), from.fen, from.play(uci).fen, passed, byEngine)
        return copy(moves = moves.take(cursor) + played, cursor = cursor + 1)
    }
}

/** Drives [ExploreUi]: moves, the line, the engine's answers, arrows and move classes. */
class LessonExplorer(
    private val scope: CoroutineScope,
    private val lab: LessonLab?,
    private val get: () -> ExploreUi?,
    private val set: (ExploreUi?) -> Unit,
    /** The learner's colour in the current step. */
    private val you: () -> Side,
    /** True when drawing his best move at this position would give the step away. */
    private val hideMine: (Position) -> Boolean,
    private val replyDelayMs: Long,
) {
    private var job: Job? = null
    private var autoReply = true

    /** Opens the free board on [startFen]; [line] are the moves already on the lesson board after it. */
    fun open(startFen: String, line: List<String> = emptyList()) {
        var x = ExploreUi(startFen, autoReply = autoReply, version = get()?.version ?: 0)
        for (uci in line) {
            val mover = Position.fromFen(x.fen).sideToMove
            x = x.play(uci, byEngine = mover != you()) ?: break
        }
        show(x, BoardMotion.NONE)
    }

    fun close() {
        job?.cancel()
        set(null)
    }

    fun play(uci: String) {
        val x = get() ?: return
        val next = x.play(uci) ?: return
        val move = next.current!!
        val mine = Position.fromFen(move.fenBefore).sideToMove == you()
        show(next, BoardMotion.USER, answer = autoReply && mine && next.cursor == next.moves.size)
    }

    fun back() = step(-1)
    fun forward() = step(1)
    fun toStart() { get()?.let { show(it.copy(cursor = 0), BoardMotion.UNDO) } }

    private fun step(delta: Int) {
        val x = get() ?: return
        val cursor = (x.cursor + delta).coerceIn(0, x.moves.size)
        if (cursor != x.cursor) show(x.copy(cursor = cursor), if (delta < 0) BoardMotion.UNDO else BoardMotion.STEP)
    }

    /** Plays the engine's move for whoever is to move. */
    fun playBest() {
        val x = get() ?: return
        if (lab == null) return
        job?.cancel()
        job = scope.launch {
            val best = read(x.fen)?.best ?: return@launch
            val next = get()?.takeIf { it.fen == x.fen }?.play(best, byEngine = true) ?: return@launch
            show(next, BoardMotion.OPPONENT)
        }
    }

    fun toggleAutoReply() {
        autoReply = !autoReply
        get()?.let { set(it.copy(autoReply = autoReply)) }
    }

    /** Draws the arrows again (after he asked to see his best move). */
    fun redraw() { get()?.let { show(it, BoardMotion.NONE) } }

    private fun show(x: ExploreUi, motion: BoardMotion, answer: Boolean = false) {
        job?.cancel()
        val pos = Position.fromFen(x.fen)
        set(x.copy(version = (get()?.version ?: x.version) + 1, motion = motion, evaluation = null, arrows = emptyList(),
            thinking = lab != null, noEngine = lab == null, bestHidden = pos.sideToMove == you() && hideMine(pos)))
        if (lab == null) return
        job = scope.launch {
            val here = read(x.fen)
            val now = get() ?: return@launch
            if (here == null) {
                set(now.copy(thinking = false, noEngine = true))
                return@launch
            }
            // Arrows and evaluation first; the class badges follow as soon as the earlier positions are read.
            val played = now.current?.takeIf { it.byEngine && Position.fromFen(it.fenBefore).sideToMove != you() }
                ?.let { Move.parse(it.uci) }?.let { ArrowUi(it.from, it.to, ArrowType.OPPONENT) }
            set(now.copy(evaluation = here.evaluation, thinking = false, noEngine = false,
                arrows = listOfNotNull(played) + labArrows(x.fen, here, you(), now.bestHidden)))
            judge(x.cursor - 1)
            judge(x.cursor - 2)
            if (answer && here.best != null) {
                delay(replyDelayMs)
                val next = get()?.takeIf { it.fen == x.fen }?.play(here.best!!, byEngine = true) ?: return@launch
                show(next, BoardMotion.OPPONENT)
            }
        }
    }

    private suspend fun judge(i: Int) {
        val move = get()?.moves?.getOrNull(i)?.takeUnless { it.judged } ?: return
        val before = read(move.fenBefore, threat = false) ?: return
        val after = read(move.fenAfter, threat = false) ?: return
        val r = LessonJudge.judge(move.fenBefore, move.uci, before, after, you())
        val x = get() ?: return
        if (x.moves.getOrNull(i)?.fenAfter != move.fenAfter) return
        set(x.copy(moves = x.moves.toMutableList().also { it[i] = it[i].copy(quality = r.quality, context = r.context, evaluation = r.evaluation, judged = true) }))
    }

    private suspend fun read(fen: String, threat: Boolean = true): LabEval? = try {
        lab?.read(fen, you(), threat)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
}
