package io.miro.shah.core.engine

import io.miro.shah.core.engine.uci.SearchRequest
import io.miro.shah.core.engine.uci.UciSession
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch

/** [Engine] over a [UciSession]. Platform-independent; Android wiring lives in `android.Stockfish`. */
class UciEngine(private val session: UciSession) : Engine {

    override suspend fun start() = session.start()

    override suspend fun stop() = session.shutdown()

    override val identity: EngineIdentity? get() = session.identity

    override suspend fun analyse(
        fen: String,
        limit: SearchLimit,
        multiPv: Int,
        moves: List<String>,
        onProgress: ((EngineEval) -> Unit)?,
    ): EngineEval = session.search(request(fen, limit, multiPv, moves, Strength.Full), onProgress)

    override fun analysis(fen: String, limit: SearchLimit, multiPv: Int, moves: List<String>): Flow<EngineEval> {
        // Validate eagerly so a bad FEN fails at the call site, not on collection.
        val req = request(fen, limit, multiPv, moves, Strength.Full)
        return callbackFlow {
            launch {
                val final = session.search(req) { trySend(it) }
                send(final)
                channel.close()
            }
            awaitClose()
        }
    }

    override suspend fun bestMove(fen: String, limit: SearchLimit, strength: Strength, moves: List<String>): BestMove {
        val eval = session.search(request(fen, limit, 1, moves, strength))
        return BestMove(eval.bestMove, eval.ponder, eval)
    }

    override suspend fun threat(fen: String, limit: SearchLimit, multiPv: Int): EngineEval? {
        val passed = Fen.nullMove(fen) ?: return null
        return session.search(request(passed, limit, multiPv, emptyList(), Strength.Full))
    }

    private fun request(fen: String, limit: SearchLimit, multiPv: Int, moves: List<String>, strength: Strength): SearchRequest {
        val parsed = Fen.parse(fen)
        Fen.checkMoves(moves)
        if (multiPv !in 1..SearchRequest.MAX_MULTI_PV) throw IllegalArgumentException("multiPv must be 1..${SearchRequest.MAX_MULTI_PV}")
        return SearchRequest(parsed.fen, parsed.sideToMove, limit, multiPv, moves, strength)
    }
}
