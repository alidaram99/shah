package io.miro.shah.core.designsystem.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.miro.shah.core.designsystem.BadgeTokens
import io.miro.shah.core.designsystem.MoveQuality
import io.miro.shah.core.designsystem.R
import io.miro.shah.core.designsystem.ShahDuration
import io.miro.shah.core.designsystem.ShahLayout
import io.miro.shah.core.designsystem.ShahShape
import io.miro.shah.core.designsystem.ShahSpace
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.board.MoveQualityBadge
import io.miro.shah.core.designsystem.icons.ShahIcons
import io.miro.shah.core.designsystem.label
import io.miro.shah.core.designsystem.ltrIsolate

/** One ply in a move list. [ply] is 1-based (1 = White's first move). */
@Immutable
data class MoveItem(val ply: Int, val san: String, val quality: MoveQuality? = null) {
    val isWhite: Boolean get() = ply % 2 == 1
    val moveNumber: Int get() = (ply + 1) / 2
}

/**
 * Move strip (Play, Review): one horizontal line, 44dp, `surfaceSunken`. Move numbers only before
 * White's move; mini badge (14dp) before SAN for !!, !, ?!, ?, ??, miss (others only on the current
 * move). Current move = `primaryContainer` pill, kept centred. Direction follows READING direction
 * (LazyRow mirrors in RTL); each SAN is LTR-isolated so "Nxe5+" never reorders.
 *
 * States: [loading] (3 skeleton pills), empty ("No moves yet"), analysing (badges fade in as
 * [MoveItem.quality] arrives — the colour animates at `short`).
 */
@Composable
fun MoveStrip(
    moves: List<MoveItem>,
    currentPly: Int,
    onSelectPly: (Int) -> Unit,
    modifier: Modifier = Modifier,
    loading: Boolean = false,
) {
    val c = ShahTheme.colors
    val listState = rememberLazyListState()
    Box(modifier.fillMaxWidth().height(ShahLayout.moveStrip).background(c.surfaceSunken), contentAlignment = Alignment.CenterStart) {
        when {
            loading -> Row(Modifier.padding(horizontal = ShahSpace.md), horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
                repeat(3) { SkeletonBlock(56.dp, 24.dp, shape = ShahShape.chip) }
            }
            moves.isEmpty() -> Text(
                stringResource(R.string.moves_empty), style = ShahTheme.type.bodySmall, color = c.textSecondary,
                modifier = Modifier.padding(horizontal = ShahSpace.lg),
            )
            else -> {
                LaunchedEffect(currentPly, moves.size) {
                    val index = (currentPly - 1).coerceIn(0, moves.lastIndex)
                    val info = listState.layoutInfo
                    val viewport = info.viewportEndOffset - info.viewportStartOffset
                    val item = info.visibleItemsInfo.firstOrNull { it.index == index }
                    val itemSize = item?.size ?: 64
                    listState.animateScrollToItem(index, -(viewport / 2 - itemSize / 2).coerceAtLeast(0))
                }
                LazyRow(
                    state = listState,
                    contentPadding = PaddingValues(horizontal = ShahSpace.sm),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxHeight(),
                ) {
                    itemsIndexed(moves, key = { _, m -> m.ply }) { _, m ->
                        MoveStripItem(m, current = m.ply == currentPly, onClick = { onSelectPly(m.ply) })
                    }
                }
            }
        }
    }
}

@Composable
private fun MoveStripItem(m: MoveItem, current: Boolean, onClick: () -> Unit) {
    val c = ShahTheme.colors
    val bg by animateColorAsState(if (current) c.primaryContainer else c.surfaceSunken, tween(ShahDuration.short), label = "movePill")
    val showBadge = m.quality != null && (m.quality.showInStrip || current)
    val qualityName = m.quality?.label()
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (m.isWhite) {
            Text(
                ltrIsolate("${m.moveNumber}."), style = ShahTheme.type.caption.copy(fontFamily = ShahTheme.type.notation.fontFamily),
                color = c.textSecondary, maxLines = 1, softWrap = false,
                modifier = Modifier.padding(start = ShahSpace.sm, end = ShahSpace.xxs),
            )
        }
        Row(
            Modifier
                .height(32.dp)
                .clip(ShahShape.chip)
                .background(bg)
                .clickable(role = Role.Button, onClick = onClick)
                .semantics(mergeDescendants = true) {
                    selected = current
                    contentDescription = buildString {
                        append(m.moveNumber); append(if (m.isWhite) ". " else "… "); append(m.san)
                        if (qualityName != null) { append(", "); append(qualityName) }
                    }
                }
                .padding(horizontal = ShahSpace.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(ShahSpace.xs),
        ) {
            if (showBadge) MoveQualityBadge(m.quality!!, size = BadgeTokens.miniSize)
            Text(ltrIsolate(m.san), style = ShahTheme.type.notation, color = if (current) c.onPrimaryContainer else c.textPrimary, maxLines = 1, softWrap = false)
        }
    }
}

/** A one-level variation shown under its parent row in the move table. */
@Immutable
data class MoveVariation(val afterPly: Int, val text: String)

/**
 * Move table (Review › "All moves" sheet): rows `n. | White | Black`, 40dp each; tap a cell to jump.
 * The current cell gets `primaryContainer`. A variation is one indented line (16dp, `bodySmall`,
 * `textSecondary`) with ✕ to collapse. Never deeper than one level on phones.
 */
@Composable
fun MoveTable(
    moves: List<MoveItem>,
    currentPly: Int,
    onSelectPly: (Int) -> Unit,
    modifier: Modifier = Modifier,
    variation: MoveVariation? = null,
    onCloseVariation: (() -> Unit)? = null,
) {
    val c = ShahTheme.colors
    if (moves.isEmpty()) {
        Text(stringResource(R.string.moves_empty), style = ShahTheme.type.bodySmall, color = c.textSecondary, modifier = modifier.padding(ShahSpace.lg))
        return
    }
    Column(modifier.fillMaxWidth()) {
        val rows = moves.groupBy { it.moveNumber }
        for ((n, pair) in rows) {
            Row(Modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(ltrIsolate("$n."), style = ShahTheme.type.notation, color = c.textSecondary, modifier = Modifier.width(48.dp).padding(start = ShahSpace.lg))
                for (isWhite in listOf(true, false)) {
                    val m = pair.firstOrNull { it.isWhite == isWhite }
                    Box(Modifier.weight(1f).fillMaxHeight().padding(2.dp)) {
                        if (m != null) {
                            val current = m.ply == currentPly
                            Row(
                                Modifier
                                    .fillMaxHeight()
                                    .clip(ShahShape.moveChip)
                                    .background(if (current) c.primaryContainer else androidx.compose.ui.graphics.Color.Transparent)
                                    .clickable(role = Role.Button) { onSelectPly(m.ply) }
                                    .semantics { selected = current }
                                    .padding(horizontal = ShahSpace.sm),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(ShahSpace.xs),
                            ) {
                                Text(ltrIsolate(m.san), style = ShahTheme.type.notation, color = if (current) c.onPrimaryContainer else c.textPrimary)
                                if (m.quality != null) MoveQualityBadge(m.quality, size = BadgeTokens.miniSize)
                            }
                        }
                    }
                }
            }
            if (variation != null && pair.any { it.ply == variation.afterPly }) {
                Row(Modifier.fillMaxWidth().padding(start = ShahSpace.lg + 48.dp - ShahSpace.lg), verticalAlignment = Alignment.CenterVertically) {
                    Text(ltrIsolate(variation.text), style = ShahTheme.type.bodySmall, color = c.textSecondary, modifier = Modifier.weight(1f))
                    if (onCloseVariation != null) ShahIconButton(ShahIcons.Close, stringResource(R.string.action_close), onCloseVariation, tint = c.textSecondary)
                }
            }
        }
    }
}

/** "Variation" chip + "Back to game" shown above the strip when off the main line. */
@Composable
fun VariationBar(onBackToGame: () -> Unit, modifier: Modifier = Modifier) {
    val c = ShahTheme.colors
    Row(modifier.fillMaxWidth().padding(horizontal = ShahSpace.md), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.clip(ShahShape.chip).background(c.warningContainer).padding(horizontal = ShahSpace.md, vertical = ShahSpace.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(ShahIcons.KeyMoment, contentDescription = null, tint = c.onWarningContainer, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(ShahSpace.xs))
            Text(stringResource(R.string.moves_variation), style = ShahTheme.type.labelSmall, color = c.onWarningContainer)
        }
        Spacer(Modifier.weight(1f))
        ShahButton(stringResource(R.string.moves_back_to_game), onBackToGame, variant = ButtonVariant.Ghost, size = ButtonSize.Small, icon = ShahIcons.Takeback)
    }
}
