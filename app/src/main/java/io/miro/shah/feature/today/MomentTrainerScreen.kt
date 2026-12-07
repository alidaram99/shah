package io.miro.shah.feature.today

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.miro.shah.R
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.designsystem.*
import io.miro.shah.core.designsystem.board.*
import io.miro.shah.core.designsystem.components.*
import io.miro.shah.core.designsystem.icons.ShahIcons

@Composable
fun MomentTrainerScreen(
    viewModel: MomentTrainerViewModel,
    onBack: () -> Unit,
    onOpenGame: (gameId: String, ply: Int) -> Unit,
    onOpenPuzzles: (theme: String?, minRating: Int?, maxRating: Int?) -> Unit,
    onAskCoach: (fen: String, contextText: String) -> Unit,
    modifier: Modifier = Modifier,
    nextInCourse: (() -> Unit)? = null,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    TrainingPage(modifier) {
        ShahButton(tr(R.string.today_close), onBack, variant = ButtonVariant.Ghost)
        when (state.phase) {
            TrainerPhase.LOADING -> {
                Text(tr(R.string.today_loading))
                SkeletonCard(Modifier.fillMaxWidth())
            }
            TrainerPhase.MISSING -> EmptyState(
                ShahIcons.Error, tr(R.string.today_missing_title), tr(R.string.today_missing_body),
                actionLabel = tr(R.string.moments_back), onAction = onBack,
            )
            TrainerPhase.SUMMARY -> {
                Text(tr(R.string.moments_all_done_title), style = ShahTheme.type.title)
                Text(tr(R.string.moments_all_done_body), style = ShahTheme.type.body, color = ShahTheme.colors.textSecondary)
                state.summary.forEach { item ->
                    ShahCard(Modifier.fillMaxWidth(), onClick = { onOpenGame(item.key.gameKey, item.key.ply) }) {
                        Text(item.opponent?.let { tr(R.string.today_summary_item, san(it), item.moveNumber) }
                            ?: tr(R.string.today_summary_item_unknown, item.moveNumber))
                        Text(tr(when (item.status) {
                            MomentStatus.FOUND -> R.string.today_status_found
                            MomentStatus.REVISIT -> R.string.today_status_revisit
                            MomentStatus.TODO -> R.string.today_status_todo
                        }), style = ShahTheme.type.caption)
                    }
                }
                ShahButton(tr(R.string.today_puzzle_same_idea), { onOpenPuzzles(state.puzzleTheme, state.puzzleMinRating, state.puzzleMaxRating) })
                ShahButton(tr(R.string.moments_back), onBack, variant = ButtonVariant.Ghost)
            }
            else -> state.moment?.let { moment ->
                Text(
                    tr(R.string.moments_title_n, state.index + 1),
                    style = ShahTheme.type.title,
                )
                Text(tr(R.string.today_caption, opponentLine(moment.opponent, moment.opponentRating),
                    timeClassLabel(moment.timeClass), moment.moveNumber), style = ShahTheme.type.caption)
                key(moment.key) { TrainingBoard(state.board, moment.mySide, viewModel::onMove) }
                val haptics = rememberShahHaptics()
                LaunchedEffect(state.phase) {
                    if (state.phase == TrainerPhase.SOLVED) haptics.perform(ShahHaptic.Correct)
                }
                val feedback = state.feedback
                val message = momentFeedback(feedback, moment.mySide)
                if (feedback != MomentFeedback.EngineError) {
                    CoachMessage(message, state = if (feedback == MomentFeedback.Checking) CoachMessageState.Thinking else CoachMessageState.Done,
                        onSanClick = NoSanAction)
                }
                if (feedback == MomentFeedback.EngineError) {
                    ErrorState(message, tr(R.string.today_back_to_position), viewModel::retryCheck)
                }
                if (state.phase == TrainerPhase.REPLAY) {
                    if (feedback is MomentFeedback.Wrong) Text(san(feedback.line.joinToString(" ")))
                    var more by remember(moment.key) { mutableStateOf(true) }
                    if (more) ShahButton(tr(R.string.today_refutation_next), { more = viewModel.stepReplay() })
                    ShahButton(tr(R.string.today_back_to_position), viewModel::endReplay, variant = ButtonVariant.Ghost)
                }
                if (state.phase == TrainerPhase.WRONG && feedback is MomentFeedback.Wrong && feedback.line.isNotEmpty()) {
                    ShahButton(tr(R.string.today_show_why), viewModel::showWhy, variant = ButtonVariant.Secondary)
                }
                val finished = state.phase == TrainerPhase.SOLVED || state.phase == TrainerPhase.REVEALED
                if (finished || state.phase == TrainerPhase.REPLAY) {
                    state.explanation?.let { explanation ->
                        SectionHeader(tr(R.string.today_why_title))
                        CoachMessage(explanation, onSanClick = NoSanAction)
                    }
                    state.ai?.let { ai ->
                        CoachMessage(ai.error ?: ai.text, checkedByEngine = ai.checkedByEngine, toolLine = ai.toolLine,
                            state = when {
                                ai.error != null -> CoachMessageState.Error
                                ai.toolLine != null -> CoachMessageState.ToolWorking
                                ai.streaming && ai.text.isBlank() -> CoachMessageState.Thinking
                                ai.streaming -> CoachMessageState.Streaming
                                else -> CoachMessageState.Done
                            }, onRetry = viewModel::explainMore, onSanClick = NoSanAction)
                    }
                    if (state.aiAvailable && state.ai?.streaming != true) {
                        ShahButton(tr(R.string.today_explain_more), viewModel::explainMore, variant = ButtonVariant.Ghost)
                    }
                    val context = listOfNotNull(momentFeedback(MomentFeedback.Prompt(moment.playedSan), moment.mySide), state.explanation).joinToString(" ")
                    ShahButton(tr(R.string.today_ask_coach), { onAskCoach(moment.fen, context) }, variant = ButtonVariant.Ghost)
                }
                if (finished) {
                    if (nextInCourse == null) ShahButton(tr(R.string.today_next_moment), viewModel::next)
                    else ShahButton(tr(R.string.personal_course_next), { viewModel.afterAttemptSaved(nextInCourse) })
                } else if (state.board.interactive) {
                    if (state.hintLevel > 0) Text(tr(if (state.hintLevel == 1) R.string.today_hint_piece else R.string.today_hint_move))
                    if (state.hintLevel < 2) ShahButton(tr(if (state.hintLevel == 0) R.string.today_hint else R.string.today_hint_more),
                        viewModel::hint, variant = ButtonVariant.Secondary)
                    ShahButton(tr(R.string.today_show_answer), viewModel::reveal, variant = ButtonVariant.Ghost)
                    ShahButton(tr(R.string.today_skip), nextInCourse ?: viewModel::skip, variant = ButtonVariant.Ghost)
                }
                val gameLabel = tr(R.string.today_open_game)
                ShahButton(gameLabel, { onOpenGame(moment.key.gameKey, moment.key.ply) }, variant = ButtonVariant.Ghost)
            }
        }
    }
}

@Composable
internal fun momentFeedback(feedback: MomentFeedback?, side: Side): String = when (feedback) {
    is MomentFeedback.Prompt -> tr(if (side == Side.WHITE) R.string.today_white_to_move else R.string.today_black_to_move) + " " +
        (feedback.playedSan?.let { tr(R.string.today_prompt_played, san(it)) } ?: tr(R.string.today_prompt_generic))
    MomentFeedback.Checking -> tr(R.string.today_checking)
    is MomentFeedback.Wrong -> {
        val move = san(feedback.moveSan)
        val response = feedback.replySan?.let {
            tr(if (feedback.sameAsGame) R.string.today_wrong_same else R.string.today_wrong_reply, move, san(it))
        } ?: tr(R.string.today_wrong_no_reply, move)
        if (feedback.tries >= 2) response + " " + tr(R.string.today_wrong_again) else response
    }
    is MomentFeedback.Correct -> tr(if (feedback.best || feedback.bestSan == null) R.string.today_correct_best else R.string.today_correct_good,
        san(feedback.bestSan ?: feedback.moveSan))
    is MomentFeedback.Revealed -> tr(R.string.today_revealed, san(feedback.bestSan))
    MomentFeedback.EngineError -> tr(R.string.today_engine_error)
    null -> ""
}

@Composable
internal fun TrainingPage(modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxSize().background(ShahTheme.colors.bg).verticalScroll(rememberScrollState()).padding(ShahLayout.screenPadding),
        verticalArrangement = Arrangement.spacedBy(ShahLayout.itemGap),
        content = content,
    )
}

@Composable
internal fun TrainingBoard(
    board: BoardUi,
    side: Side,
    onMove: (String) -> Unit,
    freeMoves: Boolean = false,
    quality: Pair<Int, io.miro.shah.core.designsystem.MoveQuality>? = null,
) {
    val position = remember(board.fen) { Position.fromFen(board.fen) }
    val legal = remember(position, freeMoves) {
        if (freeMoves) io.miro.shah.feature.anyColourProvider(position) else legalMovesOf(position)
    }
    val state = rememberChessBoardState(BoardPosition.fromPosition(position), side)
    var moveInput by remember { mutableStateOf(false) }
    SyncBoard(state, board)
    ChessBoard(state, Modifier.fillMaxWidth(), legal, { onMove(it.uci) },
        interaction = if (freeMoves && board.interactive) BoardInteraction() else BoardInteraction.play(side, board.interactive),
        decorations = board.decorations().let { if (quality == null) it else it.copy(badge = io.miro.shah.core.designsystem.board.BoardBadge(quality.first, quality.second)) },
        onRequestMoveInput = if (board.interactive) ({ moveInput = true }) else null)
    Row(horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
        ShahButton(tr(R.string.today_flip), state::flip, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
        if (board.interactive) ShahButton(tr(R.string.today_enter_move), { moveInput = true },
            variant = ButtonVariant.Ghost, size = ButtonSize.Small)
    }
    if (moveInput && board.interactive) {
        MoveInputSheet(position, { moveInput = false; onMove(it.uci) }, { moveInput = false })
    }
}
