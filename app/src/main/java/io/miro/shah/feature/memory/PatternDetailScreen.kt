package io.miro.shah.feature.memory

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.miro.shah.R
import io.miro.shah.core.chess.Move
import io.miro.shah.core.designsystem.ArrowKind
import io.miro.shah.core.designsystem.ShahLayout
import io.miro.shah.core.designsystem.ShahShape
import io.miro.shah.core.designsystem.ShahSpace
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.board.BoardArrow
import io.miro.shah.core.designsystem.board.BoardDecorations
import io.miro.shah.core.designsystem.board.BoardInteraction
import io.miro.shah.core.designsystem.board.BoardPosition
import io.miro.shah.core.designsystem.board.ChessBoard
import io.miro.shah.core.designsystem.board.ChessBoardState
import io.miro.shah.core.designsystem.board.CoordinatesMode
import io.miro.shah.core.designsystem.components.*
import io.miro.shah.core.designsystem.components.session.PatternTrend
import io.miro.shah.core.designsystem.components.session.RepeatOutcome
import io.miro.shah.core.designsystem.components.session.RepeatTimelineRow
import io.miro.shah.core.designsystem.components.session.TrendChip
import io.miro.shah.core.designsystem.components.session.TrendChipSize
import io.miro.shah.core.designsystem.formatPositionCount
import io.miro.shah.core.designsystem.icons.ShahIcons
import io.miro.shah.core.designsystem.ltrIsolate
import kotlinx.coroutines.delay

private const val TIMELINE_VISIBLE = 5

/** M2 Pattern detail: example position, how often, "did it repeat?" per game (D2), what is in memory. */
@Composable
fun PatternDetailScreen(viewModel: PatternDetailViewModel, pattern: String, actions: MemoryActions, modifier: Modifier = Modifier) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var undo by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { viewModel.events.collect { if (it is MemoryEvent.Hidden) undo = true } }
    LaunchedEffect(undo) { if (undo) { delay(8_000); undo = false } }
    Box(modifier.fillMaxSize().background(ShahTheme.colors.bg)) {
        Column(Modifier.fillMaxSize()) {
            val ready = state as? PatternDetailUi.Ready
            ShahTopBar(patternName(pattern), onBack = actions.onBack, actions = {
                if (ready != null && !ready.detail.row.hidden) PatternMenu(onHide = viewModel::hide)
            })
            when (val s = state) {
                PatternDetailUi.Loading -> Column(Modifier.padding(horizontal = ShahLayout.screenPadding), verticalArrangement = Arrangement.spacedBy(ShahSpace.md)) {
                    SkeletonCard(Modifier.fillMaxWidth()); SkeletonCard(Modifier.fillMaxWidth())
                }
                PatternDetailUi.NotFound -> EmptyState(ShahIcons.CrownDots, stringResource(R.string.mem_detail_gone_title), stringResource(R.string.mem_detail_gone_body),
                    Modifier.fillMaxSize(), actionLabel = stringResource(R.string.mem_back), onAction = actions.onBack)
                PatternDetailUi.Error -> ErrorState(stringResource(R.string.mem_error_title), stringResource(R.string.mem_error_body), viewModel::retry, Modifier.fillMaxSize())
                is PatternDetailUi.Ready -> DetailContent(pattern, s, viewModel, actions)
            }
        }
        if (undo) {
            ShahSnackbar(
                stringResource(R.string.mem_hidden_snack), Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(ShahSpace.lg),
                actionLabel = stringResource(R.string.mem_undo), onAction = { viewModel.show(); undo = false },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DetailContent(pattern: String, s: PatternDetailUi.Ready, vm: PatternDetailViewModel, actions: MemoryActions) {
    val d = s.detail
    val row = d.row
    var showAll by rememberSaveable { mutableStateOf(false) }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = ShahLayout.screenPadding),
        verticalArrangement = Arrangement.spacedBy(ShahSpace.md),
    ) {
        if (row.hidden) {
            InlineBanner(stringResource(R.string.mem_detail_hidden), kind = BannerKind.Info, actionLabel = stringResource(R.string.mem_show), onAction = vm::show)
        }
        if (row.mastered) {
            TrendChip(PatternTrend.Mastered, size = TrendChipSize.Large, label = row.masteredAt?.let { stringResource(R.string.mem_mastered_since_chip, memoryDate(it)) })
            Text(stringResource(R.string.mem_mastered_line, io.miro.shah.core.designsystem.formatGameCount(io.miro.shah.core.data.learning.MemoryRules.MASTERY_GAMES)), style = ShahTheme.type.body, color = ShahTheme.colors.textPrimary)
        } else {
            TrendChip(row.trend, size = TrendChipSize.Large)
        }
        Text(patternExplanation(pattern), style = ShahTheme.type.body, color = ShahTheme.colors.textPrimary)

        val example = s.extras.example
        if (example != null) {
            SectionHeader(stringResource(R.string.mem_sec_looks), Modifier.padding(horizontal = 0.dp))
            ExampleBlock(example) { actions.onOpenGame(example.gameKey, example.ply) }
        } else if (s.extrasLoading) {
            SkeletonCard(Modifier.fillMaxWidth())
        }

        // ---- how often
        if (s.extras.series.size >= 2) {
            SectionHeader(stringResource(R.string.mem_sec_often), Modifier.padding(horizontal = 0.dp))
            val a11y = stringResource(R.string.mem_spark_cd, io.miro.shah.core.designsystem.formatGameCount(s.extras.series.size), s.extras.series.sum().toString())
            ShahCard(Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.mem_spark_caption, io.miro.shah.core.designsystem.formatGameCount(s.extras.series.size)), style = ShahTheme.type.caption, color = ShahTheme.colors.textSecondary)
                Spacer(Modifier.height(ShahSpace.xs))
                Sparkline(s.extras.series, a11y)
                if (row.showRates) {
                    Spacer(Modifier.height(ShahSpace.xs))
                    Text(stringResource(R.string.mem_rate_line, rateText(row.previousRate), rateText(row.recentRate)), style = ShahTheme.type.bodySmall, color = ShahTheme.colors.textPrimary)
                }
            }
        }

        // ---- did it repeat (D2)
        SectionHeader(stringResource(R.string.mem_sec_repeat), Modifier.padding(horizontal = 0.dp))
        if (d.timeline.isEmpty()) {
            Text(stringResource(R.string.mem_repeat_none), style = ShahTheme.type.bodySmall, color = ShahTheme.colors.textSecondary)
        } else {
            val rows = if (showAll) d.timeline else d.timeline.take(TIMELINE_VISIBLE)
            Column(verticalArrangement = Arrangement.spacedBy(ShahSpace.xs)) {
                rows.forEach { t -> TimelineItem(t, !d.avoidedAvailable, actions) }
            }
            if (d.timeline.size > TIMELINE_VISIBLE && !showAll) {
                ShahButton(stringResource(R.string.mem_show_all_n, d.timeline.size.toString()), { showAll = true }, variant = ButtonVariant.Ghost)
            }
            if (d.trackedSince != null && (showAll || d.timeline.size <= TIMELINE_VISIBLE)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
                    Box(Modifier.weight(1f).height(1.dp).background(ShahTheme.colors.outline))
                    Text(stringResource(R.string.mem_tracking_started, memoryDate(d.trackedSince)), style = ShahTheme.type.caption, color = ShahTheme.colors.textSecondary)
                    Box(Modifier.weight(1f).height(1.dp).background(ShahTheme.colors.outline))
                }
            }
        }

        // ---- in your memory
        SectionHeader(stringResource(R.string.mem_sec_memory), Modifier.padding(horizontal = 0.dp))
        Text(
            if (d.positionsInMemory == 0) stringResource(R.string.mem_in_memory_none)
            else d.nextDue?.let { stringResource(R.string.mem_in_memory_next, formatPositionCount(d.positionsInMemory), nextLabel(it), it.count.toString()) }
                ?: formatPositionCount(d.positionsInMemory),
            style = ShahTheme.type.body, color = ShahTheme.colors.textPrimary,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm),
            verticalArrangement = Arrangement.spacedBy(ShahSpace.xs),
        ) {
            row.puzzleTheme?.let { theme -> ShahButton(stringResource(R.string.mem_practise_this), { actions.onPractise(theme) }, variant = ButtonVariant.Secondary) }
            actions.onFaceNemesis?.let { face -> ShahButton(stringResource(R.string.nemesis_action_face), { face(pattern) }, variant = ButtonVariant.Primary) }
        }
        Spacer(Modifier.height(ShahSpace.xl))
    }
}

@Composable
private fun ExampleBlock(ex: ExampleMove, onOpen: () -> Unit) {
    val position = remember(ex.fen) { BoardPosition.fromFen(ex.fen) } ?: return
    val state = remember(ex.fen) { ChessBoardState(position, orientation = position.sideToMove) }
    val arrows = remember(ex) {
        listOfNotNull(
            Move.parse(ex.playedUci)?.let { BoardArrow(it.from, it.to, ArrowKind.Played) },
            ex.bestUci?.let(Move::parse)?.let { BoardArrow(it.from, it.to, ArrowKind.Best) },
        )
    }
    val moveNo = (ex.ply + 1) / 2
    val caption = if (ex.san != null) stringResource(R.string.mem_example_caption_san, ex.opponent?.let(::ltrIsolate) ?: stringResource(R.string.mem_example_unknown), moveNo.toString(), ltrIsolate(ex.san))
    else stringResource(R.string.mem_example_caption, ex.opponent?.let(::ltrIsolate) ?: stringResource(R.string.mem_example_unknown), moveNo.toString())
    val open = stringResource(R.string.mem_open_game)
    ShahCard(Modifier.fillMaxWidth(), onClick = onOpen) {
        Row(horizontalArrangement = Arrangement.spacedBy(ShahSpace.md), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(ShahLayout.patternExampleBoard)) {
                ChessBoard(state, Modifier.fillMaxSize(), decorations = BoardDecorations(arrows = arrows),
                    interaction = BoardInteraction.ReadOnly.copy(coordinates = CoordinatesMode.Off), inset = true)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(ShahSpace.xs)) {
                Text(caption, style = ShahTheme.type.bodySmall, color = ShahTheme.colors.textPrimary)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(open, style = ShahTheme.type.labelSmall, color = ShahTheme.colors.primary)
                    Icon(ShahIcons.ChevronEnd, null, tint = ShahTheme.colors.primary, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
private fun TimelineItem(t: MemoryMapper.TimelineRow, twoState: Boolean, actions: MemoryActions) {
    val date = memoryDate(t.endMs)
    val title = if (t.opponent != null) stringResource(R.string.mem_timeline_title, date, ltrIsolate(t.opponent)) else date
    val detail = when {
        t.outcome == RepeatOutcome.Repeated || t.outcome == RepeatOutcome.Mixed ->
            t.ply?.let { stringResource(R.string.mem_timeline_move, ((it + 1) / 2).toString()) }
        t.outcome == RepeatOutcome.Avoided && t.avoidedCount > 0 -> stringResource(R.string.mem_timeline_chances, t.avoidedCount.toString())
        else -> null
    }
    RepeatTimelineRow(
        outcome = t.outcome, title = title, statusLabel = outcomeWord(t.outcome, twoState), detail = detail,
        onClick = if (t.tappable) ({ actions.onOpenGame(t.gameKey, t.ply) }) else null,
    )
}
