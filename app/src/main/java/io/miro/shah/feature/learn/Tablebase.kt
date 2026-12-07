package io.miro.shah.feature.learn

import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.PieceKind
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side

/*
 * An exact endgame tablebase for the endings the S1 play-outs use, computed on the phone by retrograde analysis
 * (no data files): king + queen, rook or pawn against a lone king, with distance to mate. Two rooks against a lone
 * king is answered by the rules (every position is won unless it is stalemate or the lone king takes a rook).
 */

/** The result for the side to move: [wdl] is +1 win, 0 draw, -1 loss; [dtm] is plies to mate when known. */
data class TbResult(val wdl: Int, val dtm: Int? = null)

object Tablebase {

    /** Whether [pos] (and every position reachable from it) can be answered. */
    fun covers(pos: Position): Boolean {
        val (strong, weak) = material(pos)
        if (weak.isNotEmpty()) return false
        return strong.isEmpty() || (strong.size == 1 && strong[0] in SINGLE) || (strong.size == 2 && strong.all { it == PieceKind.ROOK })
    }

    /** The result of [pos], or null when [covers] is false. */
    fun probe(pos: Position): TbResult? {
        if (!covers(pos)) return null
        if (pos.legalMoves().isEmpty()) return TbResult(if (pos.inCheck) -1 else 0, if (pos.inCheck) 0 else null)
        val (strong, _) = material(pos)
        return when (strong.size) {
            0 -> TbResult(0)
            1 -> when (val kind = strong[0]) {
                PieceKind.KNIGHT, PieceKind.BISHOP -> TbResult(0)
                else -> table(kind).probe(pos)
            }
            // Two rooks: the lone king can only draw by stalemate (handled above). Whoever is to move, the rooks win.
            else -> TbResult(if (pos.squaresOf(pos.sideToMove).size > 1) 1 else -1)
        }
    }

    /** True when playing [move] keeps the side to move's result (a win stays a win, a draw stays a draw). */
    fun keeps(pos: Position, move: Move): Boolean? {
        val before = probe(pos) ?: return null
        val after = probe(pos.play(move)) ?: return null
        return -after.wdl >= before.wdl
    }

    /**
     * The tablebase's move: the quickest mate when winning, a drawing move when drawn, the longest resistance when
     * lost. Null when the game is over or the material is not covered. With two rooks (no distance known) null is
     * returned for the winning side and the lone king takes the move that keeps the most room.
     */
    fun bestMove(pos: Position): Move? {
        if (!covers(pos)) return null
        val moves = pos.legalMoves()
        if (moves.isEmpty()) return null
        val scored = moves.map { m -> val child = pos.play(m); m to (probe(child) ?: return null) }
        val (strong, _) = material(pos)
        if (strong.size == 2) {
            if (pos.squaresOf(pos.sideToMove).size > 1) return null
            // Take a rook when possible, otherwise stay as central and as mobile as possible.
            return moves.maxByOrNull { m ->
                val capture = if (pos[m.to] != null) 1000 else 0
                val file = m.to % 8
                val rank = m.to / 8
                capture + minOf(file, 7 - file) + minOf(rank, 7 - rank)
            }
        }
        // child results are for the opponent: -1 = we win.
        val winning = scored.filter { it.second.wdl < 0 }
        if (winning.isNotEmpty()) return winning.minByOrNull { it.second.dtm ?: Int.MAX_VALUE }!!.first
        val drawing = scored.filter { it.second.wdl == 0 }
        if (drawing.isNotEmpty()) return (drawing.firstOrNull { pos[it.first.to] != null } ?: drawing.first()).first
        return scored.maxByOrNull { it.second.dtm ?: 0 }!!.first
    }

    private val SINGLE = setOf(PieceKind.QUEEN, PieceKind.ROOK, PieceKind.PAWN, PieceKind.BISHOP, PieceKind.KNIGHT)

    /** The kinds (without kings) of the side with material, and of the other side. */
    private fun material(pos: Position): Pair<List<PieceKind>, List<PieceKind>> {
        fun of(side: Side) = pos.squaresOf(side).mapNotNull { pos[it]?.kind }.filter { it != PieceKind.KING }
        val w = of(Side.WHITE)
        val b = of(Side.BLACK)
        return if (b.size > w.size) b to w else w to b
    }

    private val tables = HashMap<PieceKind, KxkTable>()

    /** Builds the table on first use (a few hundred milliseconds); call it off the main thread. */
    @Synchronized
    internal fun table(kind: PieceKind): KxkTable = tables[kind] ?: KxkTable(
        kind,
        promotions = if (kind == PieceKind.PAWN) listOf(table(PieceKind.QUEEN), table(PieceKind.ROOK)) else emptyList(),
    ).also { tables[kind] = it }
}

/**
 * King + [kind] against king, from the point of view of a **white** strong side (a black strong side is mirrored).
 * Index = side (0 strong to move, 1 weak to move) × strong king × weak king × piece.
 * Values: 0 draw or illegal, n+1 = decided in n plies (strong to move: a win; weak to move: a loss).
 */
internal class KxkTable(private val kind: PieceKind, private val promotions: List<KxkTable>) {
    private val value = ByteArray(2 * 64 * 64 * 64)

    init {
        require(kind == PieceKind.QUEEN || kind == PieceKind.ROOK || kind == PieceKind.PAWN)
        build()
    }

    fun probe(pos: Position): TbResult {
        val strong = if (pos.squaresOf(Side.WHITE).size > 1) Side.WHITE else Side.BLACK
        fun flip(sq: Int) = if (strong == Side.WHITE) sq else sq xor 56
        val sk = flip(pos.kingSquare(strong))
        val wk = flip(pos.kingSquare(strong.opposite))
        val piece = flip(pos.squaresOf(strong, kind).single())
        val strongToMove = pos.sideToMove == strong
        val v = value[index(if (strongToMove) 0 else 1, sk, wk, piece)].toInt() and 0xff
        return if (v == 0) TbResult(0) else TbResult(if (strongToMove) 1 else -1, v - 1)
    }

    /** Plies to mate stored for a weak-to-move position, or null when it is not lost for the weak side. */
    private fun lossIn(sk: Int, wk: Int, piece: Int): Int? = (value[index(1, sk, wk, piece)].toInt() and 0xff).let { if (it == 0) null else it - 1 }

    private fun index(side: Int, sk: Int, wk: Int, piece: Int) = (((side * 64 + sk) * 64 + wk) * 64) + piece

    private fun adjacent(a: Int, b: Int) = kotlin.math.abs(a % 8 - b % 8) <= 1 && kotlin.math.abs(a / 8 - b / 8) <= 1

    /** Does the piece on [from] attack [target] when only [blocker] (the strong king) can stand in the way? */
    private fun attacks(from: Int, target: Int, blocker: Int): Boolean {
        if (from == target) return false
        val df = target % 8 - from % 8
        val dr = target / 8 - from / 8
        if (kind == PieceKind.PAWN) return dr == 1 && (df == 1 || df == -1)
        val straight = df == 0 || dr == 0
        val diagonal = kotlin.math.abs(df) == kotlin.math.abs(dr)
        if (!straight && !(diagonal && kind == PieceKind.QUEEN)) return false
        val step = Integer.signum(dr) * 8 + Integer.signum(df)
        var s = from + step
        while (s != target) {
            if (s == blocker) return false
            s += step
        }
        return true
    }

    private fun legal(side: Int, sk: Int, wk: Int, piece: Int): Boolean {
        if (sk == wk || sk == piece || wk == piece || adjacent(sk, wk)) return false
        if (kind == PieceKind.PAWN && (piece < 8 || piece >= 56)) return false
        // With the strong side to move the weak king cannot already be in check.
        return !(side == 0 && attacks(piece, wk, sk))
    }

    private fun kingSteps(sq: Int, action: (Int) -> Unit) {
        val f = sq % 8
        val r = sq / 8
        for (dr in -1..1) for (df in -1..1) {
            if (df == 0 && dr == 0) continue
            val nf = f + df
            val nr = r + dr
            if (nf in 0..7 && nr in 0..7) action(nr * 8 + nf)
        }
    }

    private fun build() {
        // Moves of the weak king that have not yet been shown to lose (a capture of the piece draws and never does).
        val open = ByteArray(64 * 64 * 64)
        val buckets = ArrayList<IntArrayList>()
        fun bucket(ply: Int): IntArrayList {
            while (buckets.size <= ply) buckets += IntArrayList()
            return buckets[ply]
        }
        for (sk in 0 until 64) for (wk in 0 until 64) for (piece in 0 until 64) {
            if (!legal(1, sk, wk, piece)) continue
            var moves = 0
            kingSteps(wk) { to ->
                if (to != sk && !adjacent(to, sk) && (to == piece || !attacks(piece, to, sk))) moves++
            }
            open[((sk * 64 + wk) * 64) + piece] = moves.toByte()
            if (moves == 0 && attacks(piece, wk, sk)) {
                value[index(1, sk, wk, piece)] = 1
                bucket(0).add(index(1, sk, wk, piece))
            }
        }
        // Promotions leave this table: a promotion into a lost position for the weak side wins one ply later.
        val seeds = ArrayList<Pair<Int, Int>>()
        if (kind == PieceKind.PAWN) {
            for (sk in 0 until 64) for (wk in 0 until 64) for (piece in 48 until 56) {
                val to = piece + 8
                if (!legal(0, sk, wk, piece) || to == sk || to == wk) continue
                val best = promotions.mapNotNull { it.lossIn(sk, wk, to) }.minOrNull() ?: continue
                seeds += index(0, sk, wk, piece) to best + 1
            }
        }
        seeds.forEach { (i, ply) -> bucket(ply).add(i) }
        val expanded = java.util.BitSet(64 * 64 * 64)
        var ply = 0
        while (ply < buckets.size) {
            val list = buckets[ply]
            var n = 0
            while (n < list.size) {
                val i = list[n++]
                val side = i / (64 * 64 * 64)
                val sk = i / (64 * 64) % 64
                val wk = i / 64 % 64
                val piece = i % 64
                if (side == 0) {
                    // A win found below or a promotion seed; the same position may be listed by both.
                    if (expanded.get(i)) continue
                    expanded.set(i)
                    if (value[i].toInt() == 0) value[i] = (ply + 1).toByte()
                    // Weak-to-move predecessors: the weak king stepped to wk.
                    kingSteps(wk) { from ->
                        if (!legal(1, sk, from, piece)) return@kingSteps
                        val k = ((sk * 64 + from) * 64) + piece
                        val left = (open[k].toInt() and 0xff) - 1
                        if (left < 0) return@kingSteps
                        open[k] = left.toByte()
                        val p = index(1, sk, from, piece)
                        if (left == 0 && value[p].toInt() == 0) {
                            value[p] = (ply + 2).toByte()
                            bucket(ply + 1).add(p)
                        }
                    }
                } else {
                    // Strong-to-move predecessors: the strong side moved its king or its piece.
                    fun win(psk: Int, pPiece: Int) {
                        if (!legal(0, psk, wk, pPiece)) return
                        val p = index(0, psk, wk, pPiece)
                        if (value[p].toInt() == 0) {
                            value[p] = (ply + 2).toByte()
                            bucket(ply + 1).add(p)
                        }
                    }
                    kingSteps(sk) { from -> if (from != piece && from != wk) win(from, piece) }
                    if (kind == PieceKind.PAWN) {
                        val one = piece - 8
                        if (one >= 8 && one != sk && one != wk) {
                            win(sk, one)
                            val two = piece - 16
                            if (piece / 8 == 3 && two != sk && two != wk) win(sk, two)
                        }
                    } else {
                        val f = piece % 8
                        val r = piece / 8
                        for (d in directions) {
                            var nf = f + d[0]
                            var nr = r + d[1]
                            while (nf in 0..7 && nr in 0..7) {
                                val from = nr * 8 + nf
                                if (from == sk || from == wk) break
                                win(sk, from)
                                nf += d[0]
                                nr += d[1]
                            }
                        }
                    }
                }
            }
            ply++
        }
    }

    private val directions: List<IntArray>
        get() = if (kind == PieceKind.ROOK) ROOK else QUEEN

    /** The largest distance to mate in the table, in moves of the winning side (a well-known number per ending). */
    internal fun longestMate(): Int {
        var max = 0
        for (i in 0 until 64 * 64 * 64) max = maxOf(max, value[i].toInt() and 0xff)
        return max / 2
    }

    private class IntArrayList {
        private var data = IntArray(64)
        var size = 0
            private set
        fun add(v: Int) {
            if (size == data.size) data = data.copyOf(size * 2)
            data[size++] = v
        }
        operator fun get(i: Int) = data[i]
    }

    private companion object {
        val ROOK = listOf(intArrayOf(1, 0), intArrayOf(-1, 0), intArrayOf(0, 1), intArrayOf(0, -1))
        val QUEEN = ROOK + listOf(intArrayOf(1, 1), intArrayOf(1, -1), intArrayOf(-1, 1), intArrayOf(-1, -1))
    }
}
