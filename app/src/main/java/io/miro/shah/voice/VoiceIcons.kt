package io.miro.shah.voice

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/** Small local glyphs kept with the voice feature; screens may use text labels for accessibility. */
object VoiceIcons {
    val Speaker: ImageVector by lazy {
        ImageVector.Builder("NadeemSpeaker", 24.dp, 24.dp, 24f, 24f).path(fill = androidx.compose.ui.graphics.SolidColor(Color.Black)) {
            moveTo(3f, 9f); lineTo(7f, 9f); lineTo(12f, 4f); lineTo(12f, 20f); lineTo(7f, 15f); lineTo(3f, 15f); close()
            moveTo(16f, 8f); lineTo(18f, 10f); lineTo(16f, 12f); close()
        }.build()
    }
    val Stop: ImageVector by lazy {
        ImageVector.Builder("NadeemStop", 24.dp, 24.dp, 24f, 24f).path(fill = androidx.compose.ui.graphics.SolidColor(Color.Black)) {
            moveTo(6f, 6f); lineTo(18f, 6f); lineTo(18f, 18f); lineTo(6f, 18f); close()
        }.build()
    }
    val Pause: ImageVector by lazy {
        ImageVector.Builder("NadeemPause", 24.dp, 24.dp, 24f, 24f).path(fill = androidx.compose.ui.graphics.SolidColor(Color.Black)) {
            moveTo(6f, 5f); lineTo(10f, 5f); lineTo(10f, 19f); lineTo(6f, 19f); close()
            moveTo(14f, 5f); lineTo(18f, 5f); lineTo(18f, 19f); lineTo(14f, 19f); close()
        }.build()
    }
}
