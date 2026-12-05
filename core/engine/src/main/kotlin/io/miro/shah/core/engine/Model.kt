package io.miro.shah.core.engine

/**
 * Simple, dependency-free engine data types. Every score here is normalised to **White's point of view**
 * (UCI reports scores from the side to move; this module flips them). Moves are UCI strings ("e2e4", "e7e8q").
 * `:core:analysis` maps these into its own model.
 */

enum class Side { WHITE, BLACK;
    val opposite: Side get() = if (this == WHITE) BLACK else WHITE
}

/** An engine score from White's point of view. */
sealed interface Score {
    /** Centipawns; positive = White is better. */
    data class Cp(val value: Int) : Score

    /**
     * A forced mate. [moves] is the UCI distance in full moves (>= 0; 0 means the position is already mate),
     * [winner] the side that delivers it.
     */
    data class Mate(val moves: Int, val winner: Side) : Score {
        init { require(moves >= 0) { "moves must be >= 0" } }
        /** Signed UCI-style mate distance from White's view: +3 = White mates in 3, -2 = Black mates in 2. */
        val signedMoves: Int get() = if (winner == Side.WHITE) moves else -moves
    }

    /**
     * A single comparable number from White's view, for sorting and win% curves: centipawns as-is, mates as
     * ±(100_000 - moves) so a shorter mate is always larger than a longer one and any centipawn score.
     */
    val ordinal: Int
        get() = when (this) {
            is Cp -> value
            is Mate -> if (winner == Side.WHITE) MATE_BASE - moves else -(MATE_BASE - moves)
        }

    companion object {
        const val MATE_BASE = 100_000
    }
}

/** Whether a score is exact or only a bound from an aspiration window (already flipped to White's view). */
enum class Bound { EXACT, LOWER, UPPER }

/** Win/draw/loss in permille from White's point of view (Stockfish's UCI_ShowWDL model). */
data class Wdl(val white: Int, val draw: Int, val black: Int)

/** One principal variation (one MultiPV line). */
data class PvLine(
    /** 1-based MultiPV rank (1 = best). */
    val rank: Int,
    val score: Score,
    val bound: Bound,
    val depth: Int,
    val selDepth: Int,
    val nodes: Long,
    val timeMs: Long,
    /** UCI moves starting from the analysed position; empty when the position is mate/stalemate. */
    val moves: List<String>,
    val wdl: Wdl? = null,
) {
    val firstMove: String? get() = moves.firstOrNull()
}

/** The result (or a progress snapshot) of one search. */
data class EngineEval(
    /** The position that was searched (normalised FEN; for a threat pass, the null-moved FEN). */
    val fen: String,
    val sideToMove: Side,
    /** Lines ordered by rank. May be fewer than requested (fewer legal moves) or empty (mate/stalemate). */
    val lines: List<PvLine>,
    /** Engine's chosen move, or null while searching / when there is no legal move. */
    val bestMove: String? = null,
    val ponder: String? = null,
    /** True for the final result, false for progress snapshots. */
    val complete: Boolean = false,
    /** True when the search ended early because it was stopped (cancellation or deadline). */
    val stopped: Boolean = false,
) {
    val best: PvLine? get() = lines.firstOrNull()
    val score: Score? get() = best?.score
    val depth: Int get() = lines.maxOfOrNull { it.depth } ?: 0
    val nodes: Long get() = lines.maxOfOrNull { it.nodes } ?: 0
    /** No legal move in the position (checkmate or stalemate). */
    val noLegalMoves: Boolean get() = complete && bestMove == null
}

/** How long to search. */
sealed interface SearchLimit {
    /** Search to [depth] plies; [maxTimeMs] (if set) caps wall time so a deep search cannot run away. */
    data class Depth(val depth: Int, val maxTimeMs: Long? = null) : SearchLimit {
        init { require(depth in 1..99); require(maxTimeMs == null || maxTimeMs > 0) }
    }
    data class MoveTime(val millis: Long) : SearchLimit { init { require(millis > 0) } }
    /** Node-limited search: reproducible with Threads=1 (useful for caching analyses). */
    data class Nodes(val nodes: Long) : SearchLimit { init { require(nodes > 0) } }
}

/** Playing strength for [Engine.bestMove] (sparring). Analysis always runs at full strength. */
sealed interface Strength {
    data object Full : Strength
    /** Stockfish "Skill Level" 0..20 (20 = full). Lower levels pick weaker moves on purpose. */
    data class Skill(val level: Int) : Strength { init { require(level in 0..20) } }
    /** UCI_LimitStrength + UCI_Elo. Stockfish 15.1 accepts 1350..2850. */
    data class Elo(val elo: Int) : Strength { init { require(elo in MIN_ELO..MAX_ELO) } }

    companion object {
        const val MIN_ELO = 1350
        const val MAX_ELO = 2850
    }
}

/** A chosen move (sparring / play). */
data class BestMove(val move: String?, val ponder: String?, val eval: EngineEval)

/** Static engine identity, for cache keys and the About screen. */
data class EngineIdentity(
    /** e.g. "Stockfish 15.1" as reported by `id name`. */
    val name: String,
    /** "nnue:nn-ad9b42354671" or "classical" (when the network could not be installed). */
    val evaluation: String,
    val threads: Int,
    val hashMb: Int,
) {
    /** Stable key: any change here is a different engine for caching purposes. */
    val key: String get() = "$name;$evaluation;T$threads;H$hashMb"
}

/** Thrown when the engine cannot start, crashes, or stops answering. The next call restarts it. */
open class EngineException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** The FEN is malformed or not a legal chess position (it is never sent to the engine). */
class InvalidPositionException(message: String) : EngineException(message)
