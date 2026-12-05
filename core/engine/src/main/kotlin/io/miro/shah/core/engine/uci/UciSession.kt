package io.miro.shah.core.engine.uci

import io.miro.shah.core.engine.EngineEval
import io.miro.shah.core.engine.EngineException
import io.miro.shah.core.engine.EngineIdentity
import io.miro.shah.core.engine.PvLine
import io.miro.shah.core.engine.SearchLimit
import io.miro.shah.core.engine.Side
import io.miro.shah.core.engine.Strength
import java.util.concurrent.ConcurrentLinkedDeque
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ClosedReceiveChannelException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

/** One search, already validated (FEN normalised, moves checked). */
data class SearchRequest(
    val fen: String,
    val sideToMove: Side,
    val limit: SearchLimit,
    val multiPv: Int = 1,
    val moves: List<String> = emptyList(),
    val strength: Strength = Strength.Full,
) {
    init { require(multiPv in 1..MAX_MULTI_PV) }

    /** Side to move in the searched position (after [moves]). */
    val searchedSide: Side get() = if (moves.size % 2 == 0) sideToMove else sideToMove.opposite

    companion object { const val MAX_MULTI_PV = 32 }
}

/**
 * The single UCI session. Every operation holds one [Mutex], so callers are serialised and UCI commands can
 * never interleave. Each search is bracketed: `isready`/`readyok` barrier, options diff, `position`, `go`,
 * read until `bestmove`. Cancellation sends `stop` and drains to `bestmove` before the lock is released; an
 * engine that does not drain in time, or whose output ends, is closed and restarted on the next call.
 */
class UciSession(
    private val connector: UciConnector,
    private val config: EngineConfig = EngineConfig(),
    private val evalSetup: EvalSetupProvider = EvalSetupProvider { EvalSetup.CLASSICAL },
    pumpContext: CoroutineContext = Dispatchers.IO,
    private val log: (String) -> Unit = {},
) {
    private val mutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + pumpContext)

    // Guarded by [mutex].
    private var live: Live? = null
    private var nnueFailures = 0

    @Volatile private var activeSearch: Job? = null
    @Volatile var identity: EngineIdentity? = null
        private set

    private class Live(
        val connection: UciConnection,
        val lines: Channel<String>,
        val pump: Job,
        val usesNnue: Boolean,
        /** Options currently in effect in the engine (name -> value). */
        val options: MutableMap<String, String>,
        /** Lines whose receive was cancelled after they were taken from [lines]; read again first. */
        val undelivered: ConcurrentLinkedDeque<String>,
    ) {
        /** A `go` was sent and its `bestmove` has not been read yet. */
        var searching = false
    }

    /** Starts the engine if it is not running. */
    suspend fun start() { mutex.withLock { ensureLive() } }

    /** Cancels any running search, then quits the engine. The next call starts a fresh one. */
    suspend fun shutdown() {
        activeSearch?.cancel()
        mutex.withLock {
            live?.let { l -> runCatching { l.connection.send("quit") } }
            closeLive()
        }
    }

    /** Ends the session for good (e.g. when the owning component is destroyed). */
    fun dispose() {
        activeSearch?.cancel()
        live?.let { runCatching { it.connection.close() }; it.pump.cancel() }
        live = null
        scope.cancel()
    }

    /**
     * Runs [request] and returns the final result. [onProgress] gets snapshots (with `complete = false`).
     * Throws [EngineException] when the engine fails; the session restarts it on the next call.
     */
    suspend fun search(request: SearchRequest, onProgress: ((EngineEval) -> Unit)? = null): EngineEval =
        mutex.withLock {
            val l = ensureLive()
            val job = currentCoroutineContext()[Job]
            activeSearch = job
            try {
                runSearch(l, request, onProgress)
            } catch (e: CancellationException) {
                withContext(NonCancellable) { stopAndDrain(l) }
                throw e
            } catch (e: EngineException) {
                onEngineFailure(l, e)
                throw e
            } finally {
                if (activeSearch === job) activeSearch = null
            }
        }

    private suspend fun runSearch(l: Live, req: SearchRequest, onProgress: ((EngineEval) -> Unit)?): EngineEval {
        sync(l)
        applyOptions(l, requestOptions(req))
        val c = l.connection
        c.send(buildString {
            append("position fen ").append(req.fen)
            if (req.moves.isNotEmpty()) append(" moves ").append(req.moves.joinToString(" "))
        })
        l.searching = true
        c.send(goCommand(req.limit))
        val side = req.searchedSide
        val searchedFen = if (req.moves.isEmpty()) req.fen else req.fen + " moves " + req.moves.joinToString(" ")
        val lines = sortedMapOf<Int, PvLine>()

        /** Reads until `bestmove`, collecting info lines; returns the final eval. */
        suspend fun readToBestMove(stopped: Boolean): EngineEval {
            while (true) {
                val line = nextLine(l)
                if (line.startsWith("bestmove")) {
                    l.searching = false
                    val bm = UciParser.parseBestMove(line) ?: UciBestMove(null, null)
                    return EngineEval(searchedFen, side, lines.values.toList(), bm.move, bm.ponder, complete = true, stopped = stopped)
                }
                if (line.startsWith("info string")) {
                    if ("ERROR" in line) log(line)
                    continue
                }
                val pv = UciParser.parseInfo(line, side) ?: continue
                if (pv.rank > req.multiPv) continue
                lines[pv.rank] = pv
                onProgress?.invoke(EngineEval(searchedFen, side, lines.values.toList()))
            }
        }

        // A line taken by a receive that the timeout cancelled is kept in Live.undelivered, so nothing is lost.
        withTimeoutOrNull(deadlineFor(req.limit)) { readToBestMove(stopped = false) }?.let { return it }
        log("search deadline reached; sending stop")
        c.send("stop")
        return withTimeoutOrNull(config.drainTimeoutMs) { readToBestMove(stopped = true) }
            ?: throw EngineException("engine did not answer stop within ${config.drainTimeoutMs} ms")
    }

    private fun requestOptions(req: SearchRequest): Map<String, String> = buildMap {
        put("MultiPV", req.multiPv.toString())
        when (val s = req.strength) {
            Strength.Full -> { put("UCI_LimitStrength", "false"); put("Skill Level", "20") }
            is Strength.Skill -> { put("UCI_LimitStrength", "false"); put("Skill Level", s.level.toString()) }
            is Strength.Elo -> { put("Skill Level", "20"); put("UCI_LimitStrength", "true"); put("UCI_Elo", s.elo.toString()) }
        }
    }

    private suspend fun applyOptions(l: Live, wanted: Map<String, String>) {
        for ((name, value) in wanted) {
            if (l.options[name] != value) {
                l.connection.send("setoption name $name value $value")
                l.options[name] = value
            }
        }
    }

    internal fun goCommand(limit: SearchLimit): String = when (limit) {
        is SearchLimit.Depth -> "go depth ${limit.depth}" + (limit.maxTimeMs?.let { " movetime $it" } ?: "")
        is SearchLimit.MoveTime -> "go movetime ${limit.millis}"
        is SearchLimit.Nodes -> "go nodes ${limit.nodes}"
    }

    private fun deadlineFor(limit: SearchLimit): Long = when (limit) {
        is SearchLimit.MoveTime -> limit.millis + config.deadlineGraceMs
        is SearchLimit.Depth -> limit.maxTimeMs?.let { it + config.deadlineGraceMs } ?: config.maxSearchMs
        is SearchLimit.Nodes -> config.maxSearchMs
    }

    /** `isready` barrier: discards anything left over and waits for `readyok`. */
    private suspend fun sync(l: Live) {
        l.connection.send("isready")
        withTimeoutOrNull(config.handshakeTimeoutMs) {
            while (true) { if (nextLine(l) == "readyok") break }
        } ?: throw EngineException("engine did not answer isready")
    }

    private suspend fun stopAndDrain(l: Live) {
        if (!l.searching) return
        try {
            l.connection.send("stop")
            withTimeout(config.drainTimeoutMs) {
                while (true) { if (nextLine(l).startsWith("bestmove")) break }
            }
            l.searching = false
        } catch (e: Exception) {
            log("engine did not drain after stop: ${e.message}; restarting")
            closeLive()
        }
    }

    private suspend fun nextLine(l: Live): String {
        l.undelivered.pollFirst()?.let { return it }
        return try {
            l.lines.receive()
        } catch (e: ClosedReceiveChannelException) {
            throw EngineException("engine output ended (process exited or crashed)", e)
        }
    }

    private fun onEngineFailure(l: Live, e: EngineException) {
        log("engine failure: ${e.message}")
        if (l.usesNnue) nnueFailures++
        closeLive()
    }

    private fun closeLive() {
        val l = live ?: return
        live = null
        identity = null
        runCatching { l.connection.close() }
        l.pump.cancel()
        l.lines.close()
    }

    /** The running engine, starting one if needed. A failed start is retried once (e.g. a dying old process). */
    private suspend fun ensureLive(): Live {
        live?.let { return it }
        return try {
            startEngine()
        } catch (e: EngineException) {
            log("engine start failed (${e.message}); retrying once")
            startEngine()
        }
    }

    private suspend fun startEngine(): Live {
        val connection = try {
            connector.connect()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw EngineException("could not start the engine: ${e.message}", e)
        }
        val undelivered = ConcurrentLinkedDeque<String>()
        val lines = Channel<String>(Channel.UNLIMITED) { undeliveredLine -> undelivered.addFirst(undeliveredLine) }
        val pump = scope.launch {
            try {
                while (true) {
                    val line = connection.readLine() ?: break
                    lines.send(line)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log("engine read failed: ${e.message}")
            } finally {
                lines.close()
            }
        }
        val setup = try {
            evalSetup.setup(allowNnue = nnueFailures < MAX_NNUE_FAILURES)
        } catch (e: CancellationException) {
            pump.cancel(); connection.close(); throw e
        } catch (e: Exception) {
            log("evaluation setup failed, using classical: ${e.message}")
            EvalSetup.CLASSICAL
        }
        val created = Live(connection, lines, pump, setup.usesNnue, mutableMapOf(
            "MultiPV" to "1", "Skill Level" to "20", "UCI_LimitStrength" to "false",
        ), undelivered)
        live = created
        try {
            connection.send("uci")
            var name = "unknown engine"
            withTimeoutOrNull(config.handshakeTimeoutMs) {
                while (true) {
                    val line = nextLine(created)
                    UciParser.parseIdName(line)?.let { name = it }
                    if (line == "uciok") break
                }
            } ?: throw EngineException("engine did not answer uci")
            connection.send("setoption name Threads value ${config.threads}")
            connection.send("setoption name Hash value ${config.hashMb}")
            if (config.showWdl) connection.send("setoption name UCI_ShowWDL value true")
            setup.commands.forEach { connection.send(it) }
            sync(created)
            identity = EngineIdentity(name, setup.evaluation, config.threads, config.hashMb)
            return created
        } catch (e: CancellationException) {
            closeLive(); throw e
        } catch (e: EngineException) {
            if (setup.usesNnue) nnueFailures++
            closeLive(); throw e
        } catch (e: Exception) {
            closeLive(); throw EngineException("engine start failed: ${e.message}", e)
        }
    }

    private companion object {
        /** After this many engine deaths with NNUE enabled, fresh engines use the classical evaluator. */
        const val MAX_NNUE_FAILURES = 2
    }
}
