package io.miro.shah.feature.majlis

import org.junit.Assert.assertEquals
import org.junit.Test

class HomeLineTextTest {
    private val lri = Char(0x2066).toString()
    private val pdi = Char(0x2069).toString()
    private val ell = Char(0x2026).toString()
    private val arabicLoss = String(intArrayOf(0x062E, 0x0633, 0x0627, 0x0631, 0x0629), 0, 5)

    @Test fun keepsOnlyTheFirstMoveOfATrailingMoveList() {
        assertEquals(
            "This allows a free piece for your opponent: ${lri}5$ell Qxg2 $ell$pdi",
            HomeLineText.shortenMoveList("This allows a free piece for your opponent: 5$ell Qxg2 6. Nxh8 Nxc2+ 7. Be2 $ell"),
        )
        assertEquals("Loses a pawn: ${lri}12. exd5$pdi", HomeLineText.shortenMoveList("Loses a pawn: 12. exd5"))
        assertEquals("Loses a pawn: ${lri}12. exd5$pdi.", HomeLineText.shortenMoveList("Loses a pawn: 12. exd5."))
        assertEquals("$arabicLoss: ${lri}5... Qxg2 $ell$pdi", HomeLineText.shortenMoveList("$arabicLoss: 5... Qxg2 6. Nxh8"))
    }

    @Test fun handlesBidiIsolatedMoveLists() {
        assertEquals(
            "Free piece: ${lri}5$ell Qxg2 $ell$pdi",
            HomeLineText.shortenMoveList("Free piece: ${lri}5$ell Qxg2 6. Nxh8 Qxe4+ 7. Be2$pdi"),
        )
        assertEquals(
            "Free piece: ${lri}5$ell Qxg2 $ell$pdi",
            HomeLineText.shortenMoveList("Free piece: ${lri}5$ell Qxg2$pdi ${lri}6. Nxh8$pdi"),
        )
    }

    @Test fun leavesTextWithoutAMoveListAlone() {
        assertEquals("You left the knight undefended.", HomeLineText.shortenMoveList("You left the knight undefended."))
        assertEquals("Note: watch the f7 square.", HomeLineText.shortenMoveList("Note: watch the f7 square."))
    }
}
