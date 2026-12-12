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
import io.miro.shah.core.coach.voice.GameStory
import io.miro.shah.core.coach.voice.GameStoryNarrator
import io.miro.shah.core.coach.voice.SpeechLanguage
import io.miro.shah.core.coach.voice.SpeechTrigger
import io.miro.shah.core.coach.voice.VoicePlaybackPolicy
import io.miro.shah.core.coach.voice.VoicePlaybackSettings
import io.miro.shah.core.data.GameDetail
import io.miro.shah.core.data.ShahData
import io.miro.shah.coach.DataGameRepository
import io.miro.shah.coach.GameStore
import io.miro.shah.core.data.db.AnalysisSource
import io.miro.shah.core.coach.ports.StoredGame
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
import io.miro.shah.voice.NadeemSpeaker
import io.miro.shah.voice.StoryPlayerController

/** The data the review needs: `:core:data` in the app, a fake in tests. */
interface ReviewSource {
    fun observe(gameId: String): Flow<GameDetail?>

    /** Foreground analysis of one game (engine run now); progress arrives through [observe]'s job. */
    suspend fun analyseNow(gameId: String): GameAnalysisOutcome

    /** Full voice story input; null keeps the honest unanalysed fallback in the caller. */
    suspend fun story(gameId: String, language: SpeechLanguage, speechRate: Float): GameStory? = null
}

/** [ReviewSource] over [ShahData] (repositories + the analysis pipeline). */
class ShahDataReviewSource(private val data: ShahData) : ReviewSource {
    override fun observe(gameId: String): Flow<GameDetail?> = data.games.observeDetail(gameId)
    override suspend fun analyseNow(gameId: String): GameAnalysisOutcome = data.analysisPipeline().analyzeGame(gameId)
    override suspend fun story(gameId: String, language: SpeechLanguage, speechRate: Float): GameStory? =
        DataGameRepository(object : GameStore {
            override suspend fun games() = emptyList<io.miro.shah.core.data.db.GameEntity>()
            override suspend fun game(key: String) = data.db.games().get(key)
            override suspend fun shahMoves(key: String) = data.db.analyses().get(key, AnalysisSource.SHAH_ENGINE)
                ?.let { data.db.analyses().moves(it.id) }.orEmpty()
        }).game(gameId)?.let { GameStoryNarrator.narrate(it, language, speechRate) }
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
        val moveContext: io.miro.shah.core.coach.coachmode.MoveContext? = null,
    ) : ReviewMode {
        val awaitingMove: Boolean get() = tried == null && !judging
    }

    /**
     * R15 free exploration: a variation the student plays on the board for either side, judged live by the engine.
     * The game is never changed; "back to the game" returns to the main line at [ReviewUiState.index].
     */
    data class Explore(val v: Variation) : ReviewMode

    data class Story(val story: GameStory, val beatIndex: Int, val playing: Boolean) : ReviewMode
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
    /** A question waits for a move: the side whose move answers it, else null. */
    val movable: Side?,
    /** Key squares ringed by the coach (targets, the piece in danger). */
    val circles: List<String> = emptyList(),
    /** Hint ladder H4: the piece to move (pulsing ring). */
    val hint: String? = null,
    /**
     * R15: a piece of EITHER colour may be moved, the side not to move included (the turn is passed). It starts or
     * continues a free variation, unless it is [movable]'s move answering a question.
     */
    val free: Boolean = false,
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
    /** R15: live engine results of the positions of the free variation (by FEN). */
    val evals: Map<String, PositionEval> = emptyMap(),
    /** The engine is working on the variation. */
    val exploreThinking: Boolean = false,
    /** R17: show the opponent's arrows (expected reply, threat); a toggle in the board menu. */
    val showOpponentArrows: Boolean = true,
    /** Tried variations indexed by the game ply and exact starting position. */
    val branches: Map<Pair<Int, String>, Variation> = emptyMap(),
    /** The opponent's verified threat in the position after [index] when the student is to move (ply → UCI). */
    val browseThreat: Pair<Int, String>? = null,
) {
    val game: ReviewGame? get() = (load as? ReviewLoad.Ready)?.game
    fun withBranch(v: Variation): ReviewUiState =
        copy(mode = ReviewMode.Explore(v), branches = branches + ((v.anchor to v.startFen) to v))

    val currentPly: ReviewPly? get() = game?.plies?.getOrNull(index - 1)

    val canShowBest: Boolean get() = currentPly?.let { it.bestLine.isNotEmpty() || it.bestUci != null || engineAvailable } == true
    val canRetry: Boolean get() = currentPly?.let { p -> (p.bestUci != null || p.bestLine.isNotEmpty() || engineAvailable) } == true &&
        currentPly?.label?.isError == true

    fun board(): BoardView? {
        val g = game ?: return null
        val me = g.header.me
        val view = when (val m = mode) {
            is ReviewMode.BestLine -> BoardView(
                fen = m.fen, lastMove = m.lastMove,
                arrows = listOfNotNull(m.nextMove?.let { ArrowSpec.of(it, ArrowRole.bestFor(sideToMove(m.fen), me)) }),
                badge = null, movable = null, free = true,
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
                // R15: only [movable]'s own move answers; the other colour's (and any move afterwards) is a free try.
                free = !m.judging,
            )
            is ReviewMode.Line -> {
                val step = m.play.step
                val nextStep = m.play.line.steps.getOrNull(m.play.index)
                val role = when {
                    nextStep == null -> null
                    sideToMove(m.play.fen) == me -> ArrowRole.BEST
                    m.play.line.kind == io.miro.shah.core.coach.coachmode.LineKind.PUNISHMENT -> ArrowRole.THREAT
                    else -> ArrowRole.OPPONENT_BEST
                }
                BoardView(
                    fen = m.play.fen, lastMove = m.play.lastMove,
                    arrows = listOfNotNull(nextStep?.let { st -> role?.let { ArrowSpec.of(st.uci, it) } }),
                    badge = step?.badge?.toLabel()?.let { l -> Move.parse(step.uci)!!.to to l }, movable = null, free = true,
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
                        free = !dialogJudging,
                    )
                    t.step == DialogStep.TRY -> BoardView(t.fen, null, emptyList(), null,
                        movable = if (t.expect == Expect.MOVE && !dialogJudging) sideToMove(t.fen) else null,
                        free = !dialogJudging,
                        circles = t.marks.filter { it.kind == MarkKind.TARGET }.map { it.square },
                        hint = t.marks.firstOrNull { it.kind == MarkKind.PIECE }?.square)
                    t.step == DialogStep.ASK -> {
                        val shown = t.shownMove
                        // A tap question: a tap answers it; R15: dragging a piece of either colour is a free try.
                        BoardView(t.fen, shown?.let(Move::parse), emptyList(),
                            badge = if (shown == p.uci) p.label?.let { p.move.to to it } else null, movable = null, free = true)
                    }
                    else -> {
                        // Explain / follow-up / transfer: the found (or revealed) move on the board with its badge.
                        val shown = t.shownMove ?: p.uci
                        val after = runCatching { Position.fromFen(p.fenBefore).play(shown).fen }.getOrDefault(p.fenAfter)
                        val label = if (shown == p.uci) p.label else MoveLabel.BEST
                        val e = coachMode
                        val follow = t.step == DialogStep.FOLLOW_UP
                        BoardView(
                            fen = if (follow) t.fen else after, lastMove = Move.parse(shown),
                            arrows = listOfNotNull(e?.threatUci?.takeIf { shown == p.uci && !(follow && t.expect == Expect.CHIP) }?.let { ArrowSpec.of(it, ArrowRole.THREAT) }),
                            badge = label?.let { Move.parse(shown)!!.to to it }, movable = null,
                            circles = e?.keySquares.orEmpty(),
                            // R15: after the answer the board is free; in the follow-up a board move answers the question.
                            free = true,
                        )
                    }
                }
            }
            ReviewMode.Browse -> {
                val p = currentPly
                BoardView(
                    fen = g.fenAt(index), lastMove = p?.move, arrows = browseArrows(g, p, me),
                    badge = p?.label?.let { p.move.to to it }, movable = null,
                    circles = if (fullDepth) coachMode?.keySquares.orEmpty() else emptyList(),
                    free = true,
                )
            }
            is ReviewMode.Explore -> {
                val v = m.v
                val here = evals[v.fen]
                val stm = sideToMove(v.fen)
                val arrows = listOfNotNull(
                    here?.bestUci?.let { ArrowSpec.of(it, ArrowRole.bestFor(stm, me)) },
                    here?.threatUci?.takeIf { stm == me }?.let { ArrowSpec.of(it, ArrowRole.THREAT) },
                ).distinctBy { it.from to it.to }
                val cur = v.current
                BoardView(
                    fen = v.fen, lastMove = v.lastMove, arrows = arrows,
                    badge = cur?.label?.let { cur.move.to to it }, movable = null, free = true,
                )
            }
            is ReviewMode.Story -> BoardView(
                fen = g.fenAt(m.story.beats[m.beatIndex].ply.coerceIn(0, g.plyCount)),
                lastMove = g.plies.getOrNull(m.story.beats[m.beatIndex].ply.coerceIn(1, g.plyCount) - 1)?.move,
                arrows = emptyList(), badge = null, movable = null, free = true,
                circles = m.story.beats[m.beatIndex].focusSquares,
            )
        }
        return if (showOpponentArrows) view
        else view.copy(arrows = view.arrows.filter { it.role != ArrowRole.OPPONENT_BEST && it.role != ArrowRole.THREAT })
    }

    /** The eval bar's value in free exploration (live engine), else null (the game's stored evaluation is used). */
    fun exploreEvaluation(): io.miro.shah.core.designsystem.components.Evaluation? =
        (mode as? ReviewMode.Explore)?.let { evals[it.v.fen]?.evaluation }

    /**
     * R17 arrows on the game line, from stored engine results and verified facts only:
     *  - an error (by either side): the better move, as the student's [ArrowRole.BEST] or his opponent's [ArrowRole.OPPONENT_BEST];
     *  - after the student's move: his opponent's expected reply (the engine's best move in the new position), or the
     *    shot the move allowed ([ArrowRole.THREAT], a verified fact);
     *  - after the opponent's move: the opponent's verified threat; and when the opponent erred, the student's best answer.
     */
    private fun browseArrows(g: ReviewGame, p: ReviewPly?, me: io.miro.shah.core.chess.Side): List<ArrowSpec> {
        val out = ArrayList<ArrowSpec>()
        val next = g.plies.getOrNull(p?.ply ?: 0)
        val nextBest = next?.let { n -> (n.bestUci ?: n.bestLine.firstOrNull())?.takeIf { Position.fromFen(n.fenBefore).isLegal(it) } }
        if (p == null) {
            // The start position: the first move's best, for whoever moves first.
            nextBest?.let { ArrowSpec.of(it, ArrowRole.bestFor(next.side, me)) }?.let(out::add)
            return out
        }
        val after = Position.fromFen(p.fenAfter)
        if (p.label?.isError == true) {
            val best = p.bestUci ?: p.bestLine.firstOrNull()
            if (best != null && best != p.uci) ArrowSpec.of(best, ArrowRole.bestFor(p.side, me))?.let(out::add)
        }
        if (p.side == me) {
            val shot = threatAfter(p) ?: coachMode?.threatUci?.takeIf { p.label?.isError == true && after.isLegal(it) }
            shot?.let { ArrowSpec.of(it, ArrowRole.THREAT) }?.let(out::add)
            nextBest?.let { ArrowSpec.of(it, ArrowRole.OPPONENT_BEST) }?.let(out::add)
        } else {
            browseThreat?.takeIf { it.first == p.ply }?.second?.let { ArrowSpec.of(it, ArrowRole.THREAT) }?.let(out::add)
            if (p.label?.isError == true) nextBest?.let { ArrowSpec.of(it, ArrowRole.BEST) }?.let(out::add)
        }
        return out.distinctBy { it.from to it.to }.take(3)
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
    private val speaker: NadeemSpeaker? = null,
    private val voiceSettings: () -> VoicePlaybackSettings = { VoicePlaybackSettings() },
    private val speechLanguage: () -> SpeechLanguage = { SpeechLanguage.EN },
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
    private val exploreEngine = ExploreEngine(engine)
    /** Live engine results of explored positions (by FEN), kept for this visit. */
    private val evalCache = HashMap<String, PositionEval>()
    private var exploreJob: Job? = null
    /** The opponent's verified threat after each of his moves (ply → UCI or null), computed off the main thread. */
    private val threats = HashMap<Int, String?>()
    private val _state = MutableStateFlow(ReviewUiState(engineAvailable = engine != null))
    val state: StateFlow<ReviewUiState> = _state.asStateFlow()

    private var analysisJob: Job? = null
    private var engineJob: Job? = null
    private var firstLoad = true
    private var storyController: StoryPlayerController? = null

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
        val you = g.header.me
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

    fun selectTab(tab: ReviewTab) {
        if (tab != state.value.tab && state.value.mode is ReviewMode.Story) stopStory()
        _state.update { it.copy(tab = tab) }
    }

    fun goTo(index: Int) = goTo(index, startDialog = false)

    private fun goTo(index: Int, startDialog: Boolean) {
        if (state.value.mode is ReviewMode.Story) stopStory()
        cancelEngineWork()
        exploreJob?.cancel()
        lineJob?.cancel()
        moment = null
        val previous = state.value.index
        _state.update { s ->
            val n = s.game?.plyCount ?: 0
            val i = index.coerceIn(0, n)
            s.copy(index = i, mode = ReviewMode.Browse, dialog = null, dialogTried = null, dialogReply = null, dialogTriedLabel = null,
                dialogJudging = false, exploreThinking = false, fullDepth = if (i == s.index) s.fullDepth else false).withDerived()
        }
        refreshCoach(startDialog)
        if (previous != state.value.index) autoSpeakReviewMove()
    }

    fun next() = state.value.let { s -> when (s.mode) { is ReviewMode.BestLine -> bestLineStep(1); is ReviewMode.Line -> lineStep(1); is ReviewMode.Explore -> exploreStep(1); else -> goTo(s.index + 1) } }
    fun prev() = state.value.let { s -> when (s.mode) { is ReviewMode.BestLine -> bestLineStep(-1); is ReviewMode.Line -> lineStep(-1); is ReviewMode.Explore -> exploreStep(-1); else -> goTo(s.index - 1) } }
    fun first() = if (state.value.mode is ReviewMode.Explore) exploreStep(-MAX_STEP) else goTo(0)
    fun last() = if (state.value.mode is ReviewMode.Explore) exploreStep(MAX_STEP) else goTo(state.value.game?.plyCount ?: 0)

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
        if (state.value.mode is ReviewMode.Story) stopStory()
        cancelEngineWork()
        exploreJob?.cancel()
        lineJob?.cancel()
        val wasDialog = state.value.mode as? ReviewMode.Dialog
        if (wasDialog != null) { asked += wasDialog.forPly; moment = null }
        _state.update { it.copy(mode = ReviewMode.Browse, dialog = null, dialogTried = null, dialogReply = null, dialogTriedLabel = null, dialogJudging = false,
            exploreThinking = false).withDerived() }
    }

    /** Starts the offline Review story and keeps the final takeaway visible after it finishes. */
    fun startStory() {
        val g = state.value.game ?: return
        if (speaker == null) return
        viewModelScope.launch {
            val story = source.story(gameId, speechLanguage(), voiceSettings().effectiveSpeechRate) ?: return@launch
            storyController?.stop()
            storyController = StoryPlayerController(speaker, voiceSettings()) { _, playerState ->
                _state.update { current ->
                    current.copy(index = playerState.story.beats[playerState.beatIndex].ply.coerceIn(0, g.plyCount),
                        mode = ReviewMode.Story(playerState.story, playerState.beatIndex, playerState.playing),
                        dialog = null, dialogTried = null, dialogReply = null, dialogTriedLabel = null).withDerived()
                }
            }
            _state.update { it.copy(tab = ReviewTab.MOVES) }
            storyController?.start(story)
        }
    }

    fun toggleStoryPlayPause() = storyController?.togglePlayPause()
    fun nextStoryBeat() = storyController?.next()
    fun prevStoryBeat() = storyController?.previous()

    fun stopStory() {
        storyController?.stop()
        storyController = null
        _state.update { current ->
            if (current.mode !is ReviewMode.Story) current
            else current.copy(mode = ReviewMode.Browse).withDerived()
        }
    }

    fun onScreenDisposed() = stopStory()

    private fun autoSpeakReviewMove() {
        val current = state.value
        val p = current.currentPly ?: return
        if (current.mode != ReviewMode.Browse || speaker == null) return
        val settings = voiceSettings()
        if (!VoicePlaybackPolicy.shouldSpeak(settings, SpeechTrigger.AUTO_REVIEW)) return
        val text = current.explanation?.body ?: p.san
        speaker.speak(VoicePlaybackPolicy.prepareUtterance(text, speechLanguage(), settings))
    }

    /** R17: the opponent's arrows (expected reply, threat) on or off. */
    fun toggleOpponentArrows() = _state.update { it.copy(showOpponentArrows = !it.showOpponentArrows) }

    // ------------------------------------------------------------------ coach mode: explanation at three depths

    /** Computes (or takes from cache) the coach-mode explanation of the current move; may open the dialog. */
    private fun refreshCoach(startDialog: Boolean = false) {
        val s = state.value
        val g = s.game ?: return
        val p = s.currentPly
        refreshThreat(g, p)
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

    /**
     * R17: after the opponent's move (the student to move), his threat: the threat the student's next move was judged
     * on (a stored, engine-backed MissedThreatFact) or a rules-verified tactic with the turn passed. Never a guess.
     */
    private fun refreshThreat(g: ReviewGame, p: ReviewPly?) {
        if (p == null || p.side == g.header.me) return
        threats[p.ply]?.let { t -> _state.update { it.copy(browseThreat = p.ply to t) }; return }
        if (p.ply in threats) return
        viewModelScope.launch {
            val t = withContext(compute) { opponentThreat(g, p) }
            threats[p.ply] = t
            if (t != null) _state.update { it.copy(browseThreat = p.ply to t) }
        }
    }

    private fun opponentThreat(g: ReviewGame, p: ReviewPly): String? {
        val after = Position.fromFen(p.fenAfter)
        val stored = g.plies.getOrNull(p.ply)?.facts?.filterIsInstance<io.miro.shah.core.analysis.MissedThreatFact>()
            ?.firstOrNull { it.threat.side == p.side }?.before?.uci?.firstOrNull()
        if (stored != null) return stored
        val t = runCatching { io.miro.shah.core.coach.coachmode.Threats.before(after) }.getOrNull() ?: return null
        return t.line.uci.firstOrNull()?.takeIf { t.side == p.side }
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
        rememberTry(turn.fen, uci)
        _state.update { it.copy(dialogTried = uci, dialogReply = null, dialogTriedLabel = null, dialogJudging = true) }
        engineJob = viewModelScope.launch {
            val target = d.target
            val j = if (uci == target) Judgement(Judgement.Kind.FOUND, target, loss = 0.0) else judge.judge(turn.fen, uci, target)
            val you = g.header.me
            val reason = j.facts.firstOrNull { it !is EngineFact }?.let { explainer.fact(it, you, start.sideToMove) }
            val label = when (j.kind) {
                Judgement.Kind.FOUND -> MoveLabel.BEST
                Judgement.Kind.ALSO_GOOD -> labelForLoss(j.loss) ?: MoveLabel.EXCELLENT
                Judgement.Kind.WRONG -> labelForLoss(j.loss) ?: MoveLabel.MISTAKE
                Judgement.Kind.NOT_BEST_UNCHECKED -> null
            }
            rememberTry(turn.fen, uci, label)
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

    /**
     * A move made on the board (R21: strictly legal for the side to move, never out-of-turn). A question that waits
     * for a move (retry, the dialog's "find the move", its follow-up) takes it as the answer; everywhere else a legal
     * move for the side to move starts or continues a free variation (or steps forward along the game).
     */
    fun onBoardMove(uci: String) {
        val s = state.value
        val g = s.game ?: return
        when (val m = s.mode) {
            is ReviewMode.Dialog -> dialogBoardMove(uci, m)
            is ReviewMode.Retry -> when {
                m.awaitingMove -> if (movesSide(m.startFen, uci) == m.side && Position.fromFen(m.startFen).isLegal(uci)) retryMove(uci, m)
                !m.judging -> exploreFrom(m.startFen, listOfNotNull(m.tried), uci)
            }
            is ReviewMode.Explore -> exploreMove(uci)
            is ReviewMode.BestLine -> exploreFrom(m.startFen, m.line.take(m.index), uci)
            is ReviewMode.Line -> exploreFrom(m.play.line.startFen, m.play.line.steps.take(m.play.index).map { it.uci }, uci)
            is ReviewMode.Story -> {
                stopStory()
                onBoardMove(uci)
            }
            ReviewMode.Browse -> {
                if (g.plies.getOrNull(s.index)?.uci == uci) goTo(s.index + 1)
                else exploreFrom(g.fenAt(s.index), emptyList(), uci)
            }
        }
    }

    private fun dialogBoardMove(uci: String, m: ReviewMode.Dialog) {
        val s = state.value
        val t = s.dialog ?: return
        val p = s.game?.plies?.getOrNull(m.forPly - 1) ?: return
        // R21: reject out-of-turn or illegal moves; never silently pass the turn.
        val asks = s.dialogTried == null && ((t.step == DialogStep.TRY && t.expect == Expect.MOVE) ||
            (t.step == DialogStep.FOLLOW_UP && t.expect == Expect.CHIP))
        when {
            s.dialogJudging -> Unit
            asks && (movesSide(t.fen, uci) != sideToMove(t.fen) || !Position.fromFen(t.fen).isLegal(uci)) -> Unit
            // "What would you play?": the move answers the question.
            t.step == DialogStep.TRY && t.expect == Expect.MOVE && s.dialogTried == null -> dialogMove(uci)
            // After a wrong try the board shows it with the answer: play on from there.
            t.step == DialogStep.TRY && s.dialogTried != null -> exploreFrom(p.fenBefore, listOf(s.dialogTried), uci)
            // "What is your opponent's strongest answer?": a move on the board is an answer too.
            t.step == DialogStep.FOLLOW_UP && t.expect == Expect.CHIP && t.chips.any { it.id == uci } -> onDialogChip(uci)
            t.step == DialogStep.FOLLOW_UP && t.expect == Expect.CHIP -> moment?.let { d -> onTurn(d.chip(uci)) }
            // "Tap the piece" is answered by a tap ([onSquareTap]); a legal side-to-move move on the board opens a free try.
            t.step == DialogStep.ASK -> exploreFrom(t.fen, emptyList(), uci)
            else -> exploreFrom(p.fenBefore, listOf(t.shownMove ?: p.uci), uci)
        }
    }

    /** The colour of the piece [uci] moves on the board of [fen]. */
    private fun movesSide(fen: String, uci: String): Side? =
        Move.parse(uci)?.let { Position.fromFen(fen)[it.from]?.side }

    private fun retryMove(uci: String, m: ReviewMode.Retry) {
        val start = Position.fromFen(m.startFen)
        if (!start.isLegal(uci)) return
        val san = start.uciToSan(uci)
        val after = start.play(uci).fen
        val gamePly = state.value.game?.plies?.getOrNull(m.forPly - 1)
        rememberTry(m.startFen, uci)
        _state.update { it.copy(mode = m.copy(fen = after, tried = uci, judging = true, attempts = m.attempts + 1)) }
        engineJob = viewModelScope.launch {
            val j = judge.judge(m.startFen, uci, m.bestUci)
            rememberTry(m.startFen, uci, j.loss?.let(::labelForLoss))
            val you = state.value.game?.header?.me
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
            val engine = j.facts.filterIsInstance<EngineFact>().firstOrNull()
            val context = if (j.kind == Judgement.Kind.NOT_BEST_UNCHECKED) null else io.miro.shah.core.coach.coachmode.MoveContext(
                m.startFen, uci, when (j.kind) {
                    Judgement.Kind.FOUND -> io.miro.shah.core.coach.coachmode.Verdict.BEST
                    Judgement.Kind.ALSO_GOOD -> io.miro.shah.core.coach.coachmode.Verdict.EXCELLENT
                    else -> io.miro.shah.core.coach.coachmode.Verdict.MISTAKE
                }, facts = j.facts, bestLine = engine?.best?.uci.orEmpty(), winBest = engine?.winBest,
                winPlayed = engine?.winPlayed, you = you ?: m.side,
                continuation = gamePly?.bestLine?.takeIf { it.firstOrNull() == uci } ?: listOfNotNull(uci, j.replyUci),
            )
            _state.update { s ->
                val cur = s.mode as? ReviewMode.Retry ?: return@update s
                if (cur.tried != uci) return@update s
                s.copy(
                    mode = cur.copy(
                        judging = false, feedback = feedback, bestUci = cur.bestUci ?: j.bestUci, moveContext = context,
                        replyUci = if (j.kind == Judgement.Kind.WRONG) j.replyUci else null,
                    ),
                )
            }
        }
    }

    // ------------------------------------------------------------------ R15 free exploration

    private fun variationAt(s: ReviewUiState, startFen: String): Variation {
        val anchor = (s.index downTo 0).firstOrNull { s.game?.fenAt(it) == startFen } ?: s.index
        return s.branches[anchor to startFen]?.selectCursor(0) ?: Variation(anchor, startFen, emptyList(), 0)
    }

    private fun rememberTry(startFen: String, uci: String, label: MoveLabel? = null) {
        _state.update { s ->
            val v = variationAt(s, startFen).play(uci) ?: return@update s
            val graded = if (label == null) v else v.withLabel(label)
            s.copy(branches = s.branches + ((v.anchor to v.startFen) to graded))
        }
    }

    /** Starts a free variation from [startFen] after [prefix] (moves already on the board), with [uci]. */
    private fun exploreFrom(startFen: String, prefix: List<String>, uci: String) {
        var v: Variation? = variationAt(state.value, startFen)
        for (u in prefix) v = v?.play(u)
        v = v?.play(uci) ?: return
        val wasDialog = state.value.mode as? ReviewMode.Dialog
        if (wasDialog != null) { asked += wasDialog.forPly; moment = null }
        cancelEngineWork()
        lineJob?.cancel()
        _state.update { it.withBranch(v).copy(dialog = null, dialogTried = null, dialogReply = null, dialogTriedLabel = null,
            dialogJudging = false) }
        refreshExplore()
    }

    private fun exploreMove(uci: String) {
        val m = state.value.mode as? ReviewMode.Explore ?: return
        val v = m.v.play(uci) ?: return
        _state.update { it.withBranch(v) }
        refreshExplore()
    }

    /** Back / forward inside the variation (the transport bar while exploring). */
    fun exploreStep(delta: Int) {
        val m = state.value.mode as? ReviewMode.Explore ?: return
        _state.update { it.copy(mode = ReviewMode.Explore(m.v.step(delta))) }
        refreshExplore()
    }

    /** A move of the variation strip was tapped ([ply] = its index in the variation, 1-based; 0 = the start). */
    fun exploreGoTo(cursor: Int) {
        val m = state.value.mode as? ReviewMode.Explore ?: return
        _state.update { it.copy(mode = ReviewMode.Explore(m.v.selectCursor(cursor))) }
        refreshExplore()
    }

    /** Selects a concrete node in the branch tree; siblings remain intact. */
    fun exploreGoToNode(nodeId: Int) {
        val m = state.value.mode as? ReviewMode.Explore ?: return
        _state.update { it.copy(mode = ReviewMode.Explore(m.v.selectNode(nodeId))) }
        refreshExplore()
    }

    fun reopenBranch(branch: Variation, nodeId: Int) {
        _state.update { it.copy(index = branch.anchor).withBranch(branch.selectNode(nodeId)) }
        refreshExplore()
    }

    /** "Play it": the engine's best move in the explored position (either side's), so the line goes on. */
    fun playEngineMove() {
        val m = state.value.mode as? ReviewMode.Explore ?: return
        val best = state.value.evals[m.v.fen]?.bestUci ?: return
        exploreMove(best)
    }

    /**
     * Evaluates the variation's positions with the engine (current first, then the one before it, then the rest),
     * then judges every move with the game's classifier and explains it (R6, R16). Results are cached per FEN.
     */
    private fun refreshExplore() {
        val m = state.value.mode as? ReviewMode.Explore ?: return
        val g = state.value.game ?: return
        val me = g.header.me
        exploreJob?.cancel()
        val v = m.v
        // A passed move is judged from its own position (the turn passed), which no earlier move leads to.
        val allMoves = v.rows().mapNotNull { it.node.move }
        val order = (listOfNotNull(v.fen, v.current?.fenBefore) + listOf(v.startFen) +
            allMoves.flatMap { listOfNotNull(it.fenBefore.takeIf { _ -> it.passed }, it.fenAfter) }).distinct()
        _state.update { it.copy(evals = evalCache.toMap(), exploreThinking = order.any { f -> f !in evalCache }) }
        if (order.none { it !in evalCache }) { judgeVariation(me); return }
        exploreJob = viewModelScope.launch {
            for (fen in order) {
                if (fen in evalCache) continue
                evalCache[fen] = exploreEngine.evaluate(fen, threatFor = me.opposite)
                _state.update { it.copy(evals = evalCache.toMap()) }
            }
            judgeVariation(me)
            _state.update { it.copy(exploreThinking = false) }
        }
    }

    private fun judgeVariation(me: io.miro.shah.core.chess.Side) {
        val m = state.value.mode as? ReviewMode.Explore ?: return
        val evals = evalCache.toMap()
        viewModelScope.launch {
            val judged = withContext(compute) { VariationJudge.judge(m.v, evals, me, coachExplainer) }
            _state.update { s ->
                val key = m.v.anchor to m.v.startFen
                val cur = (s.mode as? ReviewMode.Explore)?.v
                // Keep the student's cursor and any moves played meanwhile.
                if (cur != null && (cur.anchor to cur.startFen) == key) {
                    s.withBranch(cur.withJudgements(judged))
                } else {
                    val saved = s.branches[key] ?: return@update s
                    s.copy(branches = s.branches + (key to saved.withJudgements(judged)))
                }
            }
        }
    }

    /** Back to the position before the move for another try. */
    fun retryAgain() = _state.update { s ->
        val m = s.mode as? ReviewMode.Retry ?: return@update s
        s.copy(mode = m.copy(fen = m.startFen, tried = null, judging = false, feedback = null, replyUci = null, moveContext = null))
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
                        feedback = RetryFeedback.Revealed(san), bestUci = best, replyUci = null, moveContext = null,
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
        /** Larger than any variation: "to the start / to the end" of the explored line. */
        private const val MAX_STEP = 10_000

        /** Line playback speed (coach mode depth 3). */
        const val LINE_STEP_MS = 1_100L

        /** Games analysed in the foreground as soon as they are opened: played in Shah, the example (C16) and
         *  imported PGN files (the user declared where they come from on import, F18). */
        val AUTO_ANALYSED_SOURCES = setOf(GameSourceKind.SHAH, GameSourceKind.EXAMPLE, GameSourceKind.PGN)

        /**
         * Factory for the shell: `viewModel(factory = ReviewViewModel.factory(gameId, ShahData.get(ctx),
         * Stockfish.engine(ctx), TemplateCoach(lang, dialect)))`.
         */
         fun factory(gameId: String, data: ShahData, engine: Engine, coach: TemplateCoach, initialPly: Int? = null,
             speaker: NadeemSpeaker? = null, voiceSettings: () -> VoicePlaybackSettings = { VoicePlaybackSettings() },
             speechLanguage: () -> SpeechLanguage = { SpeechLanguage.EN }): ViewModelProvider.Factory =
             ReviewViewModelFactory(gameId, data, engine, coach, initialPly, speaker, voiceSettings, speechLanguage)
    }
}

class ReviewViewModelFactory(gameId: String, data: ShahData, engine: Engine, coach: TemplateCoach, initialPly: Int? = null,
    speaker: NadeemSpeaker? = null, voiceSettings: () -> VoicePlaybackSettings = { VoicePlaybackSettings() },
    speechLanguage: () -> SpeechLanguage = { SpeechLanguage.EN }) :
    ViewModelProvider.Factory by viewModelFactory({
        initializer { ReviewViewModel(gameId, ShahDataReviewSource(data), engine, coach, initialPly = initialPly,
            speaker = speaker, voiceSettings = voiceSettings, speechLanguage = speechLanguage) }
    })

/** The factual note handed to the coach with a position (moves in SAN, labels, verified facts only). */
object CoachContext {
    fun build(g: ReviewGame, s: ReviewUiState, arabic: Boolean): String {
        val h = g.header
        val parts = ArrayList<String>()
        val vs = listOfNotNull(h.opponent, h.opponentRating?.let { "($it)" }).joinToString(" ")
        parts += if (arabic) "مباراتي ضد $vs" else "My game vs $vs"
        // R16: say which colour is "me", so the coach never calls me the opponent.
        parts += if (arabic) (if (h.me == io.miro.shah.core.chess.Side.WHITE) "ألعب بالأبيض" else "ألعب بالأسود")
            else (if (h.me == io.miro.shah.core.chess.Side.WHITE) "I play White" else "I play Black")
        when (val m = s.mode) {
            is ReviewMode.BestLine -> parts += (if (arabic) "الخط الأفضل بدل " else "Best line instead of ") +
                numberedMove(g.plies[m.forPly - 1].fenBefore, g.plies[m.forPly - 1].san)
            is ReviewMode.Retry -> {
                val p = g.plies[m.forPly - 1]
                parts += (if (arabic) "أحاول إيجاد نقلة أفضل من " else "Looking for a better move than ") + numberedMove(p.fenBefore, p.san)
                m.tried?.let { t -> sanOf(m.startFen, t)?.let { parts += (if (arabic) "جرّبت " else "I tried ") + it } }
            }
            is ReviewMode.Explore -> {
                val v = m.v
                val from = g.plies.getOrNull(g.branchIndex(v) - 1)
                parts += (if (arabic) "أجرّب خطاً من عندي" else "I am trying my own line") +
                    (from?.let { p -> (if (arabic) " بعد " else " after ") + numberedMove(p.fenBefore, p.san) } ?: "")
                // A line with a passed turn is not one legal game: write it part by part and say where the turn passed.
                VariationJudge.legalSegments(v.moves.take(v.cursor)).forEach { part ->
                    val line = numberedLine(part.first().fenBefore, part.map { it.uci })
                    if (part.first().passed) parts += (if (arabic) "(بعد تخطّي دور) " else "(after a passed turn) ") + line
                    else if (line.isNotBlank()) parts += line
                }
                v.current?.explanation?.short?.text?.let { parts += it }
            }
            is ReviewMode.Story -> parts += if (arabic) "أستمع إلى قصة المباراة" else "Listening to the game story"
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
