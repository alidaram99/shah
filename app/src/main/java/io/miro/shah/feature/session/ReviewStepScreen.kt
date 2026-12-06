package io.miro.shah.feature.session

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.miro.shah.R
import io.miro.shah.core.data.db.CardKind
import io.miro.shah.core.data.db.Rating
import io.miro.shah.core.designsystem.ShahHaptic
import io.miro.shah.core.designsystem.ShahSpace
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.components.ButtonVariant
import io.miro.shah.core.designsystem.components.CoachMessage
import io.miro.shah.core.designsystem.components.CoachMessageState
import io.miro.shah.core.designsystem.components.EmptyState
import io.miro.shah.core.designsystem.components.ErrorState
import io.miro.shah.core.designsystem.components.ShahButton
import io.miro.shah.core.designsystem.components.ShahSnackbar
import io.miro.shah.core.designsystem.components.SkeletonCard
import io.miro.shah.core.designsystem.components.session.RecallGrade
import io.miro.shah.core.designsystem.components.session.RecallRatingBar
import io.miro.shah.core.designsystem.components.session.RecallRatingOption
import io.miro.shah.core.designsystem.components.session.formatRecallInterval
import io.miro.shah.core.designsystem.components.session.recallGradeLabel
import io.miro.shah.core.designsystem.components.session.suggestedRecallGrade
import io.miro.shah.core.designsystem.components.session.visibleRecallGrades
import io.miro.shah.core.designsystem.formatDayCount
import io.miro.shah.core.designsystem.formatPositionCount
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

@Composable
fun ReviewStepScreen(viewModel: ReviewStepViewModel, onClose: () -> Unit, onNext: (NextTarget) -> Unit) {
    val s by viewModel.state.collectAsStateWithLifecycle()
    val haptics = rememberShahHaptics()
    LaunchedEffect(s.phase, s.index) { if (s.phase == ReviewPhase.FOUND) haptics.perform(ShahHaptic.Correct) }
    val fraction = if (s.total == 0) 0f else (s.index.toFloat() / s.total).coerceIn(0f, 1f)
    val menu = listOf(StepMenuItem(tr(R.string.session_menu_skip)) { viewModel.skip(onNext) })
    Box(Modifier.fillMaxSize()) {
        when (s.phase) {
            ReviewPhase.LOADING -> StepFrame(StepKind.REVIEW, s.session, fraction, whyText(StepKind.REVIEW), onClose) { SkeletonCard(Modifier.fillMaxWidth()) }
            ReviewPhase.ERROR -> StepFrame(StepKind.REVIEW, s.session, 0f, whyText(StepKind.REVIEW), onClose) {
                ErrorState(tr(R.string.session_save_error), tr(R.string.session_error_body), onClose)
            }
            ReviewPhase.NOTHING_DUE, ReviewPhase.FIRST_DAY -> StepFrame(StepKind.REVIEW, s.session, 0f, whyText(StepKind.REVIEW), onClose,
                actions = { ShahButton(nextLabel(s.next), { onNext(s.next ?: NextTarget.Today) }, fullWidth = true) }) {
                if (s.phase == ReviewPhase.FIRST_DAY) EmptyState(ShahIcons.CrownDots, tr(R.string.session_reviews_start_title), tr(R.string.session_reviews_start_body))
                else EmptyState(ShahIcons.CrownDots, tr(R.string.session_nothing_review_title),
                    s.nextDueAfterToday?.let { tr(R.string.session_rest_nothing_due, dayName(it)) } ?: tr(R.string.session_rest_nothing_due_plain))
            }
            ReviewPhase.COMPLETE -> StepFrame(StepKind.REVIEW, s.session, 1f, whyText(StepKind.REVIEW), onClose,
                actions = {
                    if (s.moreDue > 0) ShahButton(tr(R.string.session_review_more), viewModel::reviewMore, variant = ButtonVariant.Ghost, fullWidth = true)
                    StepActionRow(nextLabel(s.next), { s.next?.let(onNext) }, tr(R.string.session_take_break), onClose)
                }) {
                val count = formatPositionCount(s.reviewed)
                CoachMessage(
                    s.nextDue?.let { (ms, n) -> tr(R.string.session_review_complete, count, dueWord(ms), n) } ?: tr(R.string.session_review_complete_plain, count),
                    onSanClick = NoSanAction,
                )
                if (s.moreDue > 0) Text(tr(R.string.session_more_due, formatPositionCount(s.moreDue)), style = ShahTheme.type.bodySmall,
                    color = ShahTheme.colors.textSecondary)
            }
            else -> Position(s, viewModel, fraction, menu, onClose)
        }
        s.snack?.let { snack ->
            ShahSnackbar(
                tr(R.string.session_saved, recallGradeLabel(snack.rating.grade()), formatRecallInterval(snack.days)),
                // Above the step's action row, so Hint / Show answer stay reachable while it shows (8 s).
                Modifier.align(Alignment.BottomCenter).padding(start = ShahSpace.lg, end = ShahSpace.lg, bottom = 112.dp)
                    .semantics { customActions = listOf(CustomAccessibilityAction("undo") { viewModel.undo(); true }) },
                actionLabel = tr(R.string.session_undo), onAction = viewModel::undo,
            )
        }
    }
}

/** "Tomorrow" / "In 3 days" for a due instant (00 §5.2), counted in session days. */
@Composable
private fun dueWord(ms: Long): String {
    val zone = ZoneId.systemDefault()
    val days = ChronoUnit.DAYS.between(SessionDay.date(System.currentTimeMillis(), zone), SessionDay.date(ms, zone)).toInt()
    return formatRecallInterval(days.coerceAtLeast(1))
}

@Composable
private fun agoText(card: io.miro.shah.core.data.db.ReviewCardEntity): String {
    val zone = ZoneId.systemDefault()
    val seen = card.lastReview ?: card.createdAt
    val days = ChronoUnit.DAYS.between(SessionDay.date(seen, zone), SessionDay.date(System.currentTimeMillis(), zone)).toInt()
    return if (days <= 0) tr(R.string.session_ago_today) else tr(R.string.session_ago, formatDayCount(days))
}

@Composable
private fun Position(s: ReviewUi, vm: ReviewStepViewModel, fraction: Float, menu: List<StepMenuItem>, onClose: () -> Unit) {
    val t = s.task ?: return
    val c = ShahTheme.colors
    StepFrame(
        StepKind.REVIEW, s.session, fraction, whyText(StepKind.REVIEW), onClose, menu = menu,
        actions = {
            when (s.phase) {
                ReviewPhase.FOUND, ReviewPhase.SAVING -> {
                    val grades = visibleRecallGrades(s.hintUsed)
                    RecallRatingBar(
                        options = grades.map { g ->
                            val days = s.intervals[g.rating()] ?: 1
                            RecallRatingOption(g, formatRecallInterval(days), nextDateLabel = fullDate(days))
                        },
                        onSelect = { vm.rate(it.rating()) },
                        title = tr(R.string.session_rating_title),
                        hintUsed = s.hintUsed,
                        suggestedGrade = suggestedRecallGrade(s.hintUsed),
                        committing = s.phase == ReviewPhase.SAVING,
                        hintCaption = if (s.hintUsed) tr(io.miro.shah.core.designsystem.R.string.recall_hint_caption) else null,
                    )
                }
                ReviewPhase.MISSED -> StepActionRow(
                    primary = tr(R.string.session_next_position), onPrimary = vm::nextAfterMiss,
                    secondary = if (s.misTapAvailable) tr(R.string.session_mistap) else null, onSecondary = vm::misTap,
                )
                ReviewPhase.SAVE_ERROR -> ShahButton(tr(io.miro.shah.core.designsystem.R.string.action_try_again), vm::retrySave, fullWidth = true)
                ReviewPhase.SOLVING -> StepActionRow(
                    primary = tr(R.string.session_show_answer), onPrimary = vm::reveal, primaryVariant = ButtonVariant.Ghost,
                    secondary = if (s.hintLevel < 2) tr(if (s.hintLevel == 0) R.string.session_hint else R.string.session_hint_more) else null,
                    onSecondary = vm::hint, secondaryVariant = ButtonVariant.Secondary,
                )
                else -> Unit
            }
        },
    ) {
        val n = s.index + 1
        val ago = agoText(t.card)
        Text(
            when {
                t.isPuzzle -> tr(R.string.session_review_ctx_puzzle, n, s.total, t.theme?.let { themeName(it) } ?: "", ago)
                t.card.kind == CardKind.MOMENT.name && t.opponent != null -> tr(R.string.session_review_ctx_game, n, s.total, opponentLine(t.opponent, null), ago)
                else -> tr(R.string.session_review_ctx_games, n, s.total, ago)
            },
            style = ShahTheme.type.bodySmall, color = c.textSecondary,
        )
        key(t.card.id, s.extra) { TrainingBoard(s.board, t.mySide, vm::onMove) }
        when (s.phase) {
            ReviewPhase.FOUND, ReviewPhase.SAVING -> CoachMessage(tr(R.string.session_review_correct, san(s.foundSan ?: "")), onSanClick = NoSanAction)
            ReviewPhase.MISSED -> Column {
                CoachMessage(
                    if (s.revealed) tr(R.string.session_review_revealed, san(s.answerSan ?: ""))
                    else tr(R.string.session_review_missed, san(s.answerSan ?: "")),
                    onSanClick = NoSanAction,
                )
                Text("◷ " + tr(R.string.session_back_tomorrow), style = ShahTheme.type.bodySmall, color = c.textSecondary,
                    modifier = Modifier.padding(top = ShahSpace.sm))
            }
            ReviewPhase.SAVE_ERROR -> ErrorState(tr(R.string.session_save_error), tr(R.string.session_save_error_body), vm::retrySave)
            ReviewPhase.CHECKING -> CoachMessage(tr(R.string.session_checking), state = CoachMessageState.Thinking, onSanClick = NoSanAction)
            else -> {
                CoachMessage(when {
                    s.checkError -> tr(R.string.session_check_error)
                    s.continued -> tr(R.string.session_keep_going)
                    else -> tr(R.string.session_review_prompt)
                }, onSanClick = NoSanAction)
                when (t.lastTime) {
                    LastTime.FOUND -> R.string.session_last_found
                    LastTime.FOUND_HINT -> R.string.session_last_hint
                    LastTime.MISSED -> R.string.session_last_missed
                    null -> null
                }?.let { Text(tr(it), style = ShahTheme.type.bodySmall, color = c.textSecondary) }
            }
        }
    }
}

/** The exact date for TalkBack («الأحد 13 كانون الأول»). */
@Composable
private fun fullDate(days: Int): String {
    val locale = LocalConfiguration.current.locales[0]
    val date = Instant.now().atZone(ZoneId.systemDefault()).toLocalDate().plusDays(days.toLong())
    return DateTimeFormatter.ofPattern("EEEE d MMMM", locale).format(date)
}
