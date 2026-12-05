package io.miro.shah.core.analysis

import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Rules
import io.miro.shah.core.chess.Side
import kotlinx.serialization.Serializable

/**
 * An engine score, always from **White's** point of view (UCI engines report the side to move's view;
 * convert with [Score.fromSideToMove]). A mate score counts moves (not plies): `Mate(3)` = White mates in 3,
 * `Mate(-2)` = Black mates in 2.
 */
@Serializable
sealed interface Score {
    @Serializable data class Cp(val white: Int) : Score
    @Serializable data class Mate(val white: Int) : Score {
        init { require(white != 0) { "Mate distance must be non-zero; use a terminal position for mate on the board" } }
    }

    /** Positive when good for [side]: centipawns, or ±(100000 - distance) for mates. */
    fun forSide(side: Side): Int {
        val w = when (this) {
            is Cp -> white
            is Mate -> if (white > 0) 100_000 - white else -100_000 - white
        }
        return if (side == Side.WHITE) w else -w
    }

    /** The side that is mating, or null for a centipawn score. */
    val mating: Side? get() = (this as? Mate)?.let { if (it.white > 0) Side.WHITE else Side.BLACK }

    companion object {
        /** Converts a UCI `score cp X` / `score mate Y` given for the side to move of the searched position. */
        fun fromSideToMove(sideToMove: Side, cp: Int? = null, mate: Int? = null): Score {
            val sign = if (sideToMove == Side.WHITE) 1 else -1
            return when {
                // "mate 0": the side to move is already mated. Keep the sign; the analyzer reads mate from the board.
                mate == 0 -> Mate(-sign)
                mate != null -> Mate(mate * sign)
                cp != null -> Cp(cp * sign)
                else -> throw IllegalArgumentException("cp or mate required")
            }
        }
    }
}

@Serializable
enum class Bound { EXACT, LOWER, UPPER }

/** One principal variation. [multiPv] is 1 for the engine's best line. [pv] is UCI from the searched position. */
@Serializable
data class PvLine(
    val multiPv: Int,
    val score: Score,
    val pv: List<String>,
    val depth: Int,
    val bound: Bound = Bound.EXACT,
) {
    val firstMove: String? get() = pv.firstOrNull()
}

/**
 * Engine output for one position: MultiPV lines ordered best first. This is the only way evaluations enter
 * the analysis (hard rule 1: every evaluation comes from the engine). `:core:engine` produces it.
 */
@Serializable
data class EngineEval(val fen: String, val lines: List<PvLine>) {
    val best: PvLine? get() = lines.firstOrNull()
    val depth: Int get() = lines.maxOfOrNull { it.depth } ?: 0

    fun lineFor(uci: String): PvLine? = lines.firstOrNull { it.firstMove == uci }

    /**
     * The same evaluation with every PV cut at its first illegal move and lines without a legal first move
     * dropped, so nothing illegal can reach a user. Also renumbers [PvLine.multiPv] in order.
     */
    fun sanitized(position: Position): EngineEval {
        val kept = lines.mapNotNull { line ->
            var pos = position
            val legal = ArrayList<String>()
            for (u in line.pv) {
                val m = Move.parse(u) ?: break
                if (!pos.isLegal(m)) break
                legal += u
                pos = Rules.play(pos, m)
            }
            if (legal.isEmpty()) null else line.copy(pv = legal)
        }.distinctBy { it.firstMove }
        return copy(fen = position.fen, lines = kept.mapIndexed { i, l -> l.copy(multiPv = i + 1) })
    }
}

/** Search limits for one request. */
data class EvalRequest(
    val multiPv: Int = 3,
    val depth: Int? = 16,
    val moveTimeMs: Long? = null,
    /** Restrict the search to these UCI moves (empty = all). */
    val searchMoves: List<String> = emptyList(),
)

/** Implemented by `:core:engine` (Stockfish). Blocking; call off the main thread. */
fun interface EngineEvaluator {
    fun evaluate(fen: String, request: EvalRequest): EngineEval
}
