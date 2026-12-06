package io.miro.shah.feature.session

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import io.miro.shah.R
import io.miro.shah.core.data.learning.DailySession
import io.miro.shah.core.designsystem.ShahLayout
import io.miro.shah.core.designsystem.ShahSpace
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.components.ButtonVariant
import io.miro.shah.core.designsystem.components.ShahButton
import io.miro.shah.core.designsystem.components.ShahIconButton
import io.miro.shah.core.designsystem.components.ShahModalBottomSheet
import io.miro.shah.core.designsystem.components.ShahSheetContent
import io.miro.shah.core.designsystem.components.session.SessionProgress
import io.miro.shah.core.designsystem.components.session.SessionSegment
import io.miro.shah.core.designsystem.components.session.SessionSegmentState
import io.miro.shah.core.designsystem.components.session.StepHeader
import io.miro.shah.core.designsystem.icons.ShahIcons
import io.miro.shah.feature.today.tr

/** One ⋮ menu entry. */
data class StepMenuItem(val label: String, val onClick: () -> Unit)

/**
 * The shared frame of S1–S4 (02 §0): StepHeader (✕ · title · ⓘ ⋮) with the 4-segment SessionProgressBar, scrollable
 * content, and a bottom action area. ✕ and system back save nothing extra (progress is saved as he goes) and return.
 */
@Composable
fun StepFrame(
    step: StepKind,
    session: DailySession?,
    fraction: Float,
    whyText: String,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    menu: List<StepMenuItem> = emptyList(),
    actions: (@Composable ColumnScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = ShahTheme.colors
    var info by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    BackHandler(onBack = onClose)
    val label = stepLabel(step)
    val progress = session?.let { s ->
        SessionProgress(StepFlow.segments(s, step, fraction).map { (kind, f) ->
            when (kind) {
                SegmentKind.DONE -> SessionSegment(SessionSegmentState.Done, 1f)
                SegmentKind.CURRENT -> SessionSegment(SessionSegmentState.InProgress, f)
                SegmentKind.UPCOMING -> SessionSegment(SessionSegmentState.Upcoming)
                SegmentKind.EMPTY -> SessionSegment(SessionSegmentState.Skipped)
            }
        })
    }
    Column(modifier.fillMaxSize().background(c.bg)) {
        StepHeader(
            title = tr(R.string.session_step_title, label, step.number, StepKind.COUNT),
            onClose = onClose,
            onInfo = { info = true },
            titleContentDescription = tr(R.string.session_step_title_a11y, label, step.number, StepKind.COUNT),
            progress = progress,
            trailingActions = if (menu.isEmpty()) null else ({ OverflowMenu(menu, menuOpen, { menuOpen = it }) }),
        )
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = ShahLayout.screenPadding, vertical = ShahSpace.md),
            verticalArrangement = Arrangement.spacedBy(ShahLayout.itemGap),
            content = content,
        )
        if (actions != null) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = ShahLayout.screenPadding, vertical = ShahSpace.md),
                verticalArrangement = Arrangement.spacedBy(ShahSpace.sm),
                content = actions,
            )
        }
    }
    if (info) {
        ShahModalBottomSheet(onDismissRequest = { info = false }) {
            ShahSheetContent(
                title = tr(R.string.session_sheet_title_short, step.number, label),
                actions = { ShahButton(tr(R.string.session_close), { info = false }, variant = ButtonVariant.Secondary, fullWidth = true) },
            ) { Text(whyText, style = ShahTheme.type.body, color = c.textPrimary) }
        }
    }
}

@Composable
private fun RowScope.OverflowMenu(items: List<StepMenuItem>, open: Boolean, setOpen: (Boolean) -> Unit) {
    Box {
        ShahIconButton(ShahIcons.MoreVert, tr(R.string.session_more_options), { setOpen(true) })
        DropdownMenu(open, { setOpen(false) }) {
            items.forEach { item ->
                DropdownMenuItem(text = { Text(item.label) }, onClick = { setOpen(false); item.onClick() })
            }
        }
    }
}

/** The action row of a step (primary at the inline-end, secondary/ghost at the start). */
@Composable
fun StepActionRow(
    primary: String?,
    onPrimary: () -> Unit,
    secondary: String? = null,
    onSecondary: () -> Unit = {},
    secondaryVariant: ButtonVariant = ButtonVariant.Ghost,
    primaryVariant: ButtonVariant = ButtonVariant.Primary,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm), verticalAlignment = Alignment.CenterVertically) {
        if (secondary != null) ShahButton(secondary, onSecondary, Modifier.weight(1f), variant = secondaryVariant)
        if (primary != null) ShahButton(primary, onPrimary, Modifier.weight(1f), variant = primaryVariant)
    }
}

/** Label of a [NextTarget] button: «التالي: تعلّم» / «أنهِ الجلسة». */
@Composable
fun nextLabel(target: NextTarget?): String = when (target) {
    is NextTarget.Step -> tr(R.string.session_next_step, stepLabel(target.kind))
    NextTarget.Recap -> tr(R.string.session_finish)
    NextTarget.Today, null -> tr(R.string.session_back_today)
}

/** Why-this text of a step for the ⓘ sheet. */
@Composable
fun whyText(step: StepKind): String = tr(R.string.session_why_prefix, tr(when (step) {
    StepKind.FIX -> R.string.session_why_fix
    StepKind.LEARN -> R.string.session_meta_learn
    StepKind.REVIEW -> R.string.session_why_review
    StepKind.PLAY -> R.string.session_why_play
}))
