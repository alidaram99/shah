package io.miro.shah.core.designsystem

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

class DesignTokensP0Test {
    @Test fun coordMinSquareIs28dp() {
        assertEquals(28.dp, BoardOverlay.coordMinSquare)
    }

    @Test fun darkSurfaceSunkenAndSupportingTokensMatchP0_4() {
        assertEquals(Color(0xFF232835), DarkShahColors.surfaceSunken)
        assertEquals(Color(0xFFECE9E1), LightShahColors.surfaceSunken)
        assertEquals(Color(0xFF22336E), DarkShahColors.primaryContainer)
        assertEquals(Color(0xFFDEE5FA), DarkShahColors.onPrimaryContainer)
        assertEquals(Color(0xFF2A303D), DarkShahColors.outline)
    }
}
