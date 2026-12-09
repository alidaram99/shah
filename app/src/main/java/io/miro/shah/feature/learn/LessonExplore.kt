package io.miro.shah.feature.learn

import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.coach.coachmode.MoveContext
import io.miro.shah.core.designsystem.MoveQuality
import io.miro.shah.core.designsystem.components.Evaluation
import io.miro.shah.feature.today.ArrowType
import io.miro.shah.feature.today.ArrowUi
import io.miro.shah.feature.today.BoardMotion
import io.miro.shah.feature.variation.VariationTree
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/*
 * Free board inside a lesson: any legal move of either colour, from the position on the board. It lives beside the
 * lesson state and never touches it: nothing here solves a step, grades a card or moves the resume point.
 */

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
    val judging: Boolean = false,
    val noEngine: Boolean = false,
    val arrows: List<ArrowUi> = emptyList(),
    /** The step is still open here, so his best move is not drawn until he asks for it. */
    val bestHidden: Boolean = false,
    /** The engine answers his moves by itself. */
    val autoReply: Boolean = true,
    val tree: VariationTree<ExploreMove>? = null,
) {
    val model: VariationTree<ExploreMove> get() = tree ?: VariationTree.fromLine(moves, cursor)
    val fen: String get() = model.current.move?.fenAfter ?: startFen
    val current: ExploreMove? get() = model.current.move
    val lastMoveUci: String? get() = current?.uci

    /** The latest move he played, still the one to talk about after the engine's answer. */
    val tried: ExploreMove? get() = current?.takeUnless { it.byEngine } ?: model.pathNodes().dropLast(1).lastOrNull()?.move?.takeUnless { it.byEngine }

    /** The class badge of [tried], while that piece is still on its square. */
    val badge: Pair<Int, MoveQuality>? get() {
        val t = tried ?: return null
        val quality = t.quality ?: return null
        val to = Move.parse(t.uci)!!.to
        if (t !== current && Move.parse(current!!.uci)!!.to == to) return null
        return to to quality
    }

    fun guidedPrefix(line: List<String>): Int =
        model.pathNodes().mapNotNull { it.move }.zip(line)
            .takeWhile { (move, expected) -> !move.passed && move.uci == expected }.size

    fun rows() = model.rows()

    fun selectNode(id: Int): ExploreUi = withModel(model.select(id), BoardMotion.STEP)

    fun withModel(next: VariationTree<ExploreMove>, motion: BoardMotion = BoardMotion.NONE): ExploreUi = copy(
        moves = next.continuationNodeIds().mapNotNull { next.nodes.getValue(it).move },
        cursor = next.currentDepth, tree = next, motion = motion,
    )

    /** The same move as the next one steps into the line; a different legal side-to-move move adds a sibling branch. */
    fun play(uci: String, byEngine: Boolean = false): ExploreUi? {
        val from = Position.fromFen(fen)
        val move = Move.parse(uci)?.takeIf { from.isLegal(it) } ?: return null
        val played = ExploreMove(uci, from.uciToSan(uci), from.fen, from.play(move).fen, passed = false, byEngine = byEngine)
        return withModel(model.play(played) { a, b -> a.uci == b.uci && a.passed == b.passed })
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
    private val saved: (String) -> ExploreUi? = { null },
) {
    private var job: Job? = null
    private var autoReply = true

    /** Opens the free board on [startFen]; [line] are the moves already on the lesson board after it. */
    fun open(startFen: String, line: List<String> = emptyList(), manual: Boolean = false) {
        if (manual) autoReply = false
        var x = saved(startFen)?.selectNode(VariationTree.ROOT_ID)?.copy(autoReply = autoReply)
            ?: ExploreUi(startFen, autoReply = autoReply, version = get()?.version ?: 0)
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

    fun play(uci: String, engineReply: Boolean? = null, byEngine: Boolean = false, context: MoveContext? = null) {
        val x = get() ?: return
        val played = x.play(uci, byEngine) ?: return
        val next = if (context != null && played.current?.context == null) {
            played.withModel(played.model.mapNodeMove(played.model.currentId) { it.copy(context = context) })
        } else played
        val move = next.current!!
        val mine = Position.fromFen(move.fenBefore).sideToMove == you()
        show(next, if (byEngine) BoardMotion.OPPONENT else BoardMotion.USER,
            answer = engineReply ?: (autoReply && mine && next.cursor == next.moves.size))
    }

    fun back() = step(-1)
    fun forward() = step(1)
    fun selectNode(nodeId: Int) {
        get()?.let { show(it.selectNode(nodeId), BoardMotion.STEP) }
    }
    fun reopen(branch: ExploreUi, nodeId: Int) {
        show(branch.selectNode(nodeId).copy(autoReply = autoReply), BoardMotion.STEP)
    }

    fun toDepth(depth: Int) {
        get()?.let { show(it.withModel(it.model.selectDepth(depth), BoardMotion.STEP), BoardMotion.STEP) }
    }

    fun toStart() { get()?.let { show(it.withModel(it.model.selectDepth(0), BoardMotion.UNDO), BoardMotion.UNDO) } }

    private fun step(delta: Int) {
        val x = get() ?: return
        val next = x.withModel(x.model.step(delta))
        if (next.cursor != x.cursor) show(next, if (delta < 0) BoardMotion.UNDO else BoardMotion.STEP)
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
            thinking = lab != null, judging = lab != null, noEngine = lab == null, bestHidden = pos.sideToMove == you() && hideMine(pos)))
        if (lab == null) return
        job = scope.launch {
            val here = read(x.fen)
            val now = get() ?: return@launch
            if (here == null) {
                set(now.copy(thinking = false, noEngine = true))
            } else {
                // Arrows and evaluation first; the class badges follow as soon as the earlier positions are read.
                val played = now.current?.takeIf { it.byEngine && Position.fromFen(it.fenBefore).sideToMove != you() }
                    ?.let { Move.parse(it.uci) }?.let { ArrowUi(it.from, it.to, ArrowType.OPPONENT) }
                set(now.copy(evaluation = here.evaluation, thinking = false, noEngine = false,
                    arrows = listOfNotNull(played) + labArrows(x.fen, here, you(), now.bestHidden)))
            }
            val currentIds = x.model.pathNodeIds().takeLast(2).asReversed()
            currentIds.forEach { judge(it) }
            if (answer && here?.best != null) {
                delay(replyDelayMs)
                val next = get()?.takeIf { it.version == now.version }?.play(here.best!!, byEngine = true)
                if (next != null) {
                    show(next, BoardMotion.OPPONENT)
                    return@launch
                }
            }
            // Selecting another branch cancels the search, but its nodes are still queued here on the next pass.
            for (id in x.model.nodes.keys - currentIds.toSet()) judge(id)
            get()?.let { set(it.copy(judging = false)) }
        }
    }

    private suspend fun judge(id: Int) {
        val move = get()?.model?.nodes?.get(id)?.move?.takeUnless { it.judged } ?: return
        val before = read(move.fenBefore, threat = false) ?: return
        val after = read(move.fenAfter, threat = false) ?: return
        val r = LessonJudge.judge(move.fenBefore, move.uci, before, after, you())
        val x = get() ?: return
        if (x.model.nodes[id]?.move != move) return
        val updated = x.model.mapNodeMove(id) {
            it.copy(quality = r.quality, context = r.context?.let { live ->
                live.copy(alternatives = (move.context?.alternatives.orEmpty() + live.alternatives).distinctBy { it.line.uci.first() })
            } ?: move.context, evaluation = r.evaluation, judged = true)
        }
        set(x.withModel(updated, x.motion))
    }

    private suspend fun read(fen: String, threat: Boolean = true): LabEval? = try {
        lab?.read(fen, you(), threat)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
}
