package io.miro.shah.feature.review

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.miro.shah.R
import io.miro.shah.core.designsystem.MoveQuality
import io.miro.shah.core.designsystem.ShahSpace
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.components.ButtonSize
import io.miro.shah.core.designsystem.components.ButtonVariant
import io.miro.shah.core.designsystem.components.MoveChip
import io.miro.shah.core.designsystem.components.ShahButton
import io.miro.shah.core.designsystem.components.ShahCard
import io.miro.shah.core.designsystem.components.SkeletonBlock
import io.miro.shah.core.designsystem.components.session.RepeatOutcome
import io.miro.shah.core.designsystem.components.session.RepeatTimelineRow
import io.miro.shah.core.designsystem.icons.ShahIcons
import io.miro.shah.core.designsystem.ltrIsolate
import io.miro.shah.feature.memory.outcomeWord
import io.miro.shah.feature.memory.patternName

/**
 * D1 "Did it repeat?" on the Review Summary, right under the coach summary. Absent when there is nothing to say.
 * A row tap opens the Moves tab at that ply ([onOpenAt]); the Summary's own "Start review" stays the only primary.
 */
@Composable
fun RepeatCardSection(vm: RepeatCardViewModel, game: ReviewGame, analysing: Boolean, onOpenAt: (Int) -> Unit, modifier: Modifier = Modifier) {
    val load by vm.load.collectAsStateWithLifecycle()
    val ui = remember(load, analysing) { RepeatCardMapper.map(load, analysing) }
    RepeatCardContent(ui, game, onOpenAt, vm::retry, modifier)
}

@Composable
internal fun RepeatCardContent(ui: RepeatCardUi, game: ReviewGame?, onOpenAt: (Int) -> Unit, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    when (ui) {
        RepeatCardUi.Absent, RepeatCardUi.Loading -> Unit
        RepeatCardUi.Checking -> CardFrame(modifier, sub = stringResource(R.string.mem_repeat_checking)) {
            repeat(2) { SkeletonBlock(width = 400.dp, height = 44.dp, modifier = Modifier.fillMaxWidth()) }
        }
        RepeatCardUi.Error -> CardFrame(modifier, sub = null) {
            Text(stringResource(R.string.mem_repeat_error), style = ShahTheme.type.body, color = ShahTheme.colors.textPrimary)
            ShahButton(stringResource(R.string.mem_try_again), onRetry, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
        }
        is RepeatCardUi.NeedMoreGames -> CardFrame(modifier, sub = null) {
            Text(stringResource(R.string.mem_repeat_need_more, ui.have.toString(), io.miro.shah.core.designsystem.formatGameCount(ui.need)), style = ShahTheme.type.body, color = ShahTheme.colors.textSecondary)
        }
        is RepeatCardUi.Ready -> ReadyCard(ui, game, onOpenAt, modifier)
    }
}

@Composable
private fun ReadyCard(ui: RepeatCardUi.Ready, game: ReviewGame?, onOpenAt: (Int) -> Unit, modifier: Modifier) {
    var all by rememberSaveable { mutableStateOf(false) }
    val rows = if (all) ui.rows else ui.visible
    CardFrame(modifier, sub = stringResource(R.string.mem_repeat_sub)) {
        rows.forEach { r -> RowItem(r, ui.twoStateFallback, game, onOpenAt) }
        if (ui.more > 0 && !all) ShahButton(stringResource(R.string.mem_show_all_n, ui.rows.size.toString()), { all = true }, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
        ui.streak?.let {
            Text(pluralStringResource(R.plurals.mem_repeat_streak, it.games, it.games.toString(), patternName(it.pattern)), style = ShahTheme.type.bodySmall, color = ShahTheme.colors.textPrimary)
        }
        when {
            ui.anyRepeated -> Text(stringResource(R.string.mem_repeat_followup), style = ShahTheme.type.caption, color = ShahTheme.colors.textSecondary)
            ui.clean -> Text(stringResource(R.string.mem_repeat_clean), style = ShahTheme.type.caption, color = ShahTheme.colors.textSecondary)
        }
        if (ui.tooShort) Text(stringResource(R.string.mem_repeat_short), style = ShahTheme.type.caption, color = ShahTheme.colors.textSecondary)
    }
}

@Composable
private fun RowItem(r: RepeatRowUi, twoState: Boolean, game: ReviewGame?, onOpenAt: (Int) -> Unit) {
    val ply = r.ply
    val san = ply?.let { game?.plies?.getOrNull(it - 1)?.san }
    val moveNo = ply?.let { (it + 1) / 2 }
    val repeated = r.outcome == RepeatOutcome.Repeated || r.outcome == RepeatOutcome.Mixed
    val detail: String? = when {
        r.outcome == RepeatOutcome.Mixed -> stringResource(R.string.mem_repeat_mixed, r.repeatedCount.toString(), r.avoidedCount.toString())
        repeated && r.repeatedCount >= 2 -> pluralStringResource(R.plurals.mem_repeat_times, r.repeatedCount, r.repeatedCount.toString(), moveNo?.toString() ?: "")
        repeated && moveNo != null -> stringResource(R.string.mem_repeat_move, moveNo.toString())
        r.outcome == RepeatOutcome.Avoided -> pluralStringResource(R.plurals.mem_repeat_handled, r.avoidedCount.coerceAtLeast(1), r.avoidedCount.coerceAtLeast(1).toString())
        else -> null
    }
    val open: (() -> Unit)? = if (r.tappable && ply != null) ({ onOpenAt(ply) }) else null
    RepeatTimelineRow(
        outcome = r.outcome, title = patternName(r.pattern), statusLabel = outcomeWord(r.outcome, twoState),
        detail = detail, onClick = open,
        leadingDetailSlot = if (repeated && san != null && open != null) ({ MoveChip(san, onClick = open, quality = MoveQuality.Mistake) }) else null,
    )
}

@Composable
private fun CardFrame(modifier: Modifier, sub: String?, content: @Composable ColumnScope.() -> Unit) {
    ShahCard(modifier.fillMaxWidth()) {
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
            Icon(ShahIcons.KeyMoment, null, tint = ShahTheme.colors.primary, modifier = Modifier.size(20.dp))
            Text(stringResource(R.string.mem_repeat_title), style = ShahTheme.type.title, color = ShahTheme.colors.textPrimary, modifier = Modifier.semantics { heading() })
        }
        if (sub != null) Text(sub, style = ShahTheme.type.caption, color = ShahTheme.colors.textSecondary)
        Spacer(Modifier.height(ShahSpace.sm))
        Column(verticalArrangement = Arrangement.spacedBy(ShahSpace.xs), content = content)
    }
}
