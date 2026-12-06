package io.miro.shah.feature.session

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import io.miro.shah.R
import io.miro.shah.core.data.db.PatternTrend
import io.miro.shah.core.data.db.SessionStepKind
import io.miro.shah.core.data.db.StepStatus
import io.miro.shah.core.data.learning.DailySession
import io.miro.shah.core.designsystem.ShahLayout
import io.miro.shah.core.designsystem.ShahSpace
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.components.ButtonVariant
import io.miro.shah.core.designsystem.components.ShahButton
import io.miro.shah.core.designsystem.components.ShahCard
import io.miro.shah.core.designsystem.components.SkeletonCard
import io.miro.shah.core.designsystem.formatDayCount
import io.miro.shah.core.designsystem.formatPositionCount
import io.miro.shah.core.designsystem.icons.ShahIcons
import io.miro.shah.feature.today.san
import io.miro.shah.feature.today.tr
import java.time.LocalDate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class StreakLine { STARTED, KEPT, RECORD, MILESTONE, NONE }

data class RecapUi(
    val loading: Boolean = true,
    val session: DailySession? = null,
    val progress: DayProgress? = null,
    val partial: Boolean = false,
    val streak: StreakInfo = StreakInfo.ZERO,
    val streakLine: StreakLine = StreakLine.NONE,
    val nextDue: Pair<Long, Int>? = null,
    val memory: MemoryToday? = null,
    val memoryFailed: Boolean = false,
    /** ④ is still open: the primary is «العب مباراة سريعة» → S4. */
    val playOpen: Boolean = true,
    /** The recap was shown for the first time today (the reminder primer hook is called once with true). */
    val firstToday: Boolean = false,
)

/**
 * R Recap, static version (P0-5): rows, the memory card, the streak line, the partial-session variant. The
 * CrownCelebration is its end state (no animation yet, P1-1). Marked shown once per day.
 */
class RecapViewModel(private val port: RecapPort, private val store: SessionProgressStore) : ViewModel() {
    private val _state = MutableStateFlow(RecapUi())
    val state: StateFlow<RecapUi> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val session = runCatching { port.todaySession() }.getOrNull() ?: return@launch
            val before = store.load(session.date.toString())
            val progress = store.update(session.date.toString()) { it.copy(recapShown = true) }
            val days = runCatching { port.trainingDays() }.getOrDefault(TrainingDays(emptySet(), emptySet()))
            val streak = SessionStreak.compute(days.active, session.date)
            val memory = runCatching { port.memoryToday() }
            _state.value = RecapUi(
                loading = false, session = session, progress = progress, partial = SessionLogic.partial(session),
                streak = streak, streakLine = streakLine(days.active, session.date, streak),
                nextDue = runCatching { port.nextDueOf(progress.review.results.keys) }.getOrNull(),
                memory = memory.getOrNull(), memoryFailed = memory.isFailure,
                playOpen = session.step(SessionStepKind.PLAY).status == StepStatus.PENDING,
                firstToday = !before.recapShown,
            )
        }
    }

    companion object {
        val MILESTONES = setOf(7, 30, 100)

        fun streakLine(active: Set<LocalDate>, today: LocalDate, s: StreakInfo): StreakLine {
            if (!s.countedToday || s.days == 0) return StreakLine.NONE
            if (s.days in MILESTONES) return StreakLine.MILESTONE
            if (s.days == 1) return StreakLine.STARTED
            val previousBest = SessionStreak.compute(active - today, today.minusDays(1)).longest
            return if (s.days > previousBest) StreakLine.RECORD else StreakLine.KEPT
        }
    }
}

/**
 * [onRecapShown] is called once when the recap is shown, with `true` the first time today: the hook for the study
 * reminder permission primer (N1, built in `app/settings`). [reminderPrimer] is the slot where that card is drawn
 * (between the memory card and the buttons, 03 R.3 "First recap ever"); null = nothing.
 */
@Composable
fun RecapScreen(
    viewModel: RecapViewModel,
    onClose: () -> Unit,
    onPlay: () -> Unit,
    onOpenMemory: (() -> Unit)? = null,
    onRecapShown: (firstToday: Boolean) -> Unit = {},
    reminderPrimer: (@Composable () -> Unit)? = null,
) {
    val s by viewModel.state.collectAsStateWithLifecycle()
    val c = ShahTheme.colors
    LaunchedEffect(s.loading) { if (!s.loading) onRecapShown(s.firstToday) }
    androidx.activity.compose.BackHandler(onBack = onClose)
    Column(Modifier.fillMaxSize().background(c.bg)) {
        Column(
            Modifier.weight(1f).fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = ShahLayout.screenPadding, vertical = ShahSpace.md),
            verticalArrangement = Arrangement.spacedBy(ShahLayout.itemGap),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth()) {
                io.miro.shah.core.designsystem.components.ShahIconButton(ShahIcons.Close, tr(R.string.session_close), onClose)
            }
            CrownEndState()
            val title = tr(if (s.partial) R.string.session_recap_partial else R.string.session_recap_done)
            Text(title, style = ShahTheme.type.display, color = c.textPrimary, textAlign = TextAlign.Center,
                modifier = Modifier.semantics { heading(); liveRegion = LiveRegionMode.Polite })
            streakText(s)?.let { Text(it, style = ShahTheme.type.body, color = c.textPrimary, textAlign = TextAlign.Center) }
            if (s.loading) { SkeletonCard(Modifier.fillMaxWidth()); return@Column }
            val session = s.session ?: return@Column
            val p = s.progress ?: DayProgress(session.date.toString())
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(ShahSpace.md)) {
                FixRow(session, p)
                LearnRow(session, p)
                ReviewRow(session, p, s.nextDue)
            }
            MemoryCard(s, onOpenMemory)
            reminderPrimer?.invoke()
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = ShahLayout.screenPadding, vertical = ShahSpace.md),
            verticalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
            if (s.playOpen) {
                ShahButton(tr(R.string.session_play_rapid), onPlay, fullWidth = true)
                ShahButton(tr(R.string.session_back_today), onClose, variant = ButtonVariant.Ghost, fullWidth = true)
            } else {
                ShahButton(tr(R.string.session_back_today), onClose, fullWidth = true)
            }
        }
    }
}

@Composable
private fun streakText(s: RecapUi): String? {
    val days = formatDayCount(s.streak.days)
    return when (s.streakLine) {
        StreakLine.STARTED -> tr(R.string.session_streak_started, days)
        StreakLine.KEPT -> tr(R.string.session_streak_kept, days)
        StreakLine.RECORD -> tr(R.string.session_streak_record, days)
        StreakLine.MILESTONE -> tr(R.string.session_streak_milestone, days)
        StreakLine.NONE -> null
    }
}

/** End frame of the CrownCelebration (P1-1 animates it): a completed ring, the king mark, three saffron dots. Decorative. */
@Composable
private fun CrownEndState() {
    val c = ShahTheme.colors
    Box(Modifier.size(120.dp).semantics { hideFromAccessibility() }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(120.dp)) {
            val stroke = 8.dp.toPx()
            drawCircle(c.accent, size.minDimension / 2 - stroke / 2, style = Stroke(stroke))
            val r = 5.dp.toPx()
            val cy = size.height * 0.30f
            drawCircle(c.accent, r, Offset(size.width / 2, cy - 6.dp.toPx()))
            drawCircle(c.accent, r, Offset(size.width / 2 - 12.dp.toPx(), cy))
            drawCircle(c.accent, r, Offset(size.width / 2 + 12.dp.toPx(), cy))
        }
        Icon(ShahIcons.CrownDome, contentDescription = null, tint = if (c.isDark) c.onPrimaryContainer else c.primary,
            modifier = Modifier.size(56.dp).padding(top = 12.dp))
    }
}

@Composable
private fun RecapRow(done: Boolean, label: String, detail: String) {
    val c = ShahTheme.colors
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Icon(if (done) ShahIcons.Check else ShahIcons.Dash, contentDescription = null, tint = if (done) c.success else c.textSecondary,
            modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(ShahSpace.md))
        Text(label, style = ShahTheme.type.titleSmall, color = if (done) c.textPrimary else c.textSecondary, modifier = Modifier.width(96.dp))
        Text(detail, style = ShahTheme.type.bodySmall, color = c.textSecondary, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun FixRow(s: DailySession, p: DayProgress) {
    val st = s.step(SessionStepKind.FIX).status
    val f = p.fix
    when {
        st == StepStatus.DONE && f != null -> RecapRow(true, tr(R.string.session_row_fixed),
            if (f.outcome == FixOutcome.REVEALED) tr(R.string.session_row_fixed_revealed)
            else tr(R.string.session_row_fixed_detail, san(f.san ?: ""), f.opponent?.let { opponentVs(it) } ?: ""))
        st == StepStatus.EMPTY -> RecapRow(false, tr(R.string.session_row_fixed), tr(R.string.session_row_no_fix))
        st == StepStatus.SKIPPED -> RecapRow(false, tr(R.string.session_row_fixed), tr(R.string.session_row_skipped))
        st == StepStatus.DONE -> RecapRow(true, tr(R.string.session_row_fixed), "")
        else -> Unit
    }
}

@Composable
private fun LearnRow(s: DailySession, p: DayProgress) {
    val st = s.step(SessionStepKind.LEARN).status
    val solved = p.learn.results.values.count { it != PuzzleOutcome.MISSED }
    when (st) {
        StepStatus.DONE -> RecapRow(true, tr(R.string.session_row_learned),
            tr(R.string.session_row_learned_detail, patternTitle(p.learn.pattern, p.learn.theme), solved, LearnRules.PUZZLES))
        StepStatus.SKIPPED -> RecapRow(false, tr(R.string.session_row_learned), tr(R.string.session_row_skipped))
        else -> Unit
    }
}

@Composable
private fun ReviewRow(s: DailySession, p: DayProgress, next: Pair<Long, Int>?) {
    val st = s.step(SessionStepKind.REVIEW).status
    val n = p.review.results.size
    when (st) {
        StepStatus.DONE -> RecapRow(true, tr(R.string.session_row_reviewed),
            next?.let { (ms, count) -> tr(R.string.session_row_reviewed_detail, formatPositionCount(n), dueLabel(ms), count) } ?: formatPositionCount(n))
        StepStatus.EMPTY -> RecapRow(false, tr(R.string.session_row_reviewed), tr(R.string.session_row_nothing_due))
        StepStatus.SKIPPED -> RecapRow(false, tr(R.string.session_row_reviewed), tr(R.string.session_row_skipped))
        else -> Unit
    }
}

@Composable
private fun dueLabel(ms: Long): String {
    val zone = java.time.ZoneId.systemDefault()
    val days = java.time.temporal.ChronoUnit.DAYS.between(SessionDay.date(System.currentTimeMillis(), zone), SessionDay.date(ms, zone)).toInt()
    return io.miro.shah.core.designsystem.components.session.formatRecallInterval(days.coerceAtLeast(1))
}

@Composable
private fun MemoryCard(s: RecapUi, onOpenMemory: (() -> Unit)?) {
    val c = ShahTheme.colors
    val m = s.memory
    ShahCard(Modifier.fillMaxWidth(), onClick = onOpenMemory) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(if (s.memoryFailed) ShahIcons.Warning else ShahIcons.EventRepeat, contentDescription = null,
                tint = if (s.memoryFailed) c.warning else c.primary, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(ShahSpace.md))
            Text(tr(R.string.session_memory_title), style = ShahTheme.type.titleSmall, color = c.textPrimary, modifier = Modifier.weight(1f))
            if (onOpenMemory != null) Icon(ShahIcons.ChevronEnd, contentDescription = null, tint = c.textSecondary, modifier = Modifier.size(24.dp))
        }
        Spacer(Modifier.height(ShahSpace.xs))
        val lines = buildList {
            if (s.memoryFailed) add(tr(R.string.session_memory_failed))
            if (m != null) {
                if (m.focusPattern != null) when (m.focusTrend) {
                    PatternTrend.FALLING, PatternTrend.GONE -> add(tr(R.string.session_memory_improving, patternTitle(m.focusPattern, null)))
                    PatternTrend.RISING -> add(tr(R.string.session_memory_attention, patternTitle(m.focusPattern, null)))
                    PatternTrend.STEADY -> add(tr(R.string.session_memory_steady, patternTitle(m.focusPattern, null)))
                    else -> Unit
                }
                if (m.newPositions > 0) add(tr(R.string.session_memory_added, formatPositionCount(m.newPositions)))
                m.mastered.forEach { add(tr(R.string.session_memory_mastered, patternTitle(it, null))) }
            }
        }.filter { it.isNotBlank() }
        Text(lines.ifEmpty { listOf(tr(R.string.session_memory_none)) }.joinToString("\n"), style = ShahTheme.type.bodySmall, color = c.textSecondary)
    }
}
