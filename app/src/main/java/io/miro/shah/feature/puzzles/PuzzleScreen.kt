package io.miro.shah.feature.puzzles

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.miro.shah.R
import io.miro.shah.core.chess.Side
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.ShahHaptic
import io.miro.shah.core.designsystem.rememberShahHaptics
import io.miro.shah.core.designsystem.components.*
import io.miro.shah.core.designsystem.icons.ShahIcons
import io.miro.shah.feature.today.*

@Composable
fun PuzzleScreen(viewModel: PuzzleViewModel, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val haptics = rememberShahHaptics()
    LaunchedEffect(state.phase) {
        if (state.phase == PuzzlePhase.RESULT && !state.wrong && !state.revealed) haptics.perform(ShahHaptic.Correct)
    }
    TrainingPage(modifier) {
        ShahButton(tr(R.string.puzzle_close), onBack, variant = ButtonVariant.Ghost)
        Text(state.filter.theme?.let { tr(R.string.puzzle_title_theme, themeName(it)) } ?: tr(R.string.puzzle_title),
            style = ShahTheme.type.title)
        if (!viewModel.isThemedSet && state.phase in PuzzleViewModel.browsePhases && (state.board.interactive || state.phase != PuzzlePhase.PLAY)) {
            PuzzleFilters(state, viewModel::browse)
        }
        when (state.phase) {
            PuzzlePhase.LOADING -> {
                Text(tr(R.string.puzzle_loading))
                SkeletonCard(Modifier.fillMaxWidth())
            }
            PuzzlePhase.EMPTY -> EmptyState(ShahIcons.Error, tr(R.string.puzzle_empty_title),
                tr(if (state.themes.isEmpty()) R.string.puzzle_empty_body else R.string.puzzle_no_match), actionLabel = tr(R.string.puzzle_retry), onAction = viewModel::retry)
            PuzzlePhase.ERROR -> ErrorState(tr(R.string.puzzle_error_title), tr(R.string.puzzle_error_body), viewModel::retry)
            PuzzlePhase.SUMMARY -> {
                ProgressRing(state.solved, state.completed)
                Text(tr(R.string.puzzle_enough))
                Text(tr(R.string.puzzle_estimate, state.rating))
                ShahButton(tr(R.string.puzzle_done), onBack)
            }
            else -> {
                val puzzle = state.puzzle ?: return@TrainingPage
                val theme = state.filter.theme ?: puzzle.themes.substringBefore(' ').takeIf { it.isNotBlank() }
                Text(tr(R.string.puzzle_counter, state.index + 1, state.total), style = ShahTheme.type.caption)
                Text(tr(R.string.puzzle_context, puzzle.rating, theme?.let { themeName(it) } ?: tr(R.string.puzzle_any_theme)),
                    style = ShahTheme.type.caption)
                key(puzzle.id) { TrainingBoard(state.board, state.side, viewModel::move) }
                when (state.phase) {
                    PuzzlePhase.SAVE_ERROR -> ErrorState(tr(R.string.puzzle_save_error), tr(R.string.puzzle_error_body), viewModel::retry)
                    PuzzlePhase.SAVING -> Text(tr(R.string.puzzle_saving))
                    PuzzlePhase.RESULT -> {
                        CoachMessage(tr(when {
                            state.revealed -> R.string.puzzle_missed
                            state.wrong -> R.string.puzzle_found_after_retry
                            state.usedHint -> R.string.puzzle_solved_hint
                            else -> R.string.puzzle_solved
                        }), onSanClick = NoSanAction)
                        if (state.solutionSan.isNotEmpty()) Text(san(state.solutionSan.joinToString(" ")))
                        Text(tr(R.string.puzzle_estimate_change, state.previousRating, state.rating))
                        if (state.index + 1 < state.total) {
                            ShahButton(tr(R.string.puzzle_next), viewModel::next)
                            ShahButton(tr(R.string.puzzle_done), viewModel::finish, variant = ButtonVariant.Ghost)
                        } else ShahButton(tr(R.string.puzzle_done), viewModel::finish)
                    }
                    else -> {
                        CoachMessage(tr(when {
                            state.phase == PuzzlePhase.WRONG -> R.string.puzzle_wrong_after
                            state.hintLevel == 1 -> R.string.puzzle_hint_piece
                            state.hintLevel == 2 -> R.string.puzzle_hint_move
                            state.continued || state.phase == PuzzlePhase.REPLY -> R.string.puzzle_keep_going
                            state.side == Side.WHITE -> R.string.puzzle_your_move_white
                            else -> R.string.puzzle_your_move_black
                        }), onSanClick = NoSanAction)
                        if (state.hintLevel < 2) ShahButton(tr(if (state.hintLevel == 0) R.string.puzzle_hint else R.string.puzzle_hint_more),
                            viewModel::hint, enabled = state.board.interactive, variant = ButtonVariant.Secondary)
                        ShahButton(tr(R.string.puzzle_show_solution), viewModel::reveal,
                            enabled = state.board.interactive, variant = ButtonVariant.Ghost)
                    }
                }
            }
        }
        Text(tr(R.string.puzzle_source), style = ShahTheme.type.caption)
    }
}

@Composable
private fun PuzzleFilters(state: PuzzleUi, onFilter: (PuzzleFilter) -> Unit) {
    var themeOpen by remember { mutableStateOf(false) }
    var ratingOpen by remember { mutableStateOf(false) }
    val range = state.filter.minRating..state.filter.maxRating
    Row {
        Box(Modifier.weight(1f)) {
            ShahButton(state.filter.theme?.let { themeName(it) } ?: tr(R.string.puzzle_any_theme), { themeOpen = true },
                variant = ButtonVariant.Secondary)
            DropdownMenu(themeOpen, { themeOpen = false }) {
                DropdownMenuItem(text = { Text(tr(R.string.puzzle_any_theme)) }, onClick = {
                    themeOpen = false
                    onFilter(state.filter.copy(theme = null))
                })
                state.themes.forEach { theme ->
                    DropdownMenuItem(text = { Text(themeName(theme)) }, onClick = {
                        themeOpen = false
                        onFilter(state.filter.copy(theme = theme))
                    })
                }
            }
        }
        Box {
            ShahButton(san("${range.first}–${range.last}"), { ratingOpen = true }, variant = ButtonVariant.Secondary)
            DropdownMenu(ratingOpen, { ratingOpen = false }) {
                listOf(400..1600, 400..799, 800..1199, 1200..1599, 1600..2200, 2201..3500).forEach { band ->
                    DropdownMenuItem(text = { Text(san("${band.first}–${band.last}")) }, onClick = {
                        ratingOpen = false
                        onFilter(state.filter.copy(minRating = band.first, maxRating = band.last))
                    })
                }
            }
        }
    }
}
