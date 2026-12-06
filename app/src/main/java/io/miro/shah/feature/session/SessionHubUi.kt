package io.miro.shah.feature.session

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.miro.shah.R
import io.miro.shah.core.designsystem.ShahLayout
import io.miro.shah.core.designsystem.ShahSpace
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.components.ButtonSize
import io.miro.shah.core.designsystem.components.ButtonVariant
import io.miro.shah.core.designsystem.components.CardStyle
import io.miro.shah.core.designsystem.components.ErrorState
import io.miro.shah.core.designsystem.components.OfflineBanner
import io.miro.shah.core.designsystem.components.SectionHeader
import io.miro.shah.core.designsystem.components.ShahButton
import io.miro.shah.core.designsystem.components.ShahCard
import io.miro.shah.core.designsystem.components.ShahListCard
import io.miro.shah.core.designsystem.components.ShahModalBottomSheet
import io.miro.shah.core.designsystem.components.ShahSheetContent
import io.miro.shah.core.designsystem.components.SkeletonBlock
import io.miro.shah.core.designsystem.components.session.SessionStepItem
import io.miro.shah.core.designsystem.components.session.SessionStepState
import io.miro.shah.core.designsystem.components.session.SessionStepper
import io.miro.shah.core.designsystem.components.session.StreakChip
import io.miro.shah.core.designsystem.formatDayCount
import io.miro.shah.core.designsystem.formatPositionCount
import io.miro.shah.core.designsystem.icons.ShahIcons
import io.miro.shah.core.designsystem.ltrIsolate
import io.miro.shah.feature.today.LeadingIcon
import io.miro.shah.feature.today.PartOfDay
import io.miro.shah.feature.today.TodayLogic
import io.miro.shah.feature.today.isArabicUi
import io.miro.shah.feature.today.longDate
import io.miro.shah.feature.today.themeName
import io.miro.shah.feature.today.tr
import io.miro.shah.feature.today.trPlural
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle as JTextStyle
import io.miro.shah.core.designsystem.R as DsR

/** Callbacks of the Today hub. Navigation lives in the shell (ShahNavigation). */
data class HubActions(
    val openStep: (StepKind) -> Unit,
    val openRecap: () -> Unit,
    val addGames: () -> Unit,
    val onePuzzle: () -> Unit,
    val practiceGame: () -> Unit,
    val browsePuzzles: () -> Unit,
    val retry: () -> Unit,
    /** v0.1 key moment from his games (kept under "Then"); null = none today. */
    val moreMoments: (() -> Unit)? = null,
)

/**
 * H1 Today: title + date, greeting with the StreakChip, the session hero card (one filled button while something is
 * left), then the "Then" list. [debugOverride] replaces the state (debug builds: long-press the hero eyebrow).
 */
@Composable
fun TodayHubScreen(
    state: HubUi,
    actions: HubActions,
    modifier: Modifier = Modifier,
    nowMs: Long = System.currentTimeMillis(),
    updateNotes: (@Composable () -> Unit)? = null,
    onDebugMenu: (() -> Unit)? = null,
) {
    val c = ShahTheme.colors
    var sheet by rememberSaveable { mutableStateOf<String?>(null) }
    var streakSheet by rememberSaveable { mutableStateOf(false) }
    LazyColumn(
        modifier.fillMaxSize().background(c.bg),
        contentPadding = PaddingValues(horizontal = ShahLayout.screenPadding, vertical = ShahSpace.lg),
        verticalArrangement = Arrangement.spacedBy(ShahLayout.itemGap),
    ) {
        item {
            Column {
                Text(tr(R.string.today_title), style = ShahTheme.type.headline, color = c.textPrimary, modifier = Modifier.semantics { heading() })
                Text(longDate(nowMs), style = ShahTheme.type.bodySmall, color = c.textSecondary)
            }
        }
        item { Greeting(state, nowMs) { streakSheet = true } }
        if ((state as? HubUi.Ready)?.offline == true) item { OfflineBanner() }
        if (updateNotes != null) item { updateNotes() }
        item { HeroCard(state, actions, onStep = { sheet = it.route }, onDebugMenu = onDebugMenu) }
        item { SectionHeader(tr(R.string.today_then), Modifier.padding(top = ShahSpace.sm)) }
        actions.moreMoments?.let { more ->
            item { ShahListCard(tr(R.string.session_then_moments), more, leading = { LeadingIcon(ShahIcons.KeyMoment) }) }
        }
        item { ShahListCard(tr(R.string.today_practice_game), actions.practiceGame, leading = { LeadingIcon(ShahIcons.Engine) }) }
        item { ShahListCard(tr(R.string.nav_puzzle), actions.browsePuzzles, leading = { LeadingIcon(ShahIcons.Hint) }) }
    }
    val ready = state as? HubUi.Ready
    val open = sheet?.let(StepKind::of)
    if (ready != null && open != null) {
        StepSheet(ready, open, onStart = { sheet = null; actions.openStep(open) }, onDismiss = { sheet = null })
    }
    if (ready != null && streakSheet) StreakSheet(ready) { streakSheet = false }
}

@Composable
private fun Greeting(state: HubUi, nowMs: Long, onStreak: () -> Unit) {
    val c = ShahTheme.colors
    val hour = remember(nowMs) { java.time.Instant.ofEpochMilli(nowMs).atZone(ZoneId.systemDefault()).hour }
    val hello = tr(when (TodayLogic.partOfDay(hour)) {
        PartOfDay.MORNING -> R.string.today_greeting_morning
        PartOfDay.AFTERNOON -> R.string.today_greeting_afternoon
        PartOfDay.EVENING -> R.string.today_greeting_evening
    })
    val streak = (state as? HubUi.Ready)?.streak
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(hello, style = ShahTheme.type.titleSmall, color = c.textPrimary)
            if (streak != null && streak.days == 0) Text(tr(R.string.today_streak_start), style = ShahTheme.type.bodySmall, color = c.textSecondary)
        }
        if (streak != null && streak.days > 0) StreakChip(streak.days, streak.countedToday, onStreak)
    }
}

// ---- hero ----

@Composable
private fun HeroCard(state: HubUi, actions: HubActions, onStep: (StepKind) -> Unit, onDebugMenu: (() -> Unit)?) {
    val c = ShahTheme.colors
    ShahCard(Modifier.fillMaxWidth(), style = CardStyle.Hero) {
        when (state) {
            HubUi.Loading -> HeroSkeleton()
            HubUi.Failed -> ErrorState(tr(R.string.session_error_title), tr(R.string.session_error_body), actions.retry)
            is HubUi.Ready -> {
                val m = state.model
                val eyebrowMod = if (onDebugMenu != null) Modifier.combinedClickable(onClick = {}, onLongClick = onDebugMenu) else Modifier
                if (m.trainingDone) {
                    DoneHero(state, actions, onStep)
                    return@ShahCard
                }
                val eyebrow = if (m.started) tr(R.string.session_eyebrow_left, minutes(m.minutesLeft))
                else tr(R.string.session_eyebrow, minutes(m.goalMinutes))
                Text(eyebrow.uppercase(), style = ShahTheme.type.labelSmall, color = c.accentText, modifier = eyebrowMod)
                Spacer(Modifier.height(ShahSpace.xs))
                if (m.kind == HubKind.PREPARING) {
                    Text(tr(R.string.session_preparing_title), style = ShahTheme.type.title, color = c.textPrimary,
                        modifier = Modifier.semantics { heading() })
                    Spacer(Modifier.height(ShahSpace.xs))
                    Text(tr(R.string.session_preparing_body, state.analysis.analysed, state.analysis.games), style = ShahTheme.type.body, color = c.textSecondary)
                    Spacer(Modifier.height(ShahSpace.sm))
                    val fraction = if (state.analysis.games == 0) 0f else state.analysis.analysed.toFloat() / state.analysis.games
                    LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth(), color = c.primary, trackColor = c.surfaceSunken)
                } else {
                    Text(focusTitle(state.focus), style = ShahTheme.type.title, color = c.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.semantics { heading() })
                    Spacer(Modifier.height(ShahSpace.xs))
                    Text(reasonText(state.focus), style = ShahTheme.type.body, color = c.textSecondary)
                }
                if (m.firstDay && !m.started) {
                    Spacer(Modifier.height(ShahSpace.xs))
                    Text(tr(R.string.session_first_day_line), style = ShahTheme.type.bodySmall, color = c.textSecondary)
                }
                Spacer(Modifier.height(ShahSpace.lg))
                Stepper(state, onStep)
                Spacer(Modifier.height(ShahSpace.lg))
                val target = m.target
                val primary = m.primary
                if (primary != null && target != null) {
                    ShahButton(primaryLabel(primary), { actions.openStep(target) }, size = ButtonSize.Large, fullWidth = true)
                }
                if (m.noGames) ShahButton(tr(R.string.session_add_games), actions.addGames, variant = ButtonVariant.Ghost, fullWidth = true)
            }
        }
    }
}

@Composable
private fun DoneHero(state: HubUi.Ready, actions: HubActions, onStep: (StepKind) -> Unit) {
    val c = ShahTheme.colors
    val m = state.model
    val all = m.kind == HubKind.ALL_DONE
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(ShahIcons.CheckCircle, contentDescription = null, tint = c.success, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(ShahSpace.sm))
        Text(tr(if (all) R.string.session_all_done else R.string.session_training_done), style = ShahTheme.type.title, color = c.textPrimary,
            modifier = Modifier.semantics { heading() })
    }
    Spacer(Modifier.height(ShahSpace.xs))
    Text(doneSummary(state), style = ShahTheme.type.bodySmall, color = c.textSecondary)
    Spacer(Modifier.height(ShahSpace.lg))
    Stepper(state, onStep)
    Spacer(Modifier.height(ShahSpace.md))
    if (!all) {
        Text(tr(R.string.session_done_play_line), style = ShahTheme.type.body, color = c.textPrimary)
        Spacer(Modifier.height(ShahSpace.lg))
        ShahButton(tr(R.string.session_play_rapid), { actions.openStep(StepKind.PLAY) }, size = ButtonSize.Large, fullWidth = true)
    } else {
        state.playGameOpponent?.let {
            Text(tr(R.string.session_all_done_game, opponentVs(it)), style = ShahTheme.type.body, color = c.textPrimary)
            Spacer(Modifier.height(ShahSpace.md))
        }
        // All done: no filled button on purpose (00 §2.1); one more puzzle is a tonal secondary.
        ShahButton(tr(R.string.session_one_more_puzzle), actions.onePuzzle, variant = ButtonVariant.Secondary, fullWidth = true)
    }
    ShahButton(tr(R.string.session_see_recap), actions.openRecap, variant = ButtonVariant.Ghost, fullWidth = true)
}

@Composable
private fun doneSummary(state: HubUi.Ready): String {
    val p = state.progress
    val parts = buildList {
        if (p.fix != null) add(tr(R.string.session_done_fixed, 1))
        if (p.learn.results.isNotEmpty()) add(tr(R.string.session_done_puzzles, p.learn.results.values.count { it != PuzzleOutcome.MISSED }, LearnRules.PUZZLES))
        if (p.review.results.isNotEmpty()) add(tr(R.string.session_done_reviewed, p.review.results.size))
    }
    return parts.joinToString(" · ")
}

@Composable
private fun HeroSkeleton() {
    Column(verticalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
        SkeletonBlock(140.dp, 12.dp)
        SkeletonBlock(200.dp, 22.dp)
        SkeletonBlock(260.dp, 14.dp)
        SkeletonBlock(220.dp, 14.dp)
        Row(Modifier.fillMaxWidth().padding(vertical = ShahSpace.md), horizontalArrangement = Arrangement.SpaceBetween) {
            repeat(4) { SkeletonBlock(32.dp, 32.dp, shape = androidx.compose.foundation.shape.CircleShape) }
        }
        SkeletonBlock(320.dp, 56.dp)
    }
}

@Composable
private fun minutes(n: Int): String = trPlural(R.plurals.session_minutes, n, n)

@Composable
internal fun stepLabel(k: StepKind): String = tr(when (k) {
    StepKind.FIX -> DsR.string.session_step_fix
    StepKind.LEARN -> DsR.string.session_step_learn
    StepKind.REVIEW -> DsR.string.session_step_review
    StepKind.PLAY -> DsR.string.session_step_play
})

/** Pattern name for the focus title / Learn caption: the written idea's title, else the puzzle theme name. */
@Composable
internal fun patternTitle(pattern: String?, theme: String?): String {
    val ideas = IdeaLibrary.load(LocalContext.current)
    val ar = isArabicUi()
    return ideas.forPattern(pattern)?.title?.get(ar) ?: theme?.let { themeName(it) } ?: ideas.fallback.title.get(ar)
}

@Composable
private fun focusTitle(f: FocusUi): String = patternTitle(f.pattern, f.theme)

@Composable
private fun reasonText(f: FocusUi): String = when {
    f.reason == "no-games" -> tr(R.string.session_reason_no_games)
    f.games != null -> tr(R.string.session_reason_games, io.miro.shah.core.designsystem.formatGameCount(f.games))
    else -> tr(R.string.session_reason_default)
}

@Composable
private fun primaryLabel(p: HubPrimary): String = when (p) {
    HubPrimary.Start -> tr(R.string.session_start)
    HubPrimary.StartWithLearn -> tr(R.string.session_start_learn)
    is HubPrimary.Continue -> if (p.done != null && p.total != null) tr(R.string.session_continue_count, stepLabel(p.step), p.done, p.total)
        else tr(R.string.session_continue, stepLabel(p.step))
    HubPrimary.PlayRapid -> tr(R.string.session_play_rapid)
    HubPrimary.TryAgain -> tr(DsR.string.action_try_again)
}

@Composable
internal fun opponentVs(name: String): String = tr(R.string.today_vs, ltrIsolate(name))

@Composable
private fun stepCaption(n: StepNode, state: HubUi.Ready): String = when (n.kind) {
    StepKind.FIX -> when (n.rest) {
        RestReason.NEEDS_GAMES -> tr(R.string.session_cap_needs_games)
        RestReason.NO_NEW_MISTAKES -> tr(R.string.session_cap_no_mistakes)
        RestReason.PREPARING -> tr(R.string.session_cap_preparing)
        else -> if (n.fromEarlierGame) tr(R.string.session_cap_fix_earlier) else tr(R.string.session_cap_fix_one)
    }
    StepKind.LEARN -> patternTitle(n.pattern, n.theme)
    StepKind.REVIEW -> when (n.rest) {
        RestReason.STARTS_TOMORROW -> tr(R.string.session_cap_starts_tomorrow)
        RestReason.NOTHING_DUE -> tr(R.string.session_cap_nothing_today)
        else -> tr(R.string.session_cap_review_due, n.dueCount)
    }
    StepKind.PLAY -> if (state.offline && n.state != NodeState.DONE) tr(R.string.session_cap_needs_internet) else tr(R.string.session_cap_rapid)
}

@Composable
private fun Stepper(state: HubUi.Ready, onStep: (StepKind) -> Unit) {
    val items = state.model.steps.map { n ->
        SessionStepItem(
            number = n.kind.number, label = stepLabel(n.kind), caption = stepCaption(n, state),
            state = when (n.state) {
                NodeState.DONE -> SessionStepState.Done
                NodeState.CURRENT -> SessionStepState.Current
                NodeState.IN_PROGRESS -> SessionStepState.InProgress
                NodeState.UPCOMING -> SessionStepState.Upcoming
                NodeState.SKIPPED -> SessionStepState.Skipped
                NodeState.REST -> SessionStepState.Rest
                NodeState.PREPARING -> SessionStepState.Preparing
            },
            progress = n.inner?.let { (d, t) -> if (t == 0) 0f else d.toFloat() / t } ?: 0f,
            progressDescription = n.inner?.let { (d, t) -> "${ltrIsolate("$d/$t")}" },
        )
    }
    SessionStepper(items, Modifier.fillMaxWidth(), onStepClick = { i -> onStep(StepKind.entries[i]) }, animateInitialDraw = false)
}

// ---- H1 §1.5 step sheet ----

@Composable
private fun StepSheet(state: HubUi.Ready, step: StepKind, onStart: () -> Unit, onDismiss: () -> Unit) {
    val n = state.model.step(step)
    val c = ShahTheme.colors
    val detail = stepCaption(n, state)
    ShahModalBottomSheet(onDismissRequest = onDismiss) {
        ShahSheetContent(
            title = tr(R.string.session_sheet_title, step.number, stepLabel(step), detail),
            actions = {
                if (n.state != NodeState.REST && n.state != NodeState.PREPARING) {
                    val again = n.state == NodeState.DONE || n.state == NodeState.SKIPPED
                    ShahButton(tr(if (again) R.string.session_do_again else R.string.session_start_step), onStart, fullWidth = true,
                        variant = if (state.model.trainingDone && step != StepKind.PLAY) ButtonVariant.Secondary else ButtonVariant.Primary)
                }
                ShahButton(tr(R.string.session_not_now), onDismiss, variant = ButtonVariant.Ghost, fullWidth = true)
            },
        ) {
            Text(sheetReason(state, n), style = ShahTheme.type.body, color = c.textPrimary)
            Spacer(Modifier.height(ShahSpace.sm))
            Text(sheetMeta(n), style = ShahTheme.type.bodySmall, color = c.textSecondary)
        }
    }
}

@Composable
private fun sheetReason(state: HubUi.Ready, n: StepNode): String = when (n.rest) {
    RestReason.NEEDS_GAMES -> tr(R.string.session_rest_needs_games)
    RestReason.PREPARING -> tr(R.string.session_rest_preparing)
    RestReason.NO_NEW_MISTAKES -> tr(R.string.session_rest_no_mistakes)
    RestReason.STARTS_TOMORROW -> tr(R.string.session_first_day_line)
    RestReason.NOTHING_DUE -> state.nextDue?.let { tr(R.string.session_rest_nothing_due, dayName(it)) } ?: tr(R.string.session_rest_nothing_due_plain)
    null -> tr(R.string.session_why_prefix, when (n.kind) {
        StepKind.FIX -> tr(R.string.session_why_fix)
        StepKind.LEARN -> reasonText(state.focus).replaceFirstChar { it.lowercase() }
        StepKind.REVIEW -> tr(R.string.session_why_review)
        StepKind.PLAY -> tr(R.string.session_why_play)
    })
}

@Composable
private fun sheetMeta(n: StepNode): String = when (n.kind) {
    StepKind.FIX -> tr(R.string.session_meta_fix)
    StepKind.LEARN -> tr(R.string.session_meta_learn)
    StepKind.REVIEW -> tr(R.string.session_meta_review, formatPositionCount(n.dueCount), minutes(n.dueCount.coerceAtLeast(1)))
    StepKind.PLAY -> tr(R.string.session_meta_play)
}

/** "Tuesday" (or "Tuesday 13 December" beyond a week), device locale, Western digits. */
@Composable
internal fun dayName(ms: Long): String {
    val locale = LocalConfiguration.current.locales[0]
    return remember(ms, locale) {
        val date = java.time.Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate()
        val pattern = if (date.isAfter(LocalDate.now().plusDays(6))) "EEEE d MMMM" else "EEEE"
        DateTimeFormatter.ofPattern(pattern, locale).format(date)
    }
}

// ---- H1 §1.6 streak sheet ----

@Composable
private fun StreakSheet(state: HubUi.Ready, onDismiss: () -> Unit) {
    val c = ShahTheme.colors
    ShahModalBottomSheet(onDismissRequest = onDismiss) {
        ShahSheetContent(
            title = formatDayCount(state.streak.days),
            supporting = tr(R.string.session_streak_longest, formatDayCount(state.streak.longest)),
            actions = { ShahButton(tr(R.string.session_close), onDismiss, variant = ButtonVariant.Secondary, fullWidth = true) },
        ) {
            WeekStrip(state.week, state.date)
            Spacer(Modifier.height(ShahSpace.md))
            Legend(DayMark.FULL, tr(R.string.session_legend_full))
            Legend(DayMark.PARTIAL, tr(R.string.session_legend_partial))
            Legend(DayMark.REST, tr(R.string.session_legend_rest))
            Spacer(Modifier.height(ShahSpace.md))
            Text(tr(R.string.session_streak_rule), style = ShahTheme.type.body, color = c.textPrimary)
        }
    }
}

@Composable
private fun markLabel(m: DayMark): String = tr(when (m) {
    DayMark.FULL -> R.string.session_legend_full
    DayMark.PARTIAL -> R.string.session_legend_partial
    DayMark.REST -> R.string.session_legend_rest
    DayMark.NONE -> R.string.session_legend_none
})

@Composable
private fun WeekStrip(week: Map<LocalDate, DayMark>, today: LocalDate) {
    val locale = LocalConfiguration.current.locales[0]
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        week.forEach { (day, mark) ->
            val name = day.dayOfWeek.getDisplayName(JTextStyle.SHORT, locale)
            val label = tr(R.string.session_day_mark_a11y, name, markLabel(mark))
            Column(Modifier.width(44.dp).clearAndSetSemantics { contentDescription = label }, horizontalAlignment = Alignment.CenterHorizontally) {
                Text(name, style = ShahTheme.type.caption, color = ShahTheme.colors.textSecondary, textAlign = TextAlign.Center, maxLines = 2)
                Spacer(Modifier.height(ShahSpace.xs))
                DayMarker(mark, day == today)
            }
        }
    }
}

@Composable
private fun Legend(mark: DayMark, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = ShahSpace.xxs)) {
        DayMarker(mark, false)
        Spacer(Modifier.width(ShahSpace.sm))
        Text(text, style = ShahTheme.type.caption, color = ShahTheme.colors.textSecondary)
    }
}

/** WeekStrip marker (08 §3): shapes differ, so colour is never the only signal. */
@Composable
private fun DayMarker(mark: DayMark, today: Boolean) {
    val c = ShahTheme.colors
    val rtl = isArabicUi()
    Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(24.dp)) {
            val r = 8.dp.toPx()
            val center = Offset(size.width / 2, size.height / 2)
            val stroke = 1.5.dp.toPx()
            when (mark) {
                DayMark.FULL -> drawCircle(c.primary, r, center)
                DayMark.PARTIAL -> {
                    drawCircle(c.outlineStrong, r, center, style = Stroke(stroke))
                    drawArc(c.primary, if (rtl) -90f else 90f, 180f, true, Offset(center.x - r, center.y - r), androidx.compose.ui.geometry.Size(r * 2, r * 2))
                }
                DayMark.REST -> {
                    drawCircle(c.outlineStrong, r, center, style = Stroke(stroke))
                    drawLine(c.outlineStrong, Offset(center.x - r * 0.7f, center.y + r * 0.7f), Offset(center.x + r * 0.7f, center.y - r * 0.7f), stroke)
                }
                DayMark.NONE -> drawCircle(c.outlineStrong, 2.dp.toPx(), center)
            }
            if (today) drawCircle(c.primary, 11.dp.toPx(), center, style = Stroke(2.dp.toPx()))
        }
    }
}
