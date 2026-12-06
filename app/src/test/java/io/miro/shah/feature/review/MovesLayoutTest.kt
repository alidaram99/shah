package io.miro.shah.feature.review

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.miro.shah.core.designsystem.ShahLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Review › Moves: the board gives way so the coach explanation fits above the transport bar. */
class MovesLayoutTest {
    private val bar = ShahLayout.evalBarWidth

    @Test fun aTallRegionKeepsTheFullWidthBoard() {
        assertEquals(411.dp, boardBlockMaxWidth(1200.dp, 411.dp, bar, 1f))
    }

    @Test fun a411x913PhoneLeavesRoomForTheExplanationUnderTheBoard() {
        // The v0.1.1 emulator screen: ~913dp tall, ~640dp of it under the tab bar and above the transport bar.
        val region = 600.dp
        val block = boardBlockMaxWidth(region, 411.dp, bar, 1f)
        val boardSide = block - bar
        val below = region - boardSide - boardChrome(1f)
        assertTrue("board block $block", block < 411.dp && block >= MinBoardBlock)
        assertTrue("explanation gets $below", below >= explanationMinHeight(1f))
    }

    @Test fun largerFontsReserveMoreForTheExplanationAndShrinkTheBoardNoFurtherThanTheFloor() {
        val normal = boardBlockMaxWidth(800.dp, 600.dp, bar, 1f)
        val big = boardBlockMaxWidth(800.dp, 600.dp, bar, 2f)
        assertTrue(big < normal)
        assertEquals(MinBoardBlock, boardBlockMaxWidth(300.dp, 411.dp, bar, 2f)) // too small: floor, the column scrolls
        // never wider than the screen, even for the floor
        assertEquals(200.dp, boardBlockMaxWidth(300.dp, 200.dp, bar, 2f))
    }

    @Test fun playerStripGrowsWithTheFontSoItsTwoRowsAreNotClipped() {
        assertEquals(ShahLayout.playerStrip, playerStripHeight(1f))
        assertEquals(ShahLayout.playerStrip, playerStripHeight(0.85f))
        assertEquals(ShahLayout.playerStrip + 26.dp, playerStripHeight(2f))
        assertEquals(playerStripHeight(2f), playerStripHeight(3f))
        // name line (17sp/26) + captured row (16dp) must fit
        assertTrue(playerStripHeight(2f) >= 26.dp * 2 + 16.dp - 8.dp)
    }

    @Test fun topBarSubtitleIsDroppedOnlyAtLargeFonts() {
        assertTrue(showTopBarSubtitle(1f))
        assertTrue(showTopBarSubtitle(1.3f))
        assertTrue(!showTopBarSubtitle(2f))
    }

    @Test fun labelsOverFixedColumnsGrowWithTheFontOnlyUpTo130Percent() {
        val style = TextStyle(fontSize = 12.sp, lineHeight = 16.sp)
        assertEquals(style, style.capScale(1f))
        assertEquals(style, style.capScale(1.3f))
        // at 200% the system multiplies by 2, so the dp-fixed text ends up at exactly 1.3x
        val capped = style.capScale(2f)
        assertEquals(12f * 1.3f / 2f, capped.fontSize.value, 1e-4f)
        assertEquals(16f * 1.3f / 2f, capped.lineHeight.value, 1e-4f)
    }

    @Test fun fontScaleIsClampedForTheReserve() {
        assertEquals(explanationMinHeight(2f), explanationMinHeight(3.5f))
        assertEquals(explanationMinHeight(1f), explanationMinHeight(0.8f))
    }
}
