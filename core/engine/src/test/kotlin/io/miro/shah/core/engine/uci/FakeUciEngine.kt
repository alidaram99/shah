package io.miro.shah.core.engine.uci

import kotlinx.coroutines.channels.Channel

/**
 * A scripted UCI "process" for JVM tests. Answers `uci` and `isready` like Stockfish; `go` is handled by
 * [onGo] (emit info lines and a bestmove, or nothing to keep "searching" until `stop`).
 */
class FakeUciEngine(
    private val onGo: FakeUciEngine.(position: String, go: String) -> Unit = { _, _ -> emit("bestmove e2e4") },
) : UciConnection {
    val sent = mutableListOf<String>()
    private val out = Channel<String>(Channel.UNLIMITED)
    var closed = false
        private set
    var searching = false
        private set
    /** A `go` arrived while a previous search was still running (the session must never do that). */
    var overlappingGo = false
        private set
    /** Reply to `stop` while searching (null = hang, simulating an engine that does not drain). */
    var stopReply: String? = "bestmove a2a3"
    private var position = ""

    fun emit(vararg lines: String) {
        for (l in lines) {
            if (l.startsWith("bestmove")) searching = false
            out.trySend(l)
        }
    }

    /** Simulates the process dying: output ends. */
    fun crash() { out.close() }

    override suspend fun send(command: String) {
        check(!closed) { "send after close" }
        sent += command
        when {
            command == "uci" -> emit("id name FakeFish 1", "id author test", "option name Hash type spin", "uciok")
            command == "isready" -> emit("readyok")
            command.startsWith("position ") -> position = command
            command.startsWith("go") -> {
                if (searching) overlappingGo = true
                searching = true
                onGo(position, command)
            }
            command == "stop" -> if (searching) stopReply?.let { emit(it) }
            command == "quit" -> out.close()
        }
    }

    override suspend fun readLine(): String? = out.receiveCatching().getOrNull()

    override fun close() { closed = true; out.close() }
}

/** A connector that hands out [engines] in order (a new one per (re)start). */
class FakeConnector(private val factory: () -> FakeUciEngine) : UciConnector {
    val engines = mutableListOf<FakeUciEngine>()
    override suspend fun connect(): UciConnection = factory().also { engines += it }
}
