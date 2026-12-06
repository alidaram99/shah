package io.miro.shah.feature.review

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.miro.shah.core.analysis.EngineFact
import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.coach.coachmode.CoachTurn
import io.miro.shah.core.coach.coachmode.DialogStep
import io.miro.shah.core.coach.coachmode.Expect
import io.miro.shah.core.coach.coachmode.LineKind
import io.miro.shah.core.coach.coachmode.MarkKind
import io.miro.shah.core.coach.coachmode.MomentDialog
import io.miro.shah.core.coach.coachmode.MoveExplainer
import io.miro.shah.core.coach.coachmode.MoveExplanation
import io.miro.shah.core.coach.template.TemplateCoach
import io.miro.shah.core.data.GameDetail
import io.miro.shah.core.data.ShahData
import io.miro.shah.core.data.analysis.GameAnalysisOutcome
import io.miro.shah.core.data.db.JobStatus
import io.miro.shah.core.engine.Engine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.CoroutineContext

/** The data the review needs: `:core:data` in the app, a fake in tests. */
interface ReviewSource {
    fun observe(gameId: String): Flow<GameDetail?>

    /** Foreground analysis of one game (engine run now); progress arrives through [observe]'s job. */
    suspend fun analyseNow(gameId: String): GameAnalysisOutcome
}

/** [ReviewSource] over [ShahData] (repositories + the analysis pipeline). */
class ShahDataReviewSource(private val data: ShahData) : ReviewSource {
    override fun observe(gameId: String): Flow<GameDetail?> = data.games.observeDetail(gameId)
    override suspend fun analyseNow(gameId: String): GameAnalysisOutcome = data.analysisPipeline().analyzeGame(gameId)
}

enum class ReviewTab { SUMMARY, MOVES }

/** State of Shah's own analysis of this game. */
sealed interface AnalysisUi {
    data object Ready : AnalysisUi
    /** [foreground]: started from this screen ("Analyse now"); otherwise the background worker. */
    data class Running(val fraction: Float, val foreground: Boolean) : AnalysisUi
    data object Queued : AnalysisUi
    data object NotStarted : AnalysisUi
    data object Failed : AnalysisUi
    /** Cannot be analysed (no moves / unfinished / unreadable). */
    data object Unavailable : AnalysisUi
}

sealed interface ReviewLoad {
    data object Loading : ReviewLoad
    data object NotFound : ReviewLoad
    data class NoMoves(val header: ReviewHeader) : ReviewLoad
    data class Corrupt(val header: ReviewHeader, val pgn: String?) : ReviewLoad
    data class Ready(val game: ReviewGame) : ReviewLoad
}

/** Feedback for one try in retry mode (structured; the UI words it). */
sealed interface RetryFeedback {
    data class Found(val san: String) : RetryFeedback
    data class AlsoGood(val san: String, val bestSan: String?) : RetryFeedback
    /** [reason]: template-coach sentence from verified facts, if any. */
    data class Wrong(val san: String, val replySan: String?, val reason: String?, val sameAsGame: Boolean) : RetryFeedback
    data class NotBest(val san: String) : RetryFeedback
    data class Revealed(val bestSan: String) : RetryFeedback
}

sealed interface ReviewMode {
    data object Browse : ReviewMode

    /** Coach mode: a shown line (punishment, best line, the played idea) stepped on the board with captions. */
    data class Line(val play: LinePlayback) : ReviewMode

    /** Coach mode: the moment dialog for [forPly] (ask → try → hints → explain → follow-up → transfer). */
    data class Dialog(val forPly: Int) : ReviewMode

    /** Stepping through the engine's best line instead of move [forPly]. [index] 0 = the position before it. */
    data class BestLine(val forPly: Int, val startFen: String, val line: List<String>, val index: Int, val loading: Boolean = false) : ReviewMode {
        val fen: String get() = fenAfter(startFen, line.take(index))
        val lastMove: Move? get() = if (index == 0) null else Move.parse(line[index - 1])
        val nextMove: String? get() = line.getOrNull(index)
    }

    /** "Try the best move": the player looks for a better move than [forPly]'s. */
    data class Retry(
        val forPly: Int,
        val startFen: String,
        val side: Side,
        val bestUci: String?,
        /** Position on the board (start, or after the tried move). */
        val fen: String,
        val tried: String? = null,
        val judging: Boolean = false,
        val feedback: RetryFeedback? = null,
        /** Refutation of a wrong try: the opponent's answer, drawn as a threat arrow. */
        val replyUci: String? = null,
        val attempts: Int = 0,
    ) : ReviewMode {
        val awaitingMove: Boolean get() = tried == null && !judging
    }
}

private fun fenAfter(start: String, uci: List<String>): String {
    var p = Position.fromFen(start)
    for (u in uci) p = p.play(u)
    return p.fen
}

/** What the board shows (pure; the screen maps it to `ChessBoard` decorations). */
data class BoardView(
    val fen: String,
    val lastMove: Move?,
    val arrows: List<ArrowSpec>,
    val badge: Pair<Int, MoveLabel>?,
    /** Side that may move on the board (retry mode), else null = read only. */
    val movable: Side?,
    /** Key squares ringed by the coach (targets, the piece in danger). */
    val circles: List<String> = emptyList(),
    /** Hint ladder H4: the piece to move (pulsing ring). */
    val hint: String? = null,
)

data class ReviewUiState(
    val load: ReviewLoad = ReviewLoad.Loading,
    val tab: ReviewTab = ReviewTab.SUMMARY,
    /** Position index on the main line: 0 = start, i = after ply i. */
    val index: Int = 0,
    val mode: ReviewMode = ReviewMode.Browse,
    val analysis: AnalysisUi = AnalysisUi.NotStarted,
    val flipped: Boolean = false,
    val explanation: Explanation? = null,
    /** Template-coach sentence on the decisive moment for the summary card (from verified facts). */
    val summaryMomentText: String? = null,
    val summaryMomentPly: Int? = null,
    val engineAvailable: Boolean = true,
    /** Coach mode explanation of the current move (three depths); null while computing or without a label. */
    val coachMode: MoveExplanation? = null,
    val coachLoading: Boolean = false,
    /** Depth 2 (full reasoning) is open. */
    val fullDepth: Boolean = false,
    /** The moment dialog's current turn (mode [ReviewMode.Dialog]). */
    val dialog: CoachTurn? = null,
    /** A move tried in the dialog (board shows it with its badge and the engine's answer). */
    val dialogTried: String? = null,
    val dialogTriedLabel: MoveLabel? = null,
    val dialogReply: String? = null,
    val dialogJudging: Boolean = false,
    /** One-shot: open puzzles with this theme ("same idea, new position"). */
    val transferTheme: String? = null,
) {
    val game: ReviewGame? get() = (load as? ReviewLoad.Ready)?.game
    val currentPly: ReviewPly? get() = game?.plies?.getOrNull(index - 1)

    val canShowBest: Boolean get() = currentPly?.let { it.bestLine.isNotEmpty() || it.bestUci != null || engineAvailable } == true
    val canRetry: Boolean get() = currentPly?.let { p -> (p.bestUci != null || p.bestLine.isNotEmpty() || engineAvailable) } == true &&
        currentPly?.label?.isError == true

    fun board(): BoardView? {
        val g = game ?: return null
        return when (val m = mode) {
            is ReviewMode.BestLine -> BoardView(
                fen = m.fen, lastMove = m.lastMove,
                arrows = listOfNotNull(m.nextMove?.let { ArrowSpec.of(it, ArrowRole.BEST) }),
                badge = null, movable = null,
            )
            is ReviewMode.Retry -> BoardView(
                fen = m.fen, lastMove = m.tried?.let(Move::parse),
                arrows = listOfNotNull(m.replyUci?.let { ArrowSpec.of(it, ArrowRole.THREAT) }),
                badge = m.tried?.let { t ->
                    val label = when (m.feedback) {
                        is RetryFeedback.Found -> MoveLabel.BEST
                        is RetryFeedback.AlsoGood -> MoveLabel.EXCELLENT
                        else -> null
                    }
                    label?.let { Move.parse(t)!!.to to it }
                },
                movable = if (m.awaitingMove) m.side else null,
            )
            is ReviewMode.Line -> {
                val step = m.play.step
                BoardView(
                    fen = m.play.fen, lastMove = m.play.lastMove,
                    arrows = listOfNotNull(m.play.line.steps.getOrNull(m.play.index)?.let { ArrowSpec.of(it.uci, ArrowRole.THREAT) }),
                    badge = step?.badge?.toLabel()?.let { l -> Move.parse(step.uci)!!.to to l }, movable = null,
                )
            }
            is ReviewMode.Dialog -> {
                val t = dialog
                val p = g.plies.getOrNull(m.forPly - 1)
                when {
                    t == null || p == null -> BoardView(g.fenAt(index), null, emptyList(), null, null)
                    dialogTried != null -> BoardView(
                        fen = Position.fromFen(p.fenBefore).play(dialogTried).fen, lastMove = Move.parse(dialogTried),
                        arrows = listOfNotNull(dialogReply?.let { ArrowSpec.of(it, ArrowRole.THREAT) }),
                        badge = dialogTriedLabel?.let { Move.parse(dialogTried)!!.to to it }, movable = null,
                    )
                    t.step == DialogStep.TRY -> BoardView(t.fen, null, emptyList(), null,
                        movable = if (t.expect == Expect.MOVE && !dialogJudging) sideToMove(t.fen) else null,
                        circles = t.marks.filter { it.kind == MarkKind.TARGET }.map { it.square },
                        hint = t.marks.firstOrNull { it.kind == MarkKind.PIECE }?.square)
                    t.step == DialogStep.ASK -> {
                        val shown = t.shownMove
                        BoardView(t.fen, shown?.let(Move::parse), emptyList(),
                            badge = if (shown == p.uci) p.label?.let { p.move.to to it } else null, movable = null)
                    }
                    else -> {
                        // Explain / follow-up / transfer: the found (or revealed) move on the board with its badge.
                        val shown = t.shownMove ?: p.uci
                        val after = runCatching { Position.fromFen(p.fenBefore).play(shown).fen }.getOrDefault(p.fenAfter)
                        val label = if (shown == p.uci) p.label else MoveLabel.BEST
                        val e = coachMode
                        BoardView(
                            fen = after, lastMove = Move.parse(shown),
                            arrows = listOfNotNull(e?.threatUci?.takeIf { shown == p.uci }?.let { ArrowSpec.of(it, ArrowRole.THREAT) }),
                            badge = label?.let { Move.parse(shown)!!.to to it }, movable = null,
                            circles = e?.keySquares.orEmpty(),
                        )
                    }
                }
            }
            ReviewMode.Browse -> {
                val p = currentPly
                val arrows = ArrayList<ArrowSpec>()
                val e = coachMode
                if (p != null && p.label?.isError == true) {
                    val best = p.bestUci ?: p.bestLine.firstOrNull()
                    if (best != null && best != p.uci) ArrowSpec.of(best, ArrowRole.BEST)?.let(arrows::add)
                    (threatAfter(p) ?: e?.threatUci?.takeIf { Position.fromFen(p.fenAfter).isLegal(it) })
                        ?.let { ArrowSpec.of(it, ArrowRole.THREAT) }?.let(arrows::add)
                }
                BoardView(
                    fen = g.fenAt(index), lastMove = p?.move, arrows = arrows,
                    badge = p?.label?.let { p.move.to to it }, movable = null,
                    circles = if (fullDepth) e?.keySquares.orEmpty() else emptyList(),
                )
            }
        }
    }
}

/**
 * Game review (SCREENS R1): Summary then Moves. Labels come from Shah's analysis when ready, else from the
 * chesskey import; explanations come from the template coach over stored facts; the engine is used only for
 * "Try the best move" judging, a missing best line and the foreground "Analyse now" run.
 */
class ReviewViewModel(
    private val gameId: String,
    private val source: ReviewSource,
    private val engine: Engine?,
    coach: TemplateCoach,
    /** Start the foreground analysis automatically for unanalysed games played in Shah (P3 → "Review this game"). */
    private val autoAnalyseShahGames: Boolean = true,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    private val initialPly: Int? = null,
    /** Where coach-mode explanations are computed (board searches; off the main thread). */
    private val compute: CoroutineContext = Dispatchers.Default,
    /** Coach mode: key moments open in ask-before-reveal (Settings › Nadeem; "reveal" is always one tap away). */
    private val askBeforeReveal: Boolean = true,
) : ViewModel(scope) {

    private val explainer = ReviewExplainer(coach)
    private val coachExplainer = MoveExplainer(coach)
    private val coachTemplate = coach
    private val explained = HashMap<Int, MoveExplanation>()
    private var coachJob: Job? = null
    private var lineJob: Job? = null
    private var moment: MomentDialog? = null
    /** Plies whose dialog was finished or skipped in this visit (not asked again). */
    private val asked = HashSet<Int>()
    private val judge = RetryJudge(engine)
    private val _state = MutableStateFlow(ReviewUiState(engineAvailable = engine != null))
    val state: StateFlow<ReviewUiState> = _state.asStateFlow()

    private var analysisJob: Job? = null
    private var engineJob: Job? = null
    private var firstLoad = true

    init {
        viewModelScope.launch { source.observe(gameId).collect(::onDetail) }
    }

    private fun onDetail(detail: GameDetail?) {
        if (detail == null) {
            _state.update { it.copy(load = ReviewLoad.NotFound) }
            return
        }
        val load = when (val b = ReviewBuilder.build(detail)) {
            is ReviewBuild.Ok -> ReviewLoad.Ready(b.game)
            is ReviewBuild.NoMoves -> ReviewLoad.NoMoves(b.header)
            is ReviewBuild.Corrupt -> ReviewLoad.Corrupt(b.header, b.pgn)
        }
        val game = (load as? ReviewLoad.Ready)?.game
        _state.update { s ->
            val openAt = initialPly.takeIf { firstLoad && game != null }
            val index = (openAt ?: s.index).coerceIn(0, game?.plyCount ?: 0)
            s.copy(
                load = load, index = index, tab = if (openAt != null) ReviewTab.MOVES else s.tab,
                flipped = if (firstLoad) game?.header?.mySide == Side.BLACK else s.flipped,
                analysis = analysisOf(detail, game),
            ).withDerived()
        }
        if (game != null) refreshCoach(startDialog = firstLoad && initialPly != null)
        if (firstLoad && game != null) {
            firstLoad = false
            if (autoAnalyseShahGames && !game.shahAnalysed && game.header.source in AUTO_ANALYSED_SOURCES &&
                detail.job?.status != JobStatus.RUNNING && detail.job?.status != JobStatus.SKIPPED
            ) analyseNow()
        }
    }

    private fun analysisOf(detail: GameDetail, game: ReviewGame?): AnalysisUi {
        val fg = analysisJob?.isActive == true
        val job = detail.job
        return when {
            game?.shahAnalysed == true || (game?.hasEvals() == true && detail.shown?.level == "full") -> AnalysisUi.Ready
            game == null -> AnalysisUi.Unavailable
            job?.status == JobStatus.RUNNING -> AnalysisUi.Running(job.fraction, fg)
            fg -> AnalysisUi.Running(job?.fraction ?: 0f, true)
            job?.status == JobStatus.QUEUED -> AnalysisUi.Queued
            job?.status == JobStatus.FAILED -> AnalysisUi.Failed
            job?.status == JobStatus.SKIPPED -> AnalysisUi.Unavailable
            else -> AnalysisUi.NotStarted
        }
    }

    private fun ReviewUiState.withDerived(): ReviewUiState {
        val g = game ?: return copy(explanation = null)
        val you = g.header.mySide
        val p = currentPly
        val exp = p?.let { explainer.explain(it, you) }
        val decisive = g.moments.filter { it.mine && it.label?.isError == true }.minByOrNull { it.ply }
            ?.let { m -> g.plies[m.ply - 1] }
        val momentText = decisive?.let { d ->
            val f = d.facts.firstOrNull { it !is EngineFact }
            f?.let { explainer.fact(it, you, d.side) }
        }
        return copy(explanation = exp, summaryMomentText = momentText, summaryMomentPly = decisive?.ply)
    }

    // ------------------------------------------------------------------ navigation

    fun selectTab(tab: ReviewTab) = _state.update { it.copy(tab = tab) }

    fun goTo(index: Int) = goTo(index, startDialog = false)

    private fun goTo(index: Int, startDialog: Boolean) {
        cancelEngineWork()
        lineJob?.cancel()
        moment = null
        _state.update { s ->
            val n = s.game?.plyCount ?: 0
            val i = index.coerceIn(0, n)
            s.copy(index = i, mode = ReviewMode.Browse, dialog = null, dialogTried = null, dialogReply = null, dialogTriedLabel = null,
                dialogJudging = false, fullDepth = if (i == s.index) s.fullDepth else false).withDerived()
        }
        refreshCoach(startDialog)
    }

    fun next() = state.value.let { s -> when (s.mode) { is ReviewMode.BestLine -> bestLineStep(1); is ReviewMode.Line -> lineStep(1); else -> goTo(s.index + 1) } }
    fun prev() = state.value.let { s -> when (s.mode) { is ReviewMode.BestLine -> bestLineStep(-1); is ReviewMode.Line -> lineStep(-1); else -> goTo(s.index - 1) } }
    fun first() = goTo(0)
    fun last() = goTo(state.value.game?.plyCount ?: 0)

    /** ◆: the next key moment after the current move (wraps to the first). */
    fun nextKeyMoment() {
        val g = state.value.game ?: return
        val plies = g.moments.map { it.ply }.ifEmpty { g.plies.filter { it.label?.isError == true && it.owner }.map { it.ply } }
        if (plies.isEmpty()) return
        val next = plies.firstOrNull { it > state.value.index } ?: plies.first()
        goTo(next, startDialog = true)
    }

    /** Summary → Moves at [ply] (eval graph, key-moment row): a key moment opens in ask-before-reveal. */
    fun openAt(ply: Int) {
        goTo(ply, startDialog = true)
        selectTab(ReviewTab.MOVES)
    }

    /** A SAN chip in coach text was tapped: show that move of the game (nearest to where the user is); else nothing. */
    fun showSan(san: String) {
        val s = state.value
        val g = s.game ?: return
        val near = if (s.tab == ReviewTab.MOVES) s.index else s.summaryMomentPly ?: s.index
        plyForSan(g.plies, san, near)?.let(::openAt)
    }

    /** "Start review": Moves at the first key moment (own mistakes first), else move 1. */
    fun startReview() {
        val g = state.value.game ?: return
        val first = g.moments.filter { it.mine }.minByOrNull { it.ply }?.ply ?: g.moments.minByOrNull { it.ply }?.ply ?: 1
        openAt(first.coerceAtMost(g.plyCount))
    }

    fun flip() = _state.update { it.copy(flipped = !it.flipped) }

    fun backToGame() {
        cancelEngineWork()
        lineJob?.cancel()
        val wasDialog = state.value.mode as? ReviewMode.Dialog
        if (wasDialog != null) { asked += wasDialog.forPly; moment = null }
        _state.update { it.copy(mode = ReviewMode.Browse, dialog = null, dialogTried = null, dialogReply = null, dialogTriedLabel = null, dialogJudging = false).withDerived() }
    }

    // ------------------------------------------------------------------ coach mode: explanation at three depths

    /** Computes (or takes from cache) the coach-mode explanation of the current move; may open the dialog. */
    private fun refreshCoach(startDialog: Boolean = false) {
        val s = state.value
        val g = s.game ?: return
        val p = s.currentPly
        val ctx = p?.let { g.coachContext(it) }
        if (p == null || ctx == null) {
            _state.update { it.copy(coachMode = null, coachLoading = false) }
            return
        }
        explained[p.ply]?.let { e ->
            _state.update { if (it.index == p.ply) it.copy(coachMode = e, coachLoading = false) else it }
            if (startDialog) startDialog(p.ply, e, force = false)
            return
        }
        coachJob?.cancel()
        _state.update { it.copy(coachMode = null, coachLoading = true) }
        coachJob = viewModelScope.launch {
            val e = withContext(compute) { runCatching { coachExplainer.explain(ctx) }.getOrNull() }
            if (e != null) explained[p.ply] = e
            _state.update { if (it.index == p.ply) it.copy(coachMode = e, coachLoading = false) else it }
            if (e != null && startDialog && state.value.index == p.ply) startDialog(p.ply, e, force = false)
        }
    }

    /** Depth 1 ↔ depth 2 ("Explain more"). */
    fun toggleDepth() = _state.update { it.copy(fullDepth = !it.fullDepth) }

    /** Depth 3: play one of the explanation's lines on the board, captioned, automatically (any tap stops it). */
    fun playLine(kind: LineKind) {
        val s = state.value
        val p = s.game?.plies?.getOrNull(((s.mode as? ReviewMode.Dialog)?.forPly ?: s.index) - 1) ?: return
        val e = explained[p.ply] ?: return
        val line = e.lines.firstOrNull { it.kind == kind } ?: return
        cancelEngineWork()
        lineJob?.cancel()
        _state.update { it.copy(index = p.ply, mode = ReviewMode.Line(LinePlayback(p.ply, line, 0, auto = true)), dialog = null, dialogTried = null, dialogReply = null) }
        moment = null
        lineJob = viewModelScope.launch {
            while (true) {
                delay(LINE_STEP_MS)
                val cur = state.value.mode as? ReviewMode.Line ?: break
                if (!cur.play.auto || cur.play.atEnd) break
                _state.update { it.copy(mode = ReviewMode.Line(cur.play.copy(index = cur.play.index + 1))) }
            }
            _state.update { st -> (st.mode as? ReviewMode.Line)?.let { st.copy(mode = ReviewMode.Line(it.play.copy(auto = false))) } ?: st }
        }
    }

    fun lineStep(delta: Int) {
        lineJob?.cancel()
        _state.update { s ->
            val m = s.mode as? ReviewMode.Line ?: return@update s
            s.copy(mode = ReviewMode.Line(m.play.copy(index = (m.play.index + delta).coerceIn(0, m.play.line.steps.size), auto = false)))
        }
    }

    // ------------------------------------------------------------------ coach mode: the moment dialog

    /** "Quiz me on this move": starts the dialog even if it was already done. */
    fun quizMe() {
        val p = state.value.currentPly ?: return
        val e = explained[p.ply] ?: return
        startDialog(p.ply, e, force = true)
    }

    private fun startDialog(ply: Int, e: MoveExplanation, force: Boolean) {
        val g = state.value.game ?: return
        val p = g.plies.getOrNull(ply - 1) ?: return
        val ctx = g.coachContext(p) ?: return
        if (!force && (!askBeforeReveal || ply in asked || !MomentDialog.worthAsking(ctx))) return
        // A late result never takes over another mode the user already chose (best line, retry, a line).
        if (!force && (state.value.mode != ReviewMode.Browse || state.value.index != ply)) return
        if (force && ctx.verdict == null) return
        val d = MomentDialog(ctx, e, coachTemplate)
        moment = d
        _state.update { it.copy(mode = ReviewMode.Dialog(ply), dialog = d.start(), dialogTried = null, dialogReply = null, dialogTriedLabel = null, dialogJudging = false) }
    }

    private fun onTurn(t: CoachTurn) {
        val ply = (state.value.mode as? ReviewMode.Dialog)?.forPly
        if (t.step == DialogStep.DONE) {
            ply?.let(asked::add)
            moment = null
            _state.update { it.copy(mode = ReviewMode.Browse, dialog = null, dialogTried = null, dialogReply = null, dialogTriedLabel = null, fullDepth = true).withDerived() }
            return
        }
        _state.update { it.copy(dialog = t, dialogTried = if (t.step == DialogStep.TRY) it.dialogTried else null,
            dialogReply = if (t.step == DialogStep.TRY) it.dialogReply else null) }
    }

    /** A square tapped on the board while the dialog asks a SELECT question. */
    fun onSquareTap(square: String) {
        val d = moment ?: return
        if (state.value.dialog?.expect != Expect.SELECT) return
        onTurn(d.select(square))
    }

    fun onDialogChip(id: String) {
        val d = moment ?: return
        if (id == MomentDialog.PUZZLE) {
            val theme = state.value.dialog?.transferTheme
            onTurn(d.chip(MomentDialog.DONE))
            _state.update { it.copy(transferTheme = theme) }
            return
        }
        onTurn(if (id == MomentDialog.NEXT) d.next() else d.chip(id))
    }

    fun dialogHint() { moment?.let { _state.update { s -> s.copy(dialogTried = null, dialogReply = null, dialogTriedLabel = null) }; onTurn(it.hint()) } }
    fun dialogReveal() { moment?.let { onTurn(it.reveal()) } }
    /** "Just explain": skip the questions (never trapped in a quiz). */
    fun dialogSkip() { moment?.let { onTurn(it.skip()) } }
    fun dialogNext() { moment?.let { onTurn(it.next()) } }
    /** After a wrong try: back to the position before the move. */
    fun dialogRetry() = _state.update { it.copy(dialogTried = null, dialogReply = null, dialogTriedLabel = null) }
    fun transferHandled() = _state.update { it.copy(transferTheme = null) }

    private fun dialogMove(uci: String) {
        val d = moment ?: return
        val turn = state.value.dialog ?: return
        if (turn.step != DialogStep.TRY || turn.expect != Expect.MOVE || state.value.dialogJudging) return
        val start = Position.fromFen(turn.fen)
        if (!start.isLegal(uci)) return
        val g = state.value.game ?: return
        val ply = (state.value.mode as? ReviewMode.Dialog)?.forPly ?: return
        val gameUci = g.plies.getOrNull(ply - 1)?.uci
        _state.update { it.copy(dialogTried = uci, dialogReply = null, dialogTriedLabel = null, dialogJudging = true) }
        engineJob = viewModelScope.launch {
            val target = d.target
            val j = if (uci == target) Judgement(Judgement.Kind.FOUND, target, loss = 0.0) else judge.judge(turn.fen, uci, target)
            val you = g.header.mySide
            val reason = j.facts.firstOrNull { it !is EngineFact }?.let { explainer.fact(it, you, start.sideToMove) }
            val label = when (j.kind) {
                Judgement.Kind.FOUND -> MoveLabel.BEST
                Judgement.Kind.ALSO_GOOD -> labelForLoss(j.loss) ?: MoveLabel.EXCELLENT
                Judgement.Kind.WRONG -> labelForLoss(j.loss) ?: MoveLabel.MISTAKE
                Judgement.Kind.NOT_BEST_UNCHECKED -> null
            }
            _state.update { it.copy(dialogJudging = false, dialogTriedLabel = label, dialogReply = if (j.kind == Judgement.Kind.WRONG) j.replyUci else null) }
            onTurn(d.tried(j.toTry(uci, gameUci, reason)))
        }
    }

    // ------------------------------------------------------------------ best line

    fun showBestLine() {
        val p = state.value.currentPly ?: return
        cancelEngineWork()
        val stored = p.bestLine.ifEmpty { listOfNotNull(p.bestUci) }
        _state.update { it.copy(mode = ReviewMode.BestLine(p.ply, p.fenBefore, stored, 0, loading = stored.size < 2 && engine != null)) }
        if (stored.size < 2 && engine != null) {
            engineJob = viewModelScope.launch {
                val line = judge.bestLine(p.fenBefore)
                _state.update { s ->
                    val m = s.mode as? ReviewMode.BestLine ?: return@update s
                    if (m.forPly != p.ply) return@update s
                    val use = if (line.isNotEmpty() && (stored.isEmpty() || line.first() == stored.first())) line else stored
                    s.copy(mode = m.copy(line = use, loading = false, index = m.index.coerceAtMost(use.size)))
                }
            }
        }
    }

    fun bestLineStep(delta: Int) = _state.update { s ->
        val m = s.mode as? ReviewMode.BestLine ?: return@update s
        s.copy(mode = m.copy(index = (m.index + delta).coerceIn(0, m.line.size)))
    }

    // ------------------------------------------------------------------ retry

    fun tryBestMove() {
        val p = state.value.currentPly ?: return
        cancelEngineWork()
        val start = Position.fromFen(p.fenBefore)
        _state.update {
            it.copy(mode = ReviewMode.Retry(p.ply, p.fenBefore, start.sideToMove, p.bestUci ?: p.bestLine.firstOrNull(), p.fenBefore))
        }
    }

    /** A move made on the board (only accepted in retry mode while a try is awaited). */
    fun onBoardMove(uci: String) {
        if (state.value.mode is ReviewMode.Dialog) return dialogMove(uci)
        val m = state.value.mode as? ReviewMode.Retry ?: return
        if (!m.awaitingMove) return
        val start = Position.fromFen(m.startFen)
        if (!start.isLegal(uci)) return
        val san = start.uciToSan(uci)
        val after = start.play(uci).fen
        val gamePly = state.value.game?.plies?.getOrNull(m.forPly - 1)
        _state.update { it.copy(mode = m.copy(fen = after, tried = uci, judging = true, attempts = m.attempts + 1)) }
        engineJob = viewModelScope.launch {
            val j = judge.judge(m.startFen, uci, m.bestUci)
            val you = state.value.game?.header?.mySide
            val feedback = when (j.kind) {
                Judgement.Kind.FOUND -> RetryFeedback.Found(san)
                Judgement.Kind.ALSO_GOOD -> RetryFeedback.AlsoGood(san, j.bestUci?.let { sanOf(m.startFen, it) })
                Judgement.Kind.WRONG -> RetryFeedback.Wrong(
                    san = san,
                    replySan = j.replyUci?.let { sanOf(after, it) },
                    reason = j.facts.firstOrNull { it !is EngineFact }?.let { explainer.fact(it, you, m.side) },
                    sameAsGame = uci == gamePly?.uci,
                )
                Judgement.Kind.NOT_BEST_UNCHECKED -> RetryFeedback.NotBest(san)
            }
            _state.update { s ->
                val cur = s.mode as? ReviewMode.Retry ?: return@update s
                if (cur.tried != uci) return@update s
                s.copy(
                    mode = cur.copy(
                        judging = false, feedback = feedback, bestUci = cur.bestUci ?: j.bestUci,
                        replyUci = if (j.kind == Judgement.Kind.WRONG) j.replyUci else null,
                    ),
                )
            }
        }
    }

    /** Back to the position before the move for another try. */
    fun retryAgain() = _state.update { s ->
        val m = s.mode as? ReviewMode.Retry ?: return@update s
        s.copy(mode = m.copy(fen = m.startFen, tried = null, judging = false, feedback = null, replyUci = null))
    }

    /** Plays the best move on the board ("Show answer"). Finds it with the engine when it was not stored. */
    fun revealAnswer() {
        val m = state.value.mode as? ReviewMode.Retry ?: return
        engineJob?.cancel()
        engineJob = viewModelScope.launch {
            val best = m.bestUci ?: judge.bestMove(m.startFen) ?: return@launch
            val san = sanOf(m.startFen, best) ?: return@launch
            _state.update { s ->
                val cur = s.mode as? ReviewMode.Retry ?: return@update s
                s.copy(
                    mode = cur.copy(
                        fen = Position.fromFen(cur.startFen).play(best).fen, tried = best, judging = false,
                        feedback = RetryFeedback.Revealed(san), bestUci = best, replyUci = null,
                    ),
                )
            }
        }
    }

    // ------------------------------------------------------------------ analysis

    /** "Analyse this game now": foreground engine run; progress comes through the job row. */
    fun analyseNow() {
        if (engine == null || state.value.game == null || state.value.analysis == AnalysisUi.Ready || analysisJob?.isActive == true) return
        val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            _state.update { it.copy(analysis = AnalysisUi.Running(0f, foreground = true)) }
            val outcome = try {
                source.analyseNow(gameId)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                GameAnalysisOutcome.FAILED
            }
            _state.update { s ->
                s.copy(
                    analysis = when {
                        s.game?.shahAnalysed == true -> AnalysisUi.Ready
                        outcome == GameAnalysisOutcome.FAILED -> AnalysisUi.Failed
                        outcome == GameAnalysisOutcome.SKIPPED -> AnalysisUi.Unavailable
                        // Analysed: the stored rows arrive through observe() and turn this into Ready.
                        else -> AnalysisUi.Running(1f, foreground = false)
                    },
                )
            }
        }
        analysisJob = job
        job.start()
    }

    // ------------------------------------------------------------------ coach hand-off

    /** Position + factual context for "Ask the coach about this position". */
    fun coachRequest(arabic: Boolean): Pair<String, String>? {
        val s = state.value
        val g = s.game ?: return null
        val fen = s.board()?.fen ?: return null
        return fen to CoachContext.build(g, s, arabic)
    }

    private fun cancelEngineWork() {
        engineJob?.cancel()
        engineJob = null
    }

    companion object {
        /** Line playback speed (coach mode depth 3). */
        const val LINE_STEP_MS = 1_100L

        /** Games analysed in the foreground as soon as they are opened: played in Shah, the example (C16) and
         *  imported PGN files (the user declared where they come from on import, F18). */
        val AUTO_ANALYSED_SOURCES = setOf(GameSourceKind.SHAH, GameSourceKind.EXAMPLE, GameSourceKind.PGN)

        /**
         * Factory for the shell: `viewModel(factory = ReviewViewModel.factory(gameId, ShahData.get(ctx),
         * Stockfish.engine(ctx), TemplateCoach(lang, dialect)))`.
         */
        fun factory(gameId: String, data: ShahData, engine: Engine, coach: TemplateCoach, initialPly: Int? = null): ViewModelProvider.Factory =
            ReviewViewModelFactory(gameId, data, engine, coach, initialPly)
    }
}

class ReviewViewModelFactory(gameId: String, data: ShahData, engine: Engine, coach: TemplateCoach, initialPly: Int? = null) :
    ViewModelProvider.Factory by viewModelFactory({
        initializer { ReviewViewModel(gameId, ShahDataReviewSource(data), engine, coach, initialPly = initialPly) }
    })

/** The factual note handed to the coach with a position (moves in SAN, labels, verified facts only). */
object CoachContext {
    fun build(g: ReviewGame, s: ReviewUiState, arabic: Boolean): String {
        val h = g.header
        val parts = ArrayList<String>()
        val vs = listOfNotNull(h.opponent, h.opponentRating?.let { "($it)" }).joinToString(" ")
        parts += if (arabic) "مباراتي ضد $vs" else "My game vs $vs"
        when (val m = s.mode) {
            is ReviewMode.BestLine -> parts += (if (arabic) "الخط الأفضل بدل " else "Best line instead of ") +
                numberedMove(g.plies[m.forPly - 1].fenBefore, g.plies[m.forPly - 1].san)
            is ReviewMode.Retry -> {
                val p = g.plies[m.forPly - 1]
                parts += (if (arabic) "أحاول إيجاد نقلة أفضل من " else "Looking for a better move than ") + numberedMove(p.fenBefore, p.san)
                m.tried?.let { t -> sanOf(m.startFen, t)?.let { parts += (if (arabic) "جرّبت " else "I tried ") + it } }
            }
            is ReviewMode.Line, is ReviewMode.Dialog -> s.currentPly?.let { p ->
                parts += (if (arabic) "بعد النقلة " else "After ") + numberedMove(p.fenBefore, p.san)
                s.coachMode?.short?.text?.let { parts += it }
            }
            ReviewMode.Browse -> s.currentPly?.let { p ->
                parts += (if (arabic) "بعد النقلة " else "After ") + numberedMove(p.fenBefore, p.san)
                s.explanation?.body?.let { parts += it }
            }
        }
        return parts.joinToString(if (arabic) "، " else ". ")
    }
}
