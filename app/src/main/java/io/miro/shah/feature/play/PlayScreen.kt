package io.miro.shah.feature.play

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.miro.shah.R
import io.miro.shah.core.chess.Notation
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.chess.TimeControl
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.board.BoardInteraction
import io.miro.shah.core.designsystem.board.BoardPosition
import io.miro.shah.core.designsystem.board.ChessBoard
import io.miro.shah.core.designsystem.board.NoLegalMoves
import io.miro.shah.core.designsystem.board.legalMovesOf
import io.miro.shah.core.designsystem.board.rememberChessBoardState
import io.miro.shah.core.designsystem.components.ButtonVariant
import io.miro.shah.core.designsystem.components.ClockState
import io.miro.shah.core.designsystem.components.PlayerStrip
import io.miro.shah.core.designsystem.components.ShahButton
import io.miro.shah.core.designsystem.components.ShahTopBar
import io.miro.shah.core.designsystem.ltrIsolate
import io.miro.shah.feature.games.GameLabels
import kotlin.math.roundToInt

private val clocks = listOf(null, TimeControl(600, 5), TimeControl(900, 10), TimeControl(1800, 0))

@Composable
fun PlayScreen(
    viewModel: PlayViewModel,
    onReviewGame: (String) -> Unit,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val session = state.session
    var resign by remember { mutableStateOf(false) }

    BackHandler(session != null && session.result == null) { resign = true }
    if (resign && session?.result == null) {
        AlertDialog(
            onDismissRequest = { resign = false },
            title = { Text(stringResource(R.string.play_resign_confirm)) },
            confirmButton = {
                TextButton(onClick = { resign = false; viewModel.resign() }) { Text(stringResource(R.string.play_resign)) }
            },
            dismissButton = {
                TextButton(onClick = { resign = false }) { Text(stringResource(R.string.play_cancel)) }
            },
        )
    }
    LaunchedEffect(session?.result) { if (session?.result != null) resign = false }

    Column(modifier.fillMaxSize().background(ShahTheme.colors.bg)) {
        val title = if (session == null) stringResource(R.string.play_title) else stringResource(R.string.play_engine, state.settings.level)
        ShahTopBar(title = title, onBack = if (session != null && session.result == null) ({ resign = true }) else onBack)
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
            when {
                session == null -> PlaySetup(state.settings, viewModel::configure, viewModel::start)
                session.result != null -> PlayFinished(session, session.result, viewModel, onReviewGame)
                else -> PlayBoard(state, session, viewModel) { resign = true }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlaySetup(settings: PlaySettings, configure: (PlaySettings) -> Unit, start: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.play_level, settings.level), style = ShahTheme.type.title)
        Slider(
            value = settings.level.toFloat(), onValueChange = { configure(settings.copy(level = it.roundToInt())) },
            valueRange = 1f..10f, steps = 8,
        )
        Text(stringResource(R.string.play_rating, settings.approximateRating), style = ShahTheme.type.bodySmall)
        Text(stringResource(R.string.play_color), style = ShahTheme.type.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(Side.WHITE to R.string.games_white, null to R.string.play_random, Side.BLACK to R.string.games_black).forEach { (side, label) ->
                FilterChip(settings.color == side, { configure(settings.copy(color = side)) }, { Text(stringResource(label)) })
            }
        }
        Text(stringResource(R.string.play_clock), style = ShahTheme.type.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            clocks.forEach { clock ->
                val label = clock?.let { GameLabels.timeControl(it.pgn) }?.let(::ltrIsolate) ?: stringResource(R.string.games_time_none)
                FilterChip(settings.time == clock, { configure(settings.copy(time = clock)) }, { Text(label) })
            }
        }
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text(stringResource(R.string.play_takebacks))
            Switch(settings.takebacks, { configure(settings.copy(takebacks = it)) })
        }
        ShahButton(stringResource(R.string.play_start), onClick = start, fullWidth = true)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlayBoard(state: PlayState, session: PlaySession, vm: PlayViewModel, onResign: () -> Unit) {
    val turn = session.turn
    val position = turn.position
    val bottom = if (session.flipped) session.side.opposite else session.side
    val board = rememberChessBoardState(BoardPosition.fromPosition(position), bottom, turn.move?.move)
    LaunchedEffect(turn, bottom) {
        board.orientation = bottom
        board.setPosition(BoardPosition.fromPosition(position), turn.move?.move)
    }
    val legal = remember(position, session.humanTurn) { if (session.humanTurn) legalMovesOf(position) else NoLegalMoves }
    PlayPlayer(state, session, bottom.opposite)
    ChessBoard(
        state = board, modifier = Modifier.fillMaxWidth(), legalMoves = legal,
        interaction = if (session.humanTurn) BoardInteraction(movableSides = setOf(session.side)) else BoardInteraction.ReadOnly,
        onMove = { vm.move(it.uci) },
    )
    PlayPlayer(state, session, bottom)
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (session.moves.isNotEmpty()) {
            val scroll = rememberScrollState()
            LaunchedEffect(scroll.maxValue) { scroll.scrollTo(scroll.maxValue) }
            val san = remember(session.turns) {
                Notation.numbered(Position.fromFen(state.settings.startFen), session.moves.map { it.san })
            }
            Text(
                ltrIsolate(san), Modifier.fillMaxWidth().horizontalScroll(scroll),
                style = ShahTheme.type.notation, maxLines = 1,
            )
        }
        val status = when {
            session.engineError -> R.string.play_engine_error
            !session.humanTurn -> R.string.play_thinking
            position.inCheck -> R.string.play_check
            else -> R.string.play_your_move
        }
        Text(stringResource(status), style = ShahTheme.type.titleSmall)
        if (session.engineError) ShahButton(stringResource(R.string.games_retry), onClick = vm::retryEngine)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = onResign) { Text(stringResource(R.string.play_resign)) }
            if (state.settings.takebacks) {
                val canUndo = session.turns.dropLast(1).any { it.position.sideToMove == session.side }
                TextButton(onClick = vm::takeback, enabled = canUndo) { Text(stringResource(R.string.play_undo)) }
            }
            TextButton(onClick = vm::flip) { Text(stringResource(R.string.play_flip)) }
        }
    }
}

@Composable
private fun PlayPlayer(state: PlayState, session: PlaySession, side: Side) {
    val name = if (side == session.side) stringResource(R.string.review_you) else stringResource(R.string.play_engine, state.settings.level)
    val captured = remember(session.turn) { GameLabels.captured(session.turn.position.fen) }
    val clock = session.turn.remaining(side)?.let { ms ->
        val active = session.turn.position.sideToMove == side && !session.engineError
        ClockState((ms - if (active) state.elapsedMs else 0).coerceAtLeast(0), active)
    }
    PlayerStrip(
        name = name,
        rating = state.settings.approximateRating.takeIf { side != session.side },
        isEngine = side != session.side,
        captured = captured.by(side),
        materialAdvantage = captured.advantage(side),
        clock = clock,
    )
}

@Composable
private fun PlayFinished(session: PlaySession, result: PlayResult, vm: PlayViewModel, onReviewGame: (String) -> Unit) {
    val title = when (result.winner) {
        null -> R.string.play_draw
        session.side -> R.string.play_win
        else -> R.string.play_loss
    }
    val reason = when (result.reason) {
        FinishReason.CHECKMATE -> R.string.play_checkmate
        FinishReason.RESIGNED -> R.string.play_resigned
        FinishReason.TIMEOUT -> R.string.play_timeout
        FinishReason.STALEMATE -> R.string.play_stalemate
        FinishReason.MATERIAL -> R.string.play_material
        FinishReason.REPETITION -> R.string.play_repetition
        FinishReason.MOVE_LIMIT -> R.string.play_move_limit
        FinishReason.DRAW_AGREED -> R.string.play_draw
    }
    Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(title), style = ShahTheme.type.title)
        Text(stringResource(reason) + " · " + io.miro.shah.core.designsystem.formatMoveCount(session.moves.size))
        val savedId = result.savedId
        when {
            result.saveFailed -> {
                Text(stringResource(R.string.play_save_error))
                ShahButton(stringResource(R.string.games_retry), onClick = vm::save)
            }
            savedId == null -> Text(stringResource(R.string.play_saving))
            else -> {
                if (session.moves.isEmpty()) Text(stringResource(R.string.play_no_moves))
                ShahButton(stringResource(R.string.play_review), onClick = { onReviewGame(savedId) }, fullWidth = true)
                ShahButton(stringResource(R.string.play_rematch), onClick = vm::start, variant = ButtonVariant.Secondary, fullWidth = true)
                ShahButton(stringResource(R.string.play_new_settings), onClick = vm::setup, variant = ButtonVariant.Ghost, fullWidth = true)
            }
        }
    }
}
