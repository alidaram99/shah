package io.miro.shah.core.analysis

import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.PieceKind
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Rules
import io.miro.shah.core.chess.Squares

/**
 * Exact short-mate proof, ported from chesskey Build 58 `analysis/ShortMate.kt` (ShortMateSearch): a mate in N
 * is reported only when **every** defence allows the mate. A node budget bounds the work; an exhausted search
 * proves nothing and returns null.
 */
class MateSearch(private var budget: Int = 30_000) {
    val exhausted get() = budget <= 0

    private fun play(board: Position, move: Move): Position? {
        if (budget <= 0) return null
        budget--
        return Rules.play(board, move)
    }

    /** Moves giving check first, then captures, then the rest: mates are usually found early. */
    private fun ordered(board: Position, preferred: Move?): List<Move> {
        val legal = board.legalMoves()
        val king = board.kingSquare(board.sideToMove.opposite)
        val scored = legal.sortedByDescending { m ->
            val p = board[m.from]!!
            val reachesKingZone = kotlin.math.abs(Squares.file(m.to) - Squares.file(king)) <= 2 &&
                kotlin.math.abs(Squares.rank(m.to) - Squares.rank(king)) <= 2
            (if (Board.isCapture(board, m)) 2 else 0) + (if (reachesKingZone) 3 else 0) + (if (p.kind == PieceKind.QUEEN) 1 else 0)
        }
        return if (preferred != null && preferred in legal) listOf(preferred) + (scored - preferred) else scored
    }

    /** A forced mate in at most [distance] (1 or 2) moves for the side to move, as a line; null if none is proven. */
    fun win(board: Position, distance: Int, preferred: Move? = null): List<Move>? {
        for (move in ordered(board, preferred)) {
            val child = play(board, move) ?: return null
            val checking = Rules.inCheck(child)
            if (distance == 1 && !checking) continue
            val replies = child.legalMoves()
            if (replies.isEmpty()) {
                if (checking) return listOf(move)
                continue
            }
            if (distance == 1) continue
            var example: List<Move>? = null
            for (defence in replies) {
                val defended = play(child, defence) ?: return null
                val mate = win(defended, 1, null)
                if (mate == null) { example = null; break }
                // Show the longest-resisting defence, i.e. prefer one that is not itself a blunder into mate-in-1 only.
                if (example == null) example = listOf(move, defence) + mate
            }
            if (example != null) return example
        }
        return null
    }

    companion object {
        fun mateInOne(board: Position): List<Move>? = MateSearch().win(board, 1)

        /** The shortest proven mate (1 or 2 moves) for the side to move: (distance, line). */
        fun shortest(board: Position, maxDistance: Int = 2): Pair<Int, List<Move>>? {
            mateInOne(board)?.let { return 1 to it }
            if (maxDistance < 2) return null
            val s = MateSearch()
            val line = s.win(board, 2) ?: return null
            return (line.size + 1) / 2 to line
        }
    }
}

/** A material gain proven against every defence: [line] = first move, worst defence, then the best captures. */
data class ForcedGain(val first: Move, val line: List<Move>, val gain: Int, val mateIn: Int? = null)

/**
 * Verifies two-move tactics on the board: play a candidate, try **every** legal defence, then let the attacker
 * take what is available (capture search with a one-step threat check, [Board.settle]). The candidate's gain is
 * the minimum over all defences, so a reported gain cannot be escaped within this horizon. Mates are found by
 * [MateSearch] separately. Engine lines, when present, endorse or veto what this finds (see [Detectors]).
 */
object TacticSearch {
    /** Forcing first moves: captures, promotions, checks, and moves that create a new attack on a valuable or loose piece. */
    fun candidates(pos: Position): List<Move> {
        val side = pos.sideToMove
        val sliders = pos.squaresOf(side).filter { pos[it]!!.kind in setOf(PieceKind.BISHOP, PieceKind.ROOK, PieceKind.QUEEN) }
        return pos.legalMoves().filter { m ->
            if (Board.isCapture(pos, m) || m.promotion != null) return@filter true
            val child = Rules.play(pos, m)
            if (Rules.inCheck(child)) return@filter true
            val mover = child[m.to]!!
            val before = Board.attacks(pos, m.from).toSet()
            val newTargets = Board.attacks(child, m.to).filter { t ->
                val q = child[t]
                q != null && q.side != side && q.kind != PieceKind.KING && t !in before &&
                    (q.kind.value > mover.kind.value || Board.availableAttackers(child, t, q.side).isEmpty())
            }
            if (newTargets.isNotEmpty()) return@filter true
            sliders.any { s ->
                s != m.from && m.from in Board.attacks(pos, s) && (Board.attacks(child, s) - Board.attacks(pos, s).toSet()).any { t ->
                    child[t]?.let { it.side != side && it.kind.value >= 3 } == true
                }
            }
        }
    }

    /** The guaranteed material change (pawns, mover's view) after [first], or null if it falls below [minGain]. */
    fun evaluate(pos: Position, first: Move, minGain: Int = 2): ForcedGain? {
        val side = pos.sideToMove
        val base = Board.material(pos, side)
        val child = Rules.play(pos, first)
        val replies = child.legalMoves()
        if (replies.isEmpty()) return if (Rules.inCheck(child)) ForcedGain(first, listOf(first), Board.MATE, 1) else null
        val ordered = replies.sortedByDescending { r -> (Board.captured(child, r)?.kind?.value ?: 0) * 2 + if (child[r.from]?.kind == PieceKind.KING) 1 else 0 }
        var worst = Int.MAX_VALUE
        var worstLine: List<Move> = emptyList()
        for (r in ordered) {
            val after = Rules.play(child, r)
            val settled = Board.settle(after)
            val value = if (settled.score <= -Board.MATE) -Board.MATE else settled.score - base
            if (value < worst) {
                worst = value
                worstLine = listOf(first, r) + settled.moves
            }
            if (worst < minGain) return null
        }
        return ForcedGain(first, worstLine, worst.coerceAtMost(Board.MATE))
    }

    /** The best proven gain for the side to move, among [only] (default: forcing candidates). */
    fun best(pos: Position, minGain: Int = 2, only: Collection<Move>? = null): ForcedGain? {
        var best: ForcedGain? = null
        for (m in only ?: candidates(pos)) {
            val g = evaluate(pos, m, maxOf(minGain, best?.gain ?: minGain)) ?: continue
            if (best == null || g.gain > best.gain) best = g
        }
        return best
    }
}

/** Names the pattern behind a proven tactic. */
object Motifs {
    data class Named(val motif: Motif, val attacker: PieceOn?, val targets: List<PieceOn>)

    fun name(pos: Position, line: List<Move>, mateIn: Int?): Named {
        val first = line.first()
        val child = Rules.play(pos, first)
        val side = pos.sideToMove
        val mover = PieceOn.at(child, first.to)
        if (mateIn != null) {
            var end = pos
            for (m in line) end = Rules.play(end, m)
            val motif = if (backRankMate(end)) Motif.BACK_RANK_MATE else if (mateIn == 1) Motif.MATE_IN_1 else Motif.MATE_IN_2
            return Named(motif, mover, listOfNotNull(PieceOn.at(end, end.kingSquare(end.sideToMove))))
        }
        val reply = line.getOrNull(1)
        val follow = line.getOrNull(2)
        val afterReply = reply?.let { Rules.play(child, it) }
        // The square the follow-up wins on, traced back through a piece that fled (e.g. the queen escaping a fork).
        val wonSquare = follow?.to
        fun won(sq: Int) = wonSquare != null && (wonSquare == sq || reply != null && reply.from == sq && wonSquare == reply.to)

        val fork = Board.forkTargets(child, first.to)
        if (fork.size >= 2 && follow != null && fork.any { won(it) }) {
            return Named(Motif.FORK, mover, fork.mapNotNull { PieceOn.at(child, it) })
        }
        for (line2 in rays(child, first.to)) {
            val (front, back) = line2
            val fp = child[front]!!; val bp = child[back]!!
            if ((fp.kind == PieceKind.KING || fp.kind.value > bp.kind.value) && won(back) && fp.kind.value >= 5) {
                return Named(Motif.SKEWER, mover, listOfNotNull(PieceOn.at(child, front), PieceOn.at(child, back)))
            }
            if ((bp.kind == PieceKind.KING || bp.kind.value > fp.kind.value) && (won(front) || won(back))) {
                return Named(Motif.PIN, mover, listOfNotNull(PieceOn.at(child, front), PieceOn.at(child, back)))
            }
        }
        for (s in child.squaresOf(side)) {
            if (s == first.to || child[s]!!.kind !in setOf(PieceKind.BISHOP, PieceKind.ROOK, PieceKind.QUEEN)) continue
            if (first.from !in Board.attacks(pos, s)) continue
            val gained = Board.attacks(child, s) - Board.attacks(pos, s).toSet()
            val target = gained.firstOrNull { t -> child[t]?.let { it.side != side && (it.kind == PieceKind.KING || it.kind.value >= 3) } == true }
                ?: continue
            if (won(target) || child[target]!!.kind == PieceKind.KING) {
                return Named(Motif.DISCOVERED_ATTACK, PieceOn.at(child, s), listOfNotNull(PieceOn.at(child, target)))
            }
        }
        if (follow != null && afterReply != null) {
            val victimSq = follow.to
            val victim = afterReply[victimSq]
            val origin = if (reply.to == victimSq) reply.from else victimSq
            // A piece that cannot move because it is pinned is a pin, not a trapped piece.
            val pin = if (victim != null && victim.kind.value >= 3) pinnedBy(child, origin) else null
            if (pin != null) {
                return Named(Motif.PIN, PieceOn.at(child, pin.first), listOfNotNull(PieceOn.at(child, origin), PieceOn.at(child, pin.second)))
            }
            if (victim != null && victim.kind.value >= 3 && victim.kind != PieceKind.KING && trapped(child, origin)) {
                return Named(Motif.TRAPPED_PIECE, PieceOn.at(afterReply, follow.from), listOfNotNull(PieceOn.of(victim, victimSq)))
            }
        }
        if (Board.isCapture(pos, first) && Board.hanging(pos, first.to)) {
            return Named(Motif.HANGING_PIECE, PieceOn.at(pos, first.from), listOfNotNull(PieceOn.at(pos, first.to)))
        }
        return Named(Motif.WINS_MATERIAL, mover, capturedAlong(pos, line))
    }

    /** Opponent pieces the side to move captures along [line] (as they stood when taken). */
    private fun capturedAlong(pos: Position, line: List<Move>): List<PieceOn> {
        val side = pos.sideToMove
        var p = pos
        val out = ArrayList<PieceOn>()
        for (m in line) {
            if (p.sideToMove == side) {
                Board.captureSquare(p, m)?.let { PieceOn.at(p, it) }?.let(out::add)
            }
            p = Rules.play(p, m)
        }
        return out
    }

    /** (pinner, behind) when the piece on [sq] is pinned by a slider of the other side to its king or a costlier piece. */
    internal fun pinnedBy(pos: Position, sq: Int): Pair<Int, Int>? {
        val victim = pos[sq] ?: return null
        for (s in pos.squaresOf(victim.side.opposite)) {
            for ((front, back) in rays(pos, s)) {
                if (front != sq) continue
                val b = pos[back]!!
                if (b.kind == PieceKind.KING || b.kind.value > victim.kind.value) return s to back
            }
        }
        return null
    }

    /** (front, back) enemy pairs on the lines of the slider on [sq]. */
    internal fun rays(pos: Position, sq: Int): List<Pair<Int, Int>> {
        val p = pos[sq] ?: return emptyList()
        val dirs = when (p.kind) {
            PieceKind.BISHOP -> Board.bishopDirs
            PieceKind.ROOK -> Board.rookDirs
            PieceKind.QUEEN -> Board.rookDirs + Board.bishopDirs
            else -> return emptyList()
        }
        return dirs.mapNotNull { (df, dr) ->
            val seen = ArrayList<Int>()
            var f = Squares.file(sq) + df; var r = Squares.rank(sq) + dr
            while (f in 0..7 && r in 0..7 && seen.size < 2) {
                val t = Squares.of(f, r)
                if (pos[t] != null) { if (pos[t]!!.side == p.side) break; seen += t }
                f += df; r += dr
            }
            if (seen.size == 2) seen[0] to seen[1] else null
        }
    }

    /**
     * A piece of the side to move (worth ≥ 3) is trapped when it is attacked and can be won where it stands, and
     * every legal move it has also lands where it can be won.
     */
    fun trapped(pos: Position, sq: Int): Boolean {
        val p = pos[sq] ?: return false
        if (p.side != pos.sideToMove || p.kind == PieceKind.KING || p.kind.value < 3) return false
        if (!Board.hanging(pos, sq)) return false
        return pos.legalMoves().filter { it.from == sq }.all { m ->
            val after = Rules.play(pos, m)
            Board.captured(pos, m)?.let { it.kind.value >= p.kind.value } != true && Board.hanging(after, m.to)
        }
    }

    /**
     * Back-rank mate: the mated king stands on its first rank, a rook or queen gives check along that rank, and
     * the squares in front of the king are blocked by its own pieces (or covered), with at least one own pawn.
     */
    fun backRankMate(pos: Position): Boolean {
        if (!pos.isCheckmate) return false
        val side = pos.sideToMove
        val king = pos.kingSquare(side)
        val home = if (side == io.miro.shah.core.chess.Side.WHITE) 0 else 7
        if (Squares.rank(king) != home) return false
        val checkers = Board.attackers(pos, king, side.opposite)
        if (checkers.none { Squares.rank(it) == home && pos[it]!!.kind in setOf(PieceKind.ROOK, PieceKind.QUEEN) }) return false
        val forward = home + if (side == io.miro.shah.core.chess.Side.WHITE) 1 else -1
        val front = ((Squares.file(king) - 1)..(Squares.file(king) + 1)).filter { it in 0..7 }.map { Squares.of(it, forward) }
        val ownPawn = front.any { pos[it]?.let { p -> p.side == side && p.kind == PieceKind.PAWN } == true }
        return ownPawn && front.all { pos[it]?.side == side || Rules.isAttacked(pos, it, side.opposite) }
    }
}
