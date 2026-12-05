package io.miro.shah.core.engine

import kotlinx.coroutines.flow.Flow

/**
 * The chess engine, coroutine-based. All calls are serialised on one UCI session: concurrent callers wait
 * their turn and can never interleave commands. Cancelling the calling coroutine stops the running search
 * (`stop`, then the engine is drained to `bestmove` before the next request runs).
 *
 * FENs are validated before they reach the engine; malformed or illegal positions throw
 * [InvalidPositionException]. Engine failures throw [EngineException]; the next call restarts the engine.
 *
 * On Android get the app-wide instance with `io.miro.shah.core.engine.android.Stockfish.engine(context)`.
 */
interface Engine {
    /** Starts the engine if needed (idempotent). Other calls start it lazily too. */
    suspend fun start()

    /** Stops any search and shuts the engine down (frees its memory). A later call starts it again. */
    suspend fun stop()

    /** The running engine's identity, or null before the first successful start. */
    val identity: EngineIdentity?

    /**
     * Analyses [fen] (optionally after [moves], UCI) and returns the final result with up to [multiPv] lines.
     * [onProgress] receives snapshots while the search runs (on the session's coroutine; keep it cheap).
     */
    suspend fun analyse(
        fen: String,
        limit: SearchLimit,
        multiPv: Int = 1,
        moves: List<String> = emptyList(),
        onProgress: ((EngineEval) -> Unit)? = null,
    ): EngineEval

    /** Progress snapshots of [analyse], ending with the final (complete) result. Cancel collection to stop. */
    fun analysis(fen: String, limit: SearchLimit, multiPv: Int = 1, moves: List<String> = emptyList()): Flow<EngineEval>

    /** The engine's move in [fen] at the given [strength] (sparring). `move` is null when there is no legal move. */
    suspend fun bestMove(
        fen: String,
        limit: SearchLimit,
        strength: Strength = Strength.Full,
        moves: List<String> = emptyList(),
    ): BestMove

    /**
     * Threat pass (null move): what would the opponent play if it were their turn? Analyses [fen] with the side
     * to move flipped and en passant cleared. The returned eval's [EngineEval.fen] is the null-moved position
     * and its best line starts with the opponent's threat; scores remain from White's view.
     * Returns null when the side to move is in check (a null move would be illegal).
     */
    suspend fun threat(fen: String, limit: SearchLimit, multiPv: Int = 1): EngineEval?
}
