package io.miro.shah.feature.memory

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.miro.shah.core.designsystem.ShahLayout
import io.miro.shah.core.designsystem.ShahTheme

/** Where each point of a series lands in a box: x in 0..1 along reading direction (newest at the end), y in 0..1 from the top. */
internal fun sparklinePoints(values: List<Int>, rtl: Boolean): List<Pair<Float, Float>> {
    if (values.isEmpty()) return emptyList()
    val max = values.max().coerceAtLeast(1)
    return values.mapIndexed { i, v ->
        val t = if (values.size == 1) 0.5f else i.toFloat() / values.lastIndex
        (if (rtl) 1f - t else t) to (1f - v.toFloat() / max)
    }
}

/**
 * A minimal sparkline (design-system `Sparkline` is not built yet, see NOTES-ds-v02 §5.4): one line, oldest → newest in
 * reading direction (so the newest point is at the left in Arabic), a baseline, and a dot on the newest value. Colours are
 * the existing tokens; [description] is what TalkBack reads (the picture carries no information of its own).
 */
@Composable
fun Sparkline(values: List<Int>, description: String, modifier: Modifier = Modifier, height: Dp = ShahLayout.sparklineHeightDetail) {
    val line = ShahTheme.colors.primary
    val base = ShahTheme.colors.outline
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Canvas(modifier.fillMaxWidth().height(height).semantics { contentDescription = description }) {
        val pad = 6.dp.toPx()
        val w = size.width - 2 * pad
        val h = size.height - 2 * pad
        drawLine(base, Offset(pad, size.height - pad), Offset(size.width - pad, size.height - pad), 1.dp.toPx())
        val points = sparklinePoints(values, rtl).map { (x, y) -> Offset(pad + x * w, pad + y * h) }
        if (points.size >= 2) {
            val path = Path().apply { moveTo(points.first().x, points.first().y); points.drop(1).forEach { lineTo(it.x, it.y) } }
            drawPath(path, line, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        points.lastOrNull()?.let { drawCircle(line, 3.5.dp.toPx(), it) }
    }
}
