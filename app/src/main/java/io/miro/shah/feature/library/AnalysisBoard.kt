package io.miro.shah.feature.library

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.miro.shah.R
import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.Notation
import io.miro.shah.core.chess.Outcome
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.designsystem.ShahLayout
import io.miro.shah.core.designsystem.ShahSpace
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.ArrowKind
import io.miro.shah.core.designsystem.board.BoardAnimation
import io.miro.shah.core.designsystem.board.BoardArrow
import io.miro.shah.core.designsystem.board.BoardDecorations
import io.miro.shah.core.designsystem.board.BoardInteraction
import io.miro.shah.core.designsystem.board.BoardPosition
import io.miro.shah.core.designsystem.board.ChessBoard
import io.miro.shah.core.designsystem.board.legalMovesOf
import io.miro.shah.core.designsystem.board.rememberChessBoardState
import io.miro.shah.core.designsystem.components.BoardWithEvalBar
import io.miro.shah.core.designsystem.components.ButtonVariant
import io.miro.shah.core.designsystem.components.Evaluation
import io.miro.shah.core.designsystem.components.MoveItem
import io.miro.shah.core.designsystem.components.MoveStrip
import io.miro.shah.core.designsystem.components.ShahButton
import io.miro.shah.core.designsystem.components.ShahIconButton
import io.miro.shah.core.designsystem.components.ShahTopBar
import io.miro.shah.core.designsystem.icons.ShahIcons
import io.miro.shah.core.designsystem.ltrIsolate
import io.miro.shah.core.engine.Engine
import io.miro.shah.core.engine.EngineEval
import io.miro.shah.core.engine.Score
import io.miro.shah.core.engine.SearchLimit
import io.miro.shah.feature.explorer.PopulationPanel
import io.miro.shah.feature.explorer.populationArrows
import io.miro.shah.feature.explorer.populationLookup
import io.miro.shah.feature.explorer.rememberPopulationStudy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import io.miro.shah.core.designsystem.R as DsR

/** State of the free board opened from a FEN (C9). Index 0 = the start position, i = after move i. */
data class AnalysisBoardState(
    val startFen: String,
    val moves: List<String> = emptyList(),
    val index: Int = 0,
    val flipped: Boolean = false,
    val evaluation: Evaluation? = null,
    /** Engine's best line from the current position (UCI, legal-checked). */
    val bestLine: List<String> = emptyList(),
    val thinking: Boolean = false,
    val engineFailed: Boolean = false,
) {
    val positions: List<Position> by lazy { listOf(Position.fromFen(startFen)) + Notation.walk(Position.fromFen(startFen), moves) }
    val position: Position get() = positions[index.coerceIn(0, positions.lastIndex)]
    val lastMove: Move? get() = if (index == 0) null else Move.parse(moves[index - 1])
    val outcome: Outcome get() = position.status(positions.take(index + 1).count { it.key == position.key }).outcome
}

/**
 * C9 analysis board: start from any legal position, play moves for both sides, step back and forward, and see
 * the engine's evaluation and best line for the position on the board (every number comes from the engine).
 */
class AnalysisBoardViewModel(
    startFen: String,
    private val engine: Engine?,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) : ViewModel(scope) {
    private val _state = MutableStateFlow(AnalysisBoardState(Position.fromFen(startFen).fen, flipped = Position.fromFen(startFen).sideToMove == Side.BLACK))
    val state: StateFlow<AnalysisBoardState> = _state.asStateFlow()
    private var search: Job? = null

    init { analyse() }

    /** A move on the board: replaces any moves after the current one (a new line from here). */
    fun move(uci: String) {
        val s = state.value
        if (!s.position.isLegal(uci)) return
        _state.update { it.copy(moves = it.moves.take(it.index) + uci, index = it.index + 1, evaluation = null, bestLine = emptyList()) }
        analyse()
    }

    fun goTo(index: Int) {
        val n = state.value.moves.size
        val i = index.coerceIn(0, n)
        if (i == state.value.index) return
        _state.update { it.copy(index = i, evaluation = null, bestLine = emptyList()) }
        analyse()
    }

    fun back() = goTo(state.value.index - 1)
    fun forward() = goTo(state.value.index + 1)
    fun flip() = _state.update { it.copy(flipped = !it.flipped) }

    /** Plays the engine's first move on the board. */
    fun playBest() { state.value.bestLine.firstOrNull()?.let(::move) }

    private fun analyse() {
        search?.cancel()
        val s = state.value
        val e = engine ?: return
        if (s.outcome != Outcome.ONGOING) {
            _state.update { it.copy(thinking = false, evaluation = terminalEval(it.position, it.outcome)) }
            return
        }
        val fen = s.position.fen
        _state.update { it.copy(thinking = true, engineFailed = false) }
        search = viewModelScope.launch {
            try {
                val result = e.analyse(fen, SearchLimit.Depth(DEPTH, maxTimeMs = MAX_MS)) { progress -> publish(fen, progress, done = false) }
                publish(fen, result, done = true)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _state.update { if (it.position.fen == fen) it.copy(thinking = false, engineFailed = true) else it }
            }
        }
    }

    private fun publish(fen: String, eval: EngineEval, done: Boolean) = _state.update { s ->
        if (s.position.fen != fen) return@update s
        val score = eval.score
        s.copy(
            evaluation = score?.let(::toEvaluation) ?: s.evaluation,
            bestLine = legalPrefix(s.position, eval.best?.moves.orEmpty()).ifEmpty { s.bestLine },
            thinking = !done,
        )
    }

    companion object {
        const val DEPTH = 20
        const val MAX_MS = 6_000L

        fun toEvaluation(score: Score): Evaluation = when (score) {
            is Score.Cp -> Evaluation.Cp(score.value)
            is Score.Mate -> Evaluation.Mate(if (score.moves == 0) (if (score.winner == io.miro.shah.core.engine.Side.WHITE) 1 else -1) else score.signedMoves)
        }

        fun terminalEval(p: Position, o: Outcome): Evaluation? = when (o) {
            Outcome.CHECKMATE -> Evaluation.Mate(if (p.sideToMove == Side.WHITE) -1 else 1)
            Outcome.ONGOING -> null
            else -> Evaluation.Cp(0)
        }

        fun legalPrefix(start: Position, uci: List<String>): List<String> {
            val out = ArrayList<String>()
            var pos = start
            for (u in uci) {
                if (!pos.isLegal(u)) break
                out += u
                pos = pos.play(u)
            }
            return out
        }

        fun factory(fen: String, engine: Engine): ViewModelProvider.Factory = viewModelFactory {
            initializer { AnalysisBoardViewModel(fen, engine) }
        }
    }
}

@Composable
fun AnalysisBoardScreen(
    viewModel: AnalysisBoardViewModel, onBack: () -> Unit,
    repertoire: io.miro.shah.core.data.learning.RepertoireRepository? = null,
) {
    var draft by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<io.miro.shah.core.data.learning.RepertoireLine?>(null) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    if (repertoire != null) draft?.let { io.miro.shah.feature.repertoire.RepertoireEditor(it, repertoire) { draft = null } }
    val clipboard = LocalClipboardManager.current
    val boardState = rememberChessBoardState(BoardPosition.fromPosition(state.position))
    LaunchedEffect(state.position.fen, state.lastMove) {
        boardState.setPosition(BoardPosition.fromPosition(state.position), state.lastMove, BoardAnimation.ReviewStep)
    }
    LaunchedEffect(state.flipped) { boardState.orientation = if (state.flipped) Side.BLACK else Side.WHITE }
    val legal = remember(state.position.fen) { legalMovesOf(state.position) }
    val population = rememberPopulationStudy()
    val position = state.position
    val lookup = populationLookup(population.cell, position)
    val inOpening = position.fullmoveNumber <= 8 || lookup.data != null
    val engineArrows = listOfNotNull(state.bestLine.firstOrNull()?.let(Move::parse)
        ?.let { BoardArrow(it.from, it.to, ArrowKind.Best) })
    val decorations = BoardDecorations(arrows = if (inOpening) {
        populationArrows(engineArrows, lookup.data, addReplies = true)
    } else engineArrows)
    Column(Modifier.fillMaxSize().background(ShahTheme.colors.bg)) {
        ShahTopBar(stringResource(R.string.lib_board_screen_title), onBack = onBack, actions = {
            ShahIconButton(ShahIcons.BoardFlip, stringResource(DsR.string.board_flip), viewModel::flip)
            ShahIconButton(ShahIcons.Copy, stringResource(DsR.string.board_copy_fen), { clipboard.setText(AnnotatedString(state.position.fen)) })
        })
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
            BoardWithEvalBar(
                evaluation = state.evaluation, whiteAtBottom = !state.flipped, showNumber = true,
                decorations = decorations, lastMove = state.lastMove,
            ) { m ->
                ChessBoard(
                    state = boardState, modifier = m, legalMoves = legal,
                    onMove = { viewModel.move(it.uci) },
                    interaction = BoardInteraction(movableSides = if (state.outcome == Outcome.ONGOING) setOf(state.position.sideToMove) else emptySet()),
                    decorations = decorations,
                )
            }
            if (inOpening) PopulationPanel(population, position, lookup,
                Modifier.fillMaxWidth().padding(horizontal = ShahLayout.screenPadding), onPlay = viewModel::move)
            if (state.moves.isNotEmpty()) {
                val start = Position.fromFen(state.startFen)
                val sans = remember(state.moves) { sanLine(start, state.moves) }
                MoveStrip(
                    moves = sans.mapIndexed { i, san -> MoveItem(plyNumber(start, i + 1), san, null) },
                    currentPly = if (state.index == 0) 0 else plyNumber(start, state.index), onSelectPly = { ply -> viewModel.goTo(indexOfPly(start, ply)) },
                )
            }
            Column(Modifier.padding(ShahLayout.screenPadding), verticalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
                if (repertoire != null && state.index > 0) {
                    ShahButton(stringResource(R.string.rep_save), onClick = {
                        draft = io.miro.shah.core.data.learning.RepertoireLine(
                            state.startFen, state.moves.take(state.index),
                            if (state.flipped) Side.BLACK else Side.WHITE,
                        )
                    }, variant = ButtonVariant.Secondary)
                }
                Text(statusText(state), style = ShahTheme.type.titleSmall, color = ShahTheme.colors.textPrimary)
                if (state.bestLine.isNotEmpty()) {
                    io.miro.shah.core.designsystem.components.VariationLine(
                        io.miro.shah.feature.review.numberedLine(state.position.fen, state.bestLine.take(8)),
                        style = ShahTheme.type.notation, color = ShahTheme.colors.textPrimary,
                    )
                    Text(stringResource(R.string.review_checked_by_engine), style = ShahTheme.type.caption, color = ShahTheme.colors.success)
                    ShahButton(stringResource(R.string.lib_board_play_best), onClick = viewModel::playBest, variant = ButtonVariant.Secondary)
                }
                Text(stringResource(R.string.lib_board_fair_play), style = ShahTheme.type.caption, color = ShahTheme.colors.textSecondary)
            }
        }
        Row(
            Modifier.fillMaxWidth().height(ShahLayout.transportBar).background(ShahTheme.colors.surface).padding(horizontal = ShahSpace.sm),
            horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically,
        ) {
            ShahIconButton(ShahIcons.ChevronStart, stringResource(R.string.review_nav_prev), viewModel::back, enabled = state.index > 0)
            ShahIconButton(ShahIcons.ChevronEnd, stringResource(R.string.review_nav_next), viewModel::forward, enabled = state.index < state.moves.size)
        }
    }
}

@Composable
private fun statusText(s: AnalysisBoardState): String = when (s.outcome) {
    Outcome.CHECKMATE -> stringResource(R.string.lib_board_checkmate)
    Outcome.ONGOING -> when {
        s.engineFailed -> stringResource(R.string.lib_board_engine_failed)
        s.thinking && s.bestLine.isEmpty() -> stringResource(R.string.lib_board_thinking)
        s.bestLine.isNotEmpty() -> stringResource(R.string.lib_board_best_line)
        else -> stringResource(if (s.position.sideToMove == Side.WHITE) R.string.lib_board_white_to_move else R.string.lib_board_black_to_move)
    }
    else -> stringResource(R.string.lib_board_draw)
}

/** SAN of each move in [moves] from [start]. */
private fun sanLine(start: Position, moves: List<String>): List<String> {
    var p = start
    return moves.map { u -> p.uciToSan(u).also { p = p.play(u) } }
}

/** Move-strip ply numbers count from the position's real move number (a FEN may start mid-game, Black to move). */
private fun plyNumber(start: Position, i: Int): Int = (start.fullmoveNumber - 1) * 2 + (if (start.sideToMove == Side.BLACK) 1 else 0) + i
private fun indexOfPly(start: Position, ply: Int): Int = ply - plyNumber(start, 0)
