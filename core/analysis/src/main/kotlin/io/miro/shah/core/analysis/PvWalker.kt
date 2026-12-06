package io.miro.shah.core.analysis

import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.PieceKind
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Rules
import io.miro.shah.core.chess.Side
import io.miro.shah.core.chess.Squares
import kotlinx.serialization.Serializable

@Serializable
enum class PvMotif {
    FORK, PIN, SKEWER, DISCOVERED_ATTACK, DOUBLE_CHECK, TRAPPED_PIECE, HANGING_PIECE,
    REMOVE_DEFENDER, ATTRACTION, DEFLECTION, INTERFERENCE, CLEARANCE, X_RAY, INTERMEZZO,
    PROMOTION, EN_PASSANT, BACK_RANK_MATE, SMOTHERED_MATE, MATE_THREAT, ATTACK_AND_CAPTURE,
}

@Serializable
data class PvHit(
    val motif: PvMotif,
    val ply: Int,
    val actor: PieceOn,
    val targets: List<PieceOn>,
    val payoffPly: Int,
    val threat: VerifiedLine? = null,
)

data class PvStep(
    val before: Position,
    val move: Move,
    val after: Position,
    val actor: PieceOn,
    val captured: PieceOn?,
    val forcedReply: Boolean,
)

data class PvWalk(
    val line: VerifiedLine,
    val beneficiary: Side,
    val steps: List<PvStep>,
    val materialTrace: List<Int>,
    val settledNet: Int?,
    val gainPly: Int?,
    val mateInLine: Int?,
    val hits: List<PvHit>,
) {
    val observedNet: Int get() = materialTrace.last()
}

/** A board witness in one engine variation. It makes no claim about other defences. */
@Serializable
data class PvCauseFact(
    val role: Role,
    val side: Side,
    val line: VerifiedLine,
    val hit: PvHit?,
    val mateInLine: Int?,
    val materialGain: Int?,
) : Fact {
    override val certainty get() = Certainty.RULES
    override fun describe(): String =
        "$role: in the engine line ${line.text}" +
            (hit?.let { ", ${it.motif} at ply ${it.ply}, payoff at ply ${it.payoffPly}" } ?: "") +
            (mateInLine?.let { ", ends in checkmate after $it moves by $side" } ?: "") +
            (materialGain?.let { ", $side gains $it material points along this line" } ?: "")
}

/** Replays at most [MAX_PLIES]. Any illegal move inside that window invalidates the witness. */
object PvWalker {
    const val MAX_PLIES = 12
    private val sliders = setOf(PieceKind.BISHOP, PieceKind.ROOK, PieceKind.QUEEN)

    fun walk(start: Position, pv: List<String>, beneficiary: Side = start.sideToMove): PvWalk? {
        val line = VerifiedLine.of(start, pv.take(MAX_PLIES)) ?: return null
        var board = start
        val steps = line.uci.map { uci ->
            val move = requireNotNull(Move.parse(uci))
            val after = Rules.play(board, move)
            val step = PvStep(board, move, after, requireNotNull(PieceOn.at(board, move.from)),
                Board.captureSquare(board, move)?.let { PieceOn.at(board, it) }, board.legalMoves().size == 1)
            board = after
            step
        }
        val mate = board.isCheckmate && board.sideToMove != beneficiary
        val base = Board.material(start, beneficiary)
        val trace = steps.map { Board.material(it.after, beneficiary) - base }
        val settled = if (board.isCheckmate || board.isStalemate) null else Board.settle(board).score
            .takeIf { kotlin.math.abs(it) < Board.MATE }
            ?.let { (if (board.sideToMove == beneficiary) it else -it) - base }
        val gain = settled?.takeIf { it > 0 }?.let { net ->
            trace.indices.firstOrNull { i -> trace.drop(i).all { kotlin.math.abs(it - net) <= 1 } }?.plus(1)
        }
        val hits = steps.indices.filter { steps[it].actor.side == beneficiary }
            .flatMap { hitsAt(steps, it, mate, minOf(trace.last(), settled ?: 0)) }
        return PvWalk(line, beneficiary, steps, trace, settled, gain,
            if (mate) steps.count { it.actor.side == beneficiary } else null, hits)
    }

    fun refutation(parent: Position, played: Move, reply: List<String>): PvWalk? =
        walk(parent, listOf(played.uci) + reply, parent.sideToMove.opposite)

    fun refutationCause(parent: Position, played: Move, reply: List<String>): PvCauseFact? =
        reply.takeIf { it.isNotEmpty() }?.let { refutation(parent, played, it)?.toCause(Role.ALLOWED) }

    private fun hitsAt(steps: List<PvStep>, i: Int, mate: Boolean, net: Int): List<PvHit> = buildList {
        val step = steps[i]
        val (before, move, after, actor, victim) = step
        val moved = requireNotNull(PieceOn.at(after, move.to))
        val lookahead = minOf(steps.lastIndex, i + 4)
        val matePayoff = steps.lastIndex.takeIf { mate && it - i <= 4 }
        fun addHit(motif: PvMotif, piece: PieceOn, targets: List<PieceOn>, payoff: Int) {
            add(PvHit(motif, i + 1, piece, targets, payoff + 1))
        }
        fun targets(vararg squares: Int) = squares.map { requireNotNull(PieceOn.at(after, it)) }
        fun payoff(square: Int) = captureOf(steps, square, i + 1, lookahead, actor.side)

        if (mate && i == steps.lastIndex) {
            val king = after.kingSquare(after.sideToMove)
            val royal = targets(king)
            if (Motifs.backRankMate(after)) addHit(PvMotif.BACK_RANK_MATE, moved, royal, i)
            val checkers = Board.attackers(after, king, actor.side)
            val escapes = Board.attacks(after, king)
            if (checkers.size == 1 && after[checkers.single()]?.kind == PieceKind.KNIGHT &&
                escapes.all { after[it]?.side == after.sideToMove }) {
                addHit(PvMotif.SMOTHERED_MATE, requireNotNull(PieceOn.at(after, checkers.single())), royal, i)
            }
        }
        if (move.promotion != null && (net > 0 || matePayoff != null)) {
            addHit(PvMotif.PROMOTION, moved, emptyList(), matePayoff ?: i)
        }
        if (victim != null && before[move.to] == null) {
            addHit(PvMotif.EN_PASSANT, actor, listOf(victim), i)
        }
        if (victim != null && net >= 2 && victim.kind.value >= 3 &&
            Board.availableAttackers(before, move.to, victim.side).isEmpty() &&
            steps.getOrNull(i + 1)?.captured != moved) {
            addHit(PvMotif.HANGING_PIECE, actor, listOf(victim), i)
        }

        val king = after.kingSquare(after.sideToMove)
        val checkers = if (Rules.inCheck(after)) Board.attackers(after, king, actor.side) else emptyList()
        val fork = Board.forkTargets(after, move.to).filter { it != king || move.to in checkers }
        val forkPayoff = fork.mapNotNull { payoff(it) }.minOrNull()
        if (net >= 2 && fork.size >= 2 && forkPayoff != null) {
            addHit(PvMotif.FORK, moved, targets(*fork.toIntArray()), forkPayoff)
        }
        if (matePayoff != null && checkers.size >= 2) {
            addHit(PvMotif.DOUBLE_CHECK, moved, targets(king), matePayoff)
        }

        for (slider in after.squaresOf(actor.side).filter { after[it]?.kind in sliders }) {
            val piece = requireNotNull(PieceOn.at(after, slider))
            for ((front, back) in Motifs.rays(after, slider)) {
                val f = requireNotNull(after[front])
                val b = requireNotNull(after[back])
                val frontPayoff = payoff(front)
                val backPayoff = payoff(back)
                val reply = steps.getOrNull(i + 1)
                if (net >= 2 && slider == move.to && f.kind.value >= 5 && f.kind.value > b.kind.value &&
                    reply?.move?.from == front && backPayoff != null) {
                    addHit(PvMotif.SKEWER, piece, targets(front, back), backPayoff)
                }
                if (net >= 2 && frontPayoff != null && (b.kind == PieceKind.KING || b.kind.value > f.kind.value) &&
                    ((front to back) !in Motifs.rays(before, slider) ||
                        (front in Board.attacks(after, move.to) && front !in Board.attacks(before, move.from)))) {
                    addHit(PvMotif.PIN, piece, targets(front, back), frontPayoff)
                }
            }
            if (slider == move.to || move.from !in Board.attacks(before, slider)) continue
            for (target in Board.attacks(after, slider) - Board.attacks(before, slider).toSet()) {
                val enemy = after[target]?.takeIf { it.side != actor.side } ?: continue
                val end = if (target == king && slider in checkers) matePayoff else payoff(target).takeIf { net >= 2 }
                if (enemy.kind.value >= 3 && end != null) addHit(PvMotif.DISCOVERED_ATTACK, piece, targets(target), end)
            }
        }

        if (net >= 2 || matePayoff != null) {
            val passed = Rules.nullMove(after)
            val threat = passed?.let { MateSearch.mateInOne(it)?.singleOrNull() }
            if (threat != null &&
                !(before.isLegal(threat) && Rules.play(before, threat).isCheckmate)) {
                val response = steps.getOrNull(i + 1)
                val terminalThreat = matePayoff != null && steps[matePayoff].move == threat
                val answersThreat = response != null &&
                    !(response.after.isLegal(threat) && Rules.play(response.after, threat).isCheckmate)
                val cashesIn = steps.getOrNull(i + 2)?.captured?.kind?.value?.let { it >= 3 } == true
                val payoff = matePayoff?.takeIf { terminalThreat } ?: (i + 2).takeIf { answersThreat && cashesIn }
                if (payoff != null) {
                    val witness = VerifiedLine.of(passed, listOf(threat.uci))
                    add(PvHit(PvMotif.MATE_THREAT, i + 1, moved, targets(king), payoff + 1, witness))
                }
            }
        }

        if (net >= 2) {
            for (target in Board.forkTargets(after, move.to) - Board.attacks(before, move.from).toSet()) {
                // A chase can survive an intermediate check and reply. Require the original attacker
                // to stay on its square and take the same target after it moves.
                val end = captureOf(steps, target, i + 1, minOf(steps.lastIndex, i + 6), actor.side) ?: continue
                val capture = steps[end]
                if (capture.move.from == move.to && steps.subList(i + 1, end).none { it.move.from == move.to } &&
                    capture.move.to != target) {
                    addHit(PvMotif.ATTACK_AND_CAPTURE, moved, targets(target), end)
                }
            }
            for (target in after.squaresOf(actor.side.opposite)) {
                val end = payoff(target) ?: continue
                if (Motifs.pinnedBy(after, target) == null && Motifs.trapped(after, target) &&
                    (before[target] != after[target] || !Board.hanging(before, target))) {
                    addHit(PvMotif.TRAPPED_PIECE, moved, targets(target), end)
                }
            }
        }

        val answer = steps.getOrNull(i + 1)
        val follow = steps.getOrNull(i + 2)
        if (answer != null && follow != null && (net >= 2 || matePayoff != null)) {
            if (victim != null && before[move.to] != null && follow.captured != null &&
                before[follow.move.to]?.side == answer.actor.side &&
                move.to in Board.availableAttackers(before, follow.move.to, answer.actor.side) &&
                before[follow.move.to] == follow.before[follow.move.to] && answer.move.from != follow.move.to) {
                addHit(PvMotif.REMOVE_DEFENDER, actor, listOf(victim, follow.captured), i + 2)
            }
            val replyTakesMover = answer.captured == moved
            val decoyCapture = captureOf(steps, answer.move.to, i + 2, lookahead, actor.side)
                ?.takeIf { steps[it].captured?.square == moved.square }
            val decoyMate = matePayoff?.takeIf {
                answer.actor.kind == PieceKind.KING && Rules.inCheck(follow.after)
            }
            val decoyPayoff = decoyCapture ?: decoyMate
            if (replyTakesMover && decoyPayoff != null &&
                (matePayoff != null || answer.actor.kind.value > moved.kind.value)) {
                addHit(PvMotif.ATTRACTION, moved, listOfNotNull(PieceOn.at(answer.after, answer.move.to)), decoyPayoff)
            }
            if (!replyTakesMover && Rules.inCheck(after) && follow.captured != null &&
                answer.move.from in Board.availableAttackers(after, follow.move.to, answer.actor.side) &&
                answer.move.to !in Board.availableAttackers(follow.before, follow.move.to, answer.actor.side)) {
                addHit(PvMotif.DEFLECTION, moved, listOf(answer.actor, follow.captured), i + 2)
            }
            val sliderFrom = follow.move.from
            val rayBefore = Board.attacks(before, sliderFrom)
            val rayAfter = Board.attacks(follow.before, sliderFrom)
            val clearedByMover = move.from in rayBefore && move.from in rayAfter
            val clearedByRecapture = replyTakesMover && answer.move.from in rayBefore && answer.move.from in rayAfter
            if (follow.actor.kind in sliders && before[sliderFrom] == follow.before[sliderFrom] &&
                sliderFrom != move.to && follow.move.to !in rayBefore && follow.move.to in rayAfter &&
                (clearedByMover || clearedByRecapture) &&
                (follow.captured != null || Rules.inCheck(follow.after) && matePayoff != null)) {
                addHit(PvMotif.CLEARANCE, actor, listOf(follow.actor), matePayoff ?: (i + 2))
            }
            if (follow.captured != null && follow.actor.kind in sliders && victim != null &&
                before[sliderFrom] == follow.before[sliderFrom] &&
                (move.to in rayBefore || answer.move.from in rayBefore && answer.move.from in rayAfter) &&
                follow.move.to !in rayBefore && follow.move.to in rayAfter && replyTakesMover) {
                addHit(PvMotif.X_RAY, follow.actor, listOf(victim, follow.captured), i + 2)
            }
            if (follow.captured != null && before[follow.move.to] == follow.before[follow.move.to] &&
                answer.move.from != follow.move.to) {
                val cutOff = Board.availableAttackers(before, follow.move.to, answer.actor.side)
                    .firstOrNull { defender ->
                        before[defender]?.kind in sliders && before[defender] == follow.before[defender] &&
                            move.to in Board.attacks(before, defender) &&
                            follow.move.to !in Board.attacks(after, defender) &&
                            follow.move.to !in Board.attacks(follow.before, defender)
                    }
                if (cutOff != null && before[move.to] == null) {
                    addHit(PvMotif.INTERFERENCE, moved, listOfNotNull(PieceOn.at(before, cutOff), follow.captured), i + 2)
                }
            }
            val previous = steps.getOrNull(i - 1)
            if (previous?.captured != null && follow.captured != null && victim == null &&
                Rules.inCheck(after) && previous.move.to == follow.move.to && answer.move.from != follow.move.to &&
                before.legalMoves().any { it.to == previous.move.to }) {
                addHit(PvMotif.INTERMEZZO, moved, listOf(follow.captured), i + 2)
            }
        }
    }

    /** Follow a specific target through intervening moves, including promotion and en passant. */
    private fun captureOf(steps: List<PvStep>, start: Int, from: Int, through: Int, side: Side): Int? {
        var square = start
        for (i in from..through) {
            val step = steps[i]
            if (Board.captureSquare(step.before, step.move) == square) return i.takeIf { step.actor.side == side }
            if (step.move.from == square) square = step.move.to
            else if (step.actor.kind == PieceKind.KING && kotlin.math.abs(step.move.to - step.move.from) == 2) {
                val kingSide = step.move.to > step.move.from
                val rookFrom = step.move.from + if (kingSide) 3 else -4
                if (square == rookFrom) square = step.move.from + if (kingSide) 1 else -1
            }
        }
        return null
    }
}

internal fun PvWalk.toCause(role: Role): PvCauseFact? {
    val gain = observedNet.takeIf { it >= 2 && (settledNet ?: 0) >= it }
    val hit = hits.minWithOrNull(compareBy<PvHit> { it.motif == PvMotif.HANGING_PIECE }
        .thenBy { it.ply }
        .thenByDescending { steps[it.payoffPly - 1].captured?.kind?.value ?: 0 })
    // A material trace alone can describe the line, but does not verify why the move failed.
    if (mateInLine == null && (hit == null || gain == null)) return null
    return PvCauseFact(role, beneficiary, line, hit, mateInLine, gain.takeIf { mateInLine == null })
}
