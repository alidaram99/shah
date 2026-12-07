package io.miro.shah.core.analysis

import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.Piece
import io.miro.shah.core.chess.PieceKind
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Rules
import io.miro.shah.core.chess.Side
import io.miro.shah.core.chess.Squares

/**
 * Board facts computed from the exact position (no engine). Ported from chesskey Build 58 `analysis/Tactics.kt`
 * and extended with a capture-only material search used to *verify* tactics.
 */
object Board {
    private val knight = listOf(1 to 2, 2 to 1, 2 to -1, 1 to -2, -1 to -2, -2 to -1, -2 to 1, -1 to 2)
    private val king = listOf(1 to 0, 1 to 1, 0 to 1, -1 to 1, -1 to 0, -1 to -1, 0 to -1, 1 to -1)
    val rookDirs = listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)
    val bishopDirs = listOf(1 to 1, 1 to -1, -1 to 1, -1 to -1)

    fun value(kind: PieceKind): Int = kind.value

    /** Squares the piece on [sq] attacks (pseudo-legal, pins ignored). */
    fun attacks(pos: Position, sq: Int): List<Int> {
        val p = pos[sq] ?: return emptyList()
        val f = Squares.file(sq); val r = Squares.rank(sq)
        fun at(df: Int, dr: Int): Int? { val nf = f + df; val nr = r + dr; return if (nf in 0..7 && nr in 0..7) Squares.of(nf, nr) else null }
        fun slide(dirs: List<Pair<Int, Int>>): List<Int> = dirs.flatMap { (df, dr) ->
            val out = ArrayList<Int>()
            var k = 1
            while (true) { val t = at(df * k, dr * k) ?: break; out += t; if (pos[t] != null) break; k++ }
            out
        }
        return when (p.kind) {
            PieceKind.PAWN -> { val d = if (p.side == Side.WHITE) 1 else -1; listOfNotNull(at(-1, d), at(1, d)) }
            PieceKind.KNIGHT -> knight.mapNotNull { (a, b) -> at(a, b) }
            PieceKind.KING -> king.mapNotNull { (a, b) -> at(a, b) }
            PieceKind.BISHOP -> slide(bishopDirs)
            PieceKind.ROOK -> slide(rookDirs)
            PieceKind.QUEEN -> slide(rookDirs + bishopDirs)
        }
    }

    /** Squares of [by]'s pieces attacking [sq]. */
    fun attackers(pos: Position, sq: Int, by: Side): List<Int> =
        (0 until 64).filter { pos[it]?.side == by && sq in attacks(pos, it) }

    /** Attackers that could actually move to [sq] without exposing their king. */
    fun availableAttackers(pos: Position, sq: Int, by: Side): List<Int> =
        attackers(pos, sq, by).filter { Rules.canReachUnderPin(pos, it, sq) }

    /**
     * A piece on [sq] the opponent can win: attacked and undefended, or attacked by a cheaper piece.
     * Kings are never reported.
     */
    fun hanging(pos: Position, sq: Int): Boolean {
        val p = pos[sq] ?: return false
        if (p.kind == PieceKind.KING) return false
        val enemy = availableAttackers(pos, sq, p.side.opposite)
        if (enemy.isEmpty()) return false
        val defended = attackers(pos, sq, p.side).any { Rules.defendsUnderPin(pos, it, sq) }
        val cheapest = enemy.minOf { pos[it]!!.kind.value }
        return !defended || cheapest < p.kind.value
    }

    fun hangingPieces(pos: Position, side: Side): List<Int> =
        (0 until 64).filter { pos[it]?.side == side && pos[it]!!.kind != PieceKind.PAWN && hanging(pos, it) }

    /** Material balance from [side]'s point of view, in pawn units (kings excluded). */
    fun material(pos: Position, side: Side): Int {
        var white = 0
        for (sq in 0 until 64) {
            val p = pos[sq] ?: continue
            if (p.kind == PieceKind.KING) continue
            white += if (p.side == Side.WHITE) p.kind.value else -p.kind.value
        }
        return if (side == Side.WHITE) white else -white
    }

    /** Captured piece's actual square for a legal move, including en passant. */
    fun captureSquare(pos: Position, move: Move): Int? {
        val mover = pos[move.from] ?: return null
        if (pos[move.to] != null) return move.to
        return (move.to + if (mover.side == Side.WHITE) -8 else 8).takeIf {
            mover.kind == PieceKind.PAWN && move.to == pos.epSquare &&
                Squares.file(move.from) != Squares.file(move.to)
        }
    }

    fun isCapture(pos: Position, m: Move): Boolean = captureSquare(pos, m) != null

    fun captured(pos: Position, m: Move): Piece? = captureSquare(pos, m)?.let { pos[it] }

    /** Enemy pieces worth at least a knight (or the king) that the piece on [sq] attacks and could win. */
    fun forkTargets(pos: Position, sq: Int): List<Int> {
        val p = pos[sq] ?: return emptyList()
        return attacks(pos, sq).filter { t ->
            val q = pos[t]
            q != null && q.side != p.side && (q.kind == PieceKind.KING || q.kind.value >= 3) &&
                (q.kind == PieceKind.KING || Rules.canReachUnderPin(pos, sq, t) &&
                    (q.kind.value > p.kind.value || availableAttackers(pos, t, q.side).isEmpty()))
        }
    }

    /** Non-pawn, non-king pieces on the board (both sides). */
    fun pieceCount(pos: Position): Int =
        (0 until 64).count { pos[it]?.let { p -> p.kind != PieceKind.PAWN && p.kind != PieceKind.KING } == true }

    /** Minor and major pieces of [side] still on their home rank. */
    fun homeRank(pos: Position, side: Side): Int {
        val rank = if (side == Side.WHITE) 0 else 7
        return (0..7).count { pos[Squares.of(it, rank)]?.let { p -> p.side == side && p.kind != PieceKind.PAWN && p.kind != PieceKind.KING } == true }
    }

    // ------------------------------------------------------------------ capture search (verification)

    const val MATE = 1000

    /**
     * Legal captures and promotions for the side to move, generated without the full move generator
     * (including en passant). Ordered most valuable victim first.
     */
    fun captures(pos: Position): List<Move> {
        val side = pos.sideToMove
        val out = ArrayList<Move>()
        for (from in 0 until 64) {
            val p = pos[from] ?: continue
            if (p.side != side) continue
            val lastRank = if (side == Side.WHITE) 7 else 0
            for (to in attacks(pos, from)) {
                val t = pos[to]
                if (t == null) {
                    if (p.kind == PieceKind.PAWN && to == pos.epSquare) {
                        val ep = Move(from, to)
                        if (pos.isLegal(ep)) out += ep
                    }
                    continue
                }
                if (t.side == side || t.kind == PieceKind.KING) continue
                if (!Rules.canReachUnderPin(pos, from, to)) continue
                out += Move(from, to, if (p.kind == PieceKind.PAWN && Squares.rank(to) == lastRank) PieceKind.QUEEN else null)
            }
            if (p.kind == PieceKind.PAWN) {
                val ahead = from + if (side == Side.WHITE) 8 else -8
                if (ahead in 0..63 && Squares.rank(ahead) == lastRank && pos[ahead] == null && Rules.canReachUnderPin(pos, from, ahead)) {
                    out += Move(from, ahead, PieceKind.QUEEN)
                }
            }
        }
        return out.sortedByDescending { (pos[it.to]?.kind?.value ?: 0) * 10 - pos[it.from]!!.kind.value + if (it.promotion != null) 80 else 0 }
    }

    /** Result of [quiesce]: material for the side to move and the capture sequence that reaches it. */
    data class Line(val score: Int, val moves: List<Move>)

    /**
     * Capture-only negamax with stand-pat: the material (side to move's view) after the best capture sequence.
     * When in check, every legal evasion is searched and checkmate scores [MATE]. Depth-limited.
     */
    fun quiesce(pos: Position, depth: Int = 6, alphaIn: Int = -MATE - 1, beta: Int = MATE + 1): Line {
        val inCheck = Rules.inCheck(pos)
        if (inCheck) {
            val legal = pos.legalMoves()
            if (legal.isEmpty()) return Line(-MATE, emptyList())
            if (depth <= 0) return Line(material(pos, pos.sideToMove), emptyList())
            var alpha = alphaIn
            var best = Line(-MATE - 1, emptyList())
            for (m in legal) {
                val child = Rules.play(pos, m)
                val r = quiesce(child, depth - 1, -beta, -alpha)
                val s = -r.score
                if (s > best.score) best = Line(s, listOf(m) + r.moves)
                if (s > alpha) alpha = s
                if (alpha >= beta) break
            }
            return best
        }
        val stand = material(pos, pos.sideToMove)
        if (depth <= 0 || stand >= beta) return Line(stand, emptyList())
        var alpha = maxOf(alphaIn, stand)
        var best = Line(stand, emptyList())
        for (m in captures(pos)) {
            val child = Rules.play(pos, m)
            val r = quiesce(child, depth - 1, -beta, -alpha)
            val s = -r.score
            if (s > best.score) best = Line(s, listOf(m) + r.moves)
            if (s > alpha) alpha = s
            if (alpha >= beta) break
        }
        return best
    }

    /**
     * Material the side to move keeps after the best captures, also charging what the opponent could take next
     * if the side to move simply stood still (a one-step threat check, so a counter-attacked piece is not counted
     * as already won).
     */
    fun settle(pos: Position): Line {
        val q = quiesce(pos)
        if (q.score <= -MATE || q.moves.isNotEmpty()) return q
        val passed = Rules.nullMove(pos) ?: return q
        val threat = quiesce(passed)
        val stand = material(pos, pos.sideToMove)
        val loss = (threat.score - material(passed, passed.sideToMove)).coerceAtLeast(0)
        return Line(stand - loss, emptyList())
    }
}
