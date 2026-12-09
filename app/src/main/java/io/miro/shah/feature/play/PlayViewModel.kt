package io.miro.shah.feature.play

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.miro.shah.core.chess.Game
import io.miro.shah.core.chess.GameMove
import io.miro.shah.core.chess.GameResult
import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.Outcome
import io.miro.shah.core.chess.Pgn
import io.miro.shah.core.chess.PgnTag
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.chess.TimeControl
import io.miro.shah.core.data.ShahData
import io.miro.shah.core.data.analysis.AnalysisScheduler
import io.miro.shah.core.data.db.GameEntity
import io.miro.shah.core.data.learning.NemesisSeal
import io.miro.shah.core.data.learning.NemesisState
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

enum class PlayMode {
    COACHED,
    STANDARD,
}

enum class CoachTalkLevel {
    SILENT,
    AT_DANGER,
    EXPLAINS,
}

data class PlaySettings(
    val level: Int = 4,
    val color: Side? = null,
    val time: TimeControl? = null,
    val takebacks: Boolean = true,
    /** «العب من هنا»: the game starts from this position (default: the normal start). */
    val startFen: String = Position.START_FEN,
    /** Optional UCI opening prefix from Opponent Prep («العب ضد ظلّه من هنا»). */
    val startLineUci: List<String> = emptyList(),
    val personaId: String? = null,
    /** Non-null when sparring against a saved opponent's Shadow (P2 #19). */
    val shadow: ShadowOpponent? = null,
    /** Non-null when facing a recurring Nemesis pattern (P1 #12); bot steers toward it. */
    val nemesisPatternKey: String? = null,
    val mode: PlayMode = PlayMode.COACHED,
    val talkLevel: CoachTalkLevel = CoachTalkLevel.AT_DANGER,
    val threatEye: Boolean = false,
    val hintsEnabled: Boolean = true,
    val moveConfirmation: Boolean = false,
    val autoQueen: Boolean = true,
) {
    init { require(level in 1..10) }

    val persona: BotPersona? get() = if (shadow != null) null else personaId?.let(BotCatalog::byId)

    val approximateRating: Int get() = shadow?.estimatedRating ?: persona?.rating ?: levelRatings[level - 1]

    val strength: Strength
        get() = shadow?.strength
            ?: persona?.strength
            ?: if (level <= beginnerSkills.size) Strength.Skill(beginnerSkills[level - 1]) else Strength.Elo(levelRatings[level - 1])

    val searchLimit: SearchLimit
        get() = shadow?.searchLimit ?: persona?.searchLimit ?: SearchLimit.MoveTime(350)

    fun withPersona(persona: BotPersona): PlaySettings =
        copy(personaId = persona.id, level = persona.level, shadow = null, startLineUci = emptyList())

    fun withCustomLevel(level: Int): PlaySettings =
        copy(personaId = null, level = level.coerceIn(1, 10), shadow = null, startLineUci = emptyList())

    fun withLevel(level: Int): PlaySettings {
        val clamped = level.coerceIn(1, 10)
        val matched = BotCatalog.forLevel(clamped)
        return copy(level = clamped, personaId = matched?.id, shadow = null, startLineUci = emptyList())
    }

    fun withShadow(
        shadow: ShadowOpponent,
        yourSide: Side? = shadow.opponentSide.opposite,
        lineUci: List<String> = emptyList(),
    ): PlaySettings = copy(
        shadow = shadow,
        nemesisPatternKey = null,
        personaId = null,
        color = yourSide,
        startFen = Position.START_FEN,
        startLineUci = lineUci,
    )

    fun withNemesis(patternKey: String?): PlaySettings {
        val clean = patternKey?.trim()?.takeIf { it.isNotEmpty() }
        return copy(
            nemesisPatternKey = clean,
            shadow = if (clean != null) null else shadow,
            startLineUci = if (clean != null) emptyList() else startLineUci,
        )
    }
}

data class PlayTurn(val position: Position, val move: GameMove?, val whiteMs: Long?, val blackMs: Long?) {
    fun remaining(side: Side): Long? = if (side == Side.WHITE) whiteMs else blackMs
}

enum class FinishReason {
    CHECKMATE,
    RESIGNED,
    TIMEOUT,
    STALEMATE,
    MATERIAL,
    REPETITION,
    MOVE_LIMIT,
    DRAW_AGREED,
}

enum class NemesisGameOutcome {
    SEAL_EARNED,
    NEMESIS_BROKEN,
    ALREADY_EARNED,
    PATTERN_REPEATED,
    TOO_SHORT,
}

data class PlayResult(
    val winner: Side?,
    val reason: FinishReason,
    val savedId: String? = null,
    val saveFailed: Boolean = false,
    val nemesisOutcome: NemesisGameOutcome? = null,
    val nemesisPowerAfter: Int? = null,
)

data class PendingBlunderGate(
    val uci: String,
    val san: String,
    val kind: BlunderGateKind,
)

data class PendingMoveConfirm(
    val uci: String,
    val san: String,
)

enum class DrawOfferStatus {
    NONE,
    CHECKING,
    DECLINED,
}

data class PlaySession(
    val id: String,
    val side: Side,
    val turns: List<PlayTurn>,
    val started: Long,
    val result: PlayResult? = null,
    val engineError: Boolean = false,
    val flipped: Boolean = false,
    val mode: PlayMode = PlayMode.COACHED,
    val talkLevel: CoachTalkLevel = CoachTalkLevel.AT_DANGER,
    val threatEye: Boolean = false,
    val threatOverlay: ThreatOverlay = ThreatOverlay.Empty,
    val hintMove: Move? = null,
    val hintLoading: Boolean = false,
    val hintsUsed: Int = 0,
    val takebacksUsed: Int = 0,
    val blunderGateTriggers: Int = 0,
    val blunderGateTakebacks: Int = 0,
    val pendingBlunderGate: PendingBlunderGate? = null,
    val pendingConfirmMove: PendingMoveConfirm? = null,
    val coachNote: CoachNote? = null,
    /** In EXPLAINS mode: the note on your own last move, kept on screen after the bot replies. */
    val previousCoachNote: CoachNote? = null,
    val drawOfferStatus: DrawOfferStatus = DrawOfferStatus.NONE,
    /** Active shadow opponent (with opponentSide locked to [side].opposite), if this is a Shadow game. */
    val shadow: ShadowOpponent? = null,
    /** First turn index the player is allowed to take back to (preserves a studied Prep line prefix). */
    val minTurnIndex: Int = 0,
    /** Provenance of the shadow's most recent move (archive, band prior, or engine). */
    val lastShadowSource: ShadowMoveSource? = null,
    /** SAN of the shadow's most recent move, paired with [lastShadowSource]. */
    val lastShadowMoveSan: String? = null,
    /** Active Nemesis pattern key targeted by bot steering in this game (P1 #12). */
    val nemesisPatternKey: String? = null,
    /** Number of committed human moves that repeated [nemesisPatternKey]. */
    val nemesisPatternRepeats: Int = 0,
    /** SAN labels of committed human moves that repeated [nemesisPatternKey]. */
    val nemesisRepeatedMoves: List<String> = emptyList(),
    /** Number of bot turns where Nemesis steering selected a motif-targeted move. */
    val nemesisSteeredMoves: Int = 0,
) {
    val turn get() = turns.last()
    val moves get() = turns.mapNotNull { it.move }
    val humanTurn get() = result == null && turn.position.sideToMove == side
}

data class PlayState(
    val settings: PlaySettings = PlaySettings(level = BotCatalog.DEFAULT.level, personaId = BotCatalog.DEFAULT.id),
    val session: PlaySession? = null,
    val elapsedMs: Long = 0,
)

fun interface PlayGameStore {
    suspend fun save(game: GameEntity)
}

/** Narrow port for Nemesis BOT_GAME seal recording (faked cleanly in unit tests). */
interface PlayNemesisPort {
    suspend fun get(patternKey: String): NemesisState? = null
    suspend fun recordBotGameClean(patternKey: String, gameKey: String): NemesisState? = null
}

class PlayViewModel(
    private val engine: Engine,
    private val store: PlayGameStore,
    private val now: () -> Long = System::currentTimeMillis,
    private val monotonicMs: () -> Long = { System.nanoTime() / 1_000_000 },
    private val chooseSide: () -> Side = { if (Random.nextBoolean()) Side.WHITE else Side.BLACK },
    /** The user's name for saved games: the linked Chess.com username, else none (Review then says "You"). */
    private val playerName: suspend () -> String? = { null },
    private val shadowPicker: ShadowMovePicker = ShadowMovePicker(),
    private val bookRandom: Random = Random.Default,
    private val nemesisPort: PlayNemesisPort = object : PlayNemesisPort {},
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) : ViewModel(scope) {
    private val mutableState = MutableStateFlow(PlayState())
    val state = mutableState.asStateFlow()
    private var search: Job? = null
    private var ticker: Job? = null
    private var saveJob: Job? = null
    private var hintJob: Job? = null
    private var drawJob: Job? = null
    private var myName: String? = null

    init {
        viewModelScope.launch { myName = runCatching { playerName() }.getOrNull()?.takeIf { it.isNotBlank() } }
    }

    private var pendingGame: GameEntity? = null
    private var turnStarted = 0L

    fun configure(settings: PlaySettings) {
        if (state.value.session == null) mutableState.update { it.copy(settings = settings) }
    }

    fun selectPersona(persona: BotPersona) {
        if (state.value.session == null) {
            mutableState.update { it.copy(settings = it.settings.withPersona(persona)) }
        }
    }

    fun selectCustomLevel(level: Int) {
        if (state.value.session == null) {
            mutableState.update { it.copy(settings = it.settings.withCustomLevel(level)) }
        }
    }

    fun selectShadow(shadow: ShadowOpponent, yourSide: Side? = shadow.opponentSide.opposite, lineUci: List<String> = emptyList()) {
        if (state.value.session == null) {
            mutableState.update { it.copy(settings = it.settings.withShadow(shadow, yourSide, lineUci)) }
        }
    }

    fun selectNemesis(patternKey: String?) {
        if (state.value.session == null) {
            mutableState.update { it.copy(settings = it.settings.withNemesis(patternKey)) }
        }
    }

    fun setTalkLevel(level: CoachTalkLevel) {
        mutableState.update { current ->
            val updatedSettings = current.settings.copy(talkLevel = level)
            val session = current.session
            if (session == null || session.result != null) {
                current.copy(settings = updatedSettings)
            } else {
                val clearedGate = if (level == CoachTalkLevel.SILENT) null else session.pendingBlunderGate
                val clearedNote = if (level != CoachTalkLevel.EXPLAINS) null else session.coachNote
                val clearedPrevious = if (level != CoachTalkLevel.EXPLAINS) null else session.previousCoachNote
                current.copy(
                    settings = updatedSettings,
                    session = session.copy(
                        talkLevel = level,
                        pendingBlunderGate = clearedGate,
                        coachNote = clearedNote,
                        previousCoachNote = clearedPrevious,
                    ),
                )
            }
        }
    }

    fun toggleThreatEye() {
        mutableState.update { current ->
            val session = current.session
            if (session == null || session.result != null) {
                current.copy(settings = current.settings.copy(threatEye = !current.settings.threatEye))
            } else {
                val enabled = !session.threatEye
                val overlay = if (enabled && session.humanTurn) {
                    PlayCoach.threatOverlay(session.turn.position, session.side)
                } else {
                    ThreatOverlay.Empty
                }
                current.copy(
                    settings = current.settings.copy(threatEye = enabled),
                    session = session.copy(threatEye = enabled, threatOverlay = overlay),
                )
            }
        }
    }

    fun setup() {
        if (state.value.session?.result?.savedId != null) {
            hintJob?.cancel()
            drawJob?.cancel()
            mutableState.update { it.copy(session = null, elapsedMs = 0) }
        }
    }

    fun start() {
        val current = state.value.session
        if (current != null && current.result?.savedId == null) return
        val settings = state.value.settings
        val clock = settings.time?.baseMs
        val mySide = settings.color ?: chooseSide()
        val activeShadow = settings.shadow?.forSide(mySide.opposite)
        val initialTurns = buildInitialTurns(settings, clock)
        val session = PlaySession(
            id = "shah:${UUID.randomUUID()}",
            side = mySide,
            turns = initialTurns,
            started = now(),
            mode = settings.mode,
            talkLevel = settings.talkLevel,
            threatEye = settings.threatEye,
            shadow = activeShadow,
            minTurnIndex = initialTurns.lastIndex,
            nemesisPatternKey = if (activeShadow == null) settings.nemesisPatternKey else null,
        )
        newTurn(session)
    }

    private fun buildInitialTurns(settings: PlaySettings, clock: Long?): List<PlayTurn> {
        val startPos = Position.fromFen(settings.startFen)
        val turns = mutableListOf(PlayTurn(startPos, null, clock, clock))
        if (settings.startFen == Position.START_FEN && settings.startLineUci.isNotEmpty()) {
            var pos = startPos
            for (uci in settings.startLineUci) {
                val parsed = Move.parse(uci) ?: break
                if (!pos.isLegal(parsed)) break
                val san = pos.uciToSan(uci)
                pos = pos.play(parsed)
                turns += PlayTurn(pos, GameMove(uci, san, clockMs = null), clock, clock)
            }
        }
        return turns
    }

    fun move(uci: String) {
        val session = state.value.session ?: return
        if (!session.humanTurn || session.pendingBlunderGate != null) return
        val position = session.turn.position
        if (!position.isLegal(uci) || expire(session)) return

        if (state.value.settings.moveConfirmation) {
            val san = position.uciToSan(uci)
            mutableState.update {
                it.copy(session = session.copy(pendingConfirmMove = PendingMoveConfirm(uci, san), drawOfferStatus = DrawOfferStatus.NONE))
            }
            return
        }
        submitHumanMove(session, uci, bypassGate = false)
    }

    fun confirmPendingMove() {
        val session = state.value.session ?: return
        val pending = session.pendingConfirmMove ?: return
        if (!session.humanTurn || expire(session)) return
        val cleared = session.copy(pendingConfirmMove = null)
        submitHumanMove(cleared, pending.uci, bypassGate = false)
    }

    fun cancelPendingMove() {
        mutableState.update { s ->
            val session = s.session ?: return@update s
            s.copy(session = session.copy(pendingConfirmMove = null))
        }
    }

    fun blunderGateTakeBack() {
        val session = state.value.session ?: return
        if (session.pendingBlunderGate == null || session.result != null) return
        mutableState.update { s ->
            s.copy(
                session = session.copy(
                    pendingBlunderGate = null,
                    blunderGateTakebacks = session.blunderGateTakebacks + 1,
                ),
            )
        }
    }

    fun blunderGatePlayAnyway() {
        val session = state.value.session ?: return
        val gate = session.pendingBlunderGate ?: return
        if (!session.humanTurn || expire(session)) return
        val cleared = session.copy(pendingBlunderGate = null)
        submitHumanMove(cleared, gate.uci, bypassGate = true)
    }

    private fun submitHumanMove(session: PlaySession, uci: String, bypassGate: Boolean) {
        if (!bypassGate && session.mode == PlayMode.COACHED && session.talkLevel != CoachTalkLevel.SILENT) {
            val warning = PlayCoach.checkBlunderGate(session.turn.position, uci)
            if (warning != null) {
                mutableState.update { s ->
                    s.copy(
                        session = session.copy(
                            pendingBlunderGate = PendingBlunderGate(warning.uci, warning.san, warning.kind),
                            pendingConfirmMove = null,
                            blunderGateTriggers = session.blunderGateTriggers + 1,
                        ),
                    )
                }
                return
            }
        }
        play(
            session.copy(
                pendingBlunderGate = null,
                pendingConfirmMove = null,
                hintMove = null,
                drawOfferStatus = DrawOfferStatus.NONE,
            ),
            uci,
        )
    }

    fun requestHint() {
        val session = state.value.session ?: return
        if (!session.humanTurn || !state.value.settings.hintsEnabled || session.hintLoading || session.pendingBlunderGate != null) return
        if (expire(session)) return
        hintJob?.cancel()
        val fen = session.turn.position.fen
        mutableState.update { s -> s.copy(session = s.session?.copy(hintLoading = true)) }
        hintJob = viewModelScope.launch {
            val uci = try {
                withTimeoutOrNull(8_000) {
                    engine.bestMove(
                        state.value.settings.startFen,
                        SearchLimit.MoveTime(400),
                        Strength.Full,
                        session.moves.map { it.uci },
                    ).move
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            val current = state.value.session ?: return@launch
            if (current.id != session.id || current.turn.position.fen != fen || current.result != null) return@launch
            val move = uci?.let(Move::parse)?.takeIf { current.turn.position.isLegal(it) }
            mutableState.update { s ->
                s.copy(
                    session = current.copy(
                        hintMove = move,
                        hintLoading = false,
                        hintsUsed = if (move != null) current.hintsUsed + 1 else current.hintsUsed,
                    ),
                )
            }
        }
    }

    fun takeback() {
        val session = state.value.session ?: return
        if (session.result != null || !state.value.settings.takebacks || expire(session)) return
        if (session.pendingBlunderGate != null) {
            blunderGateTakeBack()
            return
        }
        val index = (session.turns.lastIndex - 1 downTo session.minTurnIndex).firstOrNull {
            session.turns[it].position.sideToMove == session.side
        } ?: return
        hintJob?.cancel()
        drawJob?.cancel()
        newTurn(
            session.copy(
                turns = session.turns.take(index + 1),
                engineError = false,
                takebacksUsed = session.takebacksUsed + 1,
                hintMove = null,
                hintLoading = false,
                pendingConfirmMove = null,
                pendingBlunderGate = null,
                coachNote = null,
                previousCoachNote = null,
                drawOfferStatus = DrawOfferStatus.NONE,
                lastShadowSource = null,
                lastShadowMoveSan = null,
            ),
        )
    }

    fun offerDraw() {
        val session = state.value.session ?: return
        if (!session.humanTurn || session.result != null || session.drawOfferStatus == DrawOfferStatus.CHECKING || expire(session)) return
        val position = session.turn.position
        // Too early to offer a draw: the button is disabled until move 15; nothing is "declined".
        if (position.fullmoveNumber < PlayCoach.MIN_DRAW_OFFER_MOVE) return
        drawJob?.cancel()
        val fen = position.fen
        mutableState.update { s -> s.copy(session = session.copy(drawOfferStatus = DrawOfferStatus.CHECKING)) }
        drawJob = viewModelScope.launch {
            val best = try {
                withTimeoutOrNull(5_000) {
                    engine.bestMove(
                        state.value.settings.startFen,
                        SearchLimit.MoveTime(200),
                        Strength.Full,
                        session.moves.map { it.uci },
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            val current = state.value.session ?: return@launch
            if (current.id != session.id || current.turn.position.fen != fen || current.result != null) return@launch
            if (PlayCoach.shouldAcceptDraw(current.turn.position, current.side.opposite, best?.eval)) {
                finish(current.copy(drawOfferStatus = DrawOfferStatus.NONE), null, FinishReason.DRAW_AGREED)
            } else {
                mutableState.update { s -> s.copy(session = current.copy(drawOfferStatus = DrawOfferStatus.DECLINED)) }
            }
        }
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
        hintJob?.cancel()
        drawJob?.cancel()
        turnStarted = monotonicMs()
        val overlay = if (session.humanTurn && session.threatEye) {
            PlayCoach.threatOverlay(session.turn.position, session.side)
        } else {
            ThreatOverlay.Empty
        }
        val prepared = session.copy(
            threatOverlay = overlay,
            hintMove = null,
            hintLoading = false,
            pendingConfirmMove = null,
            drawOfferStatus = DrawOfferStatus.NONE,
        )
        mutableState.update { it.copy(session = prepared, elapsedMs = 0) }
        if (prepared.turn.whiteMs != null) {
            ticker = viewModelScope.launch {
                while (true) {
                    delay(100)
                    val current = state.value.session ?: break
                    if (expire(current)) break
                    mutableState.update { it.copy(elapsedMs = elapsed()) }
                }
            }
        }
        if (!prepared.humanTurn) {
            search = viewModelScope.launch {
                val fen = prepared.turn.position.fen
                val settings = state.value.settings
                val uciPath = prepared.moves.map { it.uci }
                var shadowSource: ShadowMoveSource? = null
                var nemesisSteered = false
                val chosenUci: String? = try {
                    val activeShadow = prepared.shadow
                    val nemesisKey = prepared.nemesisPatternKey
                    if (activeShadow != null) {
                        val pick = shadowPicker.pick(activeShadow, prepared.turn.position, uciPath)
                        shadowSource = pick.source
                        pick.uci ?: withTimeoutOrNull(10_000) {
                            engine.bestMove(
                                settings.startFen,
                                activeShadow.searchLimit,
                                activeShadow.strength,
                                uciPath,
                            ).move
                        }
                    } else if (nemesisKey != null) {
                        val best = withTimeoutOrNull(10_000) {
                            engine.bestMove(
                                settings.startFen,
                                settings.searchLimit,
                                settings.strength,
                                uciPath,
                            )
                        }
                        val steered = NemesisSteering.chooseMove(
                            position = prepared.turn.position,
                            patternKey = nemesisKey,
                            engineBestUci = best?.move,
                            engineEval = best?.eval,
                        )
                        nemesisSteered = steered?.steered == true
                        steered?.uci ?: best?.move
                    } else {
                        val bookMove = if (settings.startFen == Position.START_FEN) {
                            settings.persona?.openingBook?.pickMove(
                                prepared.turn.position.sideToMove,
                                uciPath,
                                prepared.turn.position,
                                bookRandom,
                            )
                        } else {
                            null
                        }
                        bookMove ?: withTimeoutOrNull(10_000) {
                            engine.bestMove(
                                settings.startFen,
                                settings.searchLimit,
                                settings.strength,
                                uciPath,
                            ).move
                        }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    null
                }
                val current = state.value.session ?: return@launch
                if (current.id != prepared.id || current.turn.position.fen != fen || current.result != null) return@launch
                if (chosenUci != null && current.turn.position.isLegal(chosenUci)) {
                    play(current, chosenUci, shadowSource, nemesisSteered)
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

    private fun play(
        session: PlaySession,
        uci: String,
        shadowSource: ShadowMoveSource? = null,
        nemesisSteered: Boolean = false,
    ) {
        val turn = session.turn
        val position = turn.position
        val parsed = Move.parse(uci) ?: return
        if (!position.isLegal(parsed) || expire(session)) return
        val side = position.sideToMove
        val time = state.value.settings.time
        val remaining = turn.remaining(side)?.let { (it - elapsed()).coerceAtLeast(0) + (time?.incrementMs ?: 0) }
        val nextPos = position.play(parsed)
        val san = position.uciToSan(uci)
        val next = PlayTurn(
            nextPos, GameMove(uci, san, clockMs = remaining),
            if (side == Side.WHITE) remaining else turn.whiteMs,
            if (side == Side.BLACK) remaining else turn.blackMs,
        )
        val note = if (session.mode == PlayMode.COACHED && session.talkLevel == CoachTalkLevel.EXPLAINS) {
            PlayCoach.explainMove(position, nextPos, parsed, san, session.side)
        } else {
            null
        }
        // Keep the note on your own move visible after the bot answers (player note, then the reply's note).
        val previous = if (note != null && side != session.side) session.coachNote else null
        val nextShadowSource = if (shadowSource != null) shadowSource else session.lastShadowSource
        val nextShadowSan = if (shadowSource != null) san else session.lastShadowMoveSan
        val repeatedNemesis = side == session.side && session.nemesisPatternKey != null &&
            NemesisSteering.didHumanRepeatPattern(position, parsed, session.nemesisPatternKey)
        val updated = session.copy(
            turns = session.turns + next,
            coachNote = note,
            previousCoachNote = previous,
            lastShadowSource = nextShadowSource,
            lastShadowMoveSan = nextShadowSan,
            nemesisPatternRepeats = if (repeatedNemesis) session.nemesisPatternRepeats + 1 else session.nemesisPatternRepeats,
            nemesisRepeatedMoves = if (repeatedNemesis) session.nemesisRepeatedMoves + san else session.nemesisRepeatedMoves,
            nemesisSteeredMoves = if (nemesisSteered) session.nemesisSteeredMoves + 1 else session.nemesisSteeredMoves,
        )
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
        hintJob?.cancel()
        drawJob?.cancel()
        val nemesisKey = session.nemesisPatternKey
        val humanMoves = session.turns.drop(session.minTurnIndex + 1)
            .count { it.move != null && it.position.sideToMove == session.side.opposite }
        val humanWonOrDrew = (winner == session.side || winner == null) && humanMoves >= 1
        val meaningfulLength = humanMoves >= NemesisSteering.MIN_CLEAN_HUMAN_MOVES || humanWonOrDrew
        val immediateNemesisOutcome = when {
            nemesisKey == null -> null
            session.nemesisPatternRepeats > 0 -> NemesisGameOutcome.PATTERN_REPEATED
            !meaningfulLength -> NemesisGameOutcome.TOO_SHORT
            else -> null
        }
        val finished = PlayResult(winner, reason, nemesisOutcome = immediateNemesisOutcome)
        val settings = state.value.settings
        val result = when (winner) {
            Side.WHITE -> GameResult.WHITE_WINS
            Side.BLACK -> GameResult.BLACK_WINS
            null -> GameResult.DRAW
        }
        val engineName = session.shadow?.pgnName ?: settings.persona?.pgnName ?: "Engine L${settings.level}"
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
        mutableState.update {
            it.copy(
                session = session.copy(
                    result = finished,
                    threatOverlay = ThreatOverlay.Empty,
                    hintMove = null,
                    hintLoading = false,
                    pendingBlunderGate = null,
                    pendingConfirmMove = null,
                    drawOfferStatus = DrawOfferStatus.NONE,
                ),
                elapsedMs = 0,
            )
        }
        if (nemesisKey != null && immediateNemesisOutcome == null) {
            recordCleanNemesisGame(session.id, nemesisKey)
        }
        save()
    }

    private fun recordCleanNemesisGame(sessionId: String, patternKey: String) {
        viewModelScope.launch {
            val outcomePair: Pair<NemesisGameOutcome, Int?>? = try {
                val before = nemesisPort.get(patternKey)
                val after = nemesisPort.recordBotGameClean(patternKey, sessionId)
                when {
                    before != null && (NemesisSeal.BOT_GAME in before.earnedSeals || before.broken) ->
                        NemesisGameOutcome.ALREADY_EARNED to (after?.power ?: before.power)
                    after != null && after.broken ->
                        NemesisGameOutcome.NEMESIS_BROKEN to after.power
                    after != null && NemesisSeal.BOT_GAME in after.earnedSeals ->
                        NemesisGameOutcome.SEAL_EARNED to after.power
                    else -> null
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            if (outcomePair != null) {
                mutableState.update { s ->
                    val current = s.session
                    if (current?.id != sessionId) s
                    else s.copy(
                        session = current.copy(
                            result = current.result?.copy(
                                nemesisOutcome = outcomePair.first,
                                nemesisPowerAfter = outcomePair.second,
                            ),
                        ),
                    )
                }
            }
        }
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
        PlayViewModel(
            engine = engine,
            store = PlayGameStore { game ->
                val dao = data.db.games()
                if (dao.get(game.key) == null) dao.insert(game)
                if (app != null && (game.plies ?: 0) > 0 && data.account.backgroundAnalysisAllowed()) AnalysisScheduler.runSoon(app)
            },
            playerName = { data.account.username() },
            shadowPicker = app?.let { ShadowMovePicker(ShadowMovePicker.androidBandLookup(it)) } ?: ShadowMovePicker(),
            nemesisPort = object : PlayNemesisPort {
                override suspend fun get(patternKey: String): NemesisState? = data.nemeses.get(patternKey)
                override suspend fun recordBotGameClean(patternKey: String, gameKey: String): NemesisState? =
                    data.nemeses.recordBotGameClean(patternKey, gameKey)
            },
        )
    }
})