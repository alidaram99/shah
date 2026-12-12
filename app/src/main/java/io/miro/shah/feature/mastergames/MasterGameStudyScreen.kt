package io.miro.shah.feature.mastergames

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import io.miro.shah.feature.share.ShareMoment
import io.miro.shah.feature.share.ShareMomentDialog
import io.miro.shah.feature.share.shareMoment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource as tr
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.miro.shah.R
import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.Outcome
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.data.learning.MasterGameMoment
import io.miro.shah.core.designsystem.ArrowKind
import io.miro.shah.core.designsystem.ShahHaptic
import io.miro.shah.core.designsystem.ShahLayout
import io.miro.shah.core.designsystem.ShahShape
import io.miro.shah.core.designsystem.ShahSpace
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.board.BoardAnimation
import io.miro.shah.core.designsystem.board.BoardArrow
import io.miro.shah.core.designsystem.board.BoardDecorations
import io.miro.shah.core.designsystem.board.BoardInteraction
import io.miro.shah.core.designsystem.board.BoardPosition
import io.miro.shah.core.designsystem.board.ChessBoard
import io.miro.shah.core.designsystem.board.legalMovesOf
import io.miro.shah.core.designsystem.board.rememberChessBoardState
import io.miro.shah.core.designsystem.components.ButtonSize
import io.miro.shah.core.designsystem.components.ButtonVariant
import io.miro.shah.core.designsystem.components.EmptyState
import io.miro.shah.core.designsystem.components.MoveItem
import io.miro.shah.core.designsystem.components.MoveStrip
import io.miro.shah.core.designsystem.components.NadeemAvatar
import io.miro.shah.core.designsystem.components.ShahButton
import io.miro.shah.core.designsystem.components.ShahCard
import io.miro.shah.core.designsystem.components.ShahIconButton
import io.miro.shah.core.designsystem.components.ShahSuggestionChip
import io.miro.shah.core.designsystem.components.ShahTopBar
import io.miro.shah.core.designsystem.components.SkeletonCard
import io.miro.shah.core.designsystem.components.VariationBar
import io.miro.shah.core.designsystem.icons.ShahIcons
import io.miro.shah.core.designsystem.ltrIsolate
import io.miro.shah.core.designsystem.nameRes
import io.miro.shah.core.designsystem.rememberShahHaptics
import io.miro.shah.feature.coach.InlineCoach
import io.miro.shah.feature.review.FeatureIcons
import io.miro.shah.feature.today.isArabicUi
import io.miro.shah.core.designsystem.R as DsR

@Composable
fun MasterGameStudyScreen(
    viewModel: MasterGameStudyViewModel,
    onBack: () -> Unit,
) {
    val ui by viewModel.state.collectAsStateWithLifecycle()
    val arabic = isArabicUi()
    val colors = ShahTheme.colors

    when (val state = ui) {
        MasterGameStudyUi.Loading -> Column(Modifier.fillMaxSize().background(colors.bg)) {
            ShahTopBar(tr(R.string.mg_title), onBack = onBack)
            Column(Modifier.padding(ShahLayout.screenPadding), verticalArrangement = Arrangement.spacedBy(ShahSpace.md)) {
                SkeletonCard(Modifier.fillMaxWidth())
                SkeletonCard(Modifier.fillMaxWidth())
            }
        }

        MasterGameStudyUi.Missing -> Column(Modifier.fillMaxSize().background(colors.bg)) {
            ShahTopBar(tr(R.string.mg_title), onBack = onBack)
            Box(Modifier.fillMaxSize().padding(ShahLayout.screenPadding)) {
                EmptyState(
                    icon = ShahIcons.HourglassEmpty,
                    title = tr(R.string.mg_study_missing_title),
                    body = tr(R.string.mg_study_missing_body),
                    actionLabel = tr(R.string.mg_study_back_hub),
                    onAction = onBack,
                )
            }
        }

        is MasterGameStudyUi.Ready -> MasterGameStudyReady(
            state = state,
            arabic = arabic,
            viewModel = viewModel,
            onBack = onBack,
        )
    }
}

@Composable
private fun MasterGameStudyReady(
    state: MasterGameStudyUi.Ready,
    arabic: Boolean,
    viewModel: MasterGameStudyViewModel,
    onBack: () -> Unit,
) {
    val colors = ShahTheme.colors
    val game = state.game
    val haptics = rememberShahHaptics()
    val scroll = rememberScrollState()

    BackHandler(enabled = state.explore != null, onBack = viewModel::exitExplore)

    LaunchedEffect(state.activeResolution?.verdict) {
        if (state.activeResolution?.verdict == MomentVerdict.MASTER_MOVE) {
            haptics.perform(ShahHaptic.Correct)
        }
    }

    val boardState = rememberChessBoardState(
        position = BoardPosition.fromPosition(state.activePosition),
        orientation = state.orientation,
    )
    LaunchedEffect(state.activePosition.fen, state.activeLastMove) {
        boardState.setPosition(
            BoardPosition.fromPosition(state.activePosition),
            state.activeLastMove,
            BoardAnimation.ReviewStep,
        )
    }
    LaunchedEffect(state.orientation) {
        boardState.orientation = state.orientation
    }

    val legalMoves = remember(state.activePosition.fen) { legalMovesOf(state.activePosition) }

    // R21: STRICT side-to-move enforcement. Never allow out-of-turn or wrong-colour moves.
    val interaction = if (state.boardInteractive) {
        BoardInteraction.play(state.activePosition.sideToMove, true)
    } else {
        BoardInteraction.ReadOnly
    }

    // R22: Board decorations contain ONLY coaching hint/master-move arrows — NEVER Lichess population overlays.
    val decorations = remember(
        state.currentPly,
        state.explore,
        state.hintShown,
        state.activeResolution,
        state.decisionMoment,
    ) {
        buildStudyDecorations(state)
    }

    var share by remember { mutableStateOf<ShareMoment?>(null) }
    var more by remember { mutableStateOf(false) }
    share?.let { ShareMomentDialog(it) { share = null } }
    val mainMoveItems = remember(state.sanMoves) {
        state.sanMoves.mapIndexed { idx, san -> MoveItem(ply = idx + 1, san = san, quality = null) }
    }

    Column(Modifier.fillMaxSize().background(colors.bg)) {
        ShahTopBar(
            title = if (arabic) game.titleAr else game.titleEn,
            onBack = onBack,
            subtitle = tr(
                R.string.mg_meta_line,
                ltrIsolate(game.white),
                ltrIsolate(game.black),
                ltrIsolate(game.year.toString()),
                ltrIsolate(game.eco),
            ),
            actions = {
                ShahIconButton(
                    icon = ShahIcons.BoardFlip,
                    contentDescription = tr(DsR.string.board_flip),
                    onClick = viewModel::flipBoard,
                )
                if (state.explore == null) {
                    Box {
                        ShahIconButton(ShahIcons.MoreVert, tr(DsR.string.action_more), onClick = { more = true })
                        DropdownMenu(expanded = more, onDismissRequest = { more = false }) {
                            DropdownMenuItem(text = { Text(tr(R.string.share_moment)) }, onClick = {
                                more = false
                                share = state.shareMoment()
                            })
                        }
                    }
                }
            },
        )

        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val boardWidth = minOf(maxWidth, maxHeight * 0.58f)
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                ChessBoard(
                    state = boardState,
                    modifier = Modifier.widthIn(max = boardWidth),
                    legalMoves = legalMoves,
                    onMove = { move -> viewModel.onBoardMove(move.uci) },
                    interaction = interaction,
                    decorations = decorations,
                )

                if (state.explore != null) {
                    val branch = state.explore
                    VariationBar(onBackToGame = viewModel::exitExplore)
                    if (branch.sanMoves.isNotEmpty()) {
                        val startPos = remember(branch.startFen) { Position.fromFen(branch.startFen) }
                        val exploreItems = remember(branch.startFen, branch.sanMoves) {
                            branch.sanMoves.mapIndexed { idx, san ->
                                MoveItem(ply = plyNumberForStart(startPos, idx + 1), san = san, quality = null)
                            }
                        }
                        val exploreCurrentPly = if (branch.index == 0) 0 else plyNumberForStart(startPos, branch.index)
                        MoveStrip(
                            moves = exploreItems,
                            currentPly = exploreCurrentPly,
                            onSelectPly = { ply -> viewModel.exploreGoTo(indexForStart(startPos, ply)) },
                        )
                    }
                } else {
                    MoveStrip(
                        moves = mainMoveItems,
                        currentPly = state.currentPly,
                        onSelectPly = viewModel::goToPly,
                    )
                }

                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(scroll)
                        .padding(horizontal = ShahLayout.screenPadding, vertical = ShahSpace.md),
                    verticalArrangement = Arrangement.spacedBy(ShahSpace.md),
                ) {
                    if (state.saveError) {
                        Text(tr(R.string.mg_save_error), style = ShahTheme.type.bodySmall, color = colors.danger)
                    }

                    when {
                        state.explore != null -> ExploreCoachCard(
                            state = state,
                            branch = state.explore,
                            arabic = arabic,
                            viewModel = viewModel,
                        )
                        state.displayMoment != null -> KeyMomentCoachCard(
                            state = state,
                            moment = state.displayMoment!!,
                            arabic = arabic,
                            viewModel = viewModel,
                        )
                        state.atEnd -> CompletionTakeawaysCard(
                            state = state,
                            arabic = arabic,
                            onReplay = viewModel::toStart,
                            onBack = onBack,
                        )
                        else -> OverviewOrStepCard(
                            state = state,
                            arabic = arabic,
                            viewModel = viewModel,
                        )
                    }
                }
            }
        }

        StudyTransportBar(state = state, viewModel = viewModel)
    }
}

private fun buildStudyDecorations(state: MasterGameStudyUi.Ready): BoardDecorations {
    if (state.explore != null) return BoardDecorations.None
    val decision = state.decisionMoment
    if (decision != null) {
        val masterMove = Move.parse(state.masterMoveUci(decision))
        val resolution = state.momentResolutions[decision.ply]
        if (resolution != null && masterMove != null) {
            return BoardDecorations(arrows = listOf(BoardArrow(masterMove.from, masterMove.to, ArrowKind.Best)))
        }
        if (state.hintShown && masterMove != null) {
            return BoardDecorations(hint = masterMove.from)
        }
    }
    val justPlayed = state.justPlayedMoment
    if (justPlayed != null) {
        val masterMove = Move.parse(state.masterMoveUci(justPlayed))
        if (masterMove != null) {
            return BoardDecorations(arrows = listOf(BoardArrow(masterMove.from, masterMove.to, ArrowKind.Best)))
        }
    }
    return BoardDecorations.None
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun KeyMomentCoachCard(
    state: MasterGameStudyUi.Ready,
    moment: MasterGameMoment,
    arabic: Boolean,
    viewModel: MasterGameStudyViewModel,
) {
    val colors = ShahTheme.colors
    val resolution = state.momentResolutions[moment.ply]
    val masterSan = state.masterMoveSan(moment)
    val moveLabel = formatMoveNumberLabel(moment.ply)
    val momentIdx = state.momentIndex(moment) + 1
    val momentTotal = state.game.keyMoments.size
    val isDecisionPos = state.decisionMoment?.ply == moment.ply

    Column(
        Modifier
            .fillMaxWidth()
            .clip(ShahShape.card)
            .background(colors.coachSurface)
            .border(1.dp, colors.coachEdge, ShahShape.card)
            .padding(ShahLayout.cardPadding),
        verticalArrangement = Arrangement.spacedBy(ShahSpace.sm),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
            NadeemAvatar(contentDescription = null)
            Column(Modifier.weight(1f)) {
                Text(
                    text = tr(R.string.mg_moment_header, momentIdx, momentTotal, ltrIsolate(moveLabel)),
                    style = ShahTheme.type.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = colors.textPrimary,
                    modifier = Modifier.semantics { heading() },
                )
                if (state.isAwaitingDecision) {
                    Text(
                        text = tr(R.string.mg_moment_turn_you, tr(state.activePosition.sideToMove.nameRes)),
                        style = ShahTheme.type.bodySmall,
                        color = colors.primary,
                    )
                }
            }
        }

        // Bilingual second-person decision prompt (R16).
        Text(
            text = if (arabic) moment.promptAr else moment.promptEn,
            style = ShahTheme.type.body,
            color = colors.textPrimary,
        )

        if (state.isAwaitingDecision) {
            if (state.hintShown) {
                val candidates = remember(moment.ply, state.sanMoves) { state.candidateSans(moment) }
                val hintText = if (candidates.size > 1) {
                    tr(R.string.mg_moment_hint_body, ltrIsolate(candidates.joinToString(" · ")))
                } else {
                    tr(R.string.mg_moment_hint_piece_only)
                }
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(ShahShape.card)
                        .background(colors.warningContainer)
                        .padding(ShahSpace.sm),
                ) {
                    Text(hintText, style = ShahTheme.type.bodySmall, color = colors.onWarningContainer)
                }
            }

            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm),
                verticalArrangement = Arrangement.spacedBy(ShahSpace.xs),
            ) {
                if (!state.hintShown) {
                    ShahButton(
                        text = tr(R.string.mg_moment_hint),
                        onClick = viewModel::requestHint,
                        variant = ButtonVariant.Secondary,
                        size = ButtonSize.Small,
                        icon = ShahIcons.Hint,
                    )
                }
                ShahButton(
                    text = tr(R.string.mg_moment_reveal),
                    onClick = viewModel::revealMasterMove,
                    variant = ButtonVariant.Primary,
                    size = ButtonSize.Small,
                )
                ShahButton(
                    text = tr(R.string.mg_study_explore),
                    onClick = { viewModel.enterExplore() },
                    variant = ButtonVariant.Ghost,
                    size = ButtonSize.Small,
                    icon = ShahIcons.Branch,
                )
            }
        } else {
            // R20: Immediate inline verdict & WHY right inside the card.
            if (resolution != null) {
                VerdictBanner(resolution = resolution)
            } else {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(ShahShape.card)
                        .background(colors.primaryContainer)
                        .padding(ShahSpace.sm),
                ) {
                    Text(
                        text = tr(R.string.mg_verdict_revealed, ltrIsolate(masterSan)),
                        style = ShahTheme.type.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.onPrimaryContainer,
                    )
                }
            }

            // Full thinking process & plan lesson (R18, R20, R23).
            Text(
                text = tr(R.string.mg_lesson_heading),
                style = ShahTheme.type.label,
                color = colors.textSecondary,
            )
            Text(
                text = if (arabic) moment.lessonAr else moment.lessonEn,
                style = ShahTheme.type.body,
                color = colors.textPrimary,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )

            // Reusable principle callout.
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(ShahShape.card)
                    .background(colors.surface)
                    .border(1.dp, colors.outline, ShahShape.card)
                    .padding(ShahSpace.md),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(ShahSpace.xxs)) {
                    Text(
                        text = tr(R.string.mg_principle_heading),
                        style = ShahTheme.type.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = colors.primary,
                    )
                    Text(
                        text = if (arabic) moment.principleAr else moment.principleEn,
                        style = ShahTheme.type.bodySmall,
                        color = colors.textPrimary,
                    )
                }
            }

            if (resolution != null && resolution.alternativesSan.isNotEmpty()) {
                val allCandidates = (listOf(resolution.masterSan) + resolution.alternativesSan).distinct()
                Text(
                    text = tr(R.string.mg_candidates_label, ltrIsolate(allCandidates.joinToString(" · "))),
                    style = ShahTheme.type.caption,
                    color = colors.textSecondary,
                )
            }

            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm),
                verticalArrangement = Arrangement.spacedBy(ShahSpace.xs),
            ) {
                if (isDecisionPos) {
                    ShahButton(
                        text = tr(R.string.mg_moment_play_master, ltrIsolate(masterSan)),
                        onClick = viewModel::playMasterMoveOnBoard,
                        variant = ButtonVariant.Primary,
                        size = ButtonSize.Small,
                    )
                    ShahButton(
                        text = tr(R.string.mg_moment_try_again),
                        onClick = viewModel::retryMoment,
                        variant = ButtonVariant.Secondary,
                        size = ButtonSize.Small,
                    )
                    resolution?.triedUci?.let { triedUci ->
                        ShahButton(
                            text = tr(R.string.mg_study_explore_your_move),
                            onClick = { viewModel.enterExplore(seedMoveUci = triedUci) },
                            variant = ButtonVariant.Ghost,
                            size = ButtonSize.Small,
                            icon = ShahIcons.Branch,
                        )
                    }
                } else {
                    if (state.currentPly < state.totalPlies) {
                        ShahButton(
                            text = tr(if (state.nextKeyMomentPly != null) R.string.mg_study_next_moment else R.string.mg_moment_continue),
                            onClick = {
                                if (state.nextKeyMomentPly != null) viewModel.jumpToNextKeyMoment()
                                else viewModel.next()
                            },
                            variant = ButtonVariant.Primary,
                            size = ButtonSize.Small,
                        )
                    }
                    ShahButton(
                        text = tr(R.string.mg_study_explore),
                        onClick = { viewModel.enterExplore() },
                        variant = ButtonVariant.Secondary,
                        size = ButtonSize.Small,
                        icon = ShahIcons.Branch,
                    )
                    ShahButton(
                        text = tr(R.string.mg_moment_try_again),
                        onClick = viewModel::retryMoment,
                        variant = ButtonVariant.Ghost,
                        size = ButtonSize.Small,
                    )
                }
            }
        }

        // R20: Inline Nadeem ("Ask Nadeem") answers INSIDE this card, never redirects to chat.
        val label = "${if (arabic) state.game.titleAr else state.game.titleEn} · ${ltrIsolate(moveLabel)}"
        val question = if (!state.isAwaitingDecision) {
            tr(R.string.mg_ask_nadeem_moment, ltrIsolate(masterSan))
        } else {
            tr(R.string.mg_ask_nadeem_position)
        }
        InlineCoach(
            attachment = viewModel.coachAttachment(label),
            question = question,
        )
    }
}

@Composable
private fun VerdictBanner(resolution: MomentResolution) {
    val colors = ShahTheme.colors
    val master = ltrIsolate(resolution.masterSan)
    val tried = resolution.triedSan?.let(::ltrIsolate).orEmpty()

    val (bg, fg, title, why) = when (resolution.verdict) {
        MomentVerdict.MASTER_MOVE -> Quad(
            colors.successContainer,
            colors.onSuccessContainer,
            tr(R.string.mg_verdict_master, master),
            null,
        )
        MomentVerdict.CANDIDATE_ALTERNATIVE -> Quad(
            colors.warningContainer,
            colors.onWarningContainer,
            tr(R.string.mg_verdict_alternative, tried, master),
            tr(R.string.mg_verdict_why_alternative, tried, master),
        )
        MomentVerdict.OTHER_LEGAL_MOVE -> Quad(
            colors.warningContainer,
            colors.onWarningContainer,
            tr(R.string.mg_verdict_other, tried, master),
            tr(R.string.mg_verdict_why_other, tried, master),
        )
        MomentVerdict.REVEALED -> Quad(
            colors.primaryContainer,
            colors.onPrimaryContainer,
            tr(R.string.mg_verdict_revealed, master),
            null,
        )
    }

    Column(
        Modifier
            .fillMaxWidth()
            .clip(ShahShape.card)
            .background(bg)
            .padding(ShahSpace.md)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(ShahSpace.xs),
    ) {
        Text(title, style = ShahTheme.type.titleSmall.copy(fontWeight = FontWeight.Bold), color = fg)
        if (why != null) {
            Text(why, style = ShahTheme.type.bodySmall, color = fg)
        }
    }
}

private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OverviewOrStepCard(
    state: MasterGameStudyUi.Ready,
    arabic: Boolean,
    viewModel: MasterGameStudyViewModel,
) {
    val colors = ShahTheme.colors
    val game = state.game
    val titleText = if (arabic) game.titleAr else game.titleEn

    ShahCard(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (state.currentPly == 0) tr(R.string.mg_overview_heading) else tr(R.string.mg_study_ply_counter, state.currentPly, state.totalPlies),
                style = ShahTheme.type.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = colors.textPrimary,
            )
            InfoBadge(text = focusSideLabel(game.focusSide), bg = colors.primaryContainer, fg = colors.onPrimaryContainer)
        }

        Spacer(Modifier.height(ShahSpace.xs))
        Text(
            text = if (arabic) game.summaryAr else game.summaryEn,
            style = ShahTheme.type.bodySmall,
            color = colors.textSecondary,
        )

        if (game.keyMoments.isNotEmpty()) {
            Spacer(Modifier.height(ShahSpace.sm))
            Text(tr(R.string.mg_overview_jump_hint), style = ShahTheme.type.caption, color = colors.textSecondary)
            Spacer(Modifier.height(ShahSpace.xs))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(ShahSpace.xs),
                verticalArrangement = Arrangement.spacedBy(ShahSpace.xs),
            ) {
                game.keyMoments.forEachIndexed { idx, moment ->
                    val studied = moment.ply in state.studiedMomentPlies
                    val label = tr(R.string.mg_moment_chip, idx + 1, ltrIsolate(formatMoveNumberLabel(moment.ply)))
                    ShahSuggestionChip(
                        label = if (studied) "✓ $label" else label,
                        onClick = { viewModel.goToPly(moment.ply - 1) },
                    )
                }
            }
        }

        Spacer(Modifier.height(ShahSpace.md))
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm),
            verticalArrangement = Arrangement.spacedBy(ShahSpace.xs),
        ) {
            if (state.nextKeyMomentPly != null) {
                ShahButton(
                    text = tr(R.string.mg_study_next_moment),
                    onClick = viewModel::jumpToNextKeyMoment,
                    variant = ButtonVariant.Primary,
                    size = ButtonSize.Small,
                    icon = ShahIcons.KeyMoment,
                )
            }
            ShahButton(
                text = tr(R.string.mg_study_explore),
                onClick = { viewModel.enterExplore() },
                variant = ButtonVariant.Secondary,
                size = ButtonSize.Small,
                icon = ShahIcons.Branch,
            )
        }

        Spacer(Modifier.height(ShahSpace.sm))
        InlineCoach(
            attachment = viewModel.coachAttachment(titleText),
            question = tr(R.string.mg_ask_nadeem_position),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExploreCoachCard(
    state: MasterGameStudyUi.Ready,
    branch: ExploreBranch,
    arabic: Boolean,
    viewModel: MasterGameStudyViewModel,
) {
    val colors = ShahTheme.colors
    val titleText = if (arabic) state.game.titleAr else state.game.titleEn

    Column(
        Modifier
            .fillMaxWidth()
            .clip(ShahShape.card)
            .background(colors.coachSurface)
            .border(1.dp, colors.coachEdge, ShahShape.card)
            .padding(ShahLayout.cardPadding),
        verticalArrangement = Arrangement.spacedBy(ShahSpace.sm),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
            NadeemAvatar(contentDescription = null)
            Column(Modifier.weight(1f)) {
                Text(
                    text = tr(R.string.mg_explore_title),
                    style = ShahTheme.type.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = colors.textPrimary,
                )
                val statusLine = when (branch.outcome) {
                    Outcome.CHECKMATE -> tr(R.string.mg_explore_checkmate)
                    Outcome.ONGOING -> tr(R.string.mg_moment_turn_side, tr(branch.position.sideToMove.nameRes))
                    else -> tr(R.string.mg_explore_draw)
                }
                Text(statusLine, style = ShahTheme.type.bodySmall, color = colors.textSecondary)
            }
        }
        Text(tr(R.string.mg_explore_body), style = ShahTheme.type.bodySmall, color = colors.textSecondary)
        ShahButton(
            text = tr(R.string.mg_study_back_to_game),
            onClick = viewModel::exitExplore,
            variant = ButtonVariant.Secondary,
            size = ButtonSize.Small,
            icon = ShahIcons.Takeback,
        )
        InlineCoach(
            attachment = viewModel.coachAttachment(titleText),
            question = tr(R.string.mg_ask_nadeem_position),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CompletionTakeawaysCard(
    state: MasterGameStudyUi.Ready,
    arabic: Boolean,
    onReplay: () -> Unit,
    onBack: () -> Unit,
) {
    val colors = ShahTheme.colors
    val takeaways = if (arabic) state.game.lessonsAr else state.game.lessonsEn

    Column(
        Modifier
            .fillMaxWidth()
            .clip(ShahShape.card)
            .background(colors.successContainer)
            .border(1.dp, colors.success.copy(alpha = 0.4f), ShahShape.card)
            .padding(ShahLayout.cardPadding),
        verticalArrangement = Arrangement.spacedBy(ShahSpace.sm),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
            Icon(ShahIcons.CheckCircle, contentDescription = null, tint = colors.onSuccessContainer, modifier = Modifier.size(24.dp))
            Text(
                text = tr(R.string.mg_complete_title),
                style = ShahTheme.type.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = colors.onSuccessContainer,
                modifier = Modifier.semantics { heading() },
            )
        }
        Text(
            text = tr(R.string.mg_complete_subtitle),
            style = ShahTheme.type.bodySmall,
            color = colors.onSuccessContainer,
        )
        takeaways.forEach { lesson ->
            Row(horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
                Text("•", style = ShahTheme.type.body, color = colors.onSuccessContainer)
                Text(lesson, style = ShahTheme.type.body, color = colors.onSuccessContainer)
            }
        }
        Spacer(Modifier.height(ShahSpace.xs))
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm),
            verticalArrangement = Arrangement.spacedBy(ShahSpace.xs),
        ) {
            ShahButton(
                text = tr(R.string.mg_study_back_hub),
                onClick = onBack,
                variant = ButtonVariant.Primary,
                size = ButtonSize.Small,
            )
            ShahButton(
                text = tr(R.string.mg_complete_replay),
                onClick = onReplay,
                variant = ButtonVariant.Secondary,
                size = ButtonSize.Small,
                icon = ShahIcons.Replay,
            )
        }
    }
}

@Composable
private fun StudyTransportBar(
    state: MasterGameStudyUi.Ready,
    viewModel: MasterGameStudyViewModel,
) {
    val colors = ShahTheme.colors
    val inExplore = state.explore != null
    val canPrev = if (inExplore) state.explore!!.index > 0 else state.currentPly > 0
    val canNext = if (inExplore) state.explore!!.index < state.explore!!.movesUci.size else state.currentPly < state.totalPlies
    val canStart = !inExplore && state.currentPly > 0
    val canEnd = !inExplore && state.currentPly < state.totalPlies
    val canNextMoment = !inExplore && state.nextKeyMomentPly != null

    Row(
        Modifier
            .fillMaxWidth()
            .height(ShahLayout.transportBar)
            .background(colors.surface)
            .border(1.dp, colors.outline.copy(alpha = 0.5f))
            .padding(horizontal = ShahSpace.sm),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ShahIconButton(FeatureIcons.SkipStart, tr(R.string.mg_study_nav_start), viewModel::toStart, enabled = canStart)
        ShahIconButton(ShahIcons.ChevronStart, tr(R.string.mg_study_nav_prev), viewModel::prev, enabled = canPrev)
        ShahIconButton(
            icon = ShahIcons.KeyMoment,
            contentDescription = tr(R.string.mg_study_next_moment),
            onClick = viewModel::jumpToNextKeyMoment,
            enabled = canNextMoment,
            tint = if (canNextMoment) colors.primary else colors.textDisabled,
        )
        ShahIconButton(ShahIcons.ChevronEnd, tr(R.string.mg_study_nav_next), viewModel::next, enabled = canNext)
        ShahIconButton(FeatureIcons.SkipEnd, tr(R.string.mg_study_nav_end), viewModel::toEnd, enabled = canEnd)
    }
}

private fun formatMoveNumberLabel(ply: Int): String {
    val moveNum = (ply + 1) / 2
    return if (ply % 2 == 1) "$moveNum." else "$moveNum..."
}

private fun plyNumberForStart(start: Position, step: Int): Int =
    (start.fullmoveNumber - 1) * 2 + (if (start.sideToMove == Side.BLACK) 1 else 0) + step

private fun indexForStart(start: Position, ply: Int): Int =
    ply - plyNumberForStart(start, 0)
