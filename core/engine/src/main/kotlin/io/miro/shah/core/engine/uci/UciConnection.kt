package io.miro.shah.core.engine.uci

/**
 * One running UCI engine process. On Android this is the Stockfish library in the private `:stockfish`
 * process; in tests it is a scripted fake. Implementations must allow [send] from any thread.
 */
interface UciConnection {
    /** Sends one command line (without newline). Throws if the engine is gone. */
    suspend fun send(command: String)

    /** The next output line, suspending until one is available; null once the engine output has ended. */
    suspend fun readLine(): String?

    /** Ends the engine process and releases resources. Idempotent. */
    fun close()
}

/** Starts a fresh engine. Called again after a crash or after [UciSession.shutdown]. */
fun interface UciConnector {
    suspend fun connect(): UciConnection
}

/**
 * How evaluation is set up on a fresh engine, e.g. installing the NNUE network and returning
 * `setoption name EvalFile …` / `setoption name Use NNUE value true`. [allowNnue] is false after an engine
 * died while NNUE was enabled, so the session falls back to the classical evaluator.
 */
fun interface EvalSetupProvider {
    suspend fun setup(allowNnue: Boolean): EvalSetup
}

data class EvalSetup(val commands: List<String>, val evaluation: String, val usesNnue: Boolean) {
    companion object {
        val CLASSICAL = EvalSetup(emptyList(), "classical", usesNnue = false)
    }
}

/** Session-wide engine settings (one engine identity). */
data class EngineConfig(
    val threads: Int = 1,
    val hashMb: Int = 64,
    val showWdl: Boolean = true,
    /** Waiting for `uciok` / `readyok` (includes network loading). */
    val handshakeTimeoutMs: Long = 15_000,
    /** After `stop`, how long the engine has to answer `bestmove` before it is considered hung and restarted. */
    val drainTimeoutMs: Long = 5_000,
    /** Safety cap for searches without their own time bound (depth/nodes): the session sends `stop` after this. */
    val maxSearchMs: Long = 120_000,
    /** Extra wall time over a requested movetime before the session itself sends `stop`. */
    val deadlineGraceMs: Long = 3_000,
) {
    init {
        require(threads in 1..64)
        require(hashMb in 1..2048)
    }
}
