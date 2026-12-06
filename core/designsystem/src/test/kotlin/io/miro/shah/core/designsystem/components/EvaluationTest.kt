package io.miro.shah.core.designsystem.components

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
}
