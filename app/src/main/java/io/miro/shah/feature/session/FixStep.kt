package io.miro.shah.feature.session

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import io.miro.shah.R
import io.miro.shah.core.data.db.SessionStepKind
import io.miro.shah.core.data.db.StepStatus
import io.miro.shah.core.data.learning.DailySession
import io.miro.shah.core.data.learning.StepPayload
import io.miro.shah.core.designsystem.ShahHaptic
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.components.ButtonVariant
import io.miro.shah.core.designsystem.components.CoachMessage
import io.miro.shah.core.designsystem.components.CoachMessageState
import io.miro.shah.core.designsystem.components.EmptyState
import io.miro.shah.core.designsystem.components.ErrorState
import io.miro.shah.core.designsystem.components.ShahButton
import io.miro.shah.core.designsystem.components.ShahModalBottomSheet
import io.miro.shah.core.designsystem.components.ShahSheetContent
import io.miro.shah.core.designsystem.components.SkeletonCard
import io.miro.shah.core.designsystem.components.session.AddedToMemoryChip
import io.miro.shah.core.designsystem.components.session.formatRecallInterval
import io.miro.shah.core.designsystem.icons.ShahIcons
import io.miro.shah.core.designsystem.rememberShahHaptics
import io.miro.shah.feature.today.MomentFeedback
import io.miro.shah.feature.today.MomentHook
import io.miro.shah.feature.today.MomentKey
import io.miro.shah.feature.today.MomentTrainerViewModel
import io.miro.shah.feature.today.NoSanAction
import io.miro.shah.feature.today.TrainerPhase
import io.miro.shah.feature.today.TrainingBoard
import io.miro.shah.feature.today.TrainingMoment
import io.miro.shah.feature.today.momentFeedback
import io.miro.shah.feature.today.opponentLine
import io.miro.shah.feature.today.san
import io.miro.shah.feature.today.shortDate
import io.miro.shah.feature.today.timeClassLabel
import io.miro.shah.feature.today.tr
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class FixPhase { LOADING, EMPTY, ERROR, SOLVING, DONE }

data class FixUi(
    val phase: FixPhase = FixPhase.LOADING,
    val session: DailySession? = null,
    val moment: TrainingMoment? = null,
    val pattern: String? = null,
    val record: FixRecord? = null,
    val next: NextTarget? = null,
)

/**
 * S1 Fix: today's mistake from his games (1 per session, DECISIONS Q-S3). The board itself is the v0.1 Moment
 * trainer ([MomentTrainerViewModel]); this ViewModel owns the session side: after the try (found, also good or answer
 * shown) the position is added to his reviews with its first due date at tomorrow's session (AddedToMemoryChip),
 * the step is marked DONE, and Next goes to the next undone step. "Skip this step" = SKIPPED, nothing scheduled.
 */
class FixStepViewModel(
    private val port: FixPort,
    private val store: SessionProgressStore,
) : ViewModel() {
    private val _state = MutableStateFlow(FixUi())
    val state: StateFlow<FixUi> = _state.asStateFlow()
    private var finishing = false

    init { load() }

    private fun load() {
        viewModelScope.launch {
            val session = runCatching { port.todaySession() }.getOrNull()
            if (session == null) { _state.value = FixUi(FixPhase.ERROR); return@launch }
            val progress = store.update(session.date.toString()) { it.start(StepKind.FIX) }
            val payload = session.step(SessionStepKind.FIX).payload as? StepPayload.Fix
            val ref = payload?.moments?.firstOrNull()
            if (ref == null) { _state.value = FixUi(FixPhase.EMPTY, session, next = StepFlow.next(session, StepKind.FIX)); return@launch }
            val key = MomentKey(ref.gameKey, ref.ply)
            val moment = runCatching { port.moment(key) }.getOrNull()
            if (moment == null) { _state.value = FixUi(FixPhase.ERROR, session, next = StepFlow.next(session, StepKind.FIX)); return@launch }
            val record = progress.fix?.takeIf { it.gameKey == key.gameKey && it.ply == key.ply }
            _state.value = FixUi(
                phase = if (record != null) FixPhase.DONE else FixPhase.SOLVING, session = session, moment = moment,
                pattern = payload.pattern ?: patternOf(moment), record = record,
                next = if (record != null) StepFlow.next(session, StepKind.FIX) else null,
            )
        }
    }

    /** The trainer reached a finished state. Records it once: reviews (first due tomorrow) + step DONE. */
    fun onFinished(outcome: FixOutcome, san: String?) {
        val s = _state.value
        val m = s.moment ?: return
        val session = s.session ?: return
        if (s.record != null || finishing) return
        finishing = true
        viewModelScope.launch {
            try {
                val card = port.addMomentToReviews(m.key, s.pattern)
                val back = ChronoUnit.DAYS.between(session.date, SessionDay.date(card.due, port.zone)).toInt().coerceAtLeast(1)
                val record = FixRecord(m.key.gameKey, m.key.ply, outcome, san, m.opponent, back)
                store.update(session.date.toString()) { it.copy(fix = record) }
                val updated = if (session.step(SessionStepKind.FIX).status == StepStatus.DONE) session
                    else port.setStatus(session.date, StepKind.FIX, StepStatus.DONE)
                _state.update { it.copy(phase = FixPhase.DONE, session = updated, record = record, next = StepFlow.next(updated, StepKind.FIX)) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                // Nothing lost: the trainer already saved the attempt; the step stays open and can be finished again.
                _state.update { it.copy(next = it.session?.let { s2 -> StepFlow.next(s2, StepKind.FIX) }) }
            } finally {
                finishing = false
            }
        }
    }

    /** ⋮ "Skip this step" / error "Skip to the next step": SKIPPED (counts as done; the position is not scheduled). */
    fun skip(done: (NextTarget) -> Unit) {
        val session = _state.value.session ?: return
        viewModelScope.launch {
            val updated = runCatching { port.setStatus(session.date, StepKind.FIX, StepStatus.SKIPPED) }.getOrDefault(session)
            done(StepFlow.next(updated, StepKind.FIX))
        }
    }

    companion object {
        /** The pattern a moment trains when the plan did not name one (from its verified facts). */
        fun patternOf(m: TrainingMoment): String? = when (val h = m.hook) {
            is MomentHook.LostPiece -> "HANGING_PIECE"
            MomentHook.MissedThreat -> "MISSED_THREAT"
            is MomentHook.MissedTactic -> when (h.motif) {
                io.miro.shah.core.analysis.Motif.FORK -> "FORK"
                io.miro.shah.core.analysis.Motif.PIN -> "PIN"
                io.miro.shah.core.analysis.Motif.MATE_IN_1, io.miro.shah.core.analysis.Motif.MATE_IN_2,
                io.miro.shah.core.analysis.Motif.BACK_RANK_MATE -> "MISSED_MATE"
                io.miro.shah.core.analysis.Motif.HANGING_PIECE -> "MISSED_FREE_PIECE"
                else -> "MISSED_TACTIC"
            }
            else -> m.themes.firstOrNull()?.let(io.miro.shah.core.data.profile.ProfileAggregates::pattern)
        }
    }
}

/** S1 prompt per pattern (no spoiler). */
@Composable
private fun fixPrompt(pattern: String?, m: TrainingMoment): String = tr(when {
    pattern == "HANGING_PIECE" || m.hook is MomentHook.LostPiece -> R.string.session_fix_prompt_hanging
    pattern == "MISSED_THREAT" || pattern == "ALLOWED_TACTIC" || pattern == "ALLOWED_MATE" || m.hook == MomentHook.MissedThreat -> R.string.session_fix_prompt_threat
    pattern in setOf("MISSED_TACTIC", "MISSED_FREE_PIECE", "MISSED_MATE", "FORK", "PIN", "SKEWER", "DISCOVERED_ATTACK", "BACK_RANK") ||
        m.hook is MomentHook.MissedTactic || m.hook == MomentHook.MissedWin -> R.string.session_fix_prompt_chance
    else -> R.string.session_fix_prompt_generic
})

@Composable
fun FixStepScreen(
    viewModel: FixStepViewModel,
    trainer: @Composable (MomentKey) -> MomentTrainerViewModel,
    onClose: () -> Unit,
    onNext: (NextTarget) -> Unit,
    onOpenMemory: (() -> Unit)? = null,
) {
    val s by viewModel.state.collectAsStateWithLifecycle()
    val moment = s.moment
    when {
        s.phase == FixPhase.LOADING -> StepFrame(StepKind.FIX, s.session, 0f, whyText(StepKind.FIX), onClose) { SkeletonCard(Modifier.fillMaxWidth()) }
        s.phase == FixPhase.EMPTY -> StepFrame(StepKind.FIX, s.session, 0f, whyText(StepKind.FIX), onClose,
            actions = { ShahButton(nextLabel(s.next), { onNext(s.next ?: NextTarget.Today) }, fullWidth = true) }) {
            EmptyState(ShahIcons.CheckCircle, tr(R.string.session_fix_empty_title), tr(R.string.session_fix_empty_body))
        }
        s.phase == FixPhase.ERROR || moment == null -> StepFrame(StepKind.FIX, s.session, 0f, whyText(StepKind.FIX), onClose,
            actions = { ShahButton(tr(R.string.session_skip_to_next), { viewModel.skip(onNext) }, fullWidth = true) }) {
            EmptyState(ShahIcons.Error, tr(R.string.session_fix_error), tr(R.string.session_fix_error_body))
        }
        else -> key(moment.key) { FixBoard(s, moment, trainer(moment.key), viewModel, onClose, onNext, onOpenMemory) }
    }
}

@Composable
private fun FixBoard(
    s: FixUi,
    moment: TrainingMoment,
    trainer: MomentTrainerViewModel,
    vm: FixStepViewModel,
    onClose: () -> Unit,
    onNext: (NextTarget) -> Unit,
    onOpenMemory: (() -> Unit)?,
) {
    val t by trainer.state.collectAsStateWithLifecycle()
    val haptics = rememberShahHaptics()
    var whyOpen by remember { mutableStateOf(false) }
    var memorySheet by remember { mutableStateOf(false) }
    val finished = t.phase == TrainerPhase.SOLVED || t.phase == TrainerPhase.REVEALED
    LaunchedEffect(t.phase) {
        when (t.phase) {
            TrainerPhase.SOLVED -> {
                haptics.perform(ShahHaptic.Correct)
                val fb = t.feedback as? MomentFeedback.Correct
                vm.onFinished(if (fb?.best != false) FixOutcome.FOUND else FixOutcome.ALSO_GOOD, fb?.moveSan)
            }
            TrainerPhase.REVEALED -> vm.onFinished(FixOutcome.REVEALED, (t.feedback as? MomentFeedback.Revealed)?.bestSan)
            else -> Unit
        }
    }
    val done = s.record != null
    StepFrame(
        step = StepKind.FIX, session = s.session, fraction = if (finished || done) 1f else 0f, whyText = whyText(StepKind.FIX), onClose = onClose,
        menu = listOf(StepMenuItem(tr(R.string.session_menu_skip)) { vm.skip(onNext) }),
        actions = {
            when {
                finished || done -> StepActionRow(
                    primary = if (s.next != null) nextLabel(s.next) else null, onPrimary = { s.next?.let(onNext) },
                    secondary = tr(R.string.session_take_break), onSecondary = onClose,
                )
                t.phase == TrainerPhase.REPLAY -> StepActionRow(
                    primary = tr(R.string.today_refutation_next), onPrimary = { trainer.stepReplay() },
                    secondary = tr(R.string.today_back_to_position), onSecondary = trainer::endReplay,
                )
                t.board.interactive -> StepActionRow(
                    primary = tr(R.string.session_show_answer), onPrimary = trainer::reveal, primaryVariant = ButtonVariant.Ghost,
                    secondary = if (t.hintLevel < 2) tr(if (t.hintLevel == 0) R.string.session_hint else R.string.session_hint_more) else null,
                    onSecondary = trainer::hint, secondaryVariant = ButtonVariant.Secondary,
                )
                else -> Unit
            }
        },
    ) {
        Text(
            tr(R.string.session_ctx_game, opponentLine(moment.opponent, moment.opponentRating), timeClassLabel(moment.timeClass),
                shortDate(moment.endTimeMs) ?: "", moment.moveNumber),
            style = ShahTheme.type.bodySmall, color = ShahTheme.colors.textSecondary,
        )
        TrainingBoard(t.board, moment.mySide, trainer::onMove)
        val feedback = t.feedback
        when {
            feedback == MomentFeedback.EngineError -> ErrorState(tr(R.string.session_check_error), "", trainer::retryCheck)
            feedback is MomentFeedback.Prompt || feedback == null -> CoachMessage(fixPrompt(s.pattern, moment), onSanClick = NoSanAction)
            // S1b "Answer shown": «الحل: …» (the chip says when it comes back).
            feedback is MomentFeedback.Revealed -> CoachMessage(tr(R.string.session_review_revealed, san(feedback.bestSan)), onSanClick = NoSanAction)
            else -> CoachMessage(momentFeedback(feedback, moment.mySide),
                state = if (feedback == MomentFeedback.Checking) CoachMessageState.Thinking else CoachMessageState.Done, onSanClick = NoSanAction)
        }
        if (t.phase == TrainerPhase.WRONG && feedback is MomentFeedback.Wrong && feedback.line.isNotEmpty()) {
            ShahButton(tr(R.string.session_show_why), trainer::showWhy, variant = ButtonVariant.Ghost)
        }
        if (t.phase == TrainerPhase.REPLAY && feedback is MomentFeedback.Wrong) Text(san(feedback.line.joinToString(" ")))
        if (t.hintLevel > 0 && t.board.interactive) {
            Text(tr(if (t.hintLevel == 1) R.string.today_hint_piece else R.string.today_hint_move), style = ShahTheme.type.bodySmall,
                color = ShahTheme.colors.textSecondary)
        }
        if (finished || done) {
            s.record?.let { r ->
                AddedToMemoryChip(nextReviewLabel = formatRecallInterval(r.backInDays), onClick = { memorySheet = true }, animateEntrance = true)
            }
            t.explanation?.let { ex ->
                if (whyOpen) CoachMessage(ex, onSanClick = NoSanAction)
                else ShahButton(tr(R.string.session_why_better), { whyOpen = true }, variant = ButtonVariant.Ghost)
            }
        }
    }
    if (memorySheet) {
        val days = s.record?.backInDays ?: 1
        ShahModalBottomSheet(onDismissRequest = { memorySheet = false }) {
            ShahSheetContent(
                title = tr(R.string.session_memory_sheet_title),
                actions = {
                    if (onOpenMemory != null) ShahButton(tr(R.string.session_open_memory), { memorySheet = false; onOpenMemory() },
                        variant = ButtonVariant.Ghost, fullWidth = true)
                    ShahButton(tr(R.string.session_close), { memorySheet = false }, variant = ButtonVariant.Secondary, fullWidth = true)
                },
            ) {
                Text(if (days <= 1) tr(R.string.session_memory_sheet_body) else tr(R.string.session_memory_sheet_body_later, formatRecallInterval(days)),
                    style = ShahTheme.type.body, color = ShahTheme.colors.textPrimary)
            }
        }
    }
}
