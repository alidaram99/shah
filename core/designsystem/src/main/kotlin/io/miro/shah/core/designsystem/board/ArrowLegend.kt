package io.miro.shah.core.designsystem.board

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.miro.shah.core.designsystem.ArrowGeometry
import io.miro.shah.core.designsystem.ArrowKind
import io.miro.shah.core.designsystem.ShahLayout
import io.miro.shah.core.designsystem.ShahSpace
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.labelRes

/**
 * Arrow legend shown directly under the board when 2 or more distinct arrow kinds are visible
 * (BOARD.md §4). Renders up to 3 items: a 16×4dp swatch (solid for best/played/idea, two 6dp dashes
 * for threat) plus the `arrow_*` label in `labelSmall` / `textSecondary`, spaced by [ShahSpace.lg].
 */
@Composable
fun ArrowLegend(
    kinds: List<ArrowKind>,
    modifier: Modifier = Modifier,
    /** Fewest kinds worth a legend (2 by default; Review passes 1 so a lone opponent arrow is named, R17). */
    minItems: Int = 2,
) {
    val items = kinds.filter { it.labelRes != null }.distinct().take(ArrowGeometry.maxVisible)
    if (items.size < minItems.coerceAtLeast(1)) return
    val c = ShahTheme.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(32.dp)
            .padding(horizontal = ShahLayout.screenPadding),
        horizontalArrangement = Arrangement.spacedBy(ShahSpace.lg),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (kind in items) {
            val labelRes = kind.labelRes ?: continue
            Row(
                modifier = Modifier.semantics(mergeDescendants = true) {},
                horizontalArrangement = Arrangement.spacedBy(ShahSpace.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ArrowSwatch(kind)
                Text(
                    text = stringResource(labelRes),
                    style = ShahTheme.type.labelSmall,
                    color = c.textSecondary,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun ArrowSwatch(kind: ArrowKind) {
    Canvas(Modifier.size(width = 16.dp, height = 4.dp)) {
        val radius = CornerRadius(1.dp.toPx())
        if (kind.dashed) {
            val dashW = 6.dp.toPx()
            drawRoundRect(kind.color, Offset.Zero, Size(dashW, size.height), radius)
            drawRoundRect(kind.color, Offset(size.width - dashW, 0f), Size(dashW, size.height), radius)
        } else {
            drawRoundRect(kind.color, Offset.Zero, size, radius)
        }
    }
}
