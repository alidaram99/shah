package io.miro.shah.feature.coach

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.miro.shah.R
import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.Position
import io.miro.shah.core.coach.agent.CoachAction
import io.miro.shah.core.designsystem.*
import io.miro.shah.core.designsystem.board.*
import io.miro.shah.core.designsystem.components.*
import io.miro.shah.feature.me.phaseName
import io.miro.shah.feature.today.san
import io.miro.shah.feature.today.tr

@Composable
fun CoachChatScreen(
    viewModel: CoachChatViewModel,
    onOpenAiSettings: () -> Unit,
    onOpenBoard: (fen: String, lineUci: List<String>) -> Unit,
    onOpenGame: (gameId: String, ply: Int?) -> Unit,
    onOpenPuzzles: (theme: String, puzzleIds: List<String>) -> Unit,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refreshMode() }
    var draft by rememberSaveable { mutableStateOf("") }
    val scroll = rememberLazyListState()
    LaunchedEffect(state.turns.size) {
        if (state.turns.isNotEmpty()) scroll.scrollToItem(state.turns.size - 1)
    }
    val submit = {
        if (draft.isNotBlank() && !state.busy) {
            viewModel.send(draft)
            draft = ""
        }
    }
    Column(
        modifier.fillMaxSize().background(ShahTheme.colors.bg).imePadding().padding(ShahLayout.screenPadding),
        verticalArrangement = Arrangement.spacedBy(ShahSpace.sm),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            if (onBack != null) ShahButton(tr(R.string.coach_back), onBack, variant = ButtonVariant.Ghost)
            Text(tr(R.string.coach_title), style = ShahTheme.type.title)
            ShahButton(tr(R.string.coach_new), { draft = ""; viewModel.newChat() }, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
        }
        LazyColumn(Modifier.weight(1f), state = scroll, verticalArrangement = Arrangement.spacedBy(ShahSpace.md)) {
            if (state.turns.isEmpty()) item {
                Column(verticalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
                    CoachMessage(tr(R.string.coach_intro))
                    val profile = state.profile
                    val study = tr(R.string.coach_prompt_study)
                    val review = tr(R.string.coach_prompt_review)
                    val position = tr(R.string.coach_prompt_position)
                    val phase = profile.phase?.let { tr(R.string.coach_prompt_phase, phaseName(it)) }
                    val opening = profile.opening?.let { tr(R.string.coach_prompt_opening, san(it)) }
                    listOfNotNull(position.takeIf { state.attachment != null }, phase, opening,
                        review.takeIf { profile.hasGames }, study).take(3).forEach { prompt ->
                        ShahButton(prompt, { viewModel.send(prompt) }, variant = ButtonVariant.Secondary)
                    }
                }
            }
            itemsIndexed(state.turns) { index, turn ->
                val latest = index == state.turns.lastIndex
                Column(verticalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
                    UserMessage(turn.question)
                    if (turn.toolLine != null && turn.text.isNotBlank()) {
                        Text(turn.toolLine, style = ShahTheme.type.caption, color = ShahTheme.colors.textSecondary)
                    }
                    if (turn.phase == ChatPhase.ERROR && turn.text.isNotBlank()) CoachMessage(turn.text)
                    val phase = when (turn.phase) {
                        ChatPhase.THINKING -> if (turn.toolLine != null) CoachMessageState.ToolWorking else CoachMessageState.Thinking
                        ChatPhase.STREAMING -> CoachMessageState.Streaming
                        ChatPhase.DONE -> CoachMessageState.Done
                        ChatPhase.ERROR -> CoachMessageState.Error
                        ChatPhase.STOPPED -> CoachMessageState.Stopped
                    }
                    val text = if (turn.phase == ChatPhase.ERROR) turn.error ?: tr(R.string.coach_error) else turn.text
                    val lines = turn.reply?.lines.orEmpty().distinctBy { it.line.startFen to it.line.uci }
                    CoachMessage(text, state = phase, toolLine = turn.toolLine, checkedByEngine = lines.any { it.engineBacked },
                        onRetry = if (latest && CoachAction.Retry in turn.actions) ({ viewModel.retry() }) else null,
                        embeds = {
                            lines.forEach { checked ->
                                val line = checked.line
                                val position = remember(line.startFen) { runCatching { Position.fromFen(line.startFen) }.getOrNull() }
                                if (position != null) key(line.startFen, line.uci) {
                                    val board = rememberChessBoardState(BoardPosition.fromPosition(position), position.sideToMove)
                                    val move = line.uci.firstOrNull()?.let(Move::parse)
                                    CoachMiniBoard(board, san(line.san.joinToString(" ")), { onOpenBoard(line.startFen, line.uci) },
                                        decorations = BoardDecorations(arrows = listOfNotNull(move?.let { BoardArrow(it.from, it.to, ArrowKind.Best) })))
                                }
                            }
                            turn.actions.distinct().forEach { action ->
                                val button = when (action) {
                                    CoachAction.SetUpKey -> tr(R.string.coach_settings) to onOpenAiSettings
                                    is CoachAction.OpenGame -> tr(R.string.coach_open_game) to { onOpenGame(action.gameId, action.ply) }
                                    is CoachAction.Puzzles -> tr(R.string.coach_open_puzzles) to { onOpenPuzzles(action.theme, action.ids) }
                                    CoachAction.NewChat -> tr(R.string.coach_new) to viewModel::newChat
                                    CoachAction.UseBasic -> if (latest) tr(R.string.coach_use_basic) to { viewModel.retry(basic = true) } else null
                                    CoachAction.Retry -> null
                                }
                                if (button != null) ShahButton(button.first, button.second, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
                            }
                        })
                    if (latest && turn.phase == ChatPhase.STOPPED) {
                        ShahButton(tr(R.string.coach_retry), { viewModel.retry() }, variant = ButtonVariant.Ghost)
                    }
                }
            }
        }
        if (!state.usesAi) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
                Text(tr(R.string.coach_basic_offer), Modifier.weight(1f), style = ShahTheme.type.caption)
                ShahButton(tr(R.string.coach_settings), onOpenAiSettings, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
            }
        }
        state.attachment?.let { attachment ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
                Text(attachment.label ?: tr(R.string.coach_attachment), Modifier.weight(1f), style = ShahTheme.type.caption,
                    maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                ShahButton(tr(R.string.coach_detach), viewModel::detach, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
            ShahTextField(draft, { draft = it }, tr(R.string.coach_input), Modifier.weight(1f).heightIn(max = 160.dp), singleLine = false)
            if (state.busy) ShahButton(tr(R.string.coach_stop), viewModel::stop, variant = ButtonVariant.Secondary)
            else ShahButton(tr(R.string.coach_send), submit, enabled = draft.isNotBlank())
        }
    }
}
