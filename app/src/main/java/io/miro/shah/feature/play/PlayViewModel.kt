package io.miro.shah.feature.play

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.miro.shah.core.chess.Game
import io.miro.shah.core.chess.GameMove
import io.miro.shah.core.chess.GameResult
import io.miro.shah.core.chess.Outcome
import io.miro.shah.core.chess.Pgn
import io.miro.shah.core.chess.PgnTag
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.chess.TimeControl
import io.miro.shah.core.data.ShahData
import io.miro.shah.core.data.analysis.AnalysisScheduler
import io.miro.shah.core.data.db.GameEntity
import io.miro.shah.core.engine.Engine
import io.miro.shah.core.engine.SearchLimit
import io.miro.shah.core.engine.Strength
import io.miro.shah.feature.review.GameSourceKind
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.random.Random

private val levelRatings = listOf(400, 600, 800, 1000, 1200, 1400, 1600, 1800, 2000, 2400)
private val beginnerSkills = listOf(0, 1, 2, 4, 6)

data class PlaySettings(
    val level: Int = 4,
    val color: Side? = null,
    val time: TimeControl? = null,
    val takebacks: Boolean = true,
    /** «العب من هنا»: the game starts from this position (default: the normal start). */
    val startFen: String = Position.START_FEN,
) {
    init { require(level in 1..10) }
    val approximateRating: Int get() = levelRatings[level - 1]
    val strength: Strength get() = if (level <= beginnerSkills.size) Strength.Skill(beginnerSkills[level - 1]) else Strength.Elo(approximateRating)
}

data class PlayTurn(val position: Position, val move: GameMove?, val whiteMs: Long?, val blackMs: Long?) {
    fun remaining(side: Side): Long? = if (side == Side.WHITE) whiteMs else blackMs
}

enum class FinishReason { CHECKMATE, RESIGNED, TIMEOUT, STALEMATE, MATERIAL, REPETITION, MOVE_LIMIT }
data class PlayResult(val winner: Side?, val reason: FinishReason, val savedId: String? = null, val saveFailed: Boolean = false)

data class PlaySession(
    val id: String,
    val side: Side,
    val turns: List<PlayTurn>,
    val started: Long,
    val result: PlayResult? = null,
    val engineError: Boolean = false,
    val flipped: Boolean = false,
) {
    val turn get() = turns.last()
    val moves get() = turns.mapNotNull { it.move }
    val humanTurn get() = result == null && turn.position.sideToMove == side
}

data class PlayState(val settings: PlaySettings = PlaySettings(), val session: PlaySession? = null, val elapsedMs: Long = 0)

fun interface PlayGameStore {
    suspend fun save(game: GameEntity)
}

class PlayViewModel(
    private val engine: Engine,
    private val store: PlayGameStore,
    private val now: () -> Long = System::currentTimeMillis,
    private val monotonicMs: () -> Long = { System.nanoTime() / 1_000_000 },
    private val chooseSide: () -> Side = { if (Random.nextBoolean()) Side.WHITE else Side.BLACK },
    /** The user's name for saved games: the linked Chess.com username, else none (Review then says "You"). */
    private val playerName: suspend () -> String? = { null },
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) : ViewModel(scope) {
    private val mutableState = MutableStateFlow(PlayState())
    val state = mutableState.asStateFlow()
    private var search: Job? = null
    private var ticker: Job? = null
    private var saveJob: Job? = null
    private var myName: String? = null

    init {
        viewModelScope.launch { myName = runCatching { playerName() }.getOrNull()?.takeIf { it.isNotBlank() } }
    }
    private var pendingGame: GameEntity? = null
    private var turnStarted = 0L

    fun configure(settings: PlaySettings) {
        if (state.value.session == null) mutableState.update { it.copy(settings = settings) }
    }

    fun setup() {
        if (state.value.session?.result?.savedId != null) mutableState.update { it.copy(session = null, elapsedMs = 0) }
    }

    fun start() {
        val current = state.value.session
        if (current != null && current.result?.savedId == null) return
        val settings = state.value.settings
        val clock = settings.time?.baseMs
        val turn = PlayTurn(Position.fromFen(settings.startFen), null, clock, clock)
        val session = PlaySession("shah:${UUID.randomUUID()}", settings.color ?: chooseSide(), listOf(turn), now())
        newTurn(session)
    }

    fun move(uci: String) {
        val session = state.value.session ?: return
        if (session.humanTurn) play(session, uci)
    }

    fun takeback() {
        val session = state.value.session ?: return
        if (session.result != null || !state.value.settings.takebacks || expire(session)) return
        val index = (session.turns.lastIndex - 1 downTo 0).firstOrNull {
            session.turns[it].position.sideToMove == session.side
        } ?: return
        newTurn(session.copy(turns = session.turns.take(index + 1), engineError = false))
    }

    fun resign() {
        val session = state.value.session ?: return
        if (session.result == null && !expire(session)) finish(session, session.side.opposite, FinishReason.RESIGNED)
    }

    fun flip() = mutableState.update { s -> s.copy(session = s.session?.let { it.copy(flipped = !it.flipped) }) }

    fun retryEngine() {
        val session = state.value.session ?: return
        if (session.engineError && session.result == null) newTurn(session.copy(engineError = false))
    }

    private fun elapsed() = (monotonicMs() - turnStarted).coerceAtLeast(0)

    private fun expire(session: PlaySession): Boolean {
        if (session.engineError) return false
        val side = session.turn.position.sideToMove
        val remaining = session.turn.remaining(side) ?: return false
        if (elapsed() < remaining) return false
        finish(session, side.opposite, FinishReason.TIMEOUT)
        return true
    }

    private fun newTurn(session: PlaySession) {
        ticker?.cancel()
        search?.cancel()
        turnStarted = monotonicMs()
        mutableState.update { it.copy(session = session, elapsedMs = 0) }
        if (session.turn.whiteMs != null) {
            ticker = viewModelScope.launch {
                while (true) {
                    delay(100)
                    val current = state.value.session ?: break
                    if (expire(current)) break
                    mutableState.update { it.copy(elapsedMs = elapsed()) }
                }
            }
        }
        if (!session.humanTurn) {
            search = viewModelScope.launch {
                val fen = session.turn.position.fen
                val uci = try {
                    withTimeoutOrNull(10_000) {
                        engine.bestMove(state.value.settings.startFen, SearchLimit.MoveTime(350), state.value.settings.strength, session.moves.map { it.uci }).move
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    null
                }
                val current = state.value.session ?: return@launch
                if (current.id != session.id || current.turn.position.fen != fen || current.result != null) return@launch
                if (uci != null && current.turn.position.isLegal(uci)) {
                    play(current, uci)
                } else if (!expire(current)) {
                    ticker?.cancel()
                    val turn = current.turn
                    val paused = if (turn.position.sideToMove == Side.WHITE) turn.copy(whiteMs = turn.whiteMs?.minus(elapsed()))
                    else turn.copy(blackMs = turn.blackMs?.minus(elapsed()))
                    mutableState.update { it.copy(session = current.copy(turns = current.turns.dropLast(1) + paused, engineError = true), elapsedMs = 0) }
                }
            }
        }
    }

    private fun play(session: PlaySession, uci: String) {
        val turn = session.turn
        val position = turn.position
        if (!position.isLegal(uci) || expire(session)) return
        val side = position.sideToMove
        val time = state.value.settings.time
        val remaining = turn.remaining(side)?.let { (it - elapsed()).coerceAtLeast(0) + (time?.incrementMs ?: 0) }
        val next = PlayTurn(
            position.play(uci), GameMove(uci, position.uciToSan(uci), clockMs = remaining),
            if (side == Side.WHITE) remaining else turn.whiteMs,
            if (side == Side.BLACK) remaining else turn.blackMs,
        )
        val updated = session.copy(turns = session.turns + next)
        val repetitions = updated.turns.count { it.position.key == next.position.key }
        when (next.position.status(repetitions).outcome) {
            Outcome.CHECKMATE -> finish(updated, side, FinishReason.CHECKMATE)
            Outcome.STALEMATE -> finish(updated, null, FinishReason.STALEMATE)
            Outcome.INSUFFICIENT_MATERIAL -> finish(updated, null, FinishReason.MATERIAL)
            Outcome.SEVENTY_FIVE_MOVES -> finish(updated, null, FinishReason.MOVE_LIMIT)
            Outcome.FIVEFOLD_REPETITION -> finish(updated, null, FinishReason.REPETITION)
            Outcome.ONGOING -> newTurn(updated)
        }
    }

    private fun finish(session: PlaySession, winner: Side?, reason: FinishReason) {
        search?.cancel()
        ticker?.cancel()
        val finished = PlayResult(winner, reason)
        val settings = state.value.settings
        val result = when (winner) {
            Side.WHITE -> GameResult.WHITE_WINS
            Side.BLACK -> GameResult.BLACK_WINS
            null -> GameResult.DRAW
        }
        val engineName = "Engine L${settings.level}"
        val me = myName
        val white = if (session.side == Side.WHITE) me else engineName
        val black = if (session.side == Side.BLACK) me else engineName
        val tags = listOfNotNull(
            PgnTag("Event", "Shah practice"), PgnTag("White", white ?: "?"), PgnTag("Black", black ?: "?"),
            PgnTag("Termination", reason.name.lowercase()), settings.time?.let { PgnTag("TimeControl", it.pgn) },
        )
        val end = now()
        pendingGame = GameEntity(
            key = session.id, origin = GameSourceKind.SHAH_ORIGIN,
            pgn = Pgn.write(Game(tags, settings.startFen, session.moves, result)),
            white = white, black = black,
            myColor = session.side.name.lowercase(), result = result.pgn,
            myOutcome = when (winner) { null -> "DRAW"; session.side -> "WIN"; else -> "LOSS" },
            termination = reason.name.lowercase(), timeClass = settings.time?.let { if (it.baseSeconds >= 1800) "classical" else "rapid" },
            timeControl = settings.time?.pgn, rated = false, startFen = settings.startFen,
            plies = session.moves.size, endTimeMs = end, createdAt = session.started, updatedAt = end,
            human = false, // Keep human-game and rating statistics separate from practice.
        )
        mutableState.update { it.copy(session = session.copy(result = finished), elapsedMs = 0) }
        save()
    }

    fun save() {
        val game = pendingGame ?: return
        if (saveJob?.isActive == true) return
        saveJob = viewModelScope.launch {
            mutableState.update { s -> s.copy(session = s.session?.let { it.copy(result = it.result?.copy(saveFailed = false)) }) }
            val success = try {
                store.save(game)
                pendingGame = null
                true
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                false
            }
            mutableState.update { s ->
                s.copy(session = s.session?.let { it.copy(result = it.result?.copy(savedId = game.key.takeIf { success }, saveFailed = !success)) })
            }
        }
    }

    companion object {
        fun factory(data: ShahData, engine: Engine): ViewModelProvider.Factory = PlayViewModelFactory(data, engine)
    }
}

class PlayViewModelFactory(data: ShahData, engine: Engine) : ViewModelProvider.Factory by viewModelFactory({
    initializer {
        val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY]
        PlayViewModel(engine, PlayGameStore { game ->
            val dao = data.db.games()
            if (dao.get(game.key) == null) dao.insert(game)
            if (app != null && (game.plies ?: 0) > 0 && data.account.backgroundAnalysisAllowed()) AnalysisScheduler.runSoon(app)
        }, playerName = { data.account.username() })
    }
})
