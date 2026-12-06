package io.miro.shah.feature.review

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Transport and game-action glyphs the design system does not draw yet, on its 24dp grid with 2dp round strokes
 * (DESIGN-SYSTEM §6). Directional ones auto-mirror in RTL.
 */
internal object FeatureIcons {
    private fun stroke(name: String, autoMirror: Boolean = false, block: PathBuilder.() -> Unit): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f, autoMirror = autoMirror).path(
            stroke = SolidColor(Color.Black), strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round, pathBuilder = block,
        ).build()

    /** ⏮ (to the start of the game). */
    val SkipStart: ImageVector by lazy {
        stroke("skip_start", autoMirror = true) { moveTo(6f, 6f); lineTo(6f, 18f); moveTo(17f, 6f); lineTo(11f, 12f); lineTo(17f, 18f) }
    }

    /** ⏭ (to the end of the game). */
    val SkipEnd: ImageVector by lazy {
        stroke("skip_end", autoMirror = true) { moveTo(18f, 6f); lineTo(18f, 18f); moveTo(7f, 6f); lineTo(13f, 12f); lineTo(7f, 18f) }
    }

    /** Resign flag (never mirrored). */
    val Flag: ImageVector by lazy {
        stroke("flag") { moveTo(6f, 21f); lineTo(6f, 4f); lineTo(17f, 4f); lineTo(15f, 8f); lineTo(17f, 12f); lineTo(6f, 12f) }
    }

    /** Draw offer ("½"). */
    val Handshake: ImageVector by lazy {
        stroke("draw") { moveTo(5f, 19f); lineTo(19f, 5f); moveTo(6f, 5f); lineTo(8f, 4f); lineTo(8f, 10f); moveTo(14f, 15f); curveTo(14f, 13f, 19f, 13f, 19f, 15f); curveTo(19f, 17f, 14f, 19f, 14f, 20f); lineTo(19f, 20f) }
    }
}
