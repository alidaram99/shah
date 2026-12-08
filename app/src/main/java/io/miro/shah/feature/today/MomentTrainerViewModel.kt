package io.miro.shah.feature.today

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.miro.shah.core.analysis.EngineFact
import io.miro.shah.core.analysis.Thresholds
import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.Notation
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Squares
import io.miro.shah.core.coach.Coach
import io.miro.shah.core.coach.agent.CoachEvent
import io.miro.shah.core.coach.config.CoachSettings
import io.miro.shah.core.coach.template.TemplateCoach
import io.miro.shah.core.data.ShahData
import io.miro.shah.core.engine.Engine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Board instructions for the screen (kept free of Compose types so the ViewModel is testable on the JVM). */
enum class BoardMotion { USER, OPPONENT, UNDO, STEP, NONE }
enum class ArrowType { BEST, THREAT, PLAYED, OPPONENT }
data class ArrowUi(val from: Int, val to: Int, val type: ArrowType)
enum class BadgeType { BEST, EXCELLENT, MISTAKE }

data class BoardUi(
    val fen: String,
    val lastMoveUci: String? = null,
    val motion: BoardMotion = BoardMotion.NONE,
    /** Incremented on every change so the screen re-applies the position (same FEN after an undo, etc.). */
    val version: Int = 0,
    val interactive: Boolean = false,
    val arrows: List<ArrowUi> = emptyList(),
    val hintSquare: Int? = null,
    val badge: Pair<Int, BadgeType>? = null,
)

/** What the coach card says (resolved to AR/EN strings by the screen). */
sealed interface MomentFeedback {
    /** "You played X here. Find a better move." */
    data class Prompt(val playedSan: String?) : MomentFeedback
    data object Checking : MomentFeedback
    /** Wrong move: "Not this one. After {move}, {opponent} plays {reply}." [line] = SAN of the refutation. */
    data class Wrong(val moveSan: String, val replySan: String?, val line: List<String>, val sameAsGame: Boolean, val tries: Int) : MomentFeedback
    data class Correct(val moveSan: String, val best: Boolean, val bestSan: String?) : MomentFeedback
    data class Revealed(val bestSan: String) : MomentFeedback
    data object EngineError : MomentFeedback
}

enum class TrainerPhase { LOADING, MISSING, SOLVING, CHECKING, WRONG, REPLAY, SOLVED, REVEALED, SUMMARY }

data class AiExplanation(val text: String, val streaming: Boolean, val toolLine: String?, val checkedByEngine: Boolean, val error: String?)

data class SummaryItem(val key: MomentKey, val opponent: String?, val moveNumber: Int, val status: MomentStatus)

data class MomentTrainerUi(
    val phase: TrainerPhase = TrainerPhase.LOADING,
    /** Position of this moment in the run (0-based); the run has no fixed length. */
    val index: Int = 0,
    val moment: TrainingMoment? = null,
    val board: BoardUi = BoardUi(Position.START.fen),
    val feedback: MomentFeedback? = null,
    /** Two-step hint ladder: 1 = ring on the piece to move, 2 = arrow of the move. */
    val hintLevel: Int = 0,
    val wrongTries: Int = 0,
    /** Template-coach sentences from the verified facts (shown after the moment ends, and as "Why?" after a wrong try). */
    val explanation: String? = null,
    val moveContext: io.miro.shah.core.coach.coachmode.MoveContext? = null,
    val ai: AiExplanation? = null,
    val aiAvailable: Boolean = false,
    val summary: List<SummaryItem> = emptyList(),
    val puzzleTheme: String? = null,
    val puzzleMinRating: Int? = null,
    val puzzleMaxRating: Int? = null,
)

/** Streams a deeper explanation of a moment from the AI coach (only when a key is set). */
interface MomentExplainer {
    fun available(): Boolean
    fun explain(moment: TrainingMoment, triedSan: String?): kotlinx.coroutines.flow.Flow<CoachEvent>
}

/**
 * T1 Moment trainer: the position from his game before the mistake; he plays a move; the engine judges it (the
 * stored answer is accepted at once, any other move within [Thresholds.EXCELLENT] win-chance points of the best
 * counts too). Wrong → kind feedback + the refutation line step by step; the attempt is recorded once per moment
 * (found = first try without the answer shown) and the position joins his spaced reviews.
 *
 * There is no daily plan or cap (wave 9): after [start], "Next moment" serves the selector's next untried moment
 * from his games for as long as he wants; the summary only appears when Shah has no untried moment left.
 */
class MomentTrainerViewModel(
    private val repo: TrainingRepository,
    private val judge: MoveJudge,
    private val settings: () -> CoachSettings,
    private val start: MomentKey,
    private val explainer: MomentExplainer? = null,
    private val clock: TodayClock = TodayClock.System,
    private val undoDelayMs: Long = 600,
) : ViewModel() {

    private val _state = MutableStateFlow(MomentTrainerUi())
    val state: StateFlow<MomentTrainerUi> = _state.asStateFlow()

    /** Moments shown in this run, in order (grows as he goes; no cap). */
    private val keys = mutableListOf(start)
    private var since: Long = clock.now()
    private var recorded = false
    private var recording: Job? = null
    private var judging: Job? = null
    private var aiJob: Job? = null
    private var replay: List<Pair<String, String>> = emptyList()
    private var replayAt = 0

    init { load(start) }

    private fun template() = settings().let { TemplateCoach(it.language, it.dialect) }

    private fun load(key: MomentKey) {
        viewModelScope.launch {
            _state.update { it.copy(phase = TrainerPhase.LOADING) }
            if (key !in keys) keys += key
            recording?.join()
            val moment = runCatching { repo.observeMoments(listOf(key)).first().firstOrNull() }.getOrNull()
            if (moment == null) {
                _state.update { it.copy(phase = TrainerPhase.MISSING, moment = null) }
                return@launch
            }
            show(moment)
        }
    }

    private fun show(m: TrainingMoment) {
        recorded = false
        aiJob?.cancel()
        _state.value = MomentTrainerUi(
            phase = TrainerPhase.SOLVING,
            index = keys.indexOf(m.key).coerceAtLeast(0),
            moment = m,
            board = BoardUi(m.fen, interactive = true),
            feedback = MomentFeedback.Prompt(m.playedSan),
            explanation = factsText(m),
            aiAvailable = explainer?.available() == true,
            puzzleTheme = m.themes.firstNotNullOfOrNull { PuzzleThemeFor.pattern(it) },
        )
    }

    /** The verified facts of the game moment, as the template coach says them. */
    private fun factsText(m: TrainingMoment): String? {
        val coach = template()
        val main = m.facts.filter { it !is EngineFact }.take(2).map { coach.fact(it, m.mySide, m.mySide) }
        val engine = m.facts.filterIsInstance<EngineFact>().firstOrNull()?.let { coach.fact(it, m.mySide, m.mySide) }
        return (main.ifEmpty { listOfNotNull(engine) }).filter { it.isNotBlank() }.joinToString(" ").ifBlank { null }
    }

    /** The board's move callback. */
    fun onMove(uci: String) {
        val s = _state.value
        val m = s.moment ?: return
        if (s.phase != TrainerPhase.SOLVING && s.phase != TrainerPhase.WRONG) return
        val pos = m.position ?: return
        if (!pos.isLegal(uci)) return
        val san = pos.uciToSan(uci)
        val after = pos.play(uci)
        _state.update {
            it.copy(
                board = it.board.copy(fen = after.fen, lastMoveUci = uci, motion = BoardMotion.USER, version = it.board.version + 1,
                    interactive = false, arrows = emptyList(), hintSquare = null),
            )
        }
        // A move that mates is as good as a move can be: no need to ask the engine.
        if (uci in m.solutions || after.isCheckmate) { solved(m, uci, san, best = true); return }
        _state.update { it.copy(phase = TrainerPhase.CHECKING, feedback = MomentFeedback.Checking) }
        judging = viewModelScope.launch {
            val verdict = try {
                judge.judge(m.fen, uci)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (verdict == null) {
                _state.update { it.copy(phase = TrainerPhase.WRONG, feedback = MomentFeedback.EngineError) }
                undo(m)
                return@launch
            }
            if (verdict.loss <= SUCCESS_LOSS) { solved(m, uci, san, best = false, reply = verdict.reply); return@launch }
            val tries = _state.value.wrongTries + 1
            val line = Notation.sanLine(after, verdict.reply.take(REFUTATION_PLIES)).orEmpty()
            replay = buildReplay(pos, listOf(uci) + verdict.reply.take(line.size))
            _state.update {
                it.copy(
                    phase = TrainerPhase.WRONG, wrongTries = tries,
                    feedback = MomentFeedback.Wrong(san, line.firstOrNull(), line, uci == m.playedUci, tries),
                    moveContext = m.practiceMove(uci, io.miro.shah.core.coach.coachmode.Verdict.MISTAKE, verdict.reply),
                    board = it.board.copy(badge = Move.parse(uci)!!.to to BadgeType.MISTAKE),
                )
            }
            undo(m)
        }
    }

    private suspend fun undo(m: TrainingMoment) {
        delay(undoDelayMs)
        _state.update {
            if (it.moment?.key != m.key || it.phase != TrainerPhase.WRONG) it
            else it.copy(board = BoardUi(m.fen, motion = BoardMotion.UNDO, version = it.board.version + 1, interactive = true,
                hintSquare = hintSquareFor(m, it.hintLevel), arrows = hintArrowsFor(m, it.hintLevel)))
        }
    }

    private fun buildReplay(start: Position, uci: List<String>): List<Pair<String, String>> {
        var p = start
        val out = ArrayList<Pair<String, String>>()
        for (u in uci) {
            if (!p.isLegal(u)) break
            p = p.play(u)
            out += p.fen to u
        }
        return out
    }

    /** "Show me why": steps through the refutation on the board; [stepReplay] advances, [endReplay] returns. */
    fun showWhy() {
        val s = _state.value
        val m = s.moment ?: return
        if (s.phase != TrainerPhase.WRONG || replay.isEmpty()) return
        replayAt = 0
        _state.update {
            it.copy(phase = TrainerPhase.REPLAY, board = BoardUi(m.fen, motion = BoardMotion.NONE, version = it.board.version + 1))
        }
        stepReplay()
    }

    /** Next move of the refutation line; returns false when the line is finished. */
    fun stepReplay(): Boolean {
        val s = _state.value
        if (s.phase != TrainerPhase.REPLAY) return false
        if (replayAt >= replay.size) return false
        val (fen, uci) = replay[replayAt++]
        _state.update { it.copy(board = BoardUi(fen, uci, BoardMotion.STEP, it.board.version + 1)) }
        return replayAt < replay.size
    }

    fun endReplay() {
        val m = _state.value.moment ?: return
        if (_state.value.phase != TrainerPhase.REPLAY) return
        _state.update {
            it.copy(phase = TrainerPhase.WRONG, board = BoardUi(m.fen, motion = BoardMotion.UNDO, version = it.board.version + 1,
                interactive = true, hintSquare = hintSquareFor(m, it.hintLevel), arrows = hintArrowsFor(m, it.hintLevel)))
        }
    }

    fun hint() {
        val s = _state.value
        val m = s.moment ?: return
        if (s.phase != TrainerPhase.SOLVING && s.phase != TrainerPhase.WRONG) return
        val level = (s.hintLevel + 1).coerceAtMost(2)
        _state.update { it.copy(hintLevel = level, board = it.board.copy(hintSquare = hintSquareFor(m, level), arrows = hintArrowsFor(m, level))) }
    }

    private fun hintSquareFor(m: TrainingMoment, level: Int): Int? =
        if (level >= 1) m.bestUci?.let { Move.parse(it)?.from } else null

    private fun hintArrowsFor(m: TrainingMoment, level: Int): List<ArrowUi> =
        if (level >= 2) listOfNotNull(m.bestUci?.let(Move::parse)?.let { ArrowUi(it.from, it.to, ArrowType.BEST) }) else emptyList()

    /** "Show answer": plays the best move and explains; the moment is marked "revisit". */
    fun reveal() {
        val s = _state.value
        val m = s.moment ?: return
        if (s.phase != TrainerPhase.SOLVING && s.phase != TrainerPhase.WRONG) return
        judging?.cancel()
        val best = m.bestUci ?: return
        val pos = m.position ?: return
        val after = pos.play(best)
        _state.update {
            it.copy(
                phase = TrainerPhase.REVEALED,
                feedback = MomentFeedback.Revealed(pos.uciToSan(best)),
                moveContext = m.practiceMove(best, io.miro.shah.core.coach.coachmode.Verdict.BEST),
                board = BoardUi(after.fen, best, BoardMotion.OPPONENT, it.board.version + 1,
                    arrows = listOfNotNull(Move.parse(best)?.let { mv -> ArrowUi(mv.from, mv.to, ArrowType.BEST) })),
            )
        }
        record(m, found = false, revealed = true)
    }

    private fun solved(m: TrainingMoment, uci: String, san: String, best: Boolean, reply: List<String> = emptyList()) {
        val s = _state.value
        val to = Move.parse(uci)!!.to
        _state.update {
            it.copy(
                phase = TrainerPhase.SOLVED,
                feedback = MomentFeedback.Correct(san, best, if (best) null else m.bestSan),
                moveContext = m.practiceMove(uci, if (best) io.miro.shah.core.coach.coachmode.Verdict.BEST
                    else io.miro.shah.core.coach.coachmode.Verdict.EXCELLENT, reply),
                board = it.board.copy(interactive = false, hintSquare = null, badge = to to if (best) BadgeType.BEST else BadgeType.EXCELLENT,
                    arrows = if (best) emptyList() else listOfNotNull(m.bestUci?.let(Move::parse)?.let { mv -> ArrowUi(mv.from, mv.to, ArrowType.BEST) })),
            )
        }
        record(m, found = s.wrongTries == 0 && s.hintLevel < 2, revealed = false)
    }

    private fun record(m: TrainingMoment, found: Boolean, revealed: Boolean) {
        if (recorded) return
        recorded = true
        recording = viewModelScope.launch { runCatching { repo.recordMomentAttempt(m.key, found, revealed) } }
    }

    /** "Next moment": the selector's next untried moment from his games; the summary only when none is left. */
    fun next() {
        val s = _state.value
        if (s.phase != TrainerPhase.SOLVED && s.phase != TrainerPhase.REVEALED) return
        advance()
    }

    internal fun afterAttemptSaved(next: () -> Unit) {
        viewModelScope.launch {
            recording?.join()
            next()
        }
    }

    /** "Skip" a moment without recording anything (it stays untried and can come back later). */
    fun skip() {
        val s = _state.value
        if (!s.board.interactive) return
        advance()
    }

    private fun advance() {
        _state.update { it.copy(phase = TrainerPhase.LOADING) }
        viewModelScope.launch {
            recording?.join()
            val nextKey = runCatching { repo.observeCandidates(CANDIDATE_WINDOW).first() }.getOrDefault(emptyList())
                .map { it.key }.firstOrNull { it !in keys }
            if (nextKey != null) load(nextKey) else showSummary()
        }
    }

    private fun showSummary() {
        aiJob?.cancel()
        viewModelScope.launch {
            recording?.join()
            val attempts = runCatching { repo.observeMomentAttempts().first() }.getOrDefault(emptyList())
            val moments = runCatching { repo.observeMoments(keys).first() }.getOrDefault(emptyList())
            val items = moments.map { SummaryItem(it.key, it.opponent, it.moveNumber, TodayLogic.status(it.key, attempts, since)) }
            _state.update { it.copy(phase = TrainerPhase.SUMMARY, summary = items) }
        }
    }

    /** Retry after "Couldn't check your move". */
    fun retryCheck() {
        val m = _state.value.moment ?: return
        if (_state.value.feedback == MomentFeedback.EngineError) {
            _state.update { it.copy(phase = TrainerPhase.SOLVING, feedback = MomentFeedback.Prompt(m.playedSan),
                board = BoardUi(m.fen, motion = BoardMotion.NONE, version = it.board.version + 1, interactive = true)) }
        }
    }

    /** "Explain more" (AI coach, only with a key): streams 2–4 sentences grounded by the coach's engine tools. */
    fun explainMore() {
        val s = _state.value
        val m = s.moment ?: return
        val ex = explainer?.takeIf { it.available() } ?: return
        val tried = (s.feedback as? MomentFeedback.Wrong)?.moveSan
        aiJob?.cancel()
        _state.update { it.copy(ai = AiExplanation("", true, null, false, null)) }
        aiJob = viewModelScope.launch {
            try {
                ex.explain(m, tried).collect { ev ->
                    _state.update { st ->
                        val cur = st.ai ?: AiExplanation("", true, null, false, null)
                        st.copy(ai = when (ev) {
                            CoachEvent.Thinking -> cur
                            is CoachEvent.ToolRunning -> cur.copy(toolLine = ev.label)
                            is CoachEvent.Text -> cur.copy(text = cur.text + ev.text, toolLine = null)
                            is CoachEvent.Done -> cur.copy(text = ev.reply.text, streaming = false, toolLine = null,
                                checkedByEngine = ev.reply.lines.any { it.engineBacked })
                            is CoachEvent.Failed -> cur.copy(streaming = false, toolLine = null, error = ev.message)
                        })
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(ai = it.ai?.copy(streaming = false, error = e.message ?: "")) }
            }
        }
    }

    companion object {
        /** A move within this many win-chance points of the engine's best counts as solved ("excellent"). */
        const val SUCCESS_LOSS = Thresholds.EXCELLENT
        const val REFUTATION_PLIES = 4
        /** How many of the selector's best untried moments are looked at to find the next one (a window, not a cap). */
        const val CANDIDATE_WINDOW = 50

        /**
         * Factory over `:core:data` + `:core:engine` (+ `:core:coach` for "Explain more" when a key is set).
         * [start] = the moment to open (from home, a game review or "Nadeem knows you").
         */
        fun factory(
            data: ShahData,
            engine: Engine,
            coachSettings: () -> CoachSettings,
            start: MomentKey,
            coach: Coach? = null,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                MomentTrainerViewModel(
                    ShahTrainingRepository(data), EngineMoveJudge(engine), coachSettings, start,
                    coach?.let { CoachMomentExplainer(it, coachSettings) },
                )
            }
        }
    }
}

/** [MomentExplainer] over the `:core:coach` facade: a fresh one-question session with the position attached. */
class CoachMomentExplainer(private val coach: Coach, private val settings: () -> CoachSettings) : MomentExplainer {
    override fun available(): Boolean = coach.usesAi()

    override fun explain(moment: TrainingMoment, triedSan: String?): kotlinx.coroutines.flow.Flow<CoachEvent> {
        val ar = settings().language == io.miro.shah.core.coach.config.CoachLanguage.AR
        val played = moment.playedSan
        val best = moment.bestSan
        val q = if (ar) buildString {
            append("في هذا الموقف من مباراتي")
            played?.let { append(" لعبت ⁦$it⁩") }
            best?.let { append(" والمحرّك يفضّل ⁦$it⁩") }
            triedSan?.let { append(". جرّبت ⁦$it⁩") }
            append(". اشرح لي باختصار (2–4 جمل) لماذا، وما الفكرة التي يجب أن أتذكرها.")
        } else buildString {
            append("In this position from my game")
            played?.let { append(" I played $it") }
            best?.let { append(" and the engine prefers $it") }
            triedSan?.let { append(". I tried $it") }
            append(". Explain briefly (2–4 sentences) why, and the idea I should remember.")
        }
        val attachment = io.miro.shah.core.coach.agent.CoachAttachment(fen = moment.fen, gameId = moment.key.gameKey, ply = moment.key.ply)
        return coach.ask(io.miro.shah.core.coach.agent.CoachSession(), q, attachment)
    }
}

/** Square helper for the screen. */
internal fun squareOf(name: String): Int = Squares.sq(name)
