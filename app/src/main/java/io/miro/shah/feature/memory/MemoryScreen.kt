package io.miro.shah.feature.memory

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.miro.shah.R
import io.miro.shah.core.data.learning.MemoryRules
import io.miro.shah.core.designsystem.ShahLayout
import io.miro.shah.core.designsystem.ShahSpace
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.components.*
import io.miro.shah.core.designsystem.components.session.PatternTrend
import io.miro.shah.core.designsystem.components.session.TrendChip
import io.miro.shah.core.designsystem.formatPositionCount
import io.miro.shah.core.designsystem.icons.ShahIcons
import io.miro.shah.core.designsystem.ltrIsolate
import io.miro.shah.ui.common.MemoryIcons
import kotlinx.coroutines.delay

/** Where M1 / M2 send the person; the shell wires them (see NOTES-memory-ui §navigation). */
class MemoryActions(
    val onBack: () -> Unit,
    val onOpenPattern: (String) -> Unit,
    /** Opens a game in Moves at [ply] (1 tap from any claim). */
    val onOpenGame: (gameKey: String, ply: Int?) -> Unit,
    /** Themed puzzles for a pattern's Lichess theme. */
    val onPractise: (theme: String) -> Unit,
    val onReviewNow: () -> Unit,
    val onAddGames: () -> Unit,
    val onBackup: () -> Unit,
    val onFaceNemesis: ((patternKey: String) -> Unit)? = null,
)

/** M1 «ما يتذكّره المدرّب»: the one place where everything the coach knows is visible and correctable. */
@Composable
fun MemoryScreen(viewModel: MemoryViewModel, actions: MemoryActions, modifier: Modifier = Modifier) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var undo by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        viewModel.events.collect { if (it is MemoryEvent.Hidden) undo = it.pattern }
    }
    Box(modifier.fillMaxSize().background(ShahTheme.colors.bg)) {
        Column(Modifier.fillMaxSize()) {
            val tight = androidx.compose.ui.platform.LocalDensity.current.fontScale >= 1.3f
            ShahTopBar(stringResource(if (tight) R.string.mem_title_short else R.string.mem_title), onBack = actions.onBack)
            when (val s = state) {
                MemoryUi.Loading -> MemoryLoading()
                MemoryUi.Empty -> EmptyState(
                    ShahIcons.CrownDots, stringResource(R.string.mem_empty_title), stringResource(R.string.mem_empty_body),
                    modifier = Modifier.fillMaxSize(), actionLabel = stringResource(R.string.mem_empty_action), onAction = actions.onAddGames,
                    actionVariant = ButtonVariant.Primary,
                )
                MemoryUi.Error -> ErrorState(
                    stringResource(R.string.mem_error_title), stringResource(R.string.mem_error_body), onRetry = viewModel::retry, modifier = Modifier.fillMaxSize(),
                )
                is MemoryUi.Ready -> MemoryContent(s.memory, viewModel, actions)
            }
        }
        undo?.let { key ->
            val message = stringResource(R.string.mem_hidden_snack)
            val undoLabel = stringResource(R.string.mem_undo)
            LaunchedEffect(key) { delay(8_000); if (undo == key) undo = null }
            ShahSnackbar(
                message, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(ShahSpace.lg),
                actionLabel = undoLabel, onAction = { viewModel.show(key); undo = null },
            )
        }
    }
}

@Composable
private fun MemoryLoading() {
    Column(Modifier.padding(horizontal = ShahLayout.screenPadding), verticalArrangement = Arrangement.spacedBy(ShahSpace.md)) {
        SkeletonCard(Modifier.fillMaxWidth())
        repeat(3) { SkeletonCard(Modifier.fillMaxWidth()) }
    }
}

@Composable
private fun MemoryContent(m: MemoryReady, vm: MemoryViewModel, actions: MemoryActions) {
    var showAll by rememberSaveable { mutableStateOf(false) }
    var hiddenOpen by rememberSaveable { mutableStateOf(false) }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = ShahLayout.screenPadding),
        verticalArrangement = Arrangement.spacedBy(ShahSpace.md),
    ) {
        Intro(m)
        if (m.fewGames) {
            FewGames(m)
        } else {
            SectionHeader(stringResource(R.string.mem_section_working), Modifier.padding(horizontal = 0.dp))
            if (m.working.isEmpty()) {
                Text(stringResource(R.string.mem_nothing_working), style = ShahTheme.type.body, color = ShahTheme.colors.textSecondary)
            }
            val shown = if (showAll) m.working else m.working.take(MemoryRules.WORKING_ON_VISIBLE)
            shown.forEach { row ->
                PatternCard(row, twoState = !m.avoidedAvailable, onOpen = { actions.onOpenPattern(row.key) },
                    onPractise = row.puzzleTheme?.let { theme -> { actions.onPractise(theme) } }, onHide = { vm.hide(row.key) })
            }
            if (m.working.size > MemoryRules.WORKING_ON_VISIBLE && !showAll) {
                ShahButton(stringResource(R.string.mem_show_all, m.working.size.toString()), { showAll = true }, variant = ButtonVariant.Ghost)
            }
        }
        SectionHeader(stringResource(R.string.mem_section_due), Modifier.padding(horizontal = 0.dp))
        DueCard(m.due, actions.onReviewNow)
        if (m.mastered.isNotEmpty()) {
            SectionHeader(stringResource(R.string.mem_section_mastered), Modifier.padding(horizontal = 0.dp))
            m.mastered.forEach { row ->
                ShahCard(Modifier.fillMaxWidth(), onClick = { actions.onOpenPattern(row.key) }, contentPadding = 0.dp) {
                    ShahListRow(
                        patternName(row.key), summary = row.masteredAt?.let { stringResource(R.string.mem_mastered_since, memoryDate(it)) },
                        leadingIcon = ShahIcons.EightPointStar, showChevron = true,
                    )
                }
            }
        }
        if (m.hiddenRows.isNotEmpty()) {
            ShahListRow(
                stringResource(R.string.mem_hidden_section, m.hiddenRows.size.toString()), onClick = { hiddenOpen = !hiddenOpen },
                leadingIcon = MemoryIcons.EyeOff, showChevron = false,
                trailing = { Icon(if (hiddenOpen) ShahIcons.ChevronDown else ShahIcons.ChevronEnd, null, tint = ShahTheme.colors.textSecondary) },
                modifier = Modifier.semantics { heading() },
            )
            if (hiddenOpen) m.hiddenRows.forEach { row ->
                ShahCard(Modifier.fillMaxWidth(), contentPadding = ShahSpace.md) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
                        Column(Modifier.weight(1f)) {
                            Text(patternName(row.key), style = ShahTheme.type.titleSmall, color = ShahTheme.colors.textPrimary)
                            Text(stringResource(R.string.mem_hidden_paused), style = ShahTheme.type.bodySmall, color = ShahTheme.colors.textSecondary)
                        }
                        ShahButton(stringResource(R.string.mem_show), { vm.show(row.key) }, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
                    }
                }
            }
        }
        Footer(actions.onBackup)
        Spacer(Modifier.height(ShahSpace.xl))
    }
}

@Composable
private fun Intro(m: MemoryReady) {
    val text = if (m.fewGames) pluralStringResource(R.plurals.mem_intro_few, m.patternGames, m.patternGames.toString(), io.miro.shah.core.designsystem.formatGameCount(m.neededGames))
    else pluralStringResource(R.plurals.mem_intro, m.studiedGames, m.studiedGames.toString())
    Column(verticalArrangement = Arrangement.spacedBy(ShahSpace.xs)) {
        CoachMessage(AnnotatedString(text))
        m.lastGame?.let { g ->
            val who = g.opponent?.let { ltrIsolate(it) }
            val whenText = g.endMs?.let { memoryDate(it) }.orEmpty()
            val caption = if (who != null) stringResource(R.string.mem_updated_after, whenText, who) else stringResource(R.string.mem_updated_at, whenText)
            Text(caption, style = ShahTheme.type.caption, color = ShahTheme.colors.textSecondary, modifier = Modifier.padding(start = ShahSpace.xs))
        }
    }
}

@Composable
private fun FewGames(m: MemoryReady) {
    val a11y = pluralStringResource(R.plurals.mem_few_progress_cd, m.patternGames, m.patternGames.toString(), io.miro.shah.core.designsystem.formatGameCount(m.neededGames))
    Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = a11y }, verticalArrangement = Arrangement.spacedBy(ShahSpace.xs)) {
        LinearProgressIndicator(
            progress = { (m.patternGames.toFloat() / m.neededGames).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().height(6.dp),
            color = ShahTheme.colors.primary, trackColor = ShahTheme.colors.progressTrack,
        )
        Text(stringResource(R.string.mem_few_count, m.patternGames.toString(), m.neededGames.toString()), style = ShahTheme.type.caption, color = ShahTheme.colors.textSecondary)
    }
}

@Composable
private fun DueCard(due: DueUi, onReview: () -> Unit) {
    ShahCard(Modifier.fillMaxWidth()) {
        when (due.kind) {
            DueKind.FIRST_DAY -> Text(stringResource(R.string.mem_due_first), style = ShahTheme.type.body, color = ShahTheme.colors.textSecondary)
            DueKind.NOTHING_DUE -> {
                val next = due.next
                Text(
                    if (next != null) stringResource(R.string.mem_due_none_next, nextLabel(next), next.count.toString()) else stringResource(R.string.mem_due_none),
                    style = ShahTheme.type.body, color = ShahTheme.colors.textPrimary,
                )
                Text(stringResource(R.string.mem_in_memory, formatPositionCount(due.inMemory)), style = ShahTheme.type.bodySmall, color = ShahTheme.colors.textSecondary)
            }
            DueKind.HAS_DUE -> {
                Row(horizontalArrangement = Arrangement.spacedBy(ShahSpace.lg), verticalAlignment = Alignment.CenterVertically) {
                    ProgressRing(due.reviewedToday, due.reviewedToday + due.dueToday)
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(stringResource(R.string.mem_due_today, due.dueToday.toString()), style = ShahTheme.type.titleSmall, color = ShahTheme.colors.textPrimary)
                        if (due.moreThisWeek > 0) Text(stringResource(R.string.mem_due_week, due.moreThisWeek.toString()), style = ShahTheme.type.bodySmall, color = ShahTheme.colors.textSecondary)
                        due.next?.let { Text(stringResource(R.string.mem_due_next, nextLabel(it), it.count.toString()), style = ShahTheme.type.bodySmall, color = ShahTheme.colors.textSecondary) }
                        Text(stringResource(R.string.mem_in_memory, formatPositionCount(due.inMemory)), style = ShahTheme.type.bodySmall, color = ShahTheme.colors.textSecondary)
                    }
                }
                if (due.canReview) {
                    Spacer(Modifier.height(ShahSpace.md))
                    ShahButton(stringResource(R.string.mem_review_now), onReview, variant = ButtonVariant.Secondary, size = ButtonSize.Small)
                }
            }
        }
    }
}

/** "tomorrow" or the weekday ("Tuesday"). */
@Composable
internal fun nextLabel(next: NextDue): String =
    if (next.daysAhead <= 1) stringResource(R.string.mem_tomorrow) else memoryDate(next.dateMs, "EEEE")

@Composable
private fun Footer(onBackup: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
        Icon(MemoryIcons.Lock, null, tint = ShahTheme.colors.textSecondary, modifier = Modifier.size(16.dp))
        Text(stringResource(R.string.mem_footer_local), style = ShahTheme.type.caption, color = ShahTheme.colors.textSecondary, modifier = Modifier.weight(1f))
        ShahButton(stringResource(R.string.mem_footer_backup), onBackup, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
    }
}

// ================================================================================================ Me entry (M0)

/** M0: the card on Me that opens M1. Renders nothing while loading or on error, and when there is no memory yet. */
@Composable
fun MemoryEntryCard(viewModel: MemoryViewModel, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val m = (state as? MemoryUi.Ready)?.memory ?: return
    val title = stringResource(R.string.mem_title)
    ShahCard(modifier.fillMaxWidth(), onClick = onOpen) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
            Icon(ShahIcons.CrownDots, null, tint = ShahTheme.colors.primary, modifier = Modifier.size(24.dp))
            Text(title, style = ShahTheme.type.titleSmall, color = ShahTheme.colors.textPrimary, modifier = Modifier.weight(1f).semantics { heading() })
            Icon(ShahIcons.ChevronEnd, null, tint = ShahTheme.colors.textSecondary)
        }
        Spacer(Modifier.height(ShahSpace.sm))
        val top = m.topWorking
        when {
            m.fewGames -> Text(pluralStringResource(R.plurals.mem_entry_few, m.patternGames, m.patternGames.toString(), io.miro.shah.core.designsystem.formatGameCount(m.neededGames)), style = ShahTheme.type.bodySmall, color = ShahTheme.colors.textSecondary)
            top != null -> {
                Text(stringResource(R.string.mem_entry_working, patternName(top.key)), style = ShahTheme.type.titleSmall, color = ShahTheme.colors.textPrimary)
                Spacer(Modifier.height(ShahSpace.xs))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
                    TrendChip(top.trend)
                    if (m.dueThisWeek > 0) Text(
                        pluralStringResource(R.plurals.mem_entry_due_week, m.dueThisWeek, m.dueThisWeek.toString()),
                        style = ShahTheme.type.bodySmall, color = ShahTheme.colors.textSecondary,
                    )
                }
            }
            else -> Text(stringResource(R.string.mem_nothing_working), style = ShahTheme.type.bodySmall, color = ShahTheme.colors.textSecondary)
        }
    }
}
