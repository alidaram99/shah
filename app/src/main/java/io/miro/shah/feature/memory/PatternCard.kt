package io.miro.shah.feature.memory

import androidx.compose.foundation.layout.*
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.miro.shah.R
import io.miro.shah.core.designsystem.ShahSpace
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.components.ButtonSize
import io.miro.shah.core.designsystem.components.ButtonVariant
import io.miro.shah.core.designsystem.components.ShahButton
import io.miro.shah.core.designsystem.components.ShahCard
import io.miro.shah.core.designsystem.components.ShahIconButton
import io.miro.shah.core.designsystem.components.session.PatternTrend
import io.miro.shah.core.designsystem.components.session.RepeatTimeline
import io.miro.shah.core.designsystem.components.session.TrendChip
import io.miro.shah.core.designsystem.icons.ShahIcons
import io.miro.shah.core.designsystem.ltrIsolate

/** "1.4" with a point, Western digits, isolated so it never reorders in Arabic text. */
internal fun rateText(rate: Double): String = ltrIsolate(String.format(java.util.Locale.US, "%.1f", rate))

/**
 * M1 PatternCard (08 §7): name + trend chip, the plain explanation, "was … now …", the compact timeline of the last
 * games with its counts as words, then Practise and ⋮ (Hide). One merged TalkBack node with the same actions.
 */
@Composable
fun PatternCard(
    row: PatternRow,
    twoState: Boolean,
    onOpen: () -> Unit,
    onPractise: (() -> Unit)?,
    onHide: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val name = patternName(row.key)
    val trendWord = stringResource(trendLabelRes(row.trend))
    val rates = if (row.showRates) stringResource(R.string.mem_rate_line, rateText(row.previousRate), rateText(row.recentRate)) else null
    val counts = countsLine(row, twoState)
    val games = row.timeline.size
    val a11y = buildString {
        append(name).append(". ").append(trendWord).append(". ")
        rates?.let { append(it).append(". ") }
        if (row.tracked) append(stringResource(R.string.mem_timeline_cd, games.toString(), counts)).append(". ")
        append(stringResource(R.string.mem_button))
    }
    val practiseLabel = stringResource(R.string.mem_practise)
    val hideLabel = stringResource(R.string.mem_hide)
    ShahCard(
        modifier.fillMaxWidth().semantics(mergeDescendants = true) {
            contentDescription = a11y
            customActions = listOfNotNull(
                onPractise?.let { CustomAccessibilityAction(practiseLabel) { it(); true } },
                CustomAccessibilityAction(hideLabel) { onHide(); true },
            )
        },
        onClick = onOpen,
    ) {
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
            Text(name, style = ShahTheme.type.titleSmall, color = ShahTheme.colors.textPrimary, modifier = Modifier.weight(1f))
            TrendChip(row.trend)
        }
        Spacer(Modifier.height(ShahSpace.xs))
        Text(patternExplanation(row.key), style = ShahTheme.type.bodySmall, color = ShahTheme.colors.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (rates != null) {
            Spacer(Modifier.height(ShahSpace.sm))
            Text(rates, style = ShahTheme.type.bodySmall, color = ShahTheme.colors.textPrimary)
        }
        Spacer(Modifier.height(ShahSpace.md))
        if (row.tracked) {
            Text(stringResource(R.string.mem_last_games, games.toString()), style = ShahTheme.type.caption, color = ShahTheme.colors.textSecondary)
            Spacer(Modifier.height(ShahSpace.xs))
            RepeatTimeline(row.timeline)
            Spacer(Modifier.height(ShahSpace.xs))
            Text(counts, style = ShahTheme.type.bodySmall, color = ShahTheme.colors.textSecondary)
        } else {
            Text(stringResource(R.string.mem_not_tracked), style = ShahTheme.type.bodySmall, color = ShahTheme.colors.textSecondary)
        }
        Spacer(Modifier.height(ShahSpace.sm))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            if (onPractise != null) ShahButton(practiseLabel, onPractise, variant = ButtonVariant.Secondary, size = ButtonSize.Small) else Spacer(Modifier.width(1.dp))
            PatternMenu(onHide)
        }
    }
}

/** ⋮ with "Hide this pattern" (the "Not right?" item belongs to M3's later slice, P1-4). */
@Composable
internal fun PatternMenu(onHide: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        ShahIconButton(ShahIcons.MoreVert, stringResource(R.string.mem_more), { open = true })
        DropdownMenu(open, { open = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.mem_hide)) },
                leadingIcon = { Icon(io.miro.shah.ui.common.MemoryIcons.EyeOff, null, modifier = Modifier.size(20.dp)) },
                onClick = { open = false; onHide() },
            )
        }
    }
}

internal fun trendLabelRes(t: PatternTrend): Int = when (t) {
    PatternTrend.Improving -> R.string.mem_trend_improving
    PatternTrend.Steady -> R.string.mem_trend_steady
    PatternTrend.Attention -> R.string.mem_trend_attention
    PatternTrend.CameBack -> R.string.mem_trend_came_back
    PatternTrend.TooEarly -> R.string.mem_trend_too_early
    PatternTrend.Mastered -> R.string.mem_trend_mastered
}

/** "Repeated 2 · Avoided 6 · Didn't come up 2" (or the two-state words). Always text, never just the dots. */
@Composable
internal fun countsLine(row: PatternRow, twoState: Boolean): String =
    if (twoState) stringResource(R.string.mem_counts_two, row.repeated.toString(), (row.avoided + row.notSeen).toString())
    else stringResource(R.string.mem_counts_three, row.repeated.toString(), row.avoided.toString(), row.notSeen.toString())
