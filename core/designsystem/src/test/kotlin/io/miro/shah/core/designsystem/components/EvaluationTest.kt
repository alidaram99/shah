package io.miro.shah.core.designsystem.components

import androidx.compose.ui.unit.dp
import io.miro.shah.core.designsystem.ShahLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EvaluationTest {
    @Test fun sigmoidMatchesTheSpec() {
        assertEquals(0.5f, Evaluation.Cp(0).whiteShare(), 1e-6f)
        // 1 / (1 + 10^(-400/400)) = 1/1.1
        assertEquals(1f / 1.1f, Evaluation.Cp(400).whiteShare(), 1e-5f)
        assertEquals(1f - 1f / 1.1f, Evaluation.Cp(-400).whiteShare(), 1e-5f)
    }

    @Test fun clampedTo3And97PercentButMateIsFull() {
        assertEquals(0.97f, Evaluation.Cp(5000).whiteShare(), 0f)
        assertEquals(0.03f, Evaluation.Cp(-5000).whiteShare(), 0f)
        assertEquals(1f, Evaluation.Mate(3).whiteShare(), 0f)
        assertEquals(0f, Evaluation.Mate(-2).whiteShare(), 0f)
    }

    @Test fun labels() {
        assertEquals("+1.4", Evaluation.Cp(140).shortLabel())
        assertEquals("−0.8", Evaluation.Cp(-80).shortLabel())
        assertEquals("0.0", Evaluation.Cp(3).shortLabel())
        assertEquals("M3", Evaluation.Mate(3).shortLabel())
        assertEquals("M2", Evaluation.Mate(-2).shortLabel())
        assertTrue(Evaluation.Cp(10).whiteLeads)
        assertFalse(Evaluation.Mate(-1).whiteLeads)
    }

    @Test fun largeEvalOmitsDecimalAndBarIs36dpWithFontScaleInvariance() {
        // P1-4: 1 decimal below 10 pawns, integer at >= 10 pawns so the number never clips.
        assertEquals("+9.9", Evaluation.Cp(994).shortLabel())
        assertEquals("+10", Evaluation.Cp(995).shortLabel())
        assertEquals("+12", Evaluation.Cp(1240).shortLabel())
        assertEquals("−10", Evaluation.Cp(-995).shortLabel())
        assertEquals("−13", Evaluation.Cp(-1260).shortLabel())
        assertEquals(36.dp, ShahLayout.evalBarWidthWithNumber)
        // 12sp at 1x, 6sp at 2x fontScale => constant 12dp height at 200% system font scale.
        assertEquals(12f, evalBarFontSizeSp(1f), 1e-4f)
        assertEquals(6f, evalBarFontSizeSp(2f), 1e-4f)
    }
}
