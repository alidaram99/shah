package io.miro.shah.core.engine.uci

import io.miro.shah.core.engine.Bound
import io.miro.shah.core.engine.PvLine
import io.miro.shah.core.engine.Score
import io.miro.shah.core.engine.Side
import io.miro.shah.core.engine.Wdl

/** A parsed `bestmove` line. [move] is null for `bestmove (none)` (no legal move). */
data class UciBestMove(val move: String?, val ponder: String?)

/** Pure UCI output parsing. Scores are converted from the side to move to White's point of view. */
object UciParser {
    private val WS = Regex("\\s+")
    private val MOVE = Regex("[a-h][1-8][a-h][1-8][qrbn]?")

    /**
     * Parses an `info` line that carries a score into a [PvLine] (White's view), or null for any other line
     * (`info string`, `info currmove`, `info depth N` without a score, …). Mate/stalemate lines
     * (`info depth 0 score mate 0` / `score cp 0`) are returned with an empty move list.
     */
    fun parseInfo(line: String, sideToMove: Side): PvLine? {
        val t = line.trim().split(WS)
        if (t.isEmpty() || t[0] != "info") return null
        if (t.getOrNull(1) == "string") return null
        var depth: Int? = null
        var selDepth = 0
        var rank = 1
        var nodes = 0L
        var time = 0L
        var score: Score? = null
        var bound = Bound.EXACT
        var wdl: Wdl? = null
        var pv: List<String> = emptyList()
        var i = 1
        while (i < t.size) {
            when (t[i]) {
                "depth" -> { depth = t.getOrNull(i + 1)?.toIntOrNull(); i += 2 }
                "seldepth" -> { selDepth = t.getOrNull(i + 1)?.toIntOrNull() ?: 0; i += 2 }
                "multipv" -> { rank = t.getOrNull(i + 1)?.toIntOrNull() ?: 1; i += 2 }
                "nodes" -> { nodes = t.getOrNull(i + 1)?.toLongOrNull() ?: 0; i += 2 }
                "time" -> { time = t.getOrNull(i + 1)?.toLongOrNull() ?: 0; i += 2 }
                "score" -> {
                    val value = t.getOrNull(i + 2)?.toIntOrNull()
                    score = when (t.getOrNull(i + 1)) {
                        "cp" -> value?.let { Score.Cp(if (sideToMove == Side.WHITE) it else -it) }
                        "mate" -> value?.let { mateScore(it, sideToMove) }
                        else -> null
                    }
                    i += 3
                    when (t.getOrNull(i)) {
                        "lowerbound" -> { bound = Bound.LOWER; i++ }
                        "upperbound" -> { bound = Bound.UPPER; i++ }
                    }
                }
                "wdl" -> {
                    val w = t.getOrNull(i + 1)?.toIntOrNull()
                    val d = t.getOrNull(i + 2)?.toIntOrNull()
                    val l = t.getOrNull(i + 3)?.toIntOrNull()
                    if (w != null && d != null && l != null) {
                        wdl = if (sideToMove == Side.WHITE) Wdl(w, d, l) else Wdl(l, d, w)
                    }
                    i += 4
                }
                "pv" -> { pv = t.subList(i + 1, t.size).takeWhile { MOVE.matches(it) }; i = t.size }
                // Tokens with one value we do not keep.
                "nps", "hashfull", "tbhits", "cpuload", "currmovenumber", "currmove", "refutation", "sbhits" -> i += 2
                else -> i++
            }
        }
        val s = score ?: return null
        val d = depth ?: return null
        if (pv.isEmpty() && d > 0) return null
        // Bounds flip with the point of view: a lower bound for Black is an upper bound for White.
        if (sideToMove == Side.BLACK) bound = when (bound) { Bound.LOWER -> Bound.UPPER; Bound.UPPER -> Bound.LOWER; Bound.EXACT -> Bound.EXACT }
        return PvLine(rank = rank, score = s, bound = bound, depth = d, selDepth = selDepth, nodes = nodes,
            timeMs = time, moves = pv, wdl = wdl)
    }

    /** UCI `mate N` is from the side to move: N > 0 the mover mates, N < 0 (or 0 = already mated) the mover is mated. */
    internal fun mateScore(n: Int, sideToMove: Side): Score.Mate =
        if (n > 0) Score.Mate(n, sideToMove) else Score.Mate(-n, sideToMove.opposite)

    /** Parses `bestmove <move> [ponder <move>]`, or null if [line] is not a bestmove line. */
    fun parseBestMove(line: String): UciBestMove? {
        val t = line.trim().split(WS)
        if (t.isEmpty() || t[0] != "bestmove") return null
        val move = t.getOrNull(1)?.takeIf { MOVE.matches(it) }
        val ponder = if (t.getOrNull(2) == "ponder") t.getOrNull(3)?.takeIf { MOVE.matches(it) } else null
        return UciBestMove(move, ponder)
    }

    /** The value of `id name …`, or null. */
    fun parseIdName(line: String): String? =
        if (line.startsWith("id name ")) line.removePrefix("id name ").trim() else null
}
