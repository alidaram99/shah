package io.miro.shah.feature.session

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import io.miro.shah.R
import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.chess.Squares
import io.miro.shah.core.data.db.SessionStepKind
import io.miro.shah.core.data.db.StepStatus
import io.miro.shah.core.data.learning.DailySession
import io.miro.shah.core.data.learning.StepPayload
import io.miro.shah.core.designsystem.ArrowKind
import io.miro.shah.core.designsystem.ShahHaptic
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.board.ArrowLegend
import io.miro.shah.core.designsystem.board.BoardArrow
import io.miro.shah.core.designsystem.board.BoardDecorations
import io.miro.shah.core.designsystem.board.BoardInteraction
import io.miro.shah.core.designsystem.board.BoardPosition
import io.miro.shah.core.designsystem.board.ChessBoard
import io.miro.shah.core.designsystem.board.rememberChessBoardState
import io.miro.shah.core.designsystem.components.ButtonSize
import io.miro.shah.core.designsystem.components.ButtonVariant
import io.miro.shah.core.designsystem.components.CoachMessage
import io.miro.shah.core.designsystem.components.EmptyState
import io.miro.shah.core.designsystem.components.ShahButton
import io.miro.shah.core.designsystem.components.SkeletonCard
import io.miro.shah.core.designsystem.components.session.AddedToMemoryChip
import io.miro.shah.core.designsystem.components.session.formatRecallInterval
import io.miro.shah.core.designsystem.icons.ShahIcons
import io.miro.shah.core.designsystem.rememberShahHaptics
import io.miro.shah.feature.puzzles.PuzzleFilter
import io.miro.shah.feature.puzzles.PuzzlePhase
import io.miro.shah.feature.puzzles.PuzzleViewModel
import io.miro.shah.feature.today.NoSanAction
import io.miro.shah.feature.today.TrainingBoard
import io.miro.shah.feature.today.isArabicUi
import io.miro.shah.feature.today.san
import io.miro.shah.feature.today.themeName
import io.miro.shah.feature.today.tr
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class LearnPhase { LOADING, IDEA, PUZZLES, DONE, NO_PUZZLES, ERROR }

data class LearnUi(
    val phase: LearnPhase = LearnPhase.LOADING,
    val session: DailySession? = null,
    val pattern: String? = null,
    val theme: String = "hangingPiece",
    /** The puzzles still to play when the puzzle phase began (the puzzle screen's set). */
    val puzzleSet: List<String> = emptyList(),
    val results: Map<String, PuzzleOutcome> = emptyMap(),
    val next: NextTarget? = null,
) {
    val solved: Int get() = results.values.count { it != PuzzleOutcome.MISSED }
    val missed: Int get() = results.values.count { it == PuzzleOutcome.MISSED }
}

/**
 * S2 Learn: one idea card (written text from `assets/session/ideas.json`, or the fallback) and 3 themed puzzles from
 * the bundled Lichess pack (picked once per day, at his level, never solved). A puzzle he couldn't solve (answer
 * shown, or ≥ 2 wrong tries) goes to his reviews, first due tomorrow; a clean solve does not.
 */
class LearnStepViewModel(
    private val port: LearnPort,
    private val store: SessionProgressStore,
    private val themesFor: (pattern: String?, theme: String) -> List<String>,
) : ViewModel() {
    private val _state = MutableStateFlow(LearnUi())
    val state: StateFlow<LearnUi> = _state.asStateFlow()

    init { load() }

    private fun load() {
        viewModelScope.launch {
            try {
                val session = port.todaySession()
                val date = session.date.toString()
                var progress = store.update(date) { it.start(StepKind.LEARN) }
                val payload = session.step(SessionStepKind.LEARN).payload as? StepPayload.Learn
                val pattern = payload?.pattern
                val theme = payload?.puzzleTheme ?: "hangingPiece"
                if (progress.learn.puzzleIds.isEmpty() || progress.learn.pattern != pattern) {
                    val picked = port.pickPuzzles(themesFor(pattern, theme), LearnRules.PUZZLES, emptySet()).map { it.id }
                    progress = store.update(date) { it.copy(learn = LearnRecord(pattern, theme, picked)) }
                }
                val l = progress.learn
                val remaining = l.puzzleIds.filter { it !in l.results }
                val done = session.step(SessionStepKind.LEARN).status == StepStatus.DONE || (l.puzzleIds.isNotEmpty() && remaining.isEmpty())
                _state.value = LearnUi(
                    phase = when {
                        l.puzzleIds.isEmpty() -> LearnPhase.NO_PUZZLES
                        done -> LearnPhase.DONE
                        l.ideaSeen -> LearnPhase.PUZZLES
                        else -> LearnPhase.IDEA
                    },
                    session = session, pattern = pattern, theme = theme, puzzleSet = remaining, results = l.results,
                    next = if (done) StepFlow.next(session, StepKind.LEARN) else null,
                )
                if (done && session.step(SessionStepKind.LEARN).status != StepStatus.DONE) complete()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                _state.value = LearnUi(LearnPhase.ERROR)
            }
        }
    }

    /** «أرني الألغاز». */
    fun showPuzzles() {
        val s = _state.value
        if (s.phase != LearnPhase.IDEA) return
        _state.update { it.copy(phase = LearnPhase.PUZZLES) }
        s.session?.let { session -> viewModelScope.launch { store.update(session.date.toString()) { it.copy(learn = it.learn.copy(ideaSeen = true)) } } }
    }

    /** One puzzle finished (once per puzzle id). A missed one goes to the reviews. */
    fun onPuzzleResult(puzzleId: String, outcome: PuzzleOutcome) {
        val s = _state.value
        val session = s.session ?: return
        if (puzzleId in s.results) return
        _state.update { it.copy(results = it.results + (puzzleId to outcome)) }
        viewModelScope.launch {
            store.update(session.date.toString()) { it.copy(learn = it.learn.copy(results = it.learn.results + (puzzleId to outcome))) }
            if (outcome == PuzzleOutcome.MISSED) runCatching { port.addPuzzleToReviews(puzzleId, s.pattern) }
        }
    }

    /** «التالي: …» after the last puzzle: marks the step DONE first, then moves on (the screen closes after). */
    fun finish(go: (NextTarget) -> Unit) {
        val session = _state.value.session ?: return
        viewModelScope.launch {
            val updated = if (session.step(SessionStepKind.LEARN).status == StepStatus.DONE) session
                else runCatching { port.setStatus(session.date, StepKind.LEARN, StepStatus.DONE) }.getOrDefault(session)
            _state.update { it.copy(phase = LearnPhase.DONE, session = updated, next = StepFlow.next(updated, StepKind.LEARN)) }
            go(StepFlow.next(updated, StepKind.LEARN))
        }
    }

    /** After the last puzzle («التالي: راجع»): the step is DONE (its pattern becomes "trained"). */
    fun complete() {
        val session = _state.value.session ?: return
        viewModelScope.launch {
            val updated = if (session.step(SessionStepKind.LEARN).status == StepStatus.DONE) session
                else runCatching { port.setStatus(session.date, StepKind.LEARN, StepStatus.DONE) }.getOrDefault(session)
            _state.update { it.copy(phase = LearnPhase.DONE, session = updated, next = StepFlow.next(updated, StepKind.LEARN)) }
        }
    }

    fun skip(done: (NextTarget) -> Unit) {
        val session = _state.value.session ?: return
        viewModelScope.launch {
            val updated = runCatching { port.setStatus(session.date, StepKind.LEARN, StepStatus.SKIPPED) }.getOrDefault(session)
            done(StepFlow.next(updated, StepKind.LEARN))
        }
    }

    companion object {
        /** The puzzle themes of the idea (best first), then the planner's theme. */
        fun themes(ideas: IdeaLibrary): (String?, String) -> List<String> = { pattern, theme ->
            ((ideas.forPattern(pattern)?.puzzleThemes ?: emptyList()) + theme).distinct()
        }

        /** S2b: answer shown, or ≥ 2 wrong tries → missed; a hint → solved with a hint. */
        fun outcome(revealed: Boolean, wrongTries: Int, hint: Boolean): PuzzleOutcome = when {
            revealed || wrongTries >= LearnRules.MISSED_AFTER_WRONG -> PuzzleOutcome.MISSED
            hint || wrongTries > 0 -> PuzzleOutcome.SOLVED_HINT
            else -> PuzzleOutcome.SOLVED
        }
    }
}

@Composable
fun LearnStepScreen(
    viewModel: LearnStepViewModel,
    puzzles: @Composable (PuzzleFilter, String) -> PuzzleViewModel,
    onClose: () -> Unit,
    onNext: (NextTarget) -> Unit,
) {
    val s by viewModel.state.collectAsStateWithLifecycle()
    val fraction = (s.results.size.toFloat() / LearnRules.PUZZLES).coerceIn(0f, 1f)
    val menu = listOf(StepMenuItem(tr(R.string.session_menu_skip)) { viewModel.skip(onNext) })
    when (s.phase) {
        LearnPhase.LOADING -> StepFrame(StepKind.LEARN, s.session, 0f, whyText(StepKind.LEARN), onClose) {
            Text(tr(R.string.session_puzzles_loading), style = ShahTheme.type.bodySmall, color = ShahTheme.colors.textSecondary)
            SkeletonCard(Modifier.fillMaxWidth())
        }
        LearnPhase.ERROR, LearnPhase.NO_PUZZLES -> StepFrame(StepKind.LEARN, s.session, 0f, whyText(StepKind.LEARN), onClose,
            actions = { ShahButton(tr(R.string.session_skip_to_next), { viewModel.skip(onNext) }, fullWidth = true) }) {
            EmptyState(ShahIcons.Offline, tr(R.string.session_puzzles_offline), "")
        }
        LearnPhase.IDEA -> StepFrame(StepKind.LEARN, s.session, 0f, whyText(StepKind.LEARN), onClose, menu = menu,
            actions = { ShahButton(tr(R.string.session_show_puzzles), viewModel::showPuzzles, size = ButtonSize.Large, fullWidth = true) }) {
            IdeaCard(s.pattern, s.theme)
        }
        LearnPhase.PUZZLES -> key(s.puzzleSet) {
            val vm = puzzles(PuzzleFilter(s.theme, puzzleIds = s.puzzleSet), "learn-${s.session?.date}-${s.puzzleSet.joinToString(",")}")
            LearnPuzzles(s, vm, viewModel, fraction, menu, onClose, onNext)
        }
        LearnPhase.DONE -> StepFrame(StepKind.LEARN, s.session, 1f, whyText(StepKind.LEARN), onClose,
            actions = { StepActionRow(nextLabel(s.next), { s.next?.let(onNext) }, tr(R.string.session_take_break), onClose) }) {
            val total = s.results.size.coerceAtLeast(s.solved)
            CoachMessage(
                when {
                    s.missed == 0 -> tr(R.string.session_learn_done_all, s.solved, total, patternTitle(s.pattern, s.theme))
                    s.missed == 1 -> tr(R.string.session_learn_done_missed, s.solved, total)
                    else -> tr(R.string.session_learn_done_missed_many, s.solved, total)
                },
                onSanClick = NoSanAction,
            )
        }
    }
}

@Composable
private fun LearnPuzzles(
    s: LearnUi,
    vm: PuzzleViewModel,
    learn: LearnStepViewModel,
    fraction: Float,
    menu: List<StepMenuItem>,
    onClose: () -> Unit,
    onNext: (NextTarget) -> Unit,
) {
    val p by vm.state.collectAsStateWithLifecycle()
    val haptics = rememberShahHaptics()
    val offset = LearnRules.PUZZLES - s.puzzleSet.size
    val puzzle = p.puzzle
    var wrong by remember(puzzle?.id) { mutableIntStateOf(0) }
    val result = p.phase == PuzzlePhase.RESULT || p.phase == PuzzlePhase.SUMMARY
    val outcome = LearnStepViewModel.outcome(p.revealed, wrong, p.usedHint)
    LaunchedEffect(puzzle?.id, p.phase) {
        if (puzzle != null && p.phase == PuzzlePhase.RESULT) {
            if (!p.revealed && wrong == 0) haptics.perform(ShahHaptic.Correct)
            learn.onPuzzleResult(puzzle.id, outcome)
        }
    }
    val last = p.index + 1 >= p.total
    StepFrame(
        StepKind.LEARN, s.session, fraction, whyText(StepKind.LEARN), onClose, menu = menu,
        actions = {
            when {
                p.phase == PuzzlePhase.EMPTY || p.phase == PuzzlePhase.ERROR ->
                    ShahButton(tr(R.string.session_skip_to_next), { learn.skip(onNext) }, fullWidth = true)
                result && !last -> StepActionRow(tr(R.string.session_next_puzzle), vm::next, tr(R.string.session_take_break), onClose)
                result -> StepActionRow(nextLabel(StepFlow.next(s.session!!, StepKind.LEARN)), { learn.finish(onNext) },
                    tr(R.string.session_take_break), onClose)
                p.board.interactive -> StepActionRow(
                    primary = tr(R.string.session_show_answer), onPrimary = vm::reveal, primaryVariant = ButtonVariant.Ghost,
                    secondary = if (p.hintLevel < 2) tr(if (p.hintLevel == 0) R.string.session_hint else R.string.session_hint_more) else null,
                    onSecondary = vm::hint, secondaryVariant = ButtonVariant.Secondary,
                )
                else -> Unit
            }
        },
    ) {
        when (p.phase) {
            PuzzlePhase.LOADING -> { Text(tr(R.string.session_puzzles_loading)); SkeletonCard(Modifier.fillMaxWidth()) }
            PuzzlePhase.EMPTY, PuzzlePhase.ERROR -> EmptyState(ShahIcons.Offline, tr(R.string.session_puzzles_offline), "")
            else -> if (puzzle != null) {
                Text(tr(R.string.session_puzzle_ctx, offset + p.index + 1, LearnRules.PUZZLES, themeName(s.theme)),
                    style = ShahTheme.type.bodySmall, color = ShahTheme.colors.textSecondary)
                key(puzzle.id) {
                    TrainingBoard(p.board, p.side) { uci ->
                        vm.move(uci)
                        if (vm.state.value.phase == PuzzlePhase.WRONG) wrong++
                    }
                }
                CoachMessage(
                    when {
                        result && outcome == PuzzleOutcome.MISSED -> tr(R.string.session_puzzle_missed)
                        result && outcome == PuzzleOutcome.SOLVED_HINT -> tr(R.string.session_puzzle_solved_hint)
                        result -> tr(R.string.session_puzzle_solved)
                        p.phase == PuzzlePhase.WRONG -> tr(R.string.session_puzzle_wrong)
                        p.hintLevel == 1 -> tr(R.string.puzzle_hint_piece)
                        p.hintLevel == 2 -> tr(R.string.puzzle_hint_move)
                        p.continued || p.phase == PuzzlePhase.REPLY -> tr(R.string.session_keep_going)
                        p.side == Side.WHITE -> tr(R.string.puzzle_your_move_white)
                        else -> tr(R.string.puzzle_your_move_black)
                    },
                    onSanClick = NoSanAction,
                )
                if (result && p.solutionSan.isNotEmpty()) Text(san(p.solutionSan.joinToString(" ")))
                if (result && outcome == PuzzleOutcome.MISSED) {
                    AddedToMemoryChip(nextReviewLabel = formatRecallInterval(1), onClick = {}, animateEntrance = true)
                }
            }
        }
        Text(tr(R.string.puzzle_source), style = ShahTheme.type.caption, color = ShahTheme.colors.textSecondary)
    }
}

/** S2a IdeaCard: eyebrow, title, mini board with the example (tap to step ≤ 3 plies), legend, body. */
@Composable
fun IdeaCard(pattern: String?, theme: String) {
    val c = ShahTheme.colors
    val ideas = IdeaLibrary.load(androidx.compose.ui.platform.LocalContext.current)
    val ar = isArabicUi()
    val idea = ideas.forPattern(pattern)
    Column {
        Text(tr(R.string.session_idea_eyebrow).uppercase(), style = ShahTheme.type.labelSmall, color = c.accentText)
        Text(idea?.title?.get(ar) ?: themeName(theme), style = ShahTheme.type.headline, color = c.textPrimary)
    }
    idea?.example?.let { ex -> IdeaBoard(ex, ar) }
    Text((idea ?: ideas.fallback).body.get(ar), style = ShahTheme.type.body, color = c.textPrimary)
}

@Composable
private fun IdeaBoard(ex: IdeaExample, ar: Boolean) {
    val positions = remember(ex) {
        val out = ArrayList<Pair<Position, Move?>>()
        var p = Position.fromFen(ex.fen)
        out += p to null
        for (m in ex.moves) { val mv = Move.parse(m)!!; p = p.play(mv); out += p to mv }
        out
    }
    var ply by rememberSaveable(ex.fen) { mutableIntStateOf(0) }
    val (pos, last) = positions[ply]
    val board = rememberChessBoardState(BoardPosition.fromPosition(positions[0].first), positions[0].first.sideToMove)
    LaunchedEffect(ply) { board.setPosition(BoardPosition.fromPosition(pos), last, io.miro.shah.core.designsystem.board.BoardAnimation.Opponent) }
    val arrows = ex.arrows.filter { it.ply == ply }.map {
        BoardArrow(Squares.sq(it.from), Squares.sq(it.to), if (it.kind == "threat") ArrowKind.Threat else ArrowKind.Idea)
    }
    val caption = ex.caption.get(ar)
    val a11y = tr(R.string.session_idea_example_a11y, caption)
    Column(Modifier.fillMaxWidth()) {
        ChessBoard(
            board, Modifier.widthIn(max = 280.dp).fillMaxWidth()
                .semantics { contentDescription = a11y }
                .clickable { ply = (ply + 1) % positions.size },
            interaction = BoardInteraction.ReadOnly, decorations = BoardDecorations(arrows = arrows),
        )
        val kinds = arrows.map { it.kind }.distinct()
        if (kinds.size >= 2) ArrowLegend(kinds)
        Text(caption, style = ShahTheme.type.bodySmall, color = ShahTheme.colors.textSecondary)
        Text(tr(R.string.session_idea_tap), style = ShahTheme.type.caption, color = ShahTheme.colors.textSecondary)
    }
}
