package io.miro.shah.feature.puzzles

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.miro.shah.R
import io.miro.shah.feature.memory.patternName
import io.miro.shah.core.chess.Side
import io.miro.shah.core.coach.agent.CoachAttachment
import io.miro.shah.core.analysis.EngineFact
import io.miro.shah.feature.coach.InlineCoach
import io.miro.shah.core.designsystem.ShahShape
import io.miro.shah.core.designsystem.ShahSpace
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.ShahHaptic
import io.miro.shah.core.designsystem.rememberShahHaptics
import io.miro.shah.core.designsystem.components.*
import io.miro.shah.core.designsystem.icons.ShahIcons
import io.miro.shah.feature.learn.LessonBranchMoves
import io.miro.shah.feature.learn.LessonExplanation
import io.miro.shah.feature.today.*

@Composable
fun PuzzleScreen(
    viewModel: PuzzleViewModel,
    onBack: () -> Unit,
    onGames: () -> Unit,
    modifier: Modifier = Modifier,
    nextInCourse: (() -> Unit)? = null,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val haptics = rememberShahHaptics()
    val success = state.phase in setOf(PuzzlePhase.SAVING, PuzzlePhase.RESULT) && !state.wrong && !state.revealed && !state.ended
    LaunchedEffect(state.puzzle?.id, success) {
        if (success) {
            haptics.perform(ShahHaptic.Correct)
        }
    }
    val mode = viewModel.mode
    val title = when (mode) {
        PuzzleMode.RATED -> R.string.puzzle_rated
        PuzzleMode.SPRINT -> R.string.puzzle_sprint
        PuzzleMode.SURVIVAL -> R.string.puzzle_survival
        PuzzleMode.DAILY -> R.string.puzzle_daily
        PuzzleMode.PERSONAL -> R.string.puzzle_from_games
        PuzzleMode.THEME -> R.string.puzzle_title
    }
    TrainingPage(modifier) {
        ShahButton(tr(R.string.puzzle_close), onBack, variant = ButtonVariant.Ghost)
        Text(state.filter.theme?.let { themeName(it) } ?: tr(title), style = ShahTheme.type.title)
        state.secondsLeft?.let { remaining ->
            val timer = "${remaining / 60}:${(remaining % 60).toString().padStart(2, '0')}"
            Text(san(timer), style = ShahTheme.type.titleSmall)
        }
        if (mode == PuzzleMode.SURVIVAL || mode == PuzzleMode.SPRINT) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(tr(R.string.puzzle_score, state.solved, state.misses), style = ShahTheme.type.caption)
                if (state.personalBest > 0 && !state.ended) {
                    val ahead = state.solved > state.personalBest
                    val ghostText = if (ahead) {
                        tr(R.string.puzzle_ghost_ahead, state.personalBest)
                    } else {
                        tr(R.string.puzzle_best_score, state.personalBest)
                    }
                    val bg = if (ahead) ShahTheme.colors.successContainer else ShahTheme.colors.surfaceSunken
                    val fg = if (ahead) ShahTheme.colors.onSuccessContainer else ShahTheme.colors.textSecondary
                    Box(
                        modifier = Modifier
                            .clip(ShahShape.chip)
                            .background(bg)
                            .padding(horizontal = ShahSpace.sm, vertical = ShahSpace.xxs),
                    ) {
                        Text(ghostText, style = ShahTheme.type.labelSmall, color = fg)
                    }
                }
            }
        }
        if (state.ended && state.phase != PuzzlePhase.SUMMARY) {
            ShahCard(Modifier.fillMaxWidth(), style = CardStyle.Hero) {
                Text(tr(R.string.puzzle_run_finished), style = ShahTheme.type.titleSmall)
                if (state.isNewPersonalBest) {
                    PersonalBestBanner(state.previousPersonalBest, state.personalBest)
                } else if (state.personalBest > 0) {
                    Text(
                        tr(R.string.puzzle_best_score, state.personalBest),
                        style = ShahTheme.type.caption,
                        color = ShahTheme.colors.textSecondary,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm),
                ) {
                    ShahButton(
                        tr(R.string.puzzle_play_again),
                        viewModel::restart,
                        enabled = state.phase !in setOf(PuzzlePhase.LOADING, PuzzlePhase.REPLY, PuzzlePhase.SAVING, PuzzlePhase.SAVE_ERROR),
                        modifier = Modifier.weight(1f),
                    )
                    ShahButton(
                        tr(R.string.puzzle_view_summary),
                        viewModel::finish,
                        variant = ButtonVariant.Secondary,
                        enabled = state.phase in setOf(PuzzlePhase.PLAY, PuzzlePhase.WRONG, PuzzlePhase.RESULT),
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
        when (state.phase) {
            PuzzlePhase.LOADING -> SkeletonCard(Modifier.fillMaxWidth())
            PuzzlePhase.EMPTY -> if (mode == PuzzleMode.PERSONAL) {
                EmptyState(ShahIcons.Error, tr(R.string.puzzle_personal_empty), tr(R.string.puzzle_personal_empty_body),
                    actionLabel = tr(R.string.puzzle_my_games), onAction = onGames)
            } else EmptyState(ShahIcons.Error, tr(R.string.puzzle_empty_title),
                tr(if (state.themes.isEmpty()) R.string.puzzle_empty_body else R.string.puzzle_no_match),
                actionLabel = tr(R.string.puzzle_retry), onAction = viewModel::retry)
            PuzzlePhase.ERROR -> ErrorState(tr(R.string.puzzle_error_title), tr(R.string.puzzle_error_body), viewModel::retry)
            PuzzlePhase.SUMMARY -> {
                ShahCard(Modifier.fillMaxWidth(), style = CardStyle.Hero) {
                    if (state.isNewPersonalBest && mode in setOf(PuzzleMode.SPRINT, PuzzleMode.SURVIVAL)) {
                        PersonalBestBanner(state.previousPersonalBest, state.personalBest)
                    }
                    ProgressRing(state.solved, state.completed)
                    if (mode in setOf(PuzzleMode.SPRINT, PuzzleMode.SURVIVAL) && !state.isNewPersonalBest && state.personalBest > 0) {
                        Text(
                            tr(R.string.puzzle_best_score, state.personalBest),
                            style = ShahTheme.type.bodySmall,
                            color = ShahTheme.colors.textSecondary,
                        )
                    }
                    if (mode in setOf(PuzzleMode.SPRINT, PuzzleMode.SURVIVAL)) {
                        ShahButton(tr(R.string.puzzle_play_again), viewModel::restart, modifier = Modifier.fillMaxWidth())
                        ShahButton(
                            tr(R.string.puzzle_more_now),
                            onBack,
                            variant = ButtonVariant.Secondary,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        ShahButton(tr(R.string.puzzle_more_now), onBack, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
            else -> {
                val puzzle = state.puzzle ?: return@TrainingPage
                val x = state.exploration
                val personal = state.personal
                if (personal == null) Text(tr(R.string.puzzle_position_rating, puzzle.rating), style = ShahTheme.type.caption)
                else Text(tr(if (personal.moment == null) R.string.puzzle_transfer else R.string.puzzle_game_position),
                    style = ShahTheme.type.caption)
                val board = state.board
                val display = if (x == null) board else board.copy(
                    fen = x.fen,
                    lastMoveUci = x.lastMoveUci ?: board.lastMoveUci.takeIf { x.cursor == 0 && board.fen == x.fen },
                    motion = x.motion,
                    version = x.version,
                    interactive = state.phase != PuzzlePhase.REPLY,
                    arrows = x.arrows + board.arrows.takeIf { x.fen == board.fen }.orEmpty(),
                    hintSquare = board.hintSquare.takeIf { x.fen == board.fen },
                )
                key(puzzle.id) { TrainingBoard(display, state.side, viewModel::move, freeMoves = true, quality = x?.badge) }
                val feedback = when (state.phase) {
                    PuzzlePhase.WRONG -> if (state.wrong) R.string.puzzle_wrong_after else R.string.lesson_explore_title
                    PuzzlePhase.SAVING, PuzzlePhase.RESULT -> when {
                        state.revealed -> R.string.puzzle_missed
                        state.ended && state.phase == PuzzlePhase.SAVING -> R.string.puzzle_run_finished
                        state.wrong -> R.string.puzzle_found_after_retry
                        state.usedHint -> R.string.puzzle_solved_hint
                        else -> R.string.puzzle_solved
                    }
                    else -> when {
                        state.hintLevel == 1 -> R.string.puzzle_hint_piece
                        state.hintLevel == 2 -> R.string.puzzle_hint_move
                        state.continued || state.phase == PuzzlePhase.REPLY -> R.string.puzzle_keep_going
                        state.side == Side.WHITE -> R.string.puzzle_your_move_white
                        else -> R.string.puzzle_your_move_black
                    }
                }
                ShahCard(Modifier.fillMaxWidth(), style = CardStyle.Hero) {
                    Text(tr(feedback), style = ShahTheme.type.titleSmall,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                    if (state.alternativeMate && state.phase in setOf(PuzzlePhase.SAVING, PuzzlePhase.RESULT)) {
                        Text(tr(R.string.puzzle_also_mate), style = ShahTheme.type.body)
                    }
                    if (x != null) {
                        val tried = x.tried
                        val moment = personal?.moment
                        if (state.phase in setOf(PuzzlePhase.WRONG, PuzzlePhase.SAVING, PuzzlePhase.RESULT, PuzzlePhase.SAVE_ERROR)) {
                            val reply = tried?.context?.facts?.filterIsInstance<EngineFact>()?.firstOrNull()?.reply
                            InlineCoach(CoachAttachment(
                                tried?.fenBefore ?: x.fen, moment?.key?.gameKey, moment?.key?.ply,
                                label = tried?.san, studentSide = state.side, moveUci = tried?.uci, moveContext = tried?.context,
                                line = tried?.context?.continuation.orEmpty().ifEmpty {
                                    listOfNotNull(tried?.uci) + (reply?.uci ?: x.current?.takeIf { it.byEngine && tried != null }
                                        ?.let { listOf(it.uci) }.orEmpty())
                                },
                            ))
                        }
                        LessonExplanation(tried?.context, isArabicUi(), hideAnswer = state.phase in setOf(PuzzlePhase.PLAY, PuzzlePhase.WRONG))
                    }
                    when (state.phase) {
                        PuzzlePhase.WRONG -> {
                            ShahButton(tr(R.string.puzzle_back_line), viewModel::backToPuzzle)
                            if (!state.ended && mode in setOf(PuzzleMode.SPRINT, PuzzleMode.SURVIVAL)) {
                                ShahButton(tr(R.string.puzzle_skip), viewModel::skipChallengePosition, variant = ButtonVariant.Secondary)
                            }
                        }
                        PuzzlePhase.PLAY -> if (!state.ended) {
                            if (state.hintLevel < 2) ShahButton(
                                tr(if (state.hintLevel == 0) R.string.puzzle_hint else R.string.puzzle_hint_more),
                                viewModel::hint, variant = ButtonVariant.Secondary)
                            if (state.hintLevel == 2) ShahButton(tr(R.string.puzzle_show_solution), viewModel::reveal,
                                variant = ButtonVariant.Secondary)
                        }
                        PuzzlePhase.SAVE_ERROR -> ErrorState(tr(R.string.puzzle_save_error), tr(R.string.puzzle_error_body), viewModel::retry)
                        PuzzlePhase.RESULT -> {
                            if (state.nemesisUpdated.isNotEmpty()) {
                                val first = state.nemesisUpdated.first()
                                Text(
                                    tr(R.string.nemesis_puzzle_seal_done, patternName(first.patternKey)),
                                    style = ShahTheme.type.bodySmall,
                                    color = ShahTheme.colors.success,
                                )
                            }
                            if (mode == PuzzleMode.RATED) Text(tr(R.string.puzzle_rating_change, state.previousRating, state.rating))
                            if (!state.ended) ShahButton(
                                tr(when {
                                    nextInCourse != null -> R.string.personal_course_next
                                    mode == PuzzleMode.DAILY -> R.string.puzzle_more_now
                                    else -> R.string.puzzle_next
                                }),
                                nextInCourse ?: if (mode == PuzzleMode.DAILY) onBack else viewModel::next,
                            )
                        }
                        else -> Unit
                    }
                }
                if (x != null) {
                    if (state.phase != PuzzlePhase.PLAY && state.phase != PuzzlePhase.REPLY) {
                        x.evaluation?.let { Text(san(it.shortLabel()), style = ShahTheme.type.caption) }
                    }
                    if (x.noEngine) Text(tr(R.string.puzzle_engine_unavailable), style = ShahTheme.type.caption)
                    if (state.phase == PuzzlePhase.RESULT && x.rows().isNotEmpty()) {
                        ShahButton(tr(R.string.puzzle_back_line), viewModel::backToPuzzle, variant = ButtonVariant.Ghost)
                    }
                    if (state.phase in setOf(PuzzlePhase.WRONG, PuzzlePhase.RESULT)) {
                        ShahButton(tr(if (x.autoReply) R.string.puzzle_auto_reply_on else R.string.puzzle_auto_reply_off),
                            viewModel::toggleEngineReply, variant = ButtonVariant.Ghost)
                    }
                    LessonBranchMoves(x, active = true, viewModel::selectBranch)
                }
            }
        }
        if (state.personal?.moment == null) Text(tr(R.string.puzzle_source), style = ShahTheme.type.caption)
    }
}

@Composable
private fun PersonalBestBanner(previousBest: Int, newBest: Int) {
    val c = ShahTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(ShahShape.moveChip)
            .background(c.successContainer)
            .padding(horizontal = ShahSpace.md, vertical = ShahSpace.sm),
        verticalArrangement = Arrangement.spacedBy(ShahSpace.xxs),
    ) {
        Text(
            tr(R.string.puzzle_new_personal_best),
            style = ShahTheme.type.titleSmall,
            color = c.onSuccessContainer,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
        val detail = if (previousBest > 0) {
            tr(R.string.puzzle_new_pb_from, previousBest, newBest)
        } else {
            tr(R.string.puzzle_best_score, newBest)
        }
        Text(detail, style = ShahTheme.type.bodySmall, color = c.onSuccessContainer)
    }
}
