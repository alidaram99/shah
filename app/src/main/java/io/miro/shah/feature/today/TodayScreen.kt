package io.miro.shah.feature.today

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.miro.shah.R
import io.miro.shah.core.designsystem.ShahLayout
import io.miro.shah.core.designsystem.ShahRadius
import io.miro.shah.core.designsystem.ShahSpace
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.board.BoardPosition
import io.miro.shah.core.designsystem.board.ChessBoard
import io.miro.shah.core.designsystem.board.ChessBoardState
import io.miro.shah.core.designsystem.components.ButtonSize
import io.miro.shah.core.designsystem.components.ButtonVariant
import io.miro.shah.core.designsystem.components.CardStyle
import io.miro.shah.core.designsystem.components.EmptyState
import io.miro.shah.core.designsystem.components.ErrorState
import io.miro.shah.core.designsystem.components.InlineBanner
import io.miro.shah.core.designsystem.components.ProgressRing
import io.miro.shah.core.designsystem.components.RingSize
import io.miro.shah.core.designsystem.components.SectionHeader
import io.miro.shah.core.designsystem.components.ShahButton
import io.miro.shah.core.designsystem.components.ShahCard
import io.miro.shah.core.designsystem.components.ShahListCard
import io.miro.shah.core.designsystem.components.SkeletonCard
import io.miro.shah.core.designsystem.components.StepDots
import io.miro.shah.core.designsystem.icons.ShahIcons

/**
 * Today «اليوم» (tab ①). Entry point for the shell. Navigation is by callbacks only:
 * [onOpenMoment] → Moment trainer at that moment; [onOpenPuzzles] → puzzle set (theme + rating band);
 * [onImportHistory] → onboarding import (O2/O3); [onOpenGame] → review at a ply; [onOpenReview] → My games;
 * [onPlay] → practice game setup (P1).
 */
@Composable
fun TodayScreen(
    viewModel: TodayViewModel,
    onOpenMoment: (MomentKey) -> Unit,
    onOpenPuzzles: (theme: String, minRating: Int, maxRating: Int) -> Unit,
    onImportHistory: () -> Unit,
    onOpenGame: (gameId: String, ply: Int?) -> Unit,
    onOpenReview: () -> Unit,
    onPlay: () -> Unit,
    modifier: Modifier = Modifier,
    nowMs: Long = System.currentTimeMillis(),
    updateNotes: (@Composable () -> Unit)? = null,
    onBrowsePuzzles: (() -> Unit)? = null,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    TodayContent(state, onOpenMoment, onOpenPuzzles, onImportHistory, onOpenGame, onOpenReview, onPlay, viewModel::retry, modifier, nowMs, updateNotes, onBrowsePuzzles)
}

@Composable
fun TodayContent(
    state: TodayUiState,
    onOpenMoment: (MomentKey) -> Unit,
    onOpenPuzzles: (theme: String, minRating: Int, maxRating: Int) -> Unit,
    onImportHistory: () -> Unit,
    onOpenGame: (gameId: String, ply: Int?) -> Unit,
    onOpenReview: () -> Unit,
    onPlay: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    nowMs: Long = System.currentTimeMillis(),
    updateNotes: (@Composable () -> Unit)? = null,
    onBrowsePuzzles: (() -> Unit)? = null,
) {
    val c = ShahTheme.colors
    LazyColumn(
        modifier.fillMaxSize().background(c.bg),
        contentPadding = PaddingValues(horizontal = ShahLayout.screenPadding, vertical = ShahSpace.lg),
        verticalArrangement = Arrangement.spacedBy(ShahLayout.itemGap),
    ) {
        item { Header(nowMs) }
        if (updateNotes != null) item { updateNotes() }
        when (state) {
            TodayUiState.Loading -> {
                item { SkeletonCard() }
                item { SkeletonCard() }
            }
            TodayUiState.Failed -> item {
                ErrorState(tr(R.string.today_error_title), tr(R.string.today_error_body), onRetry, Modifier.padding(top = ShahSpace.xxl))
            }
            is TodayUiState.NoGames -> {
                item { GreetingBlock(state.greeting) }
                item {
                    ShahCard(style = CardStyle.Hero) {
                        EmptyState(
                            icon = ShahIcons.CrownDots, title = tr(R.string.today_empty_title), body = tr(R.string.today_empty_body),
                            actionLabel = tr(R.string.today_empty_action), onAction = onImportHistory, actionVariant = ButtonVariant.Primary,
                        )
                    }
                }
                item { ShahListCard(tr(R.string.today_practice_game), onPlay, leading = { LeadingIcon(ShahIcons.Engine) }) }
                if (onBrowsePuzzles != null) item {
                    ShahListCard(tr(R.string.nav_puzzle), onBrowsePuzzles, leading = { LeadingIcon(ShahIcons.KeyMoment) })
                }
            }
            is TodayUiState.Session -> session(state, onOpenMoment, onOpenPuzzles, onOpenGame, onOpenReview, onPlay, onRetry)
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.session(
    s: TodayUiState.Session,
    onOpenMoment: (MomentKey) -> Unit,
    onOpenPuzzles: (String, Int, Int) -> Unit,
    onOpenGame: (String, Int?) -> Unit,
    onOpenReview: () -> Unit,
    onPlay: () -> Unit,
    onRetry: () -> Unit,
) {
    val puzzles = { onOpenPuzzles(s.puzzles.theme, s.puzzles.minRating, s.puzzles.maxRating) }
    item { GreetingBlock(s.greeting) }
    item { SessionProgress(s) }
    val current = s.current
    item {
        when {
            s.doneForToday -> DoneCard(s, puzzles)
            current != null -> MomentHero(current, s.moments.size) { onOpenMoment(current.key) }
            s.momentsDone -> MomentsDoneCard(s, puzzles)
            s.preparing != null -> PreparingCard(s.preparing, puzzles)
            s.analysisFailed -> ShahCard(style = CardStyle.Hero) {
                ErrorState(tr(R.string.today_error_title), tr(R.string.today_error_body), onRetry)
            }
            else -> ShahCard(style = CardStyle.Hero) {
                EmptyState(
                    icon = ShahIcons.CheckCircle, title = tr(R.string.today_no_moments_title), body = tr(R.string.today_no_moments_body),
                    actionLabel = tr(R.string.today_start_puzzles), onAction = puzzles, actionVariant = ButtonVariant.Primary,
                )
                if (s.noMoments) ShahButton(tr(R.string.today_review_latest), onOpenReview, variant = ButtonVariant.Ghost, fullWidth = true)
            }
        }
    }
    item { SectionHeader(tr(R.string.today_then), Modifier.padding(top = ShahSpace.sm)) }
    if (!s.doneForToday) item {
        ShahListCard(
            title = tr(R.string.today_puzzles_card, themeName(s.puzzles.theme)),
            body = if (s.puzzles.complete) tr(R.string.today_puzzles_done_body, s.puzzles.done)
            else tr(R.string.today_puzzles_card_body, s.puzzles.done, s.puzzles.target, (s.puzzles.minRating + s.puzzles.maxRating) / 2),
            onClick = puzzles,
            leading = { LeadingIcon(ShahIcons.KeyMoment) },
        )
    }
    if (s.moments.isNotEmpty()) {
        item { SectionHeader(tr(R.string.today_moments_list), Modifier.padding(top = ShahSpace.sm)) }
        s.moments.forEach { m -> item(key = "${m.key.gameKey}#${m.key.ply}") { MomentRow(m, onOpenMoment, onOpenGame) } }
    }
    item { ShahListCard(tr(R.string.today_practice_game), onPlay, leading = { LeadingIcon(ShahIcons.Engine) }) }
    item { Spacer(Modifier.height(ShahSpace.xxl)) }
}

@Composable
private fun Header(nowMs: Long) {
    Column(Modifier.padding(bottom = ShahSpace.xs)) {
        Text(tr(R.string.today_title), style = ShahTheme.type.headline, color = ShahTheme.colors.textPrimary, modifier = Modifier.semantics { heading() })
        Text(longDate(nowMs), style = ShahTheme.type.bodySmall, color = ShahTheme.colors.textSecondary)
    }
}

@Composable
private fun GreetingBlock(g: Greeting) {
    val c = ShahTheme.colors
    val hello = tr(when (g.partOfDay) {
        PartOfDay.MORNING -> R.string.today_greeting_morning
        PartOfDay.AFTERNOON -> R.string.today_greeting_afternoon
        PartOfDay.EVENING -> R.string.today_greeting_evening
    })
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(g.name?.let { tr(R.string.today_greeting_named, hello, it) } ?: hello, style = ShahTheme.type.title, color = c.textPrimary)
            Text(
                when {
                    g.streakDays == 0 -> tr(R.string.today_streak_start)
                    !g.trainedToday -> tr(R.string.today_streak_keep)
                    else -> tr(R.string.today_session_intro)
                },
                style = ShahTheme.type.bodySmall, color = c.textSecondary,
            )
        }
        if (g.streakDays > 0) {
            Spacer(Modifier.width(ShahSpace.md))
            Row(
                Modifier.clip(RoundedCornerShape(ShahRadius.xl)).background(if (g.trainedToday) c.accent else c.surfaceSunken)
                    .padding(horizontal = ShahSpace.md, vertical = ShahSpace.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(ShahIcons.Today, null, tint = if (g.trainedToday) c.onAccent else c.accentText, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(ShahSpace.xs))
                Text(trPlural(R.plurals.today_streak, g.streakDays, g.streakDays), style = ShahTheme.type.labelSmall,
                    color = if (g.trainedToday) c.onAccent else c.textPrimary)
            }
        }
    }
}

@Composable
private fun SessionProgress(s: TodayUiState.Session) {
    if (s.stepsTotal == 0) return
    val c = ShahTheme.colors
    val a11y = tr(R.string.today_progress_a11y, s.stepsDone, s.stepsTotal)
    Column(Modifier.semantics(mergeDescendants = true) { contentDescription = a11y }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (s.moments.isEmpty()) tr(R.string.today_session_intro_puzzles) else tr(R.string.today_session_intro),
                style = ShahTheme.type.caption, color = c.textSecondary, modifier = Modifier.weight(1f),
            )
            Text(tr(R.string.today_progress, s.stepsDone, s.stepsTotal), style = ShahTheme.type.labelSmall, color = c.accentText)
        }
        Spacer(Modifier.height(ShahSpace.xs))
        LinearProgressIndicator(
            progress = { s.stepsDone.toFloat() / s.stepsTotal },
            modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
            color = if (s.doneForToday) c.accent else c.primary,
            trackColor = c.surfaceSunken,
            drawStopIndicator = {},
        )
    }
}

@Composable
private fun BoardThumb(fen: String, side: io.miro.shah.core.chess.Side, modifier: Modifier = Modifier) {
    key(fen, side) {
        val st = remember { ChessBoardState(BoardPosition.fromFen(fen) ?: BoardPosition.Start, side) }
        ChessBoard(st, modifier, inset = true)
    }
}

@Composable
private fun MomentHero(m: MomentCardUi, total: Int, onTry: () -> Unit) {
    val c = ShahTheme.colors
    ShahCard(style = CardStyle.Hero, onClick = onTry) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(tr(R.string.today_moment_eyebrow, m.index + 1, total), style = ShahTheme.type.labelSmall, color = c.accentText, modifier = Modifier.weight(1f))
            StepDots(m.index, total)
        }
        Spacer(Modifier.height(ShahSpace.sm))
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(ShahSpace.xs)) {
                Text(opponentLine(m.opponent, m.opponentRating), style = ShahTheme.type.title, color = c.textPrimary)
                Text(listOfNotNull(timeClassLabel(m.timeClass), shortDate(m.endTimeMs)).joinToString(" · "),
                    style = ShahTheme.type.bodySmall, color = c.textSecondary)
                Text(tr(R.string.today_move_n, m.moveNumber), style = ShahTheme.type.bodySmall, color = c.textSecondary)
            }
            Spacer(Modifier.width(ShahSpace.md))
            BoardThumb(m.fen, m.mySide, Modifier.width(ShahLayout.todayThumbnail))
        }
        Spacer(Modifier.height(ShahSpace.md))
        Text(hookText(m.hook), style = ShahTheme.type.body, color = c.textPrimary)
        Spacer(Modifier.height(ShahSpace.lg))
        ShahButton(tr(R.string.today_try_it), onTry, size = ButtonSize.Large, fullWidth = true)
    }
}

@Composable
private fun MomentsDoneCard(s: TodayUiState.Session, onPuzzles: () -> Unit) {
    val c = ShahTheme.colors
    ShahCard(style = CardStyle.Hero) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ProgressRing(s.found, s.moments.size)
            Spacer(Modifier.width(ShahSpace.lg))
            Column(Modifier.weight(1f)) {
                Text(tr(R.string.today_moments_done_title), style = ShahTheme.type.title, color = c.textPrimary)
                Text(tr(R.string.today_moments_done_body, s.found, s.moments.size), style = ShahTheme.type.bodySmall, color = c.textSecondary)
            }
        }
        Spacer(Modifier.height(ShahSpace.lg))
        ShahButton(tr(R.string.today_start_puzzles), onPuzzles, size = ButtonSize.Large, fullWidth = true)
    }
}

@Composable
private fun DoneCard(s: TodayUiState.Session, onPuzzles: () -> Unit) {
    val c = ShahTheme.colors
    ShahCard(style = CardStyle.Hero) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            ProgressRing(s.stepsTotal, s.stepsTotal, size = RingSize.Header)
            Spacer(Modifier.height(ShahSpace.lg))
            Text(tr(R.string.today_done_title), style = ShahTheme.type.title, color = c.textPrimary)
            Spacer(Modifier.height(ShahSpace.xs))
            Text(
                if (s.moments.isEmpty()) tr(R.string.today_done_puzzles_only)
                else trPlural(R.plurals.today_done_found, s.found, s.found, s.moments.size),
                style = ShahTheme.type.body, color = c.textSecondary,
            )
            Spacer(Modifier.height(ShahSpace.lg))
            ShahButton(tr(R.string.today_done_more), onPuzzles, variant = ButtonVariant.Secondary)
        }
    }
}

@Composable
private fun PreparingCard(p: AnalysisProgress, onPuzzles: () -> Unit) {
    ShahCard(style = CardStyle.Hero) {
        InlineBanner(
            tr(R.string.today_preparing, p.analysed, p.games),
            progress = if (p.games > 0) p.analysed.toFloat() / p.games else null,
        )
        Spacer(Modifier.height(ShahSpace.md))
        Text(tr(R.string.today_preparing_body), style = ShahTheme.type.body, color = ShahTheme.colors.textSecondary)
        Spacer(Modifier.height(ShahSpace.lg))
        ShahButton(tr(R.string.today_start_puzzles), onPuzzles, fullWidth = true)
    }
}

@Composable
private fun MomentRow(m: MomentCardUi, onOpenMoment: (MomentKey) -> Unit, onOpenGame: (String, Int?) -> Unit) {
    val c = ShahTheme.colors
    val (label, icon, tint) = when (m.status) {
        MomentStatus.FOUND -> Triple(tr(R.string.today_status_found), ShahIcons.CheckCircle, c.success)
        MomentStatus.REVISIT -> Triple(tr(R.string.today_status_revisit), ShahIcons.Refresh, c.accentText)
        MomentStatus.TODO -> Triple(tr(R.string.today_status_todo), ShahIcons.KeyMoment, c.textSecondary)
    }
    ShahCard(onClick = { if (m.status == MomentStatus.TODO) onOpenMoment(m.key) else onOpenGame(m.key.gameKey, m.key.ply) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BoardThumb(m.fen, m.mySide, Modifier.width(56.dp))
            Spacer(Modifier.width(ShahSpace.md))
            Column(Modifier.weight(1f)) {
                Text(opponentLine(m.opponent, m.opponentRating), style = ShahTheme.type.titleSmall, color = c.textPrimary)
                Text(listOfNotNull(timeClassLabel(m.timeClass), tr(R.string.today_move_n, m.moveNumber)).joinToString(" · "),
                    style = ShahTheme.type.caption, color = c.textSecondary)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(ShahSpace.xs))
                Text(label, style = ShahTheme.type.labelSmall, color = tint)
            }
        }
    }
}

@Composable
internal fun LeadingIcon(icon: androidx.compose.ui.graphics.vector.ImageVector) {
    val c = ShahTheme.colors
    Box(Modifier.size(40.dp).clip(CircleShape).background(c.primaryContainer), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = c.onPrimaryContainer, modifier = Modifier.size(22.dp))
    }
}
