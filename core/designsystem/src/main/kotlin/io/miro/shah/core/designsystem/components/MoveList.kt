package io.miro.shah.core.designsystem.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.first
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

/** One node projected into the shared branch-aware move list. */
@Immutable
data class VariationMoveItem(
    val id: Int,
    val ply: Int,
    val san: String,
    val quality: MoveQuality? = null,
    /** White's point of view, formatted by the caller (for example "+1.2" or "M3"). */
    val evaluation: String? = null,
    val pending: Boolean = false,
    val passed: Boolean = false,
    val depth: Int = 0,
    val branch: Boolean = false,
    val current: Boolean = false,
    val pendingLabel: String = "…",
    val passedLabel: String = "↷",
)

/**
 * Shared move-list rendering for Review and lesson exploration. Rows are indented by tree depth, so sibling
 * alternatives stay visible below the same parent. SAN is isolated for RTL, while the status badge and evaluation
 * remain attached to the exact move that produced them.
 */
@Composable
fun VariationMoveList(
    moves: List<VariationMoveItem>,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = ShahTheme.colors
    val listState = rememberLazyListState()
    val current = moves.indexOfFirst { it.current }
    val currentId = moves.getOrNull(current)?.id
    LaunchedEffect(currentId, current) {
        if (current >= 0) {
            val layout = listState.layoutInfo
            val item = layout.visibleItemsInfo.firstOrNull { it.key == currentId }
            if (item == null || item.offset < layout.viewportStartOffset ||
                item.offset + item.size > layout.viewportEndOffset
            ) listState.scrollToItem(current)
        }
    }
    LazyColumn(
        modifier.fillMaxWidth().heightIn(max = 144.dp).background(c.surfaceSunken),
        state = listState,
    ) {
        items(moves, key = { it.id }) { m ->
            val qualityName = m.quality?.label()
            val moveNumber = (m.ply + 1) / 2
            val movePrefix = if (m.ply % 2 == 1) "$moveNumber." else "$moveNumber…"
            val bg by animateColorAsState(
                if (m.current) c.primaryContainer else Color.Transparent,
                tween(ShahDuration.short),
                label = "variationMove",
            )
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .padding(start = ShahSpace.sm * m.depth.coerceAtMost(4), end = ShahSpace.xs)
                    .clip(ShahShape.moveChip)
                    .background(bg)
                    .clickable(role = Role.Button) { onSelect(m.id) }
                    .semantics(mergeDescendants = true) {
                        selected = m.current
                        contentDescription = buildString {
                            append(movePrefix); append(" "); append(m.san)
                            qualityName?.let { append(", "); append(it) }
                            m.evaluation?.let { append(", "); append(it) }
                            if (m.pending) append(", "); if (m.pending) append(m.pendingLabel)
                            if (m.passed) append(", "); if (m.passed) append(m.passedLabel)
                        }
                    }
                    .padding(horizontal = ShahSpace.sm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(ShahSpace.xs),
            ) {
                Text(if (m.branch) "↳" else "", style = ShahTheme.type.caption, color = c.textSecondary)
                Text(ltrIsolate(movePrefix), style = ShahTheme.type.caption, color = c.textSecondary, maxLines = 1)
                Text(ltrIsolate(m.san), style = ShahTheme.type.notation, color = if (m.current) c.onPrimaryContainer else c.textPrimary, maxLines = 1)
                m.quality?.let { MoveQualityBadge(it, size = BadgeTokens.miniSize) }
                m.evaluation?.let { Text(ltrIsolate(it), style = ShahTheme.type.caption, color = c.textSecondary, maxLines = 1) }
                val status = listOfNotNull(m.pendingLabel.takeIf { m.pending }, m.passedLabel.takeIf { m.passed })
                if (status.isNotEmpty()) Text(
                    status.joinToString(" · "), Modifier.weight(1f, fill = false),
                    style = ShahTheme.type.caption, color = if (m.passed) c.warning else c.textSecondary,
                )
            }
        }
    }
}

/**
 * Computes the `LazyRow` scroll offset (in pixels) that centres an item of [itemWidthPx] inside a
 * viewport of [viewportWidthPx] (respecting [beforeContentPaddingPx]). Works identically in LTR
 * and RTL because `LazyRow` interprets `scrollOffset` relative to its layout start edge.
 */
internal fun centeredScrollOffset(
    viewportWidthPx: Int,
    itemWidthPx: Int,
    beforeContentPaddingPx: Int = 0,
): Int {
    if (viewportWidthPx <= 0) return 0
    val clampedItem = itemWidthPx.coerceIn(0, viewportWidthPx)
    return -((viewportWidthPx - clampedItem) / 2 - beforeContentPaddingPx).coerceAtLeast(0)
}

/**
 * Move strip (Play, Review): one horizontal line, 44dp, `surfaceSunken`. Move numbers only before
 * White's move; mini badge (16dp; 18dp for star/diamond) AFTER SAN (`[number] SAN [badge]`) for
 * !!, !, ?!, ?, ??, miss (others only on the current move). Current move = `primaryContainer` pill,
 * kept centred. Direction follows READING direction (LazyRow mirrors in RTL); each SAN is
 * LTR-isolated so "Nxe5+" never reorders.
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
    val density = LocalDensity.current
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
                    // Items may start at any ply (a variation strip): scroll to the item of [currentPly], else the nearest end.
                    val index = moves.indexOfFirst { it.ply == currentPly }.takeIf { it >= 0 } ?: (currentPly - moves.first().ply).coerceIn(0, moves.lastIndex)
                    val viewportWidth = snapshotFlow { listState.layoutInfo.viewportSize.width }
                        .first { it > 0 }
                    val info = listState.layoutInfo
                    val visible = info.visibleItemsInfo.firstOrNull { it.index == index }
                    if (visible != null) {
                        listState.animateScrollToItem(
                            index,
                            centeredScrollOffset(viewportWidth, visible.size, info.beforeContentPadding),
                        )
                    } else {
                        val estimatedPx = with(density) { 64.dp.roundToPx() }
                        listState.animateScrollToItem(
                            index,
                            centeredScrollOffset(viewportWidth, estimatedPx, info.beforeContentPadding),
                        )
                        val settled = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }
                        if (settled != null && settled.size != estimatedPx) {
                            val settledInfo = listState.layoutInfo
                            listState.animateScrollToItem(
                                index,
                                centeredScrollOffset(
                                    settledInfo.viewportSize.width,
                                    settled.size,
                                    settledInfo.beforeContentPadding,
                                ),
                            )
                        }
                    }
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
            Text(ltrIsolate(m.san), style = ShahTheme.type.notation, color = if (current) c.onPrimaryContainer else c.textPrimary, maxLines = 1, softWrap = false)
            if (showBadge) MoveQualityBadge(m.quality!!, size = BadgeTokens.miniSize)
        }
    }
}

/** A one-level variation shown under its parent row in the move table. */
@Immutable
data class MoveVariation(val afterPly: Int, val text: String)

/** Splits a variation string ("7… Qg5 8. Nxf7 Qxg2") into individual notation tokens. */
fun variationTokens(text: String): List<String> =
    text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }

/**
 * Formats a variation string by wrapping EACH token in its own LTR isolate so the line follows
 * reading direction (RTL in Arabic, LTR in English) while keeping each move number and SAN intact.
 * When [rtl] is true, prepends RLM (`‏`) so plain paragraph direction stays RTL.
 */
fun formatVariationLine(text: String, rtl: Boolean = false): String {
    val tokens = variationTokens(text)
    if (tokens.isEmpty()) return ""
    val joined = tokens.joinToString(" ") { ltrIsolate(it) }
    return if (rtl) "‏$joined" else joined
}

/**
 * Renders a variation line as a reading-direction `FlowRow` of individually LTR-isolated notation
 * tokens (DESIGN-SYSTEM §8.6 / §10: timelines follow reading order in Arabic RTL and English LTR).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VariationLine(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = ShahTheme.type.bodySmall,
    color: Color = ShahTheme.colors.textSecondary,
) {
    val tokens = variationTokens(text)
    val tokenStyle = style.copy(
        fontFamily = ShahTheme.type.notation.fontFamily,
        fontFeatureSettings = "tnum",
    )
    FlowRow(
        modifier = modifier.semantics(mergeDescendants = true) { contentDescription = text },
        horizontalArrangement = Arrangement.spacedBy(ShahSpace.xs),
        verticalArrangement = Arrangement.Center,
    ) {
        for (tok in tokens) {
            Text(ltrIsolate(tok), style = tokenStyle, color = color, maxLines = 1, softWrap = false)
        }
    }
}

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
                    VariationLine(variation.text, Modifier.weight(1f))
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
