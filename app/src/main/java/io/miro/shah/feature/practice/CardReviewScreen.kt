package io.miro.shah.feature.practice

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.miro.shah.R
import io.miro.shah.core.data.db.CardKind
import io.miro.shah.core.data.db.Rating
import io.miro.shah.core.data.learning.LearningDay
import io.miro.shah.core.designsystem.ShahHaptic
import io.miro.shah.core.designsystem.ShahLayout
import io.miro.shah.core.designsystem.ShahSpace
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.components.ButtonVariant
import io.miro.shah.core.designsystem.components.CoachMessage
import io.miro.shah.core.designsystem.components.CoachMessageState
import io.miro.shah.core.designsystem.components.EmptyState
import io.miro.shah.core.designsystem.components.ErrorState
import io.miro.shah.core.designsystem.components.ShahButton
import io.miro.shah.core.designsystem.components.ShahSnackbar
import io.miro.shah.core.designsystem.components.ShahTopBar
import io.miro.shah.core.designsystem.components.SkeletonCard
import io.miro.shah.core.designsystem.components.session.RecallGrade
import io.miro.shah.core.designsystem.components.session.RecallRatingBar
import io.miro.shah.core.designsystem.components.session.RecallRatingOption
import io.miro.shah.core.designsystem.components.session.formatRecallInterval
import io.miro.shah.core.designsystem.components.session.recallGradeLabel
import io.miro.shah.core.designsystem.components.session.suggestedRecallGrade
import io.miro.shah.core.designsystem.components.session.visibleRecallGrades
import io.miro.shah.core.designsystem.formatDayCount
import io.miro.shah.core.designsystem.icons.ShahIcons
import io.miro.shah.core.designsystem.rememberShahHaptics
import io.miro.shah.feature.today.NoSanAction
import io.miro.shah.feature.today.TrainingBoard
import io.miro.shah.feature.today.opponentLine
import io.miro.shah.feature.today.san
import io.miro.shah.feature.today.themeName
import io.miro.shah.feature.today.tr
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

internal fun Rating.grade(): RecallGrade = when (this) {
    Rating.AGAIN -> RecallGrade.Again
    Rating.HARD -> RecallGrade.Hard
    Rating.GOOD -> RecallGrade.Good
    Rating.EASY -> RecallGrade.Easy
}

internal fun RecallGrade.rating(): Rating = when (this) {
    RecallGrade.Again -> Rating.AGAIN
    RecallGrade.Hard -> Rating.HARD
    RecallGrade.Good -> Rating.GOOD
    RecallGrade.Easy -> Rating.EASY
}

/** «راجع مواضعك»: full-screen, no daily count or end; due positions first, then "review ahead". */
@Composable
fun CardReviewScreen(
    viewModel: CardReviewViewModel,
    onBack: () -> Unit,
    onTrainMoments: () -> Unit,
    onPuzzles: () -> Unit,
) {
    val s by viewModel.state.collectAsStateWithLifecycle()
    val haptics = rememberShahHaptics()
    LaunchedEffect(s.phase, s.task?.card?.id) { if (s.phase == CardReviewPhase.FOUND) haptics.perform(ShahHaptic.Correct) }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            ShahTopBar(tr(R.string.practice_title), onBack = onBack)
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(ShahLayout.screenPadding),
                verticalArrangement = Arrangement.spacedBy(ShahLayout.itemGap),
            ) {
                when (s.phase) {
                    CardReviewPhase.LOADING -> SkeletonCard(Modifier.fillMaxWidth())
                    CardReviewPhase.ERROR -> ErrorState(tr(R.string.practice_save_error), tr(R.string.practice_error_body), viewModel::retry)
                    CardReviewPhase.EMPTY -> {
                        EmptyState(ShahIcons.CrownDots, tr(R.string.practice_empty_title), tr(R.string.practice_empty_body))
                        ShahButton(tr(R.string.practice_train_moment), onTrainMoments, fullWidth = true)
                        ShahButton(tr(R.string.practice_puzzles), onPuzzles, variant = ButtonVariant.Ghost, fullWidth = true)
                    }
                    CardReviewPhase.CAUGHT_UP -> {
                        EmptyState(ShahIcons.CrownDots, tr(R.string.practice_caught_up_title),
                            s.nextDue?.let { tr(R.string.practice_caught_up_next, dueWord(it)) } ?: tr(R.string.practice_caught_up_plain))
                        if (s.canReviewAhead) ShahButton(tr(R.string.practice_review_ahead), viewModel::reviewAhead, fullWidth = true)
                        ShahButton(tr(R.string.practice_train_moment), onTrainMoments,
                            variant = if (s.canReviewAhead) ButtonVariant.Secondary else ButtonVariant.Primary, fullWidth = true)
                        ShahButton(tr(R.string.practice_puzzles), onPuzzles, variant = ButtonVariant.Ghost, fullWidth = true)
                    }
                    else -> PositionContent(s, viewModel)
                }
            }
        }
        s.snack?.let { snack ->
            ShahSnackbar(
                tr(R.string.practice_saved, recallGradeLabel(snack.rating.grade()), formatRecallInterval(snack.days)),
                Modifier.align(Alignment.BottomCenter).padding(start = ShahSpace.lg, end = ShahSpace.lg, bottom = 112.dp)
                    .semantics { customActions = listOf(CustomAccessibilityAction("undo") { viewModel.undo(); true }) },
                actionLabel = tr(R.string.practice_undo), onAction = viewModel::undo,
            )
        }
    }
}

@Composable
private fun PositionContent(s: CardReviewUi, vm: CardReviewViewModel) {
    val t = s.task ?: return
    val c = ShahTheme.colors
    val n = s.count + 1
    val ago = agoText(t.card)
    if (s.ahead) Text(tr(R.string.practice_ahead_note), style = ShahTheme.type.bodySmall, color = c.textSecondary)
    Text(
        when {
            t.card.kind == CardKind.LESSON.name -> tr(R.string.lesson_card_context, n, ago)
            t.isPuzzle -> tr(R.string.practice_ctx_puzzle, n, t.theme?.let { themeName(it) } ?: "", ago)
            t.card.kind == CardKind.MOMENT.name && t.opponent != null -> tr(R.string.practice_ctx_game, n, opponentLine(t.opponent, null), ago)
            else -> tr(R.string.practice_ctx_games, n, ago)
        },
        style = ShahTheme.type.bodySmall, color = c.textSecondary,
    )
    key(t.card.id, s.ahead) { TrainingBoard(s.board, t.mySide, vm::onMove) }
    when (s.phase) {
        CardReviewPhase.FOUND, CardReviewPhase.SAVING -> {
            CoachMessage(tr(R.string.practice_correct, san(s.foundSan ?: "")), onSanClick = NoSanAction)
            val grades = visibleRecallGrades(s.hintUsed)
            RecallRatingBar(
                options = grades.map { g ->
                    val days = s.intervals[g.rating()] ?: 1
                    RecallRatingOption(g, formatRecallInterval(days), nextDateLabel = fullDate(days))
                },
                onSelect = { vm.rate(it.rating()) },
                title = tr(R.string.practice_rating_title),
                hintUsed = s.hintUsed,
                suggestedGrade = suggestedRecallGrade(s.hintUsed),
                committing = s.phase == CardReviewPhase.SAVING,
                hintCaption = if (s.hintUsed) tr(io.miro.shah.core.designsystem.R.string.recall_hint_caption) else null,
            )
        }
        CardReviewPhase.MISSED -> {
            CoachMessage(
                if (s.revealed) tr(R.string.practice_revealed, san(s.answerSan ?: "")) else tr(R.string.practice_missed, san(s.answerSan ?: "")),
                onSanClick = NoSanAction,
            )
            Text("◷ " + tr(R.string.practice_back_sooner), style = ShahTheme.type.bodySmall, color = c.textSecondary)
            ActionRow(tr(R.string.practice_next_position), vm::nextAfterMiss,
                if (s.misTapAvailable) tr(R.string.practice_mistap) else null, vm::misTap)
        }
        CardReviewPhase.SAVE_ERROR -> ErrorState(tr(R.string.practice_save_error), tr(R.string.practice_save_error_body), vm::retrySave)
        CardReviewPhase.CHECKING -> CoachMessage(tr(R.string.practice_checking), state = CoachMessageState.Thinking, onSanClick = NoSanAction)
        else -> {
            CoachMessage(when {
                s.checkError -> tr(R.string.practice_check_error)
                s.continued -> tr(R.string.practice_keep_going)
                else -> tr(R.string.practice_prompt)
            }, onSanClick = NoSanAction)
            when (t.lastTime) {
                LastTime.FOUND -> R.string.practice_last_found
                LastTime.FOUND_HINT -> R.string.practice_last_hint
                LastTime.MISSED -> R.string.practice_last_missed
                null -> null
            }?.let { Text(tr(it), style = ShahTheme.type.bodySmall, color = c.textSecondary) }
            ActionRow(
                tr(R.string.practice_show_answer), vm::reveal,
                if (s.hintLevel < 2) tr(if (s.hintLevel == 0) R.string.practice_hint else R.string.practice_hint_more) else null, vm::hint,
                primaryVariant = ButtonVariant.Ghost, secondaryVariant = ButtonVariant.Secondary,
            )
        }
    }
}

@Composable
private fun ActionRow(
    primary: String,
    onPrimary: () -> Unit,
    secondary: String?,
    onSecondary: () -> Unit,
    primaryVariant: ButtonVariant = ButtonVariant.Primary,
    secondaryVariant: ButtonVariant = ButtonVariant.Ghost,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm), verticalAlignment = Alignment.CenterVertically) {
        if (secondary != null) ShahButton(secondary, onSecondary, Modifier.weight(1f), variant = secondaryVariant)
        ShahButton(primary, onPrimary, Modifier.weight(1f), variant = primaryVariant)
    }
}

/** "Tomorrow" / "In 3 days" for a due instant, counted in learning days (04:00 boundary). */
@Composable
private fun dueWord(ms: Long): String {
    val zone = ZoneId.systemDefault()
    val days = ChronoUnit.DAYS.between(LearningDay.date(System.currentTimeMillis(), zone), LearningDay.date(ms, zone)).toInt()
    // Used mid-sentence ("is due %1$s"), so "Tomorrow" / "In 3 days" must not keep the capital.
    return formatRecallInterval(days.coerceAtLeast(1)).replaceFirstChar { it.lowercase() }
}

@Composable
private fun agoText(card: io.miro.shah.core.data.db.ReviewCardEntity): String {
    val zone = ZoneId.systemDefault()
    val seen = card.lastReview ?: card.createdAt
    val days = ChronoUnit.DAYS.between(LearningDay.date(seen, zone), LearningDay.date(System.currentTimeMillis(), zone)).toInt()
    return if (days <= 0) tr(R.string.practice_ago_today) else tr(R.string.practice_ago, formatDayCount(days))
}

/** The exact date for TalkBack («الأحد 13 كانون الأول»). */
@Composable
private fun fullDate(days: Int): String {
    val locale = LocalConfiguration.current.locales[0]
    val date = Instant.now().atZone(ZoneId.systemDefault()).toLocalDate().plusDays(days.toLong())
    return DateTimeFormatter.ofPattern("EEEE d MMMM", locale).format(date)
}
