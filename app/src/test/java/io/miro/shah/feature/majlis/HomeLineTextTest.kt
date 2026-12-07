package io.miro.shah.feature.majlis

import org.junit.Assert.assertEquals
import org.junit.Test

class HomeLineTextTest {
    @Test fun keepsOnlyTheFirstMoveOfATrailingMoveList() {
        assertEquals(
            "This allows a free piece for your opponent: 5… Qxg2 …",
            HomeLineText.shortenMoveList("This allows a free piece for your opponent: 5… Qxg2 6. Nxh8 Nxc2+ 7. Be2 …"),
        )
        assertEquals("Loses a pawn: 12. exd5", HomeLineText.shortenMoveList("Loses a pawn: 12. exd5"))
        assertEquals("خسارة قطعة: 5... Qxg2 …", HomeLineText.shortenMoveList("خسارة قطعة: 5... Qxg2 6. Nxh8"))
    }

    @Test fun leavesTextWithoutAMoveListAlone() {
        assertEquals("You left the knight undefended.", HomeLineText.shortenMoveList("You left the knight undefended."))
        assertEquals("Note: watch the f7 square.", HomeLineText.shortenMoveList("Note: watch the f7 square."))
    }
}
