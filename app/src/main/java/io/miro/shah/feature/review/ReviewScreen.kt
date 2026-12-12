package io.miro.shah.feature.review

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.miro.shah.R
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.designsystem.ArrowKind
import io.miro.shah.core.designsystem.ShahLayout
import io.miro.shah.core.designsystem.ShahSpace
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.board.BoardArrow
import io.miro.shah.core.designsystem.board.BoardBadge
import io.miro.shah.core.designsystem.board.BoardCircle
import io.miro.shah.core.designsystem.board.BoardDecorations
import io.miro.shah.core.designsystem.board.BoardInteraction
import io.miro.shah.core.designsystem.board.BoardPosition
import io.miro.shah.core.designsystem.board.ChessBoard
import io.miro.shah.core.designsystem.board.MoveQualityBadge
import io.miro.shah.core.designsystem.board.NoLegalMoves
import io.miro.shah.core.designsystem.board.BoardAnimation
import io.miro.shah.core.designsystem.board.legalMovesOf
import io.miro.shah.core.designsystem.board.rememberChessBoardState
import io.miro.shah.core.designsystem.components.BannerKind
import io.miro.shah.core.designsystem.components.BoardWithEvalBar
import io.miro.shah.core.designsystem.components.ButtonSize
import io.miro.shah.core.designsystem.components.ButtonVariant
import io.miro.shah.core.designsystem.components.ChipRow
import io.miro.shah.core.designsystem.components.coachText
import io.miro.shah.core.designsystem.components.CoachMessage
import io.miro.shah.core.coach.agent.CoachAttachment
import io.miro.shah.feature.coach.InlineCoach
import io.miro.shah.feature.learn.LessonExplanation
import io.miro.shah.core.designsystem.components.EmptyState
import io.miro.shah.core.designsystem.components.ErrorState
import io.miro.shah.core.designsystem.components.EvalGraph
import io.miro.shah.core.designsystem.components.InlineBanner
import io.miro.shah.core.designsystem.components.MoveItem
import io.miro.shah.core.designsystem.components.MoveStrip
import io.miro.shah.core.designsystem.components.PlayerStrip
import io.miro.shah.core.designsystem.components.SectionHeader
import io.miro.shah.core.designsystem.components.ShahButton
import io.miro.shah.core.designsystem.components.ShahCard
import io.miro.shah.core.designsystem.components.ShahIconButton
import io.miro.shah.core.designsystem.components.ShahSegmentedControl
import io.miro.shah.core.designsystem.components.ShahSuggestionChip
import io.miro.shah.core.designsystem.components.ShahTopBar
import io.miro.shah.core.designsystem.components.SkeletonBlock
import io.miro.shah.core.designsystem.icons.ShahIcons
import io.miro.shah.core.designsystem.label
import io.miro.shah.core.designsystem.ltrIsolate
import io.miro.shah.feature.share.ShareMoment
import io.miro.shah.feature.share.ShareMomentDialog
import io.miro.shah.feature.share.decisivePly
import io.miro.shah.feature.share.shareMoment
import io.miro.shah.feature.games.GameLabels
import io.miro.shah.feature.games.dayLabel
import io.miro.shah.feature.games.formatPercent
import io.miro.shah.feature.games.opponentName
import io.miro.shah.feature.games.outcomeWord
import io.miro.shah.feature.games.timeClassLabel
import io.miro.shah.voice.VoiceListenButton
import kotlin.math.roundToInt
import io.miro.shah.core.designsystem.R as DsR

/**
 * Game review (SCREENS R1). The shell wires it:
 */
@Composable
fun ReviewScreen(
    viewModel: ReviewViewModel,
    onTrainMoment: (momentId: Long) -> Unit,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    /** Settings › Board › Show evaluation number (P1-4: the bar widens to 36dp and prints the number). */
    showEvalNumber: Boolean = false,
    /** v0.2 D1 "Did it repeat?" card under the coach summary; null = not shown (tests, previews). */
    repeatCard: RepeatCardViewModel? = null,
    /** Coach mode TRANSFER: open puzzles with this theme ("same idea, new position"); null = not offered. */
    onOpenPuzzles: ((theme: String) -> Unit)? = null,
    repertoire: io.miro.shah.core.data.learning.RepertoireRepository? = null,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    DisposableEffect(viewModel) { onDispose { viewModel.onScreenDisposed() } }
    LaunchedEffect(state.transferTheme) {
        state.transferTheme?.let { theme -> onOpenPuzzles?.invoke(theme); viewModel.transferHandled() }
    }
    Column(modifier.fillMaxSize().background(ShahTheme.colors.bg)) {
        ReviewTopBar(state, viewModel, onBack)
        when (val load = state.load) {
            ReviewLoad.Loading -> ReviewLoading()
            ReviewLoad.NotFound -> ErrorState(
                title = stringResource(R.string.review_not_found_title), body = stringResource(R.string.review_not_found_body),
                onRetry = { onBack?.invoke() }, modifier = Modifier.fillMaxSize(),
            )
            is ReviewLoad.NoMoves -> EmptyState(
                icon = ShahIcons.Games, title = stringResource(R.string.review_no_moves_title),
                body = stringResource(R.string.review_no_moves_body), modifier = Modifier.fillMaxSize(),
            )
            is ReviewLoad.Corrupt -> {
                val clipboard = LocalClipboardManager.current
                ErrorState(
                    title = stringResource(R.string.review_corrupt_title), body = stringResource(R.string.review_corrupt_body),
                    onRetry = { load.pgn?.let { clipboard.setText(AnnotatedString(it)) } }, modifier = Modifier.fillMaxSize(),
                )
            }
            is ReviewLoad.Ready -> {
                Box(Modifier.padding(horizontal = ShahLayout.screenPadding, vertical = ShahSpace.sm)) {
                    ShahSegmentedControl(
                        options = listOf(stringResource(R.string.review_tab_summary), stringResource(R.string.review_tab_moves)),
                        selectedIndex = state.tab.ordinal,
                        onSelect = { viewModel.selectTab(ReviewTab.entries[it]) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                AnalysisBanner(state.analysis, load.game.labelSource, onAnalyse = viewModel::analyseNow)
                if (repertoire != null) {
                    io.miro.shah.feature.repertoire.ReviewRepertoire(load.game, state.index, (state.mode as? ReviewMode.Explore)?.v, repertoire)
                }
                when (state.tab) {
                    ReviewTab.SUMMARY -> SummaryTab(state, load.game, viewModel, onTrainMoment, repeatCard)
                    ReviewTab.MOVES -> MovesTab(state, load.game, viewModel, showEvalNumber)
                }
            }
        }
    }
}

@Composable
private fun ReviewTopBar(state: ReviewUiState, vm: ReviewViewModel, onBack: (() -> Unit)?) {
    val header = when (val l = state.load) {
        is ReviewLoad.Ready -> l.game.header
        is ReviewLoad.NoMoves -> l.header
        is ReviewLoad.Corrupt -> l.header
        else -> null
    }
    if (header == null) {
        ShahTopBar(title = stringResource(R.string.review_title), onBack = onBack)
        return
    }
    val vs = buildString {
        append(stringResource(R.string.review_vs, opponentName(header.opponent)))
        header.opponentRating?.let { append(" (").append(ltrIsolate(it.toString())).append(")") }
        outcomeWord(header.outcome)?.let { append(" · ").append(it) }
    }
    val sub = listOfNotNull(
        timeClassLabel(header.timeClass) + (GameLabels.timeControl(header.timeControl)?.let { " " + ltrIsolate(it) } ?: ""),
        dayLabel(header.endTimeMs),
    ).joinToString(" · ")
    var menu by remember { mutableStateOf(false) }
    var share by remember { mutableStateOf<ShareMoment?>(null) }
    share?.let { ShareMomentDialog(it) { share = null } }
    val clipboard = LocalClipboardManager.current
    ShahTopBar(title = vs, subtitle = sub.takeIf { showTopBarSubtitle(LocalDensity.current.fontScale) }, onBack = onBack, actions = {
        Box {
            ShahIconButton(ShahIcons.MoreVert, stringResource(DsR.string.action_more), onClick = { menu = true })
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text(stringResource(DsR.string.board_flip)) }, onClick = { menu = false; vm.flip() })
                DropdownMenuItem(
                    text = { Text(stringResource(if (state.showOpponentArrows) R.string.review_arrows_opponent_hide else R.string.review_arrows_opponent_show)) },
                    onClick = { menu = false; vm.toggleOpponentArrows() },
                )
                state.game?.let { g ->
                    val sharePly = state.index.takeIf {
                        state.tab == ReviewTab.MOVES && state.mode == ReviewMode.Browse && it > 0
                    } ?: decisivePly(g)
                    if (sharePly != null && state.mode == ReviewMode.Browse) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.share_moment)) }, onClick = {
                            menu = false
                            val side = if (state.flipped) g.header.me.opposite else g.header.me
                            share = g.shareMoment(sharePly, side)
                        })
                    }
                    DropdownMenuItem(text = { Text(stringResource(R.string.review_copy_pgn)) }, onClick = { menu = false; clipboard.setText(AnnotatedString(g.pgn)) })
                    state.board()?.let { b ->
                        DropdownMenuItem(text = { Text(stringResource(DsR.string.board_copy_fen)) }, onClick = { menu = false; clipboard.setText(AnnotatedString(b.fen)) })
                    }
                }
            }
        }
    })
}

@Composable
private fun ReviewLoading() {
    Column(Modifier.fillMaxWidth().padding(ShahLayout.screenPadding), verticalArrangement = Arrangement.spacedBy(ShahSpace.md)) {
        SkeletonBlock(width = 400.dp, height = 40.dp)
        SkeletonBlock(width = 400.dp, height = 360.dp)
        SkeletonBlock(width = 400.dp, height = 44.dp)
        SkeletonBlock(width = 400.dp, height = 96.dp)
    }
}

@Composable
private fun AnalysisBanner(analysis: AnalysisUi, labels: LabelSource?, onAnalyse: () -> Unit) {
    val mod = Modifier.padding(horizontal = ShahLayout.screenPadding, vertical = ShahSpace.xs)
    when (analysis) {
        AnalysisUi.Ready, AnalysisUi.Unavailable -> Unit
        is AnalysisUi.Running -> if (analysis.foreground) InlineBanner(
            stringResource(R.string.review_analysing_now, (analysis.fraction * 100).roundToInt()), mod, progress = analysis.fraction,
        ) else InlineBanner(
            stringResource(R.string.review_analysing_background, (analysis.fraction * 100).roundToInt()), mod,
            progress = analysis.fraction, actionLabel = stringResource(R.string.review_analyse_now), onAction = onAnalyse,
        )
        AnalysisUi.Queued -> InlineBanner(
            stringResource(R.string.review_analysis_queued), mod,
            actionLabel = stringResource(R.string.review_analyse_now), onAction = onAnalyse,
        )
        AnalysisUi.NotStarted -> InlineBanner(
            stringResource(if (labels == LabelSource.CHESSKEY) R.string.review_chesskey_only else R.string.review_not_analysed), mod,
            actionLabel = stringResource(R.string.review_analyse_now), onAction = onAnalyse,
        )
        AnalysisUi.Failed -> InlineBanner(
            stringResource(R.string.review_analysis_failed), mod, kind = BannerKind.Error,
            actionLabel = stringResource(DsR.string.action_try_again), onAction = onAnalyse,
        )
    }
}

// ================================================================== Summary (R1a)

@Composable
private fun ColumnScope.SummaryTab(
    state: ReviewUiState,
    game: ReviewGame,
    vm: ReviewViewModel,
    onTrainMoment: (Long) -> Unit,
    repeatCard: RepeatCardViewModel? = null,
) {
    val me = game.header.mySide ?: Side.WHITE
    val running = state.analysis is AnalysisUi.Running || state.analysis is AnalysisUi.Queued
    Column(
        Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = ShahLayout.screenPadding),
        verticalArrangement = Arrangement.spacedBy(ShahSpace.lg),
    ) {
        Spacer(Modifier.height(ShahSpace.xs))
        SummaryCoachCard(state, game, me, running, vm::showSan)
        repeatCard?.let { RepeatCardSection(it, game, running, onOpenAt = vm::openAt) }
        AccuracyRow(game, me, running)
        if (game.hasEvals()) {
            val moments = game.moments.mapNotNull { m -> m.label?.let { m.ply to GameLabels.quality(it) } }.toMap()
            EvalGraph(
                evaluations = game.evals,
                keyMoments = moments,
                onScrub = { vm.openAt(it) },
                onOpenMoves = { vm.selectTab(ReviewTab.MOVES) },
                // The engine stops on a forced mate: the unmeasured tail is dashed and labelled, never filled in.
                stoppedAtMateLabel = if (running) null else stringResource(R.string.review_graph_stopped_mate),
                stoppedLabel = if (running) null else stringResource(R.string.review_graph_stopped),
                modifier = Modifier.fillMaxWidth().height(120.dp),
            )
        } else if (running) {
            SkeletonBlock(width = 400.dp, height = 120.dp, modifier = Modifier.fillMaxWidth())
        }
        if (game.moments.isNotEmpty()) {
            SectionHeader(stringResource(R.string.review_key_moments))
            Column(verticalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
                game.moments.forEach { m -> KeyMomentRow(game, m, onClick = { vm.openAt(m.ply) }) }
            }
        }
        MoveTypes(game, me)
        ReviewMethodCard(game.method)
        Spacer(Modifier.height(ShahSpace.sm))
    }
    Column(
        Modifier.fillMaxWidth().background(ShahTheme.colors.surface).padding(horizontal = ShahLayout.screenPadding, vertical = ShahSpace.sm),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        ShahButton(stringResource(R.string.review_story_start), onClick = vm::startStory, variant = ButtonVariant.Secondary,
            size = ButtonSize.Large, fullWidth = true)
        ShahButton(stringResource(R.string.review_start), onClick = vm::startReview, size = ButtonSize.Large, fullWidth = true)
        val trainable = game.moments.firstOrNull { it.mine && it.label?.isError == true }
        if (trainable != null) {
            ShahButton(stringResource(R.string.review_retry_moments), onClick = { onTrainMoment(trainable.id) }, variant = ButtonVariant.Ghost)
        }
    }
}

@Composable
private fun SummaryCoachCard(state: ReviewUiState, game: ReviewGame, me: Side, running: Boolean, onSan: (String) -> Unit) {
    val myAcc = game.accuracy[me]?.roundToInt()
    val text = buildString {
        myAcc?.let { append(stringResource(R.string.review_summary_accuracy, it)).append(' ') }
        val ply = state.summaryMomentPly
        when {
            ply != null && state.summaryMomentText != null -> {
                val p = game.plies[ply - 1]
                append(stringResource(R.string.review_summary_key_moment, ltrIsolate(numberedMove(p.fenBefore, p.san))))
                append(' ').append(state.summaryMomentText)
            }
            game.shahAnalysed && game.moments.none { it.mine && it.label?.isError == true } -> append(stringResource(R.string.review_summary_clean))
            game.labelSource == LabelSource.CHESSKEY -> append(game.plies.count { it.owner && it.label?.isError == true }.let { pluralStringResource(R.plurals.review_summary_chesskey, it, it) })
            running -> append(stringResource(R.string.review_summary_waiting))
            else -> append(stringResource(R.string.review_summary_none))
        }
    }.trim()
    CoachMessage(text = text, checkedByEngine = game.shahAnalysed, onSanClick = onSan)
    InlineCoach(CoachAttachment(gameId = game.gameId, studentSide = me),
        question = stringResource(R.string.coach_prompt_review), label = stringResource(R.string.review_ask_coach_game))
}

@Composable
private fun AccuracyRow(game: ReviewGame, me: Side, running: Boolean) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        AccuracyCell(stringResource(R.string.review_you), game.accuracy[me], running)
        AccuracyCell(opponentName(game.header.opponent), game.accuracy[me.opposite], running)
    }
}

@Composable
private fun AccuracyCell(who: String, value: Double?, running: Boolean) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(who, style = ShahTheme.type.titleSmall, color = ShahTheme.colors.textPrimary, maxLines = 1)
        when {
            value != null -> Text(formatPercent(value.roundToInt()), style = ShahTheme.type.number, color = ShahTheme.colors.textPrimary)
            running -> SkeletonBlock(width = 48.dp, height = 34.dp)
            else -> Text("—", style = ShahTheme.type.number, color = ShahTheme.colors.textSecondary)
        }
        Text(stringResource(R.string.review_accuracy), style = ShahTheme.type.bodySmall, color = ShahTheme.colors.textSecondary)
    }
}

@Composable
private fun KeyMomentRow(game: ReviewGame, m: ReviewMoment, onClick: () -> Unit) {
    val p = game.plies[m.ply - 1]
    ShahCard(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ShahSpace.md)) {
            m.label?.let { MoveQualityBadge(GameLabels.quality(it)) }
            Column(Modifier.weight(1f)) {
                Text(ltrIsolate(numberedMove(p.fenBefore, p.san)), style = ShahTheme.type.notation, color = ShahTheme.colors.textPrimary)
                Text(momentReason(m), style = ShahTheme.type.bodySmall, color = ShahTheme.colors.textSecondary)
            }
            androidx.compose.material3.Icon(ShahIcons.ChevronEnd, null, tint = ShahTheme.colors.textSecondary)
        }
    }
}

@Composable
internal fun momentReason(m: ReviewMoment): String {
    val who = if (m.mine) R.string.review_reason_you else R.string.review_reason_your_opponent
    val res = when (m.reason) {
        MomentReason.LEFT_PIECE_HANGING -> R.string.review_reason_hanging
        MomentReason.MISSED_FREE_PIECE -> R.string.review_reason_missed_free
        MomentReason.MISSED_THREAT -> R.string.review_reason_missed_threat
        MomentReason.ALLOWED_MATE -> R.string.review_reason_allowed_mate
        MomentReason.MISSED_MATE -> R.string.review_reason_missed_mate
        MomentReason.ALLOWED_TACTIC -> R.string.review_reason_allowed_tactic
        MomentReason.MISSED_TACTIC -> R.string.review_reason_missed_tactic
        MomentReason.PLAYED_TACTIC -> R.string.review_reason_played_tactic
        MomentReason.SACRIFICE -> R.string.review_reason_sacrifice
        MomentReason.TURNING_POINT -> R.string.review_reason_turning
        MomentReason.BIG_LOSS -> R.string.review_reason_big_loss
        MomentReason.BRILLIANT -> R.string.review_reason_brilliant
        MomentReason.OTHER -> R.string.review_reason_other
    }
    val base = stringResource(res)
    val motif = m.motif?.let { motifName(it) }
    val text = if (motif != null && m.reason in setOf(MomentReason.ALLOWED_TACTIC, MomentReason.MISSED_TACTIC, MomentReason.PLAYED_TACTIC, MomentReason.MISSED_THREAT)) "$base · $motif" else base
    return stringResource(who) + " · " + text
}

@Composable
private fun motifName(m: io.miro.shah.core.analysis.Motif): String = stringResource(
    when (m) {
        io.miro.shah.core.analysis.Motif.HANGING_PIECE -> R.string.review_motif_hanging
        io.miro.shah.core.analysis.Motif.FORK -> R.string.review_motif_fork
        io.miro.shah.core.analysis.Motif.PIN -> R.string.review_motif_pin
        io.miro.shah.core.analysis.Motif.SKEWER -> R.string.review_motif_skewer
        io.miro.shah.core.analysis.Motif.DISCOVERED_ATTACK -> R.string.review_motif_discovered
        io.miro.shah.core.analysis.Motif.BACK_RANK_MATE -> R.string.review_motif_back_rank
        io.miro.shah.core.analysis.Motif.MATE_IN_1 -> R.string.review_motif_mate1
        io.miro.shah.core.analysis.Motif.MATE_IN_2 -> R.string.review_motif_mate2
        io.miro.shah.core.analysis.Motif.TRAPPED_PIECE -> R.string.review_motif_trapped
        io.miro.shah.core.analysis.Motif.WINS_MATERIAL -> R.string.review_motif_material
    },
)

/** Error counts up front (what matters at 700), the full 10-row table one tap away. */
@Composable
private fun MoveTypes(game: ReviewGame, me: Side) {
    if (game.labelSource == null) return
    var open by rememberSaveable { mutableStateOf(false) }
    val mine = game.counts[me].orEmpty()
    val theirs = game.counts[me.opposite].orEmpty()
    val headerStyle = ShahTheme.type.labelSmall.capScale(LocalDensity.current.fontScale)
    ShahCard(onClick = { open = !open }) {
        Text(
            stringResource(R.string.review_move_types), style = ShahTheme.type.titleSmall, color = ShahTheme.colors.textPrimary,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(ShahSpace.sm))
        val rows = if (open) MoveLabel.entries.toList() else MoveLabel.errors
        Row(Modifier.fillMaxWidth()) {
            Spacer(Modifier.weight(1f))
            Text(stringResource(R.string.review_you), style = headerStyle, color = ShahTheme.colors.textSecondary, modifier = Modifier.width(88.dp), textAlign = TextAlign.Center, maxLines = 1)
            Text(stringResource(R.string.review_opponent), style = headerStyle, color = ShahTheme.colors.textSecondary, modifier = Modifier.width(88.dp), textAlign = TextAlign.Center, maxLines = 1)
        }
        rows.forEach { l ->
            Row(Modifier.fillMaxWidth().heightIn(min = 36.dp), verticalAlignment = Alignment.CenterVertically) {
                MoveQualityBadge(GameLabels.quality(l))
                Spacer(Modifier.width(ShahSpace.md))
                Text(GameLabels.quality(l).label(), style = ShahTheme.type.body, color = ShahTheme.colors.textPrimary, modifier = Modifier.weight(1f))
                Text(ltrIsolate("${mine[l] ?: 0}"), style = ShahTheme.type.notation, color = ShahTheme.colors.textPrimary, modifier = Modifier.width(88.dp), textAlign = TextAlign.Center)
                Text(ltrIsolate("${theirs[l] ?: 0}"), style = ShahTheme.type.notation, color = ShahTheme.colors.textSecondary, modifier = Modifier.width(88.dp), textAlign = TextAlign.Center)
            }
        }
        Text(
            stringResource(if (open) R.string.review_fewer_types else R.string.review_all_types),
            style = ShahTheme.type.label, color = ShahTheme.colors.primary, modifier = Modifier.padding(top = ShahSpace.sm),
        )
        if (game.labelSource == LabelSource.CHESSKEY) {
            Text(stringResource(R.string.review_labels_chesskey), style = ShahTheme.type.caption, color = ShahTheme.colors.textSecondary)
        }
    }
}

// ================================================================== Moves (R1b)

@Composable
private fun ColumnScope.MovesTab(state: ReviewUiState, game: ReviewGame, vm: ReviewViewModel, showEvalNumber: Boolean) {
    val view = state.board() ?: return
    val boardState = rememberChessBoardState(BoardPosition.fromFen(view.fen) ?: BoardPosition.Start)
    LaunchedEffect(view.fen, view.lastMove) {
        val pos = runCatching { Position.fromFen(view.fen) }.getOrNull()
        val bp = pos?.let { BoardPosition.fromPosition(it) } ?: BoardPosition.fromFen(view.fen) ?: return@LaunchedEffect
        boardState.setPosition(bp, view.lastMove, BoardAnimation.ReviewStep)
    }
    LaunchedEffect(state.flipped) { boardState.orientation = if (state.flipped) Side.BLACK else Side.WHITE }
    val bottomSide = if (state.flipped) Side.BLACK else Side.WHITE
    val me = game.header.mySide
    val exploring = state.mode is ReviewMode.Explore
    val captured = GameLabels.captured(view.fen)
    val evalIndex = when (val m = state.mode) {
        is ReviewMode.BestLine -> m.forPly - 1
        is ReviewMode.Retry -> m.forPly - 1
        is ReviewMode.Line -> m.play.forPly
        is ReviewMode.Dialog -> m.forPly
        is ReviewMode.Explore -> state.index
        is ReviewMode.Story -> m.story.beats[m.beatIndex].ply
        ReviewMode.Browse -> state.index
    }
    // The explanation sits right under the board (design principle 1), so the board gives way to it: the board
    // block is capped so that, below it, a coach panel of `explanationMinHeight` fits above the transport bar.
    // Where the screen is too small even then (large font), the column scrolls and its end clears the transport
    // bar (it is a sibling below, not an overlay) with bottom padding to spare.
    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
        val barWidth = if (showEvalNumber) ShahLayout.evalBarWidthWithNumber else ShahLayout.evalBarWidth
        val boardBlockMax = boardBlockMaxWidth(maxHeight, maxWidth, barWidth, LocalDensity.current.fontScale)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
      Column(Modifier.widthIn(max = boardBlockMax).fillMaxWidth().align(Alignment.CenterHorizontally)) {
        StripFor(game, bottomSide.opposite, me, captured, compact = exploring)
        val position = remember(view.fen) { Position.fromFen(view.fen) }
        val legal = remember(position, view.movable, view.free) {
            if (view.free || view.movable != null) legalMovesOf(position) else NoLegalMoves
        }
        val decorations = BoardDecorations(
            arrows = view.arrows.map { BoardArrow(it.from, it.to, it.role.kind) },
            badge = view.badge?.let { (sq, l) -> BoardBadge(sq, GameLabels.quality(l)) },
            circles = view.circles.mapNotNull { io.miro.shah.core.chess.Squares.parse(it) }.map { BoardCircle(it, ArrowKind.Threat) },
            hint = view.hint?.let { io.miro.shah.core.chess.Squares.parse(it) },
        )
        val selecting = state.mode is ReviewMode.Dialog && state.dialog?.expect == io.miro.shah.core.coach.coachmode.Expect.SELECT
        // A piece picked before the question opened must not stay lit while a tap means "this square".
        LaunchedEffect(selecting) { if (selecting) boardState.clearSelection() }
        // The design system draws the arrow legend under the board (and leaves out the played move's arrow).
        BoardWithEvalBar(
            // R15: while exploring, the bar follows the live engine on the explored position.
            evaluation = if (exploring) state.exploreEvaluation() else game.evals.getOrNull(evalIndex),
            whiteAtBottom = bottomSide == Side.WHITE,
            showEvalBar = game.hasEvals() || exploring,
            showNumber = showEvalNumber,
            decorations = decorations,
            lastMove = view.lastMove,
            legendForSingleKind = true,
        ) { m ->
            Box(m) {
                val stm = position.sideToMove
                val movableSides = when {
                    view.movable != null -> setOf(view.movable).filter { it == stm }.toSet()
                    view.free -> setOf(stm)
                    else -> emptySet()
                }
                ChessBoard(
                    state = boardState, modifier = Modifier.fillMaxWidth(), legalMoves = legal,
                    onMove = { vm.onBoardMove(it.uci) },
                    // R21: strictly enforce side-to-move across all review, coach, and explore modes.
                    interaction = BoardInteraction(
                        movableSides = movableSides,
                        allowArrowDrawing = !selecting && view.movable == null,
                        allowOutOfTurn = false,
                    ),
                    decorations = decorations,
                    // A "tap the piece" question: a tap answers, a legal side-to-move drag plays on.
                    onSquareTap = if (selecting) { sq -> vm.onSquareTap(io.miro.shah.core.chess.Squares.name(sq)) } else null,
                )
            }
        }
        StripFor(game, bottomSide, me, captured, compact = exploring)
      }
        when (val m = state.mode) {
            ReviewMode.Browse -> {
                MoveStrip(
                    moves = game.plies.map { MoveItem(it.ply, it.san, it.label?.let(GameLabels::quality)) },
                    currentPly = state.index, onSelectPly = vm::goTo,
                )
                for (branch in state.branches.values.sortedBy { it.anchor }) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = ShahLayout.screenPadding)) {
                        Text(exploreTitle(game, branch.anchor), style = ShahTheme.type.caption, color = ShahTheme.colors.textSecondary)
                        ReviewBranchMoves(state, game, branch, active = false) { vm.reopenBranch(branch, it) }
                    }
                }
            }
            is ReviewMode.BestLine -> ModeBar(stringResource(R.string.review_mode_best_line), vm::backToGame)
            is ReviewMode.Retry -> ModeBar(stringResource(R.string.review_mode_retry), vm::backToGame)
            is ReviewMode.Line -> ModeBar(stringResource(R.string.cm_line_title_board), vm::backToGame)
            is ReviewMode.Dialog -> ModeBar(stringResource(R.string.cm_mode_dialog), vm::backToGame)
            is ReviewMode.Explore -> ModeBar(exploreTitle(game, game.branchIndex(m.v)), vm::backToGame, prominent = true)
            is ReviewMode.Story -> ModeBar(stringResource(R.string.review_story_title), vm::stopStory, prominent = true)
        }
        Box(Modifier.fillMaxWidth().padding(start = ShahLayout.screenPadding, end = ShahLayout.screenPadding, top = ShahLayout.screenPadding, bottom = ShahLayout.screenPadding + ShahSpace.md)) {
            when (val m = state.mode) {
                ReviewMode.Browse -> Column(verticalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
                    CoachModeCard(state, vm) { CoachLine(state, vm) }
                    // R15: the board is always free; say so once under the explanation.
                    Text(stringResource(R.string.review_explore_hint), style = ShahTheme.type.caption, color = ShahTheme.colors.textSecondary)
                }
                is ReviewMode.BestLine -> BestLineCard(game, m, vm)
                is ReviewMode.Retry -> RetryCard(game, m, vm)
                is ReviewMode.Line -> LineCard(m)
                is ReviewMode.Dialog -> DialogCard(state, vm)
                is ReviewMode.Explore -> ExploreCard(state, game, m.v, vm)
                is ReviewMode.Story -> StoryCard(m, vm)
            }
        }
    }
    }
    TransportBar(state, vm)
}

@Composable
private fun StoryCard(mode: ReviewMode.Story, vm: ReviewViewModel) {
    val beat = mode.story.beats[mode.beatIndex]
    Column(verticalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
        Text(beat.headline, style = ShahTheme.type.titleSmall, color = ShahTheme.colors.textPrimary)
        Text(stringResource(R.string.review_story_progress, ltrIsolate("${mode.beatIndex + 1} / ${mode.story.beats.size}")),
            style = ShahTheme.type.caption, color = ShahTheme.colors.textSecondary)
        Text(beat.displayText, style = ShahTheme.type.body, color = ShahTheme.colors.textPrimary)
        Row(horizontalArrangement = Arrangement.spacedBy(ShahSpace.xs)) {
            ShahButton(stringResource(R.string.review_story_previous), vm::prevStoryBeat, variant = ButtonVariant.Ghost,
                size = ButtonSize.Small, enabled = mode.beatIndex > 0)
            ShahButton(stringResource(if (mode.playing) R.string.voice_pause else R.string.voice_play), vm::toggleStoryPlayPause,
                variant = ButtonVariant.Secondary, size = ButtonSize.Small)
            ShahButton(stringResource(R.string.review_story_next), vm::nextStoryBeat, variant = ButtonVariant.Ghost,
                size = ButtonSize.Small, enabled = mode.beatIndex < mode.story.beats.lastIndex)
            ShahButton(stringResource(R.string.voice_stop), vm::stopStory, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
        }
    }
}

/**
 * Style whose text grows with the system font only up to [max]x: for labels over fixed-width (dp) columns, where
 * "Opponent" broke into "Oppo / nent" at 200%. Returns the style unchanged at or below [max].
 */
internal fun TextStyle.capScale(fontScale: Float, max: Float = 1.3f): TextStyle {
    if (fontScale <= max) return this
    val k = max / fontScale
    return copy(fontSize = (fontSize.value * k).sp, lineHeight = (lineHeight.value * k).sp)
}

/**
 * The 64dp top bar cannot hold title + subtitle once the font is much larger than 100%: at 200% in Arabic the
 * subtitle (time control and date, also on the Games card) was cut to a sliver under the title. Drop it there.
 */
internal fun showTopBarSubtitle(fontScale: Float): Boolean = fontScale <= 1.3f

/**
 * Height of a player strip. The design system fixes it at 48dp, which clips the name and the captured-pieces row once
 * the system font is larger than 100% (v0.1.1: "Legal ▲" cut off at 200%), so it grows by the extra line height.
 */
internal fun playerStripHeight(fontScale: Float): Dp = ShahLayout.playerStrip + 26.dp * (fontScale.coerceIn(1f, 2f) - 1f)

// Fixed (not measured) allowances, so the board does not change size from one ply to the next: two player strips,
// the move strip / mode bar, and the arrow legend under the board.
internal fun boardChrome(fontScale: Float): Dp =
    playerStripHeight(fontScale) * 2 + ShahLayout.moveStrip + 16.dp + 16.dp * fontScale.coerceIn(1f, 2f)

/** Height reserved for the coach explanation under the board: padding + title + three lines of body text. */
internal fun explanationMinHeight(fontScale: Float): Dp = 32.dp + 98.dp * fontScale.coerceIn(1f, 2f)

/** Smallest board block (board + eval bar) the cap may shrink to; below this the column scrolls instead. */
internal val MinBoardBlock = 260.dp

/**
 * Widest the board block (eval bar + square board) may be so that the explanation still fits on screen:
 * the board is square, so its side is what is left of [availableHeight] after the chrome and the explanation.
 */
internal fun boardBlockMaxWidth(availableHeight: Dp, availableWidth: Dp, evalBarWidth: Dp, fontScale: Float): Dp {
    val side = availableHeight - boardChrome(fontScale) - explanationMinHeight(fontScale)
    return (side + evalBarWidth).coerceAtLeast(MinBoardBlock).coerceAtMost(availableWidth)
}

internal val ArrowRole.kind: ArrowKind get() = when (this) {
    ArrowRole.BEST -> ArrowKind.Best
    ArrowRole.THREAT -> ArrowKind.Threat
    ArrowRole.PLAYED -> ArrowKind.Played
    ArrowRole.OPPONENT_BEST -> ArrowKind.OpponentBest
}

@Composable
private fun StripFor(game: ReviewGame, side: Side, me: Side?, captured: GameLabels.Captured, compact: Boolean) {
    val h = game.header
    // With no known owner the board's White side is the user's ("You"), Black the opponent.
    val mine = (me ?: Side.WHITE) == side
    if (compact) {
        Text(stripName(if (mine) h.myName else h.opponent, mine),
            modifier = Modifier.fillMaxWidth().padding(horizontal = ShahSpace.md, vertical = ShahSpace.xs),
            style = ShahTheme.type.label, color = ShahTheme.colors.textSecondary, maxLines = 1,
            overflow = TextOverflow.Ellipsis)
        return
    }
    PlayerStrip(
        modifier = Modifier.heightIn(min = playerStripHeight(LocalDensity.current.fontScale)),
        name = stripName(if (mine) h.myName else h.opponent, mine),
        rating = if (mine) h.myRating else h.opponentRating,
        isEngine = !mine && GameLabels.engineLevel(h.opponent) != null,
        captured = captured.by(side),
        materialAdvantage = captured.advantage(side),
    )
}

/**
 * Player-strip name: the real username, else the localized "You" / "Opponent"; engine games read "Engine level N".
 * The strip draws its avatar from the first character, so the name is passed without Unicode isolate marks: a
 * username is a Latin word, which the text layout already lays out left-to-right inside an RTL row (its rating
 * is isolated by the strip itself).
 */
@Composable
private fun stripName(name: String?, mine: Boolean): String {
    val level = GameLabels.engineLevel(name)
    return when {
        level != null -> stringResource(R.string.games_engine_level, level)
        !name.isNullOrBlank() -> name.trim()
        mine -> stringResource(R.string.review_you)
        else -> stringResource(R.string.games_unknown_opponent)
    }
}

@Composable
private fun ModeBar(title: String, onBack: () -> Unit, prominent: Boolean = false) {
    Row(
        Modifier.fillMaxWidth().height(ShahLayout.moveStrip).background(ShahTheme.colors.surfaceSunken).padding(horizontal = ShahSpace.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = ShahTheme.type.label, color = ShahTheme.colors.textPrimary, modifier = Modifier.weight(1f), maxLines = 1)
        // R15: in a free variation "back to the game" is the one clear way home.
        ShahButton(stringResource(DsR.string.moves_back_to_game), onClick = onBack,
            variant = if (prominent) ButtonVariant.Secondary else ButtonVariant.Ghost, size = ButtonSize.Small)
    }
}

@Composable
private fun exploreTitle(game: ReviewGame, index: Int): String =
    if (index == 0) stringResource(R.string.review_explore_title_start)
    else game.plies[index - 1].let { p -> stringResource(R.string.review_explore_title_from, ltrIsolate(numberedMove(p.fenBefore, p.san))) }

@Composable
private fun CoachLine(state: ReviewUiState, vm: ReviewViewModel) {
    val exp = state.explanation
    Column(verticalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
        if (exp == null) {
            Text(stringResource(R.string.review_start_position), style = ShahTheme.type.body, color = ShahTheme.colors.textSecondary)
            return@Column
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
            exp.label?.let { MoveQualityBadge(GameLabels.quality(it)) }
            Text(
                buildAnnotatedString {
                    exp.label?.let { withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(GameLabels.quality(it).label()) }; append(" · ") }
                    append(ltrIsolate(exp.moveText))
                },
                style = ShahTheme.type.titleSmall, color = ShahTheme.colors.textPrimary,
            )
        }
        val analysing = state.analysis is AnalysisUi.Running || state.analysis is AnalysisUi.Queued
        val body = exp.body ?: when {
            analysing -> stringResource(R.string.review_move_analysing)
            else -> stringResource(R.string.review_move_no_data)
        }
        val bodyColor = if (exp.body != null) ShahTheme.colors.textPrimary else ShahTheme.colors.textSecondary
        if (exp.body != null) Text(coachText(body, vm::showSan), style = ShahTheme.type.body, color = bodyColor)
        else Text(body, style = ShahTheme.type.body, color = bodyColor)
        VoiceListenButton(exp.body ?: exp.moveText)
        if (exp.labelSource == LabelSource.CHESSKEY) {
            Text(stringResource(R.string.review_label_from_chesskey), style = ShahTheme.type.caption, color = ShahTheme.colors.textSecondary)
        }
        ChipRow {
            if (exp.label?.isError == true && state.canShowBest) ShahSuggestionChip(stringResource(R.string.review_show_best), vm::showBestLine)
            if (state.canRetry) ShahSuggestionChip(stringResource(R.string.review_try_best), vm::tryBestMove)
        }
        state.game?.let { game ->
            state.currentPly?.let { p -> InlineCoach(reviewAttachment(game, p)) }
        }
    }
}

@Composable
private fun BestLineCard(game: ReviewGame, m: ReviewMode.BestLine, vm: ReviewViewModel) {
    val p = game.plies[m.forPly - 1]
    Column(verticalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
        Text(
            stringResource(R.string.review_best_instead, ltrIsolate(numberedMove(p.fenBefore, p.san))),
            style = ShahTheme.type.titleSmall, color = ShahTheme.colors.textPrimary,
        )
        when {
            m.loading && m.line.isEmpty() -> Text(stringResource(R.string.review_best_loading), style = ShahTheme.type.body, color = ShahTheme.colors.textSecondary)
            m.line.isEmpty() -> Text(stringResource(R.string.review_best_unavailable), style = ShahTheme.type.body, color = ShahTheme.colors.textSecondary)
            else -> {
                Text(stringResource(R.string.review_best_step, m.index, m.line.size), style = ShahTheme.type.bodySmall, color = ShahTheme.colors.textSecondary)
                Text(stringResource(R.string.review_checked_by_engine), style = ShahTheme.type.caption, color = ShahTheme.colors.success)
            }
        }
        ChipRow {
            ShahSuggestionChip(stringResource(R.string.review_try_best), vm::tryBestMove)
        }
        InlineCoach(reviewAttachment(game, p).copy(moveUci = m.line.firstOrNull() ?: p.uci, line = m.line))
    }
}

@Composable
private fun RetryCard(game: ReviewGame, m: ReviewMode.Retry, vm: ReviewViewModel) {
    val p = game.plies[m.forPly - 1]
    val moveText = ltrIsolate(numberedMove(p.fenBefore, p.san))
    Column(verticalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
        when {
            m.judging -> Text(stringResource(R.string.review_retry_checking), style = ShahTheme.type.body, color = ShahTheme.colors.textSecondary)
            m.feedback == null -> {
                Text(stringResource(R.string.review_retry_prompt, moveText), style = ShahTheme.type.titleSmall, color = ShahTheme.colors.textPrimary)
                Text(
                    stringResource(if (m.side == Side.WHITE) R.string.review_retry_side_white else R.string.review_retry_side_black),
                    style = ShahTheme.type.bodySmall, color = ShahTheme.colors.textSecondary,
                )
            }
            else -> RetryFeedbackText(m.feedback)
        }
        LessonExplanation(m.moveContext, io.miro.shah.feature.today.isArabicUi())
        val fb = m.feedback
        Row(horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm), verticalAlignment = Alignment.CenterVertically) {
            when (fb) {
                is RetryFeedback.Wrong, is RetryFeedback.NotBest -> {
                    ShahButton(stringResource(R.string.review_retry_again), onClick = vm::retryAgain, variant = ButtonVariant.Primary)
                    ShahButton(stringResource(R.string.review_retry_show_answer), onClick = vm::revealAnswer, variant = ButtonVariant.Ghost)
                }
                is RetryFeedback.Found, is RetryFeedback.AlsoGood, is RetryFeedback.Revealed -> {
                    ShahButton(stringResource(R.string.review_show_best), onClick = vm::showBestLine, variant = ButtonVariant.Secondary)
                    ShahButton(stringResource(DsR.string.moves_back_to_game), onClick = vm::backToGame, variant = ButtonVariant.Ghost)
                }
                null -> if (!m.judging) ShahButton(stringResource(R.string.review_retry_show_answer), onClick = vm::revealAnswer, variant = ButtonVariant.Ghost)
            }
        }
        if (fb != null && !m.judging) {
            val move = m.tried ?: m.bestUci
            InlineCoach(reviewAttachment(game, p).copy(moveUci = move, moveContext = m.moveContext,
                line = m.moveContext?.continuation.orEmpty().ifEmpty { listOfNotNull(move, m.replyUci) }))
        }
    }
}

internal fun reviewAttachment(game: ReviewGame, p: ReviewPly): CoachAttachment {
    val line = p.facts.filterIsInstance<io.miro.shah.core.analysis.EngineFact>().firstOrNull()?.reply?.uci.orEmpty()
    return CoachAttachment(p.fenBefore, game.gameId, p.ply, p.san, game.header.me, p.uci, listOf(p.uci) + line)
}

@Composable
private fun RetryFeedbackText(fb: RetryFeedback) {
    val good = fb is RetryFeedback.Found || fb is RetryFeedback.AlsoGood
    val (title, body) = when (fb) {
        is RetryFeedback.Found -> stringResource(R.string.review_retry_found, ltrIsolate(fb.san)) to null
        is RetryFeedback.AlsoGood -> stringResource(R.string.review_retry_also_good, ltrIsolate(fb.san)) to
            fb.bestSan?.let { stringResource(R.string.review_retry_engine_pref, ltrIsolate(it)) }
        is RetryFeedback.Wrong -> stringResource(if (fb.sameAsGame) R.string.review_retry_same_move else R.string.review_retry_not_quite) to
            listOfNotNull(
                fb.replySan?.let { stringResource(R.string.review_retry_refutation, ltrIsolate(fb.san), ltrIsolate(it)) },
                fb.reason,
            ).joinToString(" ").ifBlank { null }
        is RetryFeedback.NotBest -> stringResource(R.string.review_retry_not_best, ltrIsolate(fb.san)) to null
        is RetryFeedback.Revealed -> stringResource(R.string.review_retry_revealed, ltrIsolate(fb.bestSan)) to null
    }
    Text(title, style = ShahTheme.type.titleSmall, color = if (good) ShahTheme.colors.success else ShahTheme.colors.textPrimary)
    body?.let { Text(it, style = ShahTheme.type.body, color = ShahTheme.colors.textPrimary) }
}

@Composable
private fun TransportBar(state: ReviewUiState, vm: ReviewViewModel) {
    val n = state.game?.plyCount ?: 0
    val inLine = state.mode as? ReviewMode.BestLine
    val play = (state.mode as? ReviewMode.Line)?.play
    val retry = state.mode is ReviewMode.Retry
    val explore = (state.mode as? ReviewMode.Explore)?.v
    Row(
        Modifier.fillMaxWidth().height(ShahLayout.transportBar).background(ShahTheme.colors.surface).padding(horizontal = ShahSpace.sm),
        horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically,
    ) {
        val canPrev = when { explore != null -> !explore.atStart; inLine != null -> inLine.index > 0; play != null -> play.index > 0; else -> state.index > 0 }
        val canNext = when { explore != null -> !explore.atEnd; inLine != null -> inLine.index < inLine.line.size; play != null -> !play.atEnd; else -> state.index < n }
        val canFirst = if (explore != null) !explore.atStart else !retry && inLine == null && play == null && state.index > 0
        val canLast = if (explore != null) !explore.atEnd else !retry && inLine == null && play == null && state.index < n
        ShahIconButton(FeatureIcons.SkipStart, stringResource(R.string.review_nav_start), vm::first, enabled = canFirst)
        ShahIconButton(ShahIcons.ChevronStart, stringResource(R.string.review_nav_prev), vm::prev, enabled = !retry && canPrev)
        ShahIconButton(ShahIcons.KeyMoment, stringResource(R.string.review_nav_key_moment), vm::nextKeyMoment, enabled = !retry && inLine == null && play == null && explore == null)
        ShahIconButton(ShahIcons.ChevronEnd, stringResource(R.string.review_nav_next), vm::next, enabled = !retry && canNext)
        ShahIconButton(FeatureIcons.SkipEnd, stringResource(R.string.review_nav_end), vm::last, enabled = canLast)
    }
}

@Suppress("unused")
private fun Modifier.maxContent(): Modifier = this.widthIn(max = ShahLayout.maxContentWidth)
